package com.prabhjot.core.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Android 16 Live Updates: a promoted, ongoing ProgressStyle notification that shows at the top of the
 * shade, on the lock screen, and as a chip in the status bar (Android's take on iOS Live Activities).
 * Falls back to a normal progress notification below Android 16.
 */
object LiveUpdates {

    /**
     * Live Update APIs landed across several Android 16 releases (36.0, 36.1 …), so the SDK level alone
     * can't tell what exists. Each newer call goes through this: missing on this phone = just skipped.
     */
    private inline fun ifSupported(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (_: NoSuchMethodError) {
        false
    } catch (_: NoClassDefFoundError) {
        false
    }

    fun ensureChannel(
        context: Context,
        id: String,
        name: String,
        importance: Int,
        silent: Boolean = true,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) != null) return
        val channel = NotificationChannel(id, name, importance).apply {
            if (silent) {
                setSound(null, null)
                enableVibration(false)
            }
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    /** True if the user allows this app's Live Updates (always true below Android 16). */
    fun canPostPromoted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return true
        var allowed = true
        ifSupported { allowed = context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }
        return allowed
    }

    fun openPromotionSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= 36) {
            Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun isBatteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Asks Android to stop putting this app to sleep, so long-running monitoring stays connected. */
    @android.annotation.SuppressLint("BatteryLife")
    fun requestBatteryUnrestricted(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * @param chip very short text for the status bar chip (under 7 characters shows in full), e.g. "2h 14m".
     * @param progress 0..100, or null for no bar.
     */
    fun progress(
        context: Context,
        channelId: String,
        smallIcon: Int,
        title: String,
        text: String,
        chip: String?,
        progress: Int?,
        color: Int,
        contentIntent: PendingIntent?,
        promote: Boolean = true,
        /** Drawable that rides along the bar as progress moves (Android 16). */
        trackerIcon: Int? = null,
        /** Animated "working on it" bar, e.g. while heating up. */
        indeterminate: Boolean = false,
        /** Milestone dots on the bar (0..100). */
        points: List<Int> = emptyList(),
        pointColor: Int = color,
        /** If set, the chip/timestamp counts down to this time live, every second, with no reposting. */
        countdownTo: Long? = null,
        actions: List<Notification.Action> = emptyList(),
        deleteIntent: PendingIntent? = null,
        ongoing: Boolean = true,
    ): Notification {
        val b = Notification.Builder(context, channelId)
            .setSmallIcon(smallIcon)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)
        if (countdownTo != null) {
            b.setShowWhen(true).setWhen(countdownTo).setUsesChronometer(true).setChronometerCountDown(true)
        } else {
            b.setShowWhen(false)
        }
        deleteIntent?.let { b.setDeleteIntent(it) }
        actions.forEach { b.addAction(it) }

        var styled = false
        if (Build.VERSION.SDK_INT >= 36 && (progress != null || indeterminate)) {
            styled = ifSupported {
                val style = Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressSegments(listOf(Notification.ProgressStyle.Segment(100).setColor(color)))
                    .setProgress((progress ?: 0).coerceIn(0, 100))
                    .setProgressIndeterminate(indeterminate)
                if (points.isNotEmpty()) {
                    ifSupported { style.setProgressPoints(points.map { Notification.ProgressStyle.Point(it.coerceIn(1, 99)).setColor(pointColor) }) }
                }
                trackerIcon?.let { icon ->
                    ifSupported { style.setProgressTrackerIcon(android.graphics.drawable.Icon.createWithResource(context, icon)) }
                }
                b.setStyle(style)
            }
        }
        if (!styled && (progress != null || indeterminate)) {
            b.setProgress(100, (progress ?: 0).coerceIn(0, 100), indeterminate)
        }
        if (Build.VERSION.SDK_INT >= 36) {
            if (chip != null) ifSupported { b.setShortCriticalText(chip) }
            if (promote) ifSupported { b.setRequestPromotedOngoing(true) }
        }
        return b.build()
    }

    fun action(context: Context, title: String, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel), title, intent).build()

    /** A regular one-off alert (print finished, ride saved, etc). */
    fun alert(
        context: Context,
        channelId: String,
        smallIcon: Int,
        title: String,
        text: String,
        contentIntent: PendingIntent?,
    ): Notification = Notification.Builder(context, channelId)
        .setSmallIcon(smallIcon)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
        .build()
}
