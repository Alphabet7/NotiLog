package com.prabhjot.bambu

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.prabhjot.core.live.LiveUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Stays connected to the printer over the local network (MQTT/TLS) and turns its reports into:
 *  - an Android 16 Live Update (status bar chip + lock screen) while a print runs,
 *  - a quiet "watching" notification while idle,
 *  - a heads-up alert when a print finishes, fails, or pauses.
 * Reconnects by itself with backoff; restarts after reboot and after app updates.
 */
class MonitorService : Service() {

    companion object {
        private const val CH_LIVE = "live"
        private const val CH_IDLE = "idle"
        private const val CH_COMPACT = "compact"
        private const val CH_ALERT = "alerts"
        private const val ID_ONGOING = 1
        private const val ID_ALERT = 2

        private val _status = MutableStateFlow(PrinterStatus())
        val status: StateFlow<PrinterStatus> = _status.asStateFlow()

        fun start(context: Context) {
            if (PrinterConfig.load(context) == null) return
            ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
        }

        private val refreshTick = MutableStateFlow(0)

        /** Re-render the notification now (style changed, button tapped, notification dismissed). */
        fun refresh() {
            refreshTick.value = refreshTick.value + 1
        }

        @Volatile private var instance: MonitorService? = null

        /** The user swiped the print notification away: nothing is on screen anymore, keep it that way. */
        fun onDismissed() {
            instance?.forcedVisible = false
        }

        fun restart(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
            start(context)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var foreground = false
    /** True while a notification is on screen that we put there ourselves (service start); false after a swipe-away. */
    @Volatile private var forcedVisible = false
    private var loop: Job? = null
    @Volatile private var mqtt: MiniMqtt? = null
    private var lastPostedKey = ""
    private var previousState = ""
    private var previousError = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LiveUpdates.ensureChannel(this, CH_LIVE, "Live print progress", NotificationManager.IMPORTANCE_DEFAULT)
        LiveUpdates.ensureChannel(this, CH_IDLE, "Watching printer (idle)", NotificationManager.IMPORTANCE_MIN)
        LiveUpdates.ensureChannel(this, CH_ALERT, "Print finished / failed", NotificationManager.IMPORTANCE_HIGH, silent = false)
        LiveUpdates.ensureChannel(this, CH_COMPACT, "Print progress (compact)", NotificationManager.IMPORTANCE_LOW)
        scope.launch {
            refreshTick.collect {
                if (it > 0) {
                    lastPostedKey = ""
                    updateOngoing(_status.value, 0)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        // Opening the app calls this again; re-posting here would resurrect a notification you swiped away.
        if (!foreground) {
            // Android needs a notification the instant the service starts. That forced one must always
            // show the real state (never a placeholder that later updates skip).
            forcedVisible = true
            startForeground(
                ID_ONGOING,
                idleNotification(if (_status.value.connected) "Printer ${_status.value.stateLabel.lowercase()}" else "Connecting to printer…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            foreground = true
            lastPostedKey = ""
            updateOngoing(_status.value, 0)
        }
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        mqtt?.close()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun run() {
        var backoffMs = 2_000L
        var disconnectedSince = 0L
        while (scope.isActive) {
            val cfg = PrinterConfig.load(this)
            if (cfg == null) {
                _status.value = PrinterStatus(configured = false)
                stopSelf()
                return
            }
            val report = JSONObject()
            try {
                val client = MiniMqtt(
                    host = cfg.ip,
                    port = 8883,
                    username = "bblp",
                    password = cfg.accessCode,
                    clientId = "pixel-monitor-${System.currentTimeMillis() % 100000}",
                    pin = PrinterConfig.pin(this),
                    onPinned = { PrinterConfig.savePin(this, it) },
                )
                mqtt = client
                client.use { m ->
                    m.connect()
                    m.subscribe("device/${cfg.serial}/report")
                    val pushAll = """{"pushing":{"sequence_id":"0","command":"pushall"}}"""
                    m.publish("device/${cfg.serial}/request", pushAll)
                    _status.value = _status.value.copy(configured = true, connected = true, error = null)
                    backoffMs = 2_000L
                    disconnectedSince = 0L

                    val keepAlive = scope.launch {
                        var ticks = 0
                        while (isActive) {
                            delay(30_000)
                            m.ping()
                            if (++ticks % 20 == 0) m.publish("device/${cfg.serial}/request", pushAll) // full refresh every 10 min
                        }
                    }
                    try {
                        m.readLoop { _, payload ->
                            val json = try {
                                JSONObject(String(payload, Charsets.UTF_8))
                            } catch (_: Exception) {
                                return@readLoop
                            }
                            if (!json.has("print")) return@readLoop
                            PrinterStatus.deepMerge(report, json)
                            onStatus(PrinterStatus.from(report, connected = true))
                        }
                    } finally {
                        keepAlive.cancel()
                    }
                }
            } catch (e: Exception) {
                if (!scope.isActive) return
                if (disconnectedSince == 0L) disconnectedSince = System.currentTimeMillis()
                val msg = when (e) {
                    is MiniMqtt.PinMismatch -> e.message
                    is java.net.ConnectException, is java.net.SocketTimeoutException, is java.net.NoRouteToHostException ->
                        "Can't reach the printer at ${cfg.ip}. Is the phone on the same Wi-Fi as the printer?"
                    else -> e.cause?.let { (it as? MiniMqtt.PinMismatch)?.message } ?: e.message ?: "Connection lost"
                }
                val offline = _status.value.copy(configured = true, connected = false, error = msg)
                _status.value = offline
                updateOngoing(offline, offlineFor = System.currentTimeMillis() - disconnectedSince)
                PrintWidget.push(this, offline)
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
            } finally {
                mqtt = null
            }
        }
    }

    private fun onStatus(s: PrinterStatus) {
        _status.value = s
        // Transitions -> alerts
        if (previousState.isNotEmpty() && s.gcodeState != previousState) {
            when (s.gcodeState) {
                "FINISH" -> alert("Print finished", "${s.jobName.ifBlank { "Your print" }} is done.")
                "FAILED" -> alert("Print failed", "${s.jobName.ifBlank { "The print" }} stopped at ${s.percent}%.")
                "PAUSE" -> alert("Print paused", "${s.jobName.ifBlank { "The print" }} paused at ${s.percent}%. Check the printer.")
            }
        }
        if (s.printError != 0L && s.printError != previousError) {
            alert("Printer error", "Error code 0x${java.lang.Long.toHexString(s.printError).uppercase()}. Check the printer screen.")
        }
        previousError = s.printError
        if (s.gcodeState.isNotEmpty()) previousState = s.gcodeState
        updateOngoing(s, offlineFor = 0)
        PrintWidget.push(this, s)
    }

    @Synchronized
    private fun updateOngoing(s: PrinterStatus, offlineFor: Long) {
        val nm = getSystemService(NotificationManager::class.java)
        val notification = if (s.isPrinting) {
            val name = s.jobName.ifBlank { "Print" }
            val offline = !s.connected && offlineFor > 60_000
            val detail = buildList {
                if (offline) add("Printer unreachable · last ${s.percent}%")
                else {
                    if (s.gcodeState == "PAUSE") add("Paused")
                    if (s.gcodeState == "PREPARE") add("Heating up")
                    if (s.totalLayers > 0) add("Layer ${s.layer}/${s.totalLayers}")
                    if (s.remainingMin > 0) add("${formatMinutes(s.remainingMin)} left")
                }
            }.joinToString(" · ")

            val job = s.jobKey
            val override = NotifPrefs.override(this, job)
            // Swiped away: stay gone for the rest of this print (finish/fail alerts still arrive).
            // But if Android made us show a notification again (service restart), keep it accurate and minimal.
            if (override == NotifPrefs.DISMISSED && !forcedVisible) return
            val style = when (override) {
                NotifPrefs.DISMISSED -> NotifStyle.HIDDEN
                null -> NotifPrefs.default(this)
                else -> runCatching { NotifStyle.valueOf(override) }.getOrDefault(NotifPrefs.default(this))
            }

            val key = "p|$style|$name|$detail|${s.percent}|${s.gcodeState}"
            if (key == lastPostedKey) return
            lastPostedKey = key

            val counting = s.gcodeState == "RUNNING" && s.remainingMin > 0 && !offline
            val heating = s.gcodeState == "PREPARE" || s.gcodeState == "SLICING"
            val dismissed = NotifActionReceiver.intent(this, NotifActionReceiver.DISMISSED, job, 10)
            when (style) {
                NotifStyle.LIVE -> LiveUpdates.progress(
                    context = this,
                    channelId = CH_LIVE,
                    smallIcon = R.drawable.ic_stat,
                    title = "$name · ${s.percent}%",
                    text = detail.ifBlank { s.stateLabel },
                    // Chip: a live countdown that ticks every second by itself; text only when paused/offline.
                    chip = when {
                        s.gcodeState == "PAUSE" -> "Paused"
                        offline -> "Offline"
                        counting -> null
                        else -> "${s.percent}%"
                    },
                    progress = s.percent,
                    color = 0xFF2E7D32.toInt(),
                    contentIntent = openApp(),
                    trackerIcon = R.drawable.ic_nozzle,   // print head rides along the bar
                    indeterminate = heating,              // animated shimmer while heating up
                    points = listOf(25, 50, 75),          // milestone dots
                    pointColor = 0xFFA5D6A7.toInt(),
                    countdownTo = if (counting) System.currentTimeMillis() + s.remainingMin * 60_000L else null,
                    actions = listOf(
                        LiveUpdates.action(this, "Minimize", NotifActionReceiver.intent(this, NotifActionReceiver.MINIMIZE, job, 11)),
                        LiveUpdates.action(this, "Hide", NotifActionReceiver.intent(this, NotifActionReceiver.HIDE, job, 12)),
                    ),
                    deleteIntent = dismissed,
                    // Live Updates must be "ongoing"; Android 14+ still lets you swipe a service's
                    // notification away, and the delete intent makes that stick for this print.
                    ongoing = true,
                )
                NotifStyle.COMPACT -> LiveUpdates.progress(
                    context = this,
                    channelId = CH_COMPACT,
                    smallIcon = R.drawable.ic_stat,
                    title = "$name · ${s.percent}%",
                    text = detail.ifBlank { s.stateLabel },
                    chip = null,
                    progress = s.percent,
                    color = 0xFF2E7D32.toInt(),
                    contentIntent = openApp(),
                    promote = false,
                    trackerIcon = R.drawable.ic_nozzle,
                    indeterminate = heating,
                    countdownTo = if (counting) System.currentTimeMillis() + s.remainingMin * 60_000L else null,
                    actions = listOf(
                        LiveUpdates.action(this, "Live Update", NotifActionReceiver.intent(this, NotifActionReceiver.SHOW, job, 13)),
                        LiveUpdates.action(this, "Hide", NotifActionReceiver.intent(this, NotifActionReceiver.HIDE, job, 14)),
                    ),
                    deleteIntent = dismissed,
                    ongoing = false,
                )
                NotifStyle.HIDDEN -> LiveUpdates.progress(
                    context = this,
                    channelId = CH_IDLE, // minimum importance: no status-bar icon, collapsed at the bottom
                    smallIcon = R.drawable.ic_stat,
                    title = "Watching your printer",
                    text = "$name · ${s.percent}%",
                    chip = null,
                    progress = null,
                    color = 0,
                    contentIntent = openApp(),
                    promote = false,
                    actions = listOf(
                        LiveUpdates.action(this, "Show progress", NotifActionReceiver.intent(this, NotifActionReceiver.SHOW, job, 15)),
                    ),
                    deleteIntent = dismissed,
                    ongoing = false,
                )
            }
        } else {
            val text = when {
                !s.connected -> s.error ?: "Reconnecting…"
                else -> "Printer ${s.stateLabel.lowercase()}"
            }
            val key = "i|$text"
            if (key == lastPostedKey) return
            lastPostedKey = key
            idleNotification(text)
        }
        nm.notify(ID_ONGOING, notification)
    }

    private fun idleNotification(text: String) = LiveUpdates.progress(
        context = this,
        channelId = CH_IDLE,
        smallIcon = R.drawable.ic_stat,
        title = "Watching your printer",
        text = text,
        chip = null,
        progress = null,
        color = 0,
        contentIntent = openApp(),
        promote = false,
    )

    private fun alert(title: String, text: String) {
        getSystemService(NotificationManager::class.java).notify(
            ID_ALERT,
            LiveUpdates.alert(this, CH_ALERT, R.drawable.ic_stat, title, text, openApp()),
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Restart monitoring after a reboot or after an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            MonitorService.start(context)
        } catch (_: Exception) {
            // Android may refuse if notifications are blocked; the app restarts it when opened.
        }
    }
}
