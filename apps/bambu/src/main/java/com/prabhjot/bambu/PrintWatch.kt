package com.prabhjot.bambu

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.prabhjot.core.live.LiveUpdates
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * While nothing is printing, the monitor isn't running and there's no notification. This checks the printer
 * every few minutes (one short local connection, a couple of seconds) and starts the monitor when a print begins.
 * Android may stretch the gap while the phone sits untouched (Doze); opening the app checks instantly.
 */
object PrintWatch {
    private const val WORK = "print-watch"
    private const val EVERY_MIN = 5L

    fun schedule(context: Context, now: Boolean = false, fromWorker: Boolean = false) {
        if (PrinterConfig.load(context) == null) return
        val request = OneTimeWorkRequestBuilder<PrintWatchWorker>()
            .setInitialDelay(if (now) 0 else EVERY_MIN, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // From inside the running check, append (replacing would cancel the check that's scheduling).
        val policy = when {
            fromWorker -> ExistingWorkPolicy.APPEND_OR_REPLACE
            now -> ExistingWorkPolicy.REPLACE
            else -> ExistingWorkPolicy.KEEP
        }
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    private class Done : RuntimeException()

    /** Connect, ask for a full report, return the printer's state (null if unreachable). */
    fun fetch(context: Context, cfg: PrinterConfig): PrinterStatus? = try {
        MiniMqtt(
            host = cfg.ip,
            port = 8883,
            username = "bblp",
            password = cfg.accessCode,
            clientId = "pixel-check-${System.currentTimeMillis() % 100000}",
            pin = PrinterConfig.pin(context),
            onPinned = { PrinterConfig.savePin(context, it) },
        ).use { m ->
            m.connect(keepAliveSec = 10) // also caps each read at ~15 s
            m.subscribe("device/${cfg.serial}/report")
            m.publish("device/${cfg.serial}/request", """{"pushing":{"sequence_id":"0","command":"pushall"}}""")
            val report = JSONObject()
            var result: PrinterStatus? = null
            try {
                m.readLoop { _, payload ->
                    val json = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull() ?: return@readLoop
                    if (!json.has("print")) return@readLoop
                    PrinterStatus.deepMerge(report, json)
                    if (report.optJSONObject("print")?.has("gcode_state") == true) {
                        result = PrinterStatus.from(report, connected = true)
                        throw Done()
                    }
                }
            } catch (_: Done) {
            }
            result
        }
    } catch (_: Exception) {
        null
    }
}

class PrintWatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val cfg = PrinterConfig.load(c) ?: return Result.success()
        if (NotifPrefs.idleMode(c) == IdleMode.QUIET || MonitorService.isRunning) return Result.success()

        val s = PrintWatch.fetch(c, cfg)
        if (s != null) {
            MonitorService.publish(s)
            PrintWidget.push(c, s)
        }
        if (s?.isPrinting == true) {
            try {
                MonitorService.startForPrint(c)
                return Result.success() // the monitor schedules the next check when the print is over
            } catch (_: Exception) {
                nudge(c, s) // Android refused a background start (battery not "Unrestricted")
            }
        }
        PrintWatch.schedule(c, fromWorker = true)
        return Result.success()
    }

    /** A plain notification for the print; tapping it opens the app, which starts the live monitor. */
    private fun nudge(c: Context, s: PrinterStatus) {
        if (NotifPrefs.override(c, s.jobKey) == NotifPrefs.DISMISSED) return
        LiveUpdates.ensureChannel(c, MonitorService.CH_COMPACT, "Print progress (compact)", NotificationManager.IMPORTANCE_LOW)
        val open = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = LiveUpdates.progress(
            context = c,
            channelId = MonitorService.CH_COMPACT,
            smallIcon = R.drawable.ic_stat,
            title = "${s.jobName.ifBlank { "Print" }} · ${s.percent}%",
            text = "Tap to follow it live",
            chip = null,
            progress = s.percent,
            color = 0xFF2E7D32.toInt(),
            contentIntent = open,
            promote = false,
            deleteIntent = NotifActionReceiver.intent(c, NotifActionReceiver.DISMISSED, s.jobKey, 10),
            ongoing = false,
        )
        c.getSystemService(NotificationManager::class.java).notify(MonitorService.ID_ONGOING, n)
    }
}
