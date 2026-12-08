package com.prabhjot.vesc

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One COMM_GET_VALUES reply from the controller. */
data class VescValues(
    val tempFet: Float,
    val tempMotor: Float,
    val motorCurrent: Float,
    val inputCurrent: Float,
    val duty: Float,
    val erpm: Float,
    val voltage: Float,
    val ampHours: Float,
    val ampHoursCharged: Float,
    val wattHours: Float,
    val wattHoursCharged: Float,
    val tachometerAbs: Int,
    val fault: Int,
) {
    val powerW get() = voltage * inputCurrent
}

/**
 * The VESC wire protocol (same over USB, UART and BLE):
 *   short frame: 0x02, len(1), payload, crc16(2), 0x03
 *   long frame:  0x03, len(2), payload, crc16(2), 0x03
 * CRC is CRC-16/XMODEM over the payload. All numbers are big-endian, scaled integers.
 */
object VescProtocol {
    const val COMM_GET_VALUES = 4

    private val faults = mapOf(
        0 to null, 1 to "Over voltage", 2 to "Under voltage", 3 to "DRV fault", 4 to "Absolute over current",
        5 to "FET over temperature", 6 to "Motor over temperature", 7 to "Gate driver over voltage",
        8 to "Gate driver under voltage", 9 to "MCU under voltage", 10 to "Watchdog reset",
    )

    fun faultName(code: Int): String? = if (code == 0) null else faults[code] ?: "Fault $code"

    fun crc16(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        var crc = 0
        for (i in offset until offset + length) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1
            }
            crc = crc and 0xFFFF
        }
        return crc
    }

    fun frame(payload: ByteArray): ByteArray {
        val crc = crc16(payload)
        val head = if (payload.size <= 255) {
            byteArrayOf(2, payload.size.toByte())
        } else {
            byteArrayOf(3, (payload.size shr 8).toByte(), payload.size.toByte())
        }
        return head + payload + byteArrayOf((crc shr 8).toByte(), crc.toByte(), 3)
    }

    val getValues: ByteArray = frame(byteArrayOf(COMM_GET_VALUES.toByte()))

    /** Reassembles frames from BLE notifications, which can split or merge packets arbitrarily. */
    class Decoder {
        private var buf = ByteArray(0)

        fun feed(bytes: ByteArray): List<ByteArray> {
            buf += bytes
            val out = mutableListOf<ByteArray>()
            while (buf.isNotEmpty()) {
                val start = buf[0].toInt()
                if (start != 2 && start != 3) {
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                val headLen = if (start == 2) 2 else 3
                if (buf.size < headLen) break
                val len = if (start == 2) buf[1].toInt() and 0xFF
                else ((buf[1].toInt() and 0xFF) shl 8) or (buf[2].toInt() and 0xFF)
                if (len == 0 || len > 4096) {
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                val total = headLen + len + 3
                if (buf.size < total) break
                val payload = buf.copyOfRange(headLen, headLen + len)
                val crc = ((buf[headLen + len].toInt() and 0xFF) shl 8) or (buf[headLen + len + 1].toInt() and 0xFF)
                if (buf[total - 1].toInt() == 3 && crc == crc16(payload)) {
                    out += payload
                    buf = buf.copyOfRange(total, buf.size)
                } else {
                    buf = buf.copyOfRange(1, buf.size) // resync
                }
            }
            if (buf.size > 8192) buf = ByteArray(0)
            return out
        }
    }

    fun parseValues(p: ByteArray): VescValues? {
        if (p.isEmpty() || p[0].toInt() != COMM_GET_VALUES || p.size < 54) return null
        val b = ByteBuffer.wrap(p, 1, p.size - 1).order(ByteOrder.BIG_ENDIAN)
        val tempFet = b.short / 10f
        val tempMotor = b.short / 10f
        val motorCurrent = b.int / 100f
        val inputCurrent = b.int / 100f
        b.int // avg id
        b.int // avg iq
        val duty = b.short / 1000f
        val erpm = b.int.toFloat()
        val voltage = b.short / 10f
        val ah = b.int / 10000f
        val ahCharged = b.int / 10000f
        val wh = b.int / 10000f
        val whCharged = b.int / 10000f
        b.int // tachometer
        val tachAbs = b.int
        val fault = b.get().toInt()
        return VescValues(tempFet, tempMotor, motorCurrent, inputCurrent, duty, erpm, voltage, ah, ahCharged, wh, whCharged, tachAbs, fault)
    }

    /** Typical Li-ion resting voltage → state of charge, per cell. Sags under load, so it's an estimate. */
    private val curve = listOf(
        3.00f to 0f, 3.30f to 5f, 3.50f to 15f, 3.60f to 25f, 3.70f to 40f,
        3.80f to 55f, 3.90f to 68f, 4.00f to 80f, 4.10f to 92f, 4.20f to 100f,
    )

    fun batteryPercent(voltage: Float, cells: Int): Int {
        if (cells <= 0 || voltage <= 0f) return -1
        val v = voltage / cells
        if (v <= curve.first().first) return 0
        if (v >= curve.last().first) return 100
        for (i in 1 until curve.size) {
            val (v1, p1) = curve[i - 1]
            val (v2, p2) = curve[i]
            if (v <= v2) return (p1 + (p2 - p1) * (v - v1) / (v2 - v1)).toInt()
        }
        return 100
    }

    /** Best guess at series cell count from pack voltage, used until it's set in settings. */
    fun guessCells(voltage: Float): Int {
        val common = listOf(10, 12, 13, 14, 16, 17, 18, 20, 21, 22, 24)
        return common.minByOrNull { s -> kotlin.math.abs(voltage / s - 3.85f) } ?: 0
    }
}
