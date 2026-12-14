package com.cobralink.app.update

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
import com.cobralink.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object UpdateNotifier {
    const val EXTRA_OPEN_UPDATE_DIALOG = "open_update_dialog"
    const val INTERVAL_BATTERY_SAVER_MS = 6L * 60L * 60L * 1000L
    const val INTERVAL_FAST_DEV_MS = 15L * 60L * 1000L

    private const val JOB_ID = 4101
    private const val NOTIFICATION_ID = 4102
    private const val CHANNEL_ID = "app_updates"
    private const val PREFS_NAME = "cobralink_ota_notifier"
    private const val KEY_LAST_NOTIFIED_CODE = "last_notified_version_code"
    private const val KEY_FAST_POLL_15M = "fast_poll_15m"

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
        schedulePeriodicChecks(appCtx, forceReschedule = true)
    }

    fun schedulePeriodicChecks(context: Context, forceReschedule: Boolean = false) {
        try {
            val appCtx = context.applicationContext
            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (!forceReschedule && scheduler.getPendingJob(JOB_ID) != null) return
            if (forceReschedule) scheduler.cancel(JOB_ID)

            val fast = isFastPollEnabled(appCtx)
            val intervalMs = if (fast) INTERVAL_FAST_DEV_MS else INTERVAL_BATTERY_SAVER_MS
            val component = ComponentName(appCtx, UpdateCheckJobService::class.java)
            val jobInfo = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(intervalMs)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(!fast)
                .setPersisted(true)
                .build()
            scheduler.schedule(jobInfo)
        } catch (_: Exception) {
        }
    }

    fun notifyIfNewVersion(context: Context, info: RemoteVersionInfo) {
        if (!info.isNewerThanInstalled) return
        val appCtx = context.applicationContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastNotified = prefs.getInt(KEY_LAST_NOTIFIED_CODE, -1)
        if (lastNotified >= info.versionCode) return

        val manager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when a new CobraLink build is published"
            }
            manager.createNotificationChannel(channel)
        }

        val tapIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            appCtx,
            NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = info.notes.ifBlank { "Tap to download and install CobraLink v${info.versionName} in 1 tap." }
        val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CobraLink v${info.versionName} Ready")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
        prefs.edit().putInt(KEY_LAST_NOTIFIED_CODE, info.versionCode).apply()
    }

    fun cancelNotification(context: Context) {
        val manager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(NOTIFICATION_ID)
    }
}

class UpdateCheckJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        checkJob?.cancel()
        checkJob = scope.launch {
            try {
                val latest = AppUpdater.fetchLatestVersion()
                if (latest.isNewerThanInstalled) {
                    UpdateNotifier.notifyIfNewVersion(applicationContext, latest)
                }
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        checkJob?.cancel()
        return true
    }
}
