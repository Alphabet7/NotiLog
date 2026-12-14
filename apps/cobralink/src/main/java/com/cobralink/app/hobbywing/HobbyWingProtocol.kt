package com.cobralink.app.hobbywing

import java.util.UUID

/**
 * HobbyWing BLE OTA Programmer & ESC wire protocol (Classic Modbus-style + HBUS SLIP).
 * Reverse-engineered from HW Link V2 (com.hobbywing.hwlink2).
 */
object HobbyWingProtocol {

    // HobbyWing OTA Programmer BLE GATT UUIDs
    val DATA_SERVICE_UUID: UUID = UUID.fromString("0000F1F0-0000-1000-8000-00805F9B34FB")
    val DATA_TX_UUID: UUID = UUID.fromString("0000F1F1-0000-1000-8000-00805F9B34FB")
    val DATA_RX_UUID: UUID = UUID.fromString("0000F1F2-0000-1000-8000-00805F9B34FB")

    val CMD_SERVICE_UUID: UUID = UUID.fromString("0000F2F0-0000-1000-8000-00805F9B34FB")
    val CMD_TX_UUID: UUID = UUID.fromString("0000F2F1-0000-1000-8000-00805F9B34FB")
    val CMD_RX_UUID: UUID = UUID.fromString("0000F2F2-0000-1000-8000-00805F9B34FB")

    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    const val DEFAULT_OTA_PASSWORD: String = "000000"
    const val PREFERRED_MTU: Int = 300

    // Classic HobbyWing OTA register addresses (big-endian on wire)
    const val ADDR_HAND: Int = 0x242C
    const val ADDR_INFO: Int = 0x252C
    const val ADDR_ESC_FACTORY: Int = 0x012B
    const val ADDR_ESC_RESET: Int = 0x022B
    const val ADDR_ESC_SWITCH: Int = 0x032B
    const val ADDR_ESC_D_PARAMS_S: Int = 0x3831
    const val ADDR_ESC_M_PARAMS_S: Int = 0x3835
    const val ADDR_MONITOR: Int = 0x5C30

    // Modern HobbyWing HBUS SLIP framing bytes
    const val SLIP_END: Byte = 0xC0.toByte()
    const val SLIP_ESC: Byte = 0xDB.toByte()
    const val SLIP_ESC_END: Byte = 0xDC.toByte()
    const val SLIP_ESC_ESC: Byte = 0xDD.toByte()

    // HBUS function codes (16-bit LE on wire)
    const val FUNC_ID_RESET: Int = 0x8004
    const val FUNC_ID_RECOGNIZE: Int = 0x8104
    const val FUNC_ID_HAND: Int = 0x8304
    const val FUNC_INFO_MODEL: Int = 0x0100
    const val FUNC_INFO_HARDWARE: Int = 0x0200
    const val FUNC_INFO_FIRMWARE: Int = 0x0300
    const val FUNC_INFO_PROTOCOL: Int = 0x0400
    const val FUNC_INFO_ALL_ESC: Int = 0x0500
    const val FUNC_PARAM_GET_DEFAULT: Int = 0x0301
    const val FUNC_PARAM_GET_USER_PARAM: Int = 0x0401
    const val FUNC_PARAM_SET_ALL: Int = 0x0D01
    const val FUNC_PARAM_SET_PARAM: Int = 0x0E01
    const val FUNC_PARAM_SWITCH_PROFILE: Int = 0x1001
    const val FUNC_PARAM_RESET_FACTORY: Int = 0x1101

    /**
     * Standard CRC-16/MODBUS (poly 0xA001 reflected, init 0xFFFF).
     */
    fun crc16Modbus(data: ByteArray, length: Int = data.size, offset: Int = 0): Int {
        var crc = 0xFFFF
        val end = (offset + length).coerceAtMost(data.size)
        for (i in offset until end) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x0001) != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    fun verifyModbusCrc(frame: ByteArray): Boolean {
        if (frame.size < 4) return false
        val expected = crc16Modbus(frame, frame.size - 2)
        val actual = (frame[frame.size - 2].toInt() and 0xFF) or
            ((frame[frame.size - 1].toInt() and 0xFF) shl 8)
        return expected == actual
    }

    /**
     * BLE OTA Programmer password authentication command sent to CMD_TX (F2F1).
     */
    fun buildPasswordAuthCommand(password: String = DEFAULT_OTA_PASSWORD): ByteArray {
        return "AT+PWD[$password]".toByteArray(Charsets.UTF_8)
    }

    fun isPasswordAuthAccepted(response: ByteArray): Boolean {
        val text = response.toString(Charsets.UTF_8)
        return text.contains("OK+PWD") || text.contains("ERR+AT")
    }

    /**
     * Legacy HobbyWing heartbeat frame [A5 00 FF 5A].
     */
    fun buildLegacyHeartbeat(): ByteArray = byteArrayOf(
        0xA5.toByte(),
        0x00,
        0xFF.toByte(),
        0x5A
    )

    /**
     * Classic HobbyWing OTA register read frame:
     * [devAddr, 0xFE, 0x04, 0x03, regHi, regLo, countHi, countLo, crcLo, crcHi]
     */
    fun buildClassicRead(devAddr: Byte = 0x01, regAddr: Int, count: Int): ByteArray {
        val buf = ByteArray(10)
        buf[0] = devAddr
        buf[1] = 0xFE.toByte()
        buf[2] = 0x04
        buf[3] = 0x03
        buf[4] = ((regAddr ushr 8) and 0xFF).toByte()
        buf[5] = (regAddr and 0xFF).toByte()
        buf[6] = ((count ushr 8) and 0xFF).toByte()
        buf[7] = (count and 0xFF).toByte()
        val crc = crc16Modbus(buf, 8)
        buf[8] = (crc and 0xFF).toByte()
        buf[9] = ((crc ushr 8) and 0xFF).toByte()
        return buf
    }

    /**
     * Classic HobbyWing OTA single-register write frame:
     * [devAddr, 0xFE, 0x04, 0x06, regHi, regLo, value, 0x00, crcLo, crcHi]
     */
    fun buildClassicWriteSingle(devAddr: Byte = 0x01, regAddr: Int, value: Byte): ByteArray {
        val buf = ByteArray(10)
        buf[0] = devAddr
        buf[1] = 0xFE.toByte()
        buf[2] = 0x04
        buf[3] = 0x06
        buf[4] = ((regAddr ushr 8) and 0xFF).toByte()
        buf[5] = (regAddr and 0xFF).toByte()
        buf[6] = value
        buf[7] = 0x00
        val crc = crc16Modbus(buf, 8)
        buf[8] = (crc and 0xFF).toByte()
        buf[9] = ((crc ushr 8) and 0xFF).toByte()
        return buf
    }

    /**
     * Classic HobbyWing OTA save/commit frame (function 0x17).
     */
    fun buildClassicSave(devAddr: Byte = 0x01, regAddr: Int, byteLen: Int): ByteArray {
        val wordCount = (byteLen / 2).coerceAtLeast(1)
        val buf = ByteArray(15 + byteLen)
        buf[0] = devAddr
        buf[1] = 0xFE.toByte()
        buf[2] = 0x04
        buf[3] = 0x17
        buf[4] = ((regAddr ushr 8) and 0xFF).toByte()
        buf[5] = (regAddr and 0xFF).toByte()
        buf[6] = ((wordCount ushr 8) and 0xFF).toByte()
        buf[7] = (wordCount and 0xFF).toByte()
        buf[8] = buf[4]
        buf[9] = buf[5]
        buf[10] = buf[6]
        buf[11] = buf[7]
        buf[12] = (byteLen and 0xFF).toByte()
        val crc = crc16Modbus(buf, buf.size - 2)
        buf[buf.size - 2] = (crc and 0xFF).toByte()
        buf[buf.size - 1] = ((crc ushr 8) and 0xFF).toByte()
        return buf
    }

    /**
     * SLIP-encode a raw HBUS frame with leading and trailing 0xC0 delimiters.
     */
    fun slipEncode(raw: ByteArray): ByteArray {
        val out = ArrayList<Byte>(raw.size + 8)
        out.add(SLIP_END)
        for (b in raw) {
            when (b) {
                SLIP_END -> {
                    out.add(SLIP_ESC)
                    out.add(SLIP_ESC_END)
                }
                SLIP_ESC -> {
                    out.add(SLIP_ESC)
                    out.add(SLIP_ESC_ESC)
                }
                else -> out.add(b)
            }
        }
        out.add(SLIP_END)
        return out.toByteArray()
    }

    /**
     * Decode one or more SLIP-delimited frames from a raw byte stream.
     */
    fun slipDecodeFrames(stream: ByteArray): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        val current = ArrayList<Byte>()
        var escaped = false
        for (b in stream) {
            when {
                b == SLIP_END -> {
                    if (current.isNotEmpty()) {
                        frames.add(current.toByteArray())
                        current.clear()
                    }
                    escaped = false
                }
                escaped -> {
                    when (b) {
                        SLIP_ESC_END -> current.add(SLIP_END)
                        SLIP_ESC_ESC -> current.add(SLIP_ESC)
                        else -> current.add(b)
                    }
                    escaped = false
                }
                b == SLIP_ESC -> escaped = true
                else -> current.add(b)
            }
        }
        return frames
    }

    /**
     * Build a SLIP-encoded HBUS frame:
     * [totalLen, (frameType << 6) | (deviceId & 0x3F), funcLo, funcHi, ...data, crcLo, crcHi]
     */
    fun buildHbusFrame(
        deviceId: Int,
        funcCode: Int,
        data: ByteArray = byteArrayOf(),
        frameType: Int = 0
    ): ByteArray {
        val totalLen = data.size + 6
        val raw = ByteArray(totalLen)
        raw[0] = (totalLen and 0xFF).toByte()
        raw[1] = (((frameType and 0x03) shl 6) or (deviceId and 0x3F)).toByte()
        raw[2] = (funcCode and 0xFF).toByte()
        raw[3] = ((funcCode ushr 8) and 0xFF).toByte()
        if (data.isNotEmpty()) {
            System.arraycopy(data, 0, raw, 4, data.size)
        }
        val crc = crc16Modbus(raw, totalLen - 2)
        raw[totalLen - 2] = (crc and 0xFF).toByte()
        raw[totalLen - 1] = ((crc ushr 8) and 0xFF).toByte()
        return slipEncode(raw)
    }

    fun buildHbusRecognize(): ByteArray =
        buildHbusFrame(deviceId = 0x3F, funcCode = FUNC_ID_RECOGNIZE, data = byteArrayOf(0x01))

    fun buildHbusGetInfo(deviceId: Int, infoFunc: Int): ByteArray =
        buildHbusFrame(deviceId = deviceId, funcCode = infoFunc)

    fun buildHbusGetUserParams(deviceId: Int): ByteArray =
        buildHbusFrame(deviceId = deviceId, funcCode = FUNC_PARAM_GET_USER_PARAM)

    fun buildHbusSetSingleParam(deviceId: Int, paramIndex: Int, value: Int): ByteArray =
        buildHbusFrame(
            deviceId = deviceId,
            funcCode = FUNC_PARAM_SET_PARAM,
            data = byteArrayOf((paramIndex and 0xFF).toByte(), (value and 0xFF).toByte())
        )

    fun buildHbusResetFactory(deviceId: Int): ByteArray =
        buildHbusFrame(deviceId = deviceId, funcCode = FUNC_PARAM_RESET_FACTORY)

    data class HbusFrame(
        val length: Int,
        val frameType: Int,
        val deviceId: Int,
        val funcCode: Int,
        val data: ByteArray,
        val raw: ByteArray
    )

    fun parseHbusFrame(unslipped: ByteArray): HbusFrame? {
        if (unslipped.size < 6) return null
        val declaredLen = unslipped[0].toInt() and 0xFF
        if (declaredLen != unslipped.size) return null
        if (!verifyModbusCrc(unslipped)) return null
        val ctrl = unslipped[1].toInt() and 0xFF
        val frameType = (ctrl ushr 6) and 0x03
        val deviceId = ctrl and 0x3F
        val funcCode = (unslipped[2].toInt() and 0xFF) or ((unslipped[3].toInt() and 0xFF) shl 8)
        val data = unslipped.copyOfRange(4, unslipped.size - 2)
        return HbusFrame(
            length = declaredLen,
            frameType = frameType,
            deviceId = deviceId,
            funcCode = funcCode,
            data = data,
            raw = unslipped
        )
    }

    fun parseAsciiInfo(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) sb.append(c.toChar())
        }
        return sb.toString().trim()
    }

    fun toHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun parseHexString(hex: String): ByteArray? {
        val cleaned = hex.replace(Regex("[^0-9A-Fa-f]"), "")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        return ByteArray(cleaned.length / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
