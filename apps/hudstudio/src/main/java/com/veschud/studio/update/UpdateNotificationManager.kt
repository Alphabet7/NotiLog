package com.veschud.studio.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.veschud.studio.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object UpdateNotificationManager {
    const val EXTRA_OPEN_UPDATE_DIALOG = "open_update_dialog"
    const val UPDATE_CHANNEL_ID = "vesc_hud_app_updates_channel"
    const val UPDATE_NOTIFICATION_ID = 7409
    const val UPDATE_JOB_ID = 7410
    const val INTERVAL_BATTERY_SAVER_MS = 6L * 60L * 60L * 1000L // Default: 6h battery-saver interval
    const val INTERVAL_FAST_DEV_MS = 15L * 60L * 1000L          // Optional 15m Active Dev mode

    private const val PREFS_NAME = "vesc_ota_notify_prefs"
    private const val KEY_ENABLED = "notify_updates_enabled"
    private const val KEY_FAST_POLL_15M = "fast_poll_15m"
    private const val KEY_LAST_NOTIFIED_CODE = "last_notified_version_code"
    private const val KEY_PROMPTED_NOTIF_PERM = "prompted_post_notifications_once"

    fun isEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        if (enabled) {
            schedulePeriodicChecks(appCtx, forceReschedule = true)
        } else {
            cancelPeriodicChecks(appCtx)
            clearUpdateNotification(appCtx)
        }
    }

    fun isFastPollEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FAST_POLL_15M, false)

    fun setFastPollEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAST_POLL_15M, enabled)
            .apply()
        if (isEnabled(appCtx)) {
            schedulePeriodicChecks(appCtx, forceReschedule = true)
        }
    }

    fun shouldPromptNotificationPermissionOnLaunch(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val appCtx = context.applicationContext
        if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PROMPTED_NOTIF_PERM, false)) return false
        prefs.edit().putBoolean(KEY_PROMPTED_NOTIF_PERM, true).apply()
        return true
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    "App Updates",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts you whenever a new VESC HUD Studio update is pushed out"
                    enableVibration(true)
                    setShowBadge(true)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun schedulePeriodicChecks(context: Context, forceReschedule: Boolean = false) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        ensureChannel(appCtx)
        runCatching {
            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (!forceReschedule && scheduler.getPendingJob(UPDATE_JOB_ID) != null) return
            if (forceReschedule) scheduler.cancel(UPDATE_JOB_ID)

            val fast = isFastPollEnabled(appCtx)
            val intervalMs = if (fast) INTERVAL_FAST_DEV_MS else INTERVAL_BATTERY_SAVER_MS
            val jobInfo = JobInfo.Builder(
                UPDATE_JOB_ID,
                ComponentName(appCtx, UpdateCheckJobService::class.java)
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(intervalMs)
                .setRequiresBatteryNotLow(!fast)
                .setPersisted(true)
                .build()
            scheduler.schedule(jobInfo)
        }
    }

    fun cancelPeriodicChecks(context: Context) {
        runCatching {
            val scheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            scheduler?.cancel(UPDATE_JOB_ID)
        }
    }

    fun shouldPostForVersion(lastNotifiedCode: Int, remoteVersionCode: Int, force: Boolean): Boolean {
        if (remoteVersionCode <= 0) return false
        return force || remoteVersionCode > lastNotifiedCode
    }

    fun notifyIfNewVersion(
        context: Context,
        info: RemoteVersionInfo,
        forceNotify: Boolean = false
    ): Boolean {
        val appCtx = context.applicationContext
        if (!info.isNewerThanInstalled) return false
        if (!isEnabled(appCtx) && !forceNotify) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastNotified = prefs.getInt(KEY_LAST_NOTIFIED_CODE, 0)
        if (!shouldPostForVersion(lastNotified, info.versionCode, forceNotify)) {
            return false
        }

        return try {
            ensureChannel(appCtx)
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false

            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
            }
            val openPending = PendingIntent.getActivity(
                appCtx,
                UPDATE_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val summaryBody = info.notes.ifBlank {
                "VESC HUD Studio v${info.versionName} is live. Tap to download & install."
            }
            val notif = NotificationCompat.Builder(appCtx, UPDATE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Update Available: v${info.versionName}")
                .setContentText(summaryBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summaryBody))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .addAction(android.R.drawable.stat_sys_download, "Update Now", openPending)
                .build()

            nm.notify(UPDATE_NOTIFICATION_ID, notif)
            prefs.edit().putInt(KEY_LAST_NOTIFIED_CODE, info.versionCode).apply()
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun clearUpdateNotification(context: Context) {
        runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(UPDATE_NOTIFICATION_ID)
        }
    }
}

class UpdateCheckJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!UpdateNotificationManager.isEnabled(applicationContext)) {
            return false
        }
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            try {
                val latest = AppUpdater.fetchLatestVersion()
                if (latest.isNewerThanInstalled) {
                    UpdateNotificationManager.notifyIfNewVersion(applicationContext, latest)
                } else {
                    UpdateNotificationManager.clearUpdateNotification(applicationContext)
                }
            } catch (_: Exception) {
                // Silent retry on next scheduled window
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        activeJob = null
        return true
    }
}
