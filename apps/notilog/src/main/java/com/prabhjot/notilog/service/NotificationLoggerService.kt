package com.prabhjot.notilog.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.prabhjot.notilog.data.NotificationEntry
import com.prabhjot.notilog.data.NotificationStore
import com.prabhjot.notilog.learn.LearnPrefs
import com.prabhjot.notilog.learn.LearnStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Android binds this service on its own once notification access is granted, and keeps it
 * bound across reboots and with the app closed. Nothing has to stay open.
 */
class NotificationLoggerService : NotificationListenerService() {

    companion object {
        /** The live, connected listener (null when notification access is off). */
        @Volatile
        var instance: NotificationLoggerService? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)) // in order, one at a time
    private lateinit var store: NotificationStore

    override fun onCreate() {
        super.onCreate()
        store = NotificationStore.get(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        // Catch whatever is already sitting in the shade when we (re)connect.
        scope.launch {
            val active = try {
                activeNotifications
            } catch (_: Exception) {
                null
            }
            active?.forEach { log(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        scope.launch { log(n) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        requestRebind(ComponentName(this, NotificationLoggerService::class.java))
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        scope.cancel()
        super.onDestroy()
    }

    private fun log(sbn: StatusBarNotification) {
        NotificationActions.remember(sbn)
        try {
            val entry = NotificationParser.parse(this, sbn) ?: return
            if (store.insert(entry) && LearnPrefs(this).enabled) LearnStore.get(this).offer(entry)
        } catch (_: Exception) {
            // One malformed notification shouldn't kill the listener.
        }
    }
}

object NotificationParser {
    private val labelCache = ConcurrentHashMap<String, String>()

    // Ongoing notifications that are pure noise (media players, downloads, nav, foreground services).
    private val noisyOngoing = setOf(
        Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_STOPWATCH,
        Notification.CATEGORY_WORKOUT,
        Notification.CATEGORY_LOCATION_SHARING,
        Notification.CATEGORY_SYSTEM,
    )

    fun parse(context: Context, sbn: StatusBarNotification): NotificationEntry? {
        if (sbn.packageName == context.packageName) return null
        if (sbn.packageName in NotificationStore.mutedApps(context)) return null
        val n = sbn.notification ?: return null

        // Group summaries just repeat the child notifications.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
        if (ongoing && (n.category == null || n.category in noisyOngoing)) return null

        val extras = n.extras
        var title = (extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }

        var body = when {
            bigText.length > text.length -> bigText
            text.isEmpty() && lines.isNotEmpty() -> lines.joinToString("\n")
            else -> text
        }

        // Chat apps: use the newest message, with the sender's name in group chats.
        val messaging = try {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        } catch (_: Exception) {
            null
        }
        if (messaging != null) {
            val last = messaging.messages.lastOrNull()
            val lastText = last?.text?.toString()?.trim().orEmpty()
            if (last != null && lastText.isNotEmpty()) {
                val sender = last.person?.name?.toString()
                body = if (messaging.isGroupConversation && !sender.isNullOrBlank()) "$sender: $lastText" else lastText
                if (title.isEmpty()) title = messaging.conversationTitle?.toString() ?: sender.orEmpty()
            }
        }

        if (title.isEmpty() && body.isEmpty()) return null

        return NotificationEntry(
            key = sbn.key,
            pkg = sbn.packageName,
            app = appLabel(context, sbn.packageName),
            title = title.take(300),
            body = body.take(4000),
            subText = subText?.take(200),
            category = n.category,
            postTime = sbn.postTime,
            isMessage = messaging != null,
            isGroup = messaging?.isGroupConversation == true,
        )
    }

    @Suppress("DEPRECATION")
    fun appLabel(context: Context, pkg: String): String = labelCache.getOrPut(pkg) {
        try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
