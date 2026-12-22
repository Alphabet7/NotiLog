package com.prabhjot.quota.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.prabhjot.quota.MainActivity
import com.prabhjot.quota.R
import com.prabhjot.quota.providers.AntigravitySource
import com.prabhjot.quota.providers.ApiCosts
import com.prabhjot.quota.providers.ChatGptSource
import com.prabhjot.quota.providers.ClaudeSource
import com.prabhjot.quota.providers.GeminiAppSource
import com.prabhjot.quota.providers.UsageSource
import com.prabhjot.quota.widget.updateAllWidgets
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/** Refreshes every account (in parallel), keeps last good numbers on failure, alerts, updates the widget. */
object Refresher {
    private const val TAG = "Quota"
    private val lock = Mutex()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    /** A widget asked for a refresh that hasn't started yet, so it can say "Updating…" the moment it's tapped. */
    val requested = MutableStateFlow(false)
    /** Why the last tap on a widget's refresh did nothing (e.g. offline); cleared by the next refresh. */
    val widgetNote = MutableStateFlow<String?>(null)
    @Volatile var lastRunAt = 0L
        private set

    fun sourceFor(provider: Provider, settings: Settings): UsageSource = when (provider) {
        Provider.CLAUDE -> ClaudeSource
        Provider.CHATGPT -> ChatGptSource
        Provider.GEMINI -> GeminiAppSource
        Provider.ANTIGRAVITY -> antigravity(settings)
    }

    fun antigravity(settings: Settings) = AntigravitySource(
        settings.googleClientId.ifBlank { AntigravitySource.DEFAULT_CLIENT_ID },
        settings.googleClientSecret.ifBlank { AntigravitySource.DEFAULT_CLIENT_SECRET },
    )

    suspend fun refreshAll(context: Context, only: String? = null) {
        val store = Store.get(context)
        lock.withLock {
            _busy.value = true
            lastRunAt = System.currentTimeMillis()
            try {
                val settings = store.settings.value
                coroutineScope {
                    val jobs = store.accounts.value.filter { (only == null || it.id == only) && !Demo.isDemo(it) }.map { acct ->
                        async { refreshOne(store, acct, settings) }
                    }
                    val costs = if (settings.showApiCosts) async { fetchCosts(settings) } else null
                    jobs.awaitAll()
                    costs?.await()?.let { store.putCosts(it) }
                }
                if (settings.alerts || settings.resetAlerts) alert(context, store, settings)
            } finally {
                _busy.value = false
                requested.value = false
                widgetNote.value = null
            }
        }
        updateAllWidgets(context)
        refreshAtNextReset(context, store)
    }

    /** Check again right after the next limit resets, so the app and widgets don't show a full limit that's empty. */
    private fun refreshAtNextReset(context: Context, store: Store) {
        val now = System.currentTimeMillis()
        val next = store.snapshots.value.values.flatMap { it.meters }
            .filter { it.usedPercent >= 1 }
            .mapNotNull { it.resetsAt }.filter { it > now }.minOrNull() ?: return
        WorkManager.getInstance(context).enqueueUniqueWork(
            // One job per reset moment (5-minute buckets absorb jitter). KEEP, so a running job never cancels itself.
            "at-reset:${next / 300_000}",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInitialDelay(next - now + 60_000, TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    private suspend fun refreshOne(store: Store, acct: Account, settings: Settings) {
        val previous = store.snapshots.value[acct.id]
        try {
            val result = sourceFor(acct.provider, settings).fetch(acct) { fresh ->
                // Save renewed tokens immediately, even if the usage call after it fails.
                store.accounts.value.firstOrNull { it.id == acct.id }?.let { store.upsertAccount(it.copy(auth = fresh)) }
            }
            result.updatedAccount?.let { updated ->
                // Re-read so a rename made meanwhile isn't lost.
                val current = store.accounts.value.firstOrNull { it.id == acct.id } ?: return
                store.upsertAccount(current.copy(auth = updated.auth))
            }
            if (store.accounts.value.any { it.id == acct.id }) store.putSnapshot(result.snapshot)
        } catch (e: SignInExpired) {
            store.putSnapshot(keepOld(acct.id, previous, e.message, needsSignIn = true))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "${acct.provider} refresh failed", e)
            store.putSnapshot(keepOld(acct.id, previous, e.message ?: e.javaClass.simpleName, needsSignIn = false))
        }
    }

    private fun keepOld(id: String, prev: Snapshot?, msg: String?, needsSignIn: Boolean) = Snapshot(
        accountId = id,
        fetchedAt = prev?.fetchedAt ?: 0L,
        meters = prev?.meters.orEmpty(),
        plan = prev?.plan,
        note = prev?.note,
        error = msg ?: "Refresh failed",
        needsSignIn = needsSignIn,
    )

    private suspend fun fetchCosts(s: Settings): List<CostReading> = coroutineScope {
        listOfNotNull(
            s.anthropicAdminKey.takeIf { it.isNotBlank() }?.let { async { ApiCosts.anthropic(it) } },
            s.openAiAdminKey.takeIf { it.isNotBlank() }?.let { async { ApiCosts.openAi(it) } },
        ).awaitAll()
    }

    // ---- limit alerts ---------------------------------------------------------------------------

    private const val CHANNEL = "limits"

    /**
     * One notification per account and limit type (session / weekly / ...), updated in place:
     * "at 92%" is later replaced by "has reset", so the shade never piles up.
     * Keyed by the limit's window, not its title, so the same limit reported twice only alerts once.
     */
    private fun alert(context: Context, store: Store, settings: Settings) {
        val canNotify = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return
        ensureChannel(context)
        val now = System.currentTimeMillis()
        for (acct in store.accounts.value) {
            val snap = store.snapshots.value[acct.id] ?: continue
            if (snap.error != null) continue
            // Fullest meter per limit type.
            val byKind = snap.meters
                .filter { it.usedPercent >= settings.alertAt }
                .groupBy { kindOf(it) }
                .mapValues { (_, ms) -> ms.maxBy { it.usedPercent } }
            for ((kind, m) in byKind) {
                val at = m.resetsAt
                // Stale reading (window already over) or just after a reset: the numbers aren't current yet.
                if (at != null && at <= now) continue
                if (now - store.lastReset(acct.id, kind) < 20 * 60_000) continue
                // Same window = same reset hour. Survives the few seconds of jitter in reset times.
                val key = "${acct.id}|$kind|${at?.let { Math.round(it / 3_600_000.0) } ?: "none"}"
                if (store.alertSent(key)) continue
                store.markAlertSent(key)
                val id = "${acct.id}|$kind".hashCode()
                if (settings.alerts) {
                    val reset = at?.let { " · resets ${Format.resetIn(it)}" }.orEmpty()
                    notify(context, id, acct.id, "${acct.provider.title}: ${m.title} at ${m.usedPercent.toInt()}%", "${acct.displayName}$reset")
                }
                if (settings.resetAlerts && at != null) {
                    WorkManager.getInstance(context).enqueueUniqueWork(
                        "reset:${acct.id}|$kind",
                        ExistingWorkPolicy.REPLACE,
                        OneTimeWorkRequestBuilder<ResetWorker>()
                            .setInitialDelay(at - now + 30_000, TimeUnit.MILLISECONDS)
                            .setInputData(
                                androidx.work.workDataOf(
                                    "v" to 2,
                                    "account" to acct.id,
                                    "kind" to kind,
                                    "title" to "${acct.provider.title}: ${m.title} has reset",
                                    "text" to "${acct.displayName} · full limit available again",
                                    "id" to id,
                                ),
                            )
                            .build(),
                    )
                }
            }
        }
    }

    /** Limits of the same length are the same limit for alerting purposes. */
    fun kindOf(m: Meter): String = when (val w = m.windowMinutes) {
        null -> "t:" + m.title
        in 1..720 -> "session"
        in 721..2_000 -> "day"
        in 9_000..11_000 -> if (m.primary) "week" else "week:" + m.title
        else -> "w$w"
    }

    private fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Limit alerts", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun notify(context: Context, id: Int, group: String, title: String, text: String) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setGroup("quota:$group")
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    // ---- scheduling -----------------------------------------------------------------------------

    fun schedule(context: Context, minutes: Int, replace: Boolean = false) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(minutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "refresh",
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
        com.prabhjot.quota.widget.Ticker.start(context)
        // Redraw only (no network): keeps the widgets' countdowns close to right between refreshes.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "redraw", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RedrawWorker>(15, TimeUnit.MINUTES).build(),
        )
    }

    /** One-off refresh in the background (used by the widget's refresh button). */
    fun refreshSoon(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "refresh-now",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                // Someone is waiting for this one: start now rather than when Android gets around to it.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build(),
        )
    }
}

class RedrawWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        updateAllWidgets(applicationContext)
        com.prabhjot.quota.widget.Ticker.start(applicationContext) // alarms are lost on reboot, this job isn't
        return Result.success()
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Refresher.refreshAll(applicationContext)
        return Result.success()
    }
}

/** Fires when a limit that was nearly used up resets, then refreshes so the widget shows it. */
class ResetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Jobs queued by older versions used per-title keys and duplicated; drop them.
        if (inputData.getInt("v", 1) < 2) return Result.success()
        val account = inputData.getString("account").orEmpty()
        Store.get(applicationContext).markReset(account, inputData.getString("kind").orEmpty())
        Refresher.notify(
            applicationContext,
            inputData.getInt("id", 1),
            account,
            inputData.getString("title") ?: "A limit has reset",
            inputData.getString("text") ?: "",
        )
        runCatching { Refresher.refreshAll(applicationContext) }
        return Result.success()
    }
}
