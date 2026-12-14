package com.cobralink.app.ble

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TraceDirection { TX, RX, INFO, WARN, ERROR }

data class BleTraceEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: TraceDirection,
    val channel: String,
    val label: String,
    val detail: String
) {
    fun formattedTime(): String = TIME_FMT.format(Date(timestampMs))

    fun toLine(): String = "[${formattedTime()}] ${direction.name.padEnd(5)} ${channel.padEnd(4)} | $label | $detail"

    companion object {
        private val TIME_FMT = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }
}

class BleTraceLog(private val maxEntries: Int = 1000) {
    private val lock = Any()
    private var nextId = 1L
    private val buffer = ArrayDeque<BleTraceEntry>(maxEntries)
    private val _entries = MutableStateFlow<List<BleTraceEntry>>(emptyList())
    val entries: StateFlow<List<BleTraceEntry>> = _entries.asStateFlow()

    fun log(direction: TraceDirection, channel: String, label: String, detail: String) {
        val entry = BleTraceEntry(
            id = synchronized(lock) { nextId++ },
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            channel = channel,
            label = label,
            detail = detail
        )
        synchronized(lock) {
            if (buffer.size >= maxEntries) buffer.removeFirst()
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
    }

    fun tx(channel: String, label: String, bytes: ByteArray) =
        log(TraceDirection.TX, channel, label, "${bytes.size}B: ${CastlePackets.toHex(bytes, 40)}")

    fun rx(channel: String, label: String, bytes: ByteArray) =
        log(TraceDirection.RX, channel, label, "${bytes.size}B: ${CastlePackets.toHex(bytes, 40)}")

    fun info(label: String, detail: String) =
        log(TraceDirection.INFO, "SYS", label, detail)

    fun warn(label: String, detail: String) =
        log(TraceDirection.WARN, "SYS", label, detail)

    fun error(label: String, detail: String) =
        log(TraceDirection.ERROR, "SYS", label, detail)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun exportText(): String = entries.value.joinToString("\n") { it.toLine() }
}
