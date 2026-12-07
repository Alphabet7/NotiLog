package com.prabhjot.notilog.service

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.service.notification.StatusBarNotification

/**
 * A notification's tap action is a PendingIntent: a token only the original app can create.
 * It can't be written to the database, so the logger keeps the most recent ones in memory.
 * Firing it does exactly what tapping the notification in the shade does (opens that chat, etc).
 */
object NotificationActions {

    private class Saved(val intent: PendingIntent, val autoCancel: Boolean)

    private const val MAX = 800

    // Access-ordered LRU: oldest untouched entries fall off first.
    private val saved = object : LinkedHashMap<String, Saved>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Saved>?) = size > MAX
    }

    enum class Result { OpenedNotification, OpenedApp, Failed }

    fun remember(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val intent = n.contentIntent ?: return
        synchronized(saved) {
            saved[sbn.key] = Saved(intent, n.flags and Notification.FLAG_AUTO_CANCEL != 0)
        }
    }

    /** True if tapping "Open" will open the notification itself (not just the app). */
    fun canOpenDirectly(key: String): Boolean =
        synchronized(saved) { saved.containsKey(key) } || findActive(key) != null

    fun open(context: Context, key: String, pkg: String): Result {
        val fromCache = synchronized(saved) { saved[key] }
        val active = if (fromCache == null) findActive(key) else null
        val intent = fromCache?.intent ?: active?.notification?.contentIntent
        val autoCancel = fromCache?.autoCancel
            ?: ((active?.notification?.flags ?: 0) and Notification.FLAG_AUTO_CANCEL != 0)

        if (intent != null) {
            try {
                send(context, intent)
                // Mirror a real tap: notifications that dismiss themselves on tap get dismissed.
                if (autoCancel) {
                    try {
                        NotificationLoggerService.instance?.cancelNotification(key)
                    } catch (_: Exception) {
                    }
                }
                return Result.OpenedNotification
            } catch (_: Exception) {
                // App cancelled or replaced it. Fall through to opening the app.
                synchronized(saved) { saved.remove(key) }
            }
        }

        val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return Result.Failed
        return try {
            context.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            Result.OpenedApp
        } catch (_: Exception) {
            Result.Failed
        }
    }

    private fun findActive(key: String): StatusBarNotification? = try {
        NotificationLoggerService.instance?.getActiveNotifications(arrayOf(key))?.firstOrNull()
    } catch (_: Exception) {
        null
    }

    /**
     * Android 14+ blocks another app's PendingIntent from starting an activity unless the sender
     * (us, visible on screen) explicitly lends its permission to do so.
     */
    @Suppress("DEPRECATION")
    private fun send(context: Context, intent: PendingIntent) {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        intent.send(context, 0, null, null, null, null, options.toBundle())
    }
}
