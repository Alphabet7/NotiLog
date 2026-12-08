package com.prabhjot.bambu

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

data class PrinterConfig(val ip: String, val serial: String, val accessCode: String) {
    companion object {
        private const val PREFS = "printer"

        fun load(context: Context): PrinterConfig? {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ip = p.getString("ip", null) ?: return null
            val serial = p.getString("serial", null) ?: return null
            val code = p.getString("code", null) ?: return null
            return PrinterConfig(ip, serial, code)
        }

        fun save(context: Context, c: PrinterConfig) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("ip", c.ip.trim())
                .putString("serial", c.serial.trim().uppercase())
                .putString("code", c.accessCode.trim())
                .remove("pin") // new printer (or new details): pin its certificate again
                .apply()
        }

        fun forget(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }

        fun pin(context: Context): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("pin", null)

        fun savePin(context: Context, pin: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("pin", pin).apply()
        }
    }
}

data class PrinterStatus(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val error: String? = null,
    val gcodeState: String = "",
    val percent: Int = 0,
    val remainingMin: Int = 0,
    val layer: Int = 0,
    val totalLayers: Int = 0,
    val jobName: String = "",
    val nozzle: Float? = null,
    val nozzleTarget: Float? = null,
    val bed: Float? = null,
    val bedTarget: Float? = null,
    val chamber: Float? = null,
    val printError: Long = 0,
    val lastReport: Long = 0,
    val taskId: String = "",
) {
    /** Identifies one print, so "minimize/hide/dismiss" apply to this print only. */
    val jobKey get() = "$taskId|$jobName"
    val isPrinting get() = gcodeState in setOf("RUNNING", "PREPARE", "PAUSE", "SLICING")

    val stateLabel
        get() = when (gcodeState) {
            "RUNNING" -> "Printing"
            "PREPARE" -> "Preparing"
            "SLICING" -> "Slicing"
            "PAUSE" -> "Paused"
            "FINISH" -> "Finished"
            "FAILED" -> "Failed"
            "IDLE" -> "Idle"
            "" -> if (connected) "Waiting for status" else "Not connected"
            else -> gcodeState.lowercase().replaceFirstChar { it.uppercase() }
        }

    companion object {
        /** Builds status from the merged report. Bambu sends partial updates, so we merge them first. */
        fun from(report: JSONObject, connected: Boolean): PrinterStatus {
            val p = report.optJSONObject("print") ?: JSONObject()
            var nozzle = p.optDoubleOrNull("nozzle_temper")?.toFloat()
            var nozzleTarget = p.optDoubleOrNull("nozzle_target_temper")?.toFloat()

            // H2D (dual nozzle) reports extruders under device.extruder.info, each temp packed as
            // (target << 16) | current.
            if (nozzle == null) {
                val device = p.optJSONObject("device") ?: report.optJSONObject("device")
                val info = device?.optJSONObject("extruder")?.optJSONArray("info")
                val first = info?.optJSONObject(0)
                if (first != null && first.has("temp")) {
                    val packed = first.optLong("temp")
                    nozzle = (packed and 0xFFFF).toFloat()
                    nozzleTarget = (packed ushr 16).toFloat()
                }
            }

            return PrinterStatus(
                configured = true,
                connected = connected,
                gcodeState = p.optString("gcode_state", ""),
                percent = p.optInt("mc_percent", 0),
                remainingMin = p.optInt("mc_remaining_time", 0),
                layer = p.optInt("layer_num", 0),
                totalLayers = p.optInt("total_layer_num", 0),
                jobName = p.optString("subtask_name", "").removeSuffix(".gcode").removeSuffix(".3mf"),
                nozzle = nozzle,
                nozzleTarget = nozzleTarget,
                bed = p.optDoubleOrNull("bed_temper")?.toFloat(),
                bedTarget = p.optDoubleOrNull("bed_target_temper")?.toFloat(),
                chamber = p.optDoubleOrNull("chamber_temper")?.toFloat(),
                printError = p.optLong("print_error", 0),
                lastReport = System.currentTimeMillis(),
                taskId = p.optString("task_id", "").ifBlank { p.optString("job_id", "") },
            )
        }

        private fun JSONObject.optDoubleOrNull(key: String): Double? =
            if (has(key)) optDouble(key).takeIf { !it.isNaN() } else null

        /** Recursively merges [src] into [dst] (objects merge, everything else overwrites). */
        fun deepMerge(dst: JSONObject, src: JSONObject) {
            val keys = src.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = src.get(k)
                val existing = dst.opt(k)
                if (v is JSONObject && existing is JSONObject) deepMerge(existing, v) else dst.put(k, v)
            }
        }
    }
}

fun formatMinutes(min: Int): String = when {
    min <= 0 -> "—"
    min < 60 -> "${min}m"
    else -> "${min / 60}h ${min % 60}m"
}

/** A printer found on the local network. */
data class FoundPrinter(val ip: String, val serial: String, val name: String, val model: String)

/**
 * Bambu printers announce themselves every few seconds with an SSDP-style broadcast on UDP 2021.
 * Listening for a few seconds finds the IP and serial number without typing them.
 */
object Discovery {
    fun scan(context: Context, seconds: Int = 6): List<FoundPrinter> {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi.createMulticastLock("bambu-discovery").apply { setReferenceCounted(false); acquire() }
        val found = linkedMapOf<String, FoundPrinter>()
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(InetSocketAddress(2021))
                socket.soTimeout = 1000
                val buf = ByteArray(2048)
                val end = System.currentTimeMillis() + seconds * 1000L
                while (System.currentTimeMillis() < end) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    if (!text.contains("bambulab", ignoreCase = true)) continue
                    val headers = text.lines().mapNotNull { line ->
                        val i = line.indexOf(':')
                        if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
                    }.toMap()
                    val serial = headers["usn"] ?: continue
                    val ip = headers["location"] ?: packet.address.hostAddress ?: continue
                    found[serial] = FoundPrinter(
                        ip = ip,
                        serial = serial,
                        name = headers["devname.bambu.com"] ?: "Bambu printer",
                        model = headers["devmodel.bambu.com"] ?: "",
                    )
                }
            }
        } finally {
            lock.release()
        }
        return found.values.toList()
    }
}
