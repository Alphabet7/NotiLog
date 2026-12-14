package com.cobralink.app.ble

/**
 * Exact byte-level wire builders & parsers matching Castle Link 2's B-Link protocol.
 */
object CastlePackets {

    fun buildControl(opcode: Int, payload: ByteArray = ByteArray(7)): ByteArray {
        val out = ByteArray(CastleUuids.CONTROL_PACKET_SIZE)
        out[0] = (opcode and 0xFF).toByte()
        val copyLen = minOf(payload.size, 7)
        System.arraycopy(payload, 0, out, 1, copyLen)
        return out
    }

    /**
     * Exact 8-byte Set_Link_State packet (ControlPacket.withLinkState):
     * Verified plaintext (no XOR mask) in ControlPacket::getDataForLink:
     *   [0xF7, target.raw, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00]
     */
    fun buildSetLinkState(target: LinkState): ByteArray {
        val out = ByteArray(CastleUuids.CONTROL_PACKET_SIZE)
        out[0] = CastleOpcodes.CTRL_SET_LINK_STATE.toByte()
        out[1] = (target.raw and 0xFF).toByte()
        return out
    }

    /**
     * 13-byte ClassicPacket (verified against Castle Link 2 ClassicPacket::_clear):
     * [0] = 'C' (0x43)
     * [1] = opcode
     * [2] = 2's-complement checksum so (sum of all 13 bytes) & 0xFF == 0
     * [3..4] = big-endian 16-bit address
     * [5..12] = 8-byte body initialized to 0xFF (open-drain 1-wire bus idle HIGH so ESC can pull bits LOW!)
     */
    fun openDrainBody(): ByteArray = ByteArray(8) { 0xFF.toByte() }

    fun buildClassic(
        opcode: Int,
        address: Int = 0,
        body: ByteArray = openDrainBody()
    ): ByteArray {
        val out = ByteArray(CastleUuids.CLASSIC_PACKET_SIZE) { index ->
            if (index >= 5) 0xFF.toByte() else 0
        }
        out[0] = 0x43 // 'C'
        out[1] = (opcode and 0xFF).toByte()
        out[2] = 0
        out[3] = ((address ushr 8) and 0xFF).toByte()
        out[4] = (address and 0xFF).toByte()
        val copyLen = minOf(body.size, 8)
        System.arraycopy(body, 0, out, 5, copyLen)
        out[2] = computeClassicChecksum(out)
        return out
    }

    fun buildClassicWithBodyShort(opcode: Int, value: Int, address: Int = 0, offset: Int = 0): ByteArray {
        val body = openDrainBody()
        body[offset] = ((value ushr 8) and 0xFF).toByte()
        body[offset + 1] = (value and 0xFF).toByte()
        return buildClassic(opcode, address, body)
    }

    fun buildClassicWithBodyInt(opcode: Int, value: Int, address: Int = 0, offset: Int = 0): ByteArray {
        val body = openDrainBody()
        body[offset] = ((value ushr 24) and 0xFF).toByte()
        body[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        body[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        body[offset + 3] = (value and 0xFF).toByte()
        return buildClassic(opcode, address, body)
    }

    fun computeClassicChecksum(packet: ByteArray): Byte {
        var sum = 0
        for (i in packet.indices) {
            if (i == 2) continue
            sum = (sum + (packet[i].toInt() and 0xFF)) and 0xFF
        }
        return ((256 - sum) and 0xFF).toByte()
    }

    fun verifyClassicChecksum(packet: ByteArray): Boolean {
        if (packet.size < CastleUuids.CLASSIC_PACKET_SIZE) return false
        var sum = 0
        for (i in 0 until CastleUuids.CLASSIC_PACKET_SIZE) {
            sum = (sum + (packet[i].toInt() and 0xFF)) and 0xFF
        }
        return sum == 0
    }

    /**
     * 136-byte LargeClassicPacket (verified against Castle Link 2 LargeClassicPacket::_clear
     * and Packet::getDataForLink):
     * [0] = 0x02
     * [1] = address low byte (LITTLE-ENDIAN!)
     * [2] = address high byte (LITTLE-ENDIAN!)
     * [3] = numBytes (1..128)
     * [4] = opcode
     * [5..7] = 0xFF (null slots replaced with 0xFF by Packet::getDataForLink)
     * [8..135] = 0xFF (initialized by LargeClassicPacket::_clear)
     */
    fun buildLargeClassic(
        opcode: Int,
        address: Int,
        numBytes: Int = 128,
        payload: ByteArray? = null
    ): ByteArray {
        val clamped = numBytes.coerceIn(0, 128)
        val out = ByteArray(CastleUuids.LARGE_PACKET_SIZE) { 0xFF.toByte() }
        out[0] = 0x02
        out[1] = (address and 0xFF).toByte()
        out[2] = ((address ushr 8) and 0xFF).toByte()
        out[3] = (clamped and 0xFF).toByte()
        out[4] = (opcode and 0xFF).toByte()
        if (payload != null && payload.isNotEmpty()) {
            val copyLen = minOf(payload.size, clamped, 128)
            System.arraycopy(payload, 0, out, 8, copyLen)
        }
        return out
    }

    fun getBodyShortBE(packet: ByteArray, bodyOffset: Int): Int {
        val i = 5 + bodyOffset
        if (i + 1 >= packet.size) return 0
        return ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
    }

    fun getBodyIntBE(packet: ByteArray, bodyOffset: Int): Int {
        val i = 5 + bodyOffset
        if (i + 3 >= packet.size) return 0
        return ((packet[i].toInt() and 0xFF) shl 24) or
            ((packet[i + 1].toInt() and 0xFF) shl 16) or
            ((packet[i + 2].toInt() and 0xFF) shl 8) or
            (packet[i + 3].toInt() and 0xFF)
    }

    fun getClassicBody(packet: ByteArray): ByteArray {
        if (packet.size <= 5) return ByteArray(0)
        return packet.copyOfRange(5, minOf(13, packet.size))
    }

    fun getLargeBody(packet: ByteArray, length: Int = 128): ByteArray {
        if (packet.size <= 8) return ByteArray(0)
        val end = minOf(8 + length, packet.size)
        return packet.copyOfRange(8, end)
    }

    fun toHex(bytes: ByteArray, maxBytes: Int = 32): String {
        if (bytes.isEmpty()) return "<empty>"
        val shown = minOf(bytes.size, maxBytes)
        val sb = StringBuilder(shown * 3 + 12)
        for (i in 0 until shown) {
            if (i > 0) sb.append(' ')
            sb.append("%02X".format(bytes[i].toInt() and 0xFF))
        }
        if (bytes.size > maxBytes) {
            sb.append(" … (+${bytes.size - maxBytes}B)")
        }
        return sb.toString()
    }
}

/**
 * Exact B-Link 4-digit PIN key derivation and challenge-response cipher.
 * Verified against Castle Link 2 ARM64 assembly:
 * - PasscodeInputState::_encodePasscode
 * - ControlPacket::decryptedBody (XOR_KEY_1)
 * - ControlPacket::encodePasscode (SECRET_KEY)
 * - ControlPacket::getDataForLink (WIRE_XOR_KEY for Req_Passcode_Challenge & Passcode_Answer)
 */
object PasscodeCrypto {
    private val XOR_KEY_1 = intArrayOf(0x00, 0x73, 0x81, 0xF8, 0x7C, 0x3E, 0x1F, 0xB7)
    private val WIRE_XOR_KEY = intArrayOf(0x00, 0x95, 0xF2, 0x79, 0x84, 0x42, 0x21, 0xA8)
    private val SECRET_KEY = intArrayOf(0x00, 0x65, 0x01, 0x88, 0x1E, 0xA0, 0x5A, 0x2C)

    fun parsePinDigits(pin: String): IntArray {
        val digits = pin.filter { it.isDigit() }
        require(digits.length == 4) { "PIN must be exactly 4 digits" }
        return IntArray(4) { digits[it] - '0' }
    }

    fun deriveKey(pin: String): IntArray = deriveKey(parsePinDigits(pin))

    fun deriveKey(digits: IntArray): IntArray {
        require(digits.size == 4) { "PIN requires 4 digits" }
        val a = (digits[0] + 0x57) and 0xFF
        val b = (digits[1] + 0xBD) and 0xFF
        val c = (digits[2] + 0x61) and 0xFF
        val d = (digits[3] + 0x42) and 0xFF

        val p = IntArray(8)
        p[0] = 0
        p[1] = (((((d + a) and 0xFF) shl 4) + ((c xor b) and 0xFF)).inv()) and 0xFF
        p[2] = ((((a + b) and 0xFF) shl 4) + ((d xor c) and 0xFF)) and 0xFF
        p[3] = ((((d xor c) and 0xFF) shl 4) + ((b + a) and 0xFF)) and 0xFF
        p[4] = ((((c + a) and 0xFF) shl 4) + ((b + d) and 0xFF)) and 0xFF
        p[5] = ((((a + d) and 0xFF) shl 4) + ((c + d) and 0xFF)) and 0xFF
        p[6] = (((((a xor b) and 0xFF) shl 4) + ((c xor d) and 0xFF)).inv()) and 0xFF
        p[7] = ((((c + d) and 0xFF) shl 4) + ((a + b) and 0xFF)) and 0xFF
        return p
    }

    /**
     * Exact wire bytes for Req_Passcode_Challenge (type index 5):
     * [0xF3, 0,0,0,0,0,0,0] XOR WIRE_XOR_KEY -> [0xF3, 0x95, 0xF2, 0x79, 0x84, 0x42, 0x21, 0xA8]
     */
    fun buildChallengeRequest(): ByteArray {
        val out = ByteArray(8)
        out[0] = CastleOpcodes.CTRL_REQ_PASSCODE_CHALLENGE.toByte()
        for (i in 1..7) {
            out[i] = (WIRE_XOR_KEY[i] and 0xFF).toByte()
        }
        return out
    }

    /**
     * Exact wire bytes for Passcode_Answer (type index 6):
     * 1. challenge[i] = challengeResponse[i] XOR XOR_KEY_1[i]
     * 2. encoded[i]   = ((challenge[i] + SECRET_KEY[i]) & 0xFF) XOR key[i]
     * 3. wire[i]      = encoded[i] XOR WIRE_XOR_KEY[i]
     */
    fun buildPasscodeAnswer(challengeResponse: ByteArray, pin: String): ByteArray {
        require(challengeResponse.size >= 8) {
            "Challenge response must be at least 8 bytes (got ${challengeResponse.size})"
        }
        val key = deriveKey(pin)
        val answer = ByteArray(8)
        answer[0] = CastleOpcodes.CTRL_PASSCODE_ANSWER.toByte()
        for (i in 1..7) {
            val rawChallenge = (challengeResponse[i].toInt() and 0xFF) xor XOR_KEY_1[i]
            val mixed = (rawChallenge + SECRET_KEY[i]) and 0xFF
            val encoded = mixed xor key[i]
            answer[i] = ((encoded xor WIRE_XOR_KEY[i]) and 0xFF).toByte()
        }
        return answer
    }
}
