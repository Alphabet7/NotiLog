package com.veschud.studio.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.veschud.studio.MainActivity
import com.veschud.studio.model.ExportedFileItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.util.Locale

class ExportForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_EXPORT -> {
                _cancelRequested.tryEmit(Unit)
                stopSelfSafe()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopSelfSafe()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Rendering VESC HUD"
                val detail = intent?.getStringExtra(EXTRA_DETAIL) ?: "Preparing export pipeline..."
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                val notif = buildProgressNotification(title, detail, progress)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notif,
                            when {
                                // Android 15+: encoding video is "media processing" work (no 6 h/day dataSync cap).
                                Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                                else -> 0
                            }
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notif)
                    }
                } catch (_: Exception) {
                    // Gracefully degrade if device denies background FGS promotion
                }
                return START_NOT_STICKY
            }
        }
    }

    private fun stopSelfSafe() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun buildProgressNotification(
        title: String,
        detail: String,
        progressPct: Int
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("select_tab", 2)
        }
        val openPending = PendingIntent.getActivity(
            this,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, ExportForegroundService::class.java).apply {
            action = ACTION_CANCEL_EXPORT
        }
        val cancelPending = PendingIntent.getService(
            this,
            102,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, progressPct.coerceIn(0, 100), progressPct <= 0)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel Render", cancelPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "vesc_hud_export_channel"
        private const val COMPLETE_CHANNEL_ID = "vesc_hud_export_complete_channel"
        private const val NOTIFICATION_ID = 7401
        private const val COMPLETE_NOTIFICATION_ID = 7402
        private const val ACTION_UPDATE = "com.veschud.studio.ACTION_UPDATE_EXPORT_PROGRESS"
        private const val ACTION_STOP = "com.veschud.studio.ACTION_STOP_EXPORT_SERVICE"
        private const val ACTION_CANCEL_EXPORT = "com.veschud.studio.ACTION_CANCEL_ACTIVE_EXPORT"

        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_PROGRESS = "extra_progress"

        private val _cancelRequested = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val cancelRequested: SharedFlow<Unit> = _cancelRequested

        @Volatile
        private var lastNotifUpdateMs: Long = 0L

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "HUD Video Rendering",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps HUD export and batch queue running smoothly while minimized"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
                if (nm.getNotificationChannel(COMPLETE_CHANNEL_ID) == null) {
                    val doneChannel = NotificationChannel(
                        COMPLETE_CHANNEL_ID,
                        "Export Completed Alerts",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Notifies you with a Gallery Open shortcut when an export finishes while you are away from the app"
                        enableVibration(true)
                        setShowBadge(true)
                    }
                    nm.createNotificationChannel(doneChannel)
                }
            }
        }

        fun startForegroundRender(context: Context, title: String, detail: String) {
            lastNotifUpdateMs = System.currentTimeMillis()
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DETAIL, detail)
                putExtra(EXTRA_PROGRESS, 2)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun updateProgressThrottled(
            context: Context,
            title: String,
            progressState: ExportProgressState,
            queueRemaining: Int
        ) {
            val now = System.currentTimeMillis()
            if (now - lastNotifUpdateMs < 900L && progressState.progressPct < 99) return
            lastNotifUpdateMs = now

            val detail = if (progressState.totalFrames > 0) {
                val queueSuffix = if (queueRemaining > 0) " • +$queueRemaining queued" else ""
                String.format(
                    Locale.US,
                    "%d/%d frames • %.1f FPS • ETA %.0fs%s",
                    progressState.framesDone,
                    progressState.totalFrames,
                    progressState.currentFps,
                    progressState.etaSec,
                    queueSuffix
                )
            } else {
                progressState.statusMessage
            }

            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DETAIL, detail)
                putExtra(EXTRA_PROGRESS, progressState.progressPct)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun stopService(context: Context) {
            try {
                val intent = Intent(context, ExportForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun showExportCompletedNotification(context: Context, item: ExportedFileItem) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!granted) return
                }
                ensureChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

                val galleryIntent = HudExportEngine.buildOpenInGalleryIntent(context, item)
                val fallbackAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    putExtra("select_tab", 2)
                }
                val contentTargetIntent = galleryIntent ?: fallbackAppIntent
                val openPending = PendingIntent.getActivity(
                    context,
                    (System.currentTimeMillis() and 0x7FFFFFFFL).toInt(),
                    contentTargetIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val detailText = "${item.name} • ${HudExportEngine.formatBytes(item.sizeBytes)}"
                val notif = NotificationCompat.Builder(context, COMPLETE_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Export Done")
                    .setContentText(detailText)
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText("$detailText — Tap Open to view in Gallery.")
                    )
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setAutoCancel(true)
                    .setContentIntent(openPending)
                    .addAction(android.R.drawable.ic_menu_gallery, "Open", openPending)
                    .build()

                nm.notify(COMPLETE_NOTIFICATION_ID, notif)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }

        fun cancelCompletedNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                nm.cancel(COMPLETE_NOTIFICATION_ID)
            }
        }
    }
}
