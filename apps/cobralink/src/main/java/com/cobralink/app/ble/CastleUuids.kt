package com.cobralink.app.ble

import java.util.UUID

object CastleUuids {
    val SERVICE_UUID: UUID = UUID.fromString("38D65BE5-BF52-48B7-BFE9-66D70E059BD9")

    val CHAR_CONTROL: UUID = UUID.fromString("78724345-AAB0-4C9D-886A-EAD107238900")    // 8 bytes
    val CHAR_CLASSIC: UUID = UUID.fromString("E1140890-6F23-4ED2-A1D7-A7059A6037D1")    // 13 bytes
    val CHAR_LARGE: UUID = UUID.fromString("94FDC469-0526-4516-8049-4EE1A3F469D6")      // 136 bytes
    val CHAR_TELEMETRY: UUID = UUID.fromString("52D0A085-B00F-4424-89F7-F8B24EFB1634")  // 32 bytes
    val CHAR_BLINK_V2: UUID = UUID.fromString("79b7ffbd-80c6-482d-8e74-1784d85d1d99")   // 244 bytes

    const val NAME_BLINK_V1 = "CLBLE"
    const val NAME_BLINK_V2 = "CLBLE2"

    const val CONTROL_PACKET_SIZE = 8
    const val CLASSIC_PACKET_SIZE = 13
    const val LARGE_PACKET_SIZE = 136
    const val REQUESTED_MTU = 247

    fun shortName(uuid: UUID): String = when (uuid) {
        CHAR_CONTROL -> "CTRL"
        CHAR_CLASSIC -> "CLSC"
        CHAR_LARGE -> "LARG"
        CHAR_TELEMETRY -> "TELE"
        CHAR_BLINK_V2 -> "V2"
        else -> uuid.toString().take(8)
    }
}

/**
 * Verified Castle Link 2 wire opcodes from the 56-entry ClassicPacketType lookup table
 * (mobileapp/BLE/packet.dart:80-301 & objs.txt:25837-25870).
 *
 * Phase 2 enabled safe Program Settings EEPROM writes (`ERASE_PROGRAM_VALS` 0x0A,
 * `SET_PROGRAM_VALS` 0x0B) with pre-write backup, diff confirmation, and read-back verification.
 * Phase 3 adds safe 1536B Throttle/Brake/Reverse Curve reads & writes (`REQ_THROTTLE_VALS` 0x0E,
 * `ERASE_THROTTLE_VALS` 0x0C, `SET_THROTTLE_VALS` 0x0D) with identical pre-write backup &
 * 100% byte-for-byte read-back verification.
 *
 * Still strictly excluded (NEVER include or transmit):
 * - 0x30        (ERASE_LOGGER_DATA — PSOC loggers use circular ring buffer; only 8051 clears logs)
 * - 0xD1 / 0xD3 (PRG_CMD / SET_TARGET firmware flash commands)
 */
object CastleOpcodes {
    // Control characteristic (8-byte) opcodes (verified against ControlPacketType table)
    const val CTRL_REQ_LINK_STATE: Int = 0xF0
    const val CTRL_REQ_PASSCODE_CHALLENGE: Int = 0xF3
    const val CTRL_PASSCODE_ANSWER: Int = 0xF4
    const val CTRL_SET_LINK_STATE: Int = 0xF7      // Plaintext (no XOR mask): [0xF7, targetLinkStateByte, 0..0]

    // Classic / Large characteristic read-only wire opcodes
    const val REQ_BOOTLOADER_VER: Int = 0x05       // enum idx 9  -> Smi 10  >> 1 = 0x05
    const val REQ_PROGRAM_VALS: Int = 0x06         // enum idx 10 -> Smi 12  >> 1 = 0x06
    const val REQ_THROTTLE_VALS: Int = 0x0E        // enum idx 18 -> Smi 28  >> 1 = 0x0E
    const val LINK_REQ_VERSION: Int = 0x12         // enum idx 21 -> Smi 36  >> 1 = 0x12
    const val REQ_LOGGER_DATA: Int = 0x31          // enum idx 35 -> Smi 98  >> 1 = 0x31 (Classic 8B & Large 128B)
    const val REQ_LOGGER_DATA_LENGTH: Int = 0x32   // enum idx 36 -> Smi 100 >> 1 = 0x32
    const val REQ_LOGGER_CURRENT_CAL: Int = 0x33   // enum idx 37 -> Smi 102 >> 1 = 0x33
    const val REQ_LARGE_LOGGER_DATA: Int = 0x31    // same wire byte 0x31 on CHAR_LARGE

    // Phase 2 verified Program Settings EEPROM write opcodes (mobileapp/BLE/packet.dart:134-141)
    const val ERASE_PROGRAM_VALS: Int = 0x0A       // enum idx 14 (0x0E) -> Smi 20 >> 1 = 0x0A (postSendDelay = 1500ms)
    const val SET_PROGRAM_VALS: Int = 0x0B         // enum idx 15 (0x0F) -> Smi 22 >> 1 = 0x0B
    const val CLASSIC_ACK: Int = 0x81              // enum idx 4         -> Smi 258 >> 1 = 0x81 (ESC write/erase ACK)

    // Phase 3 verified Throttle / Brake / Reverse Curve write opcodes (mobileapp/BLE/packet.dart)
    const val ERASE_THROTTLE_VALS: Int = 0x0C      // enum idx 16 (0x10) -> Smi 24 >> 1 = 0x0C (postSendDelay = 1500ms)
    const val SET_THROTTLE_VALS: Int = 0x0D        // enum idx 17 (0x11) -> Smi 26 >> 1 = 0x0D

    // PSOC session setup commands (volatile transport/session pointer only; no EEPROM/flash writes)
    const val CL702_SET_BAUD_RATE: Int = 0xD4      // enum idx 53 -> Smi 424 >> 1 = 0xD4
    const val SET_SESSION: Int = 0xD7              // enum idx 48 -> Smi 430 >> 1 = 0xD7
    const val GET_SESSION_DATA: Int = 0xD8         // enum idx 52 -> Smi 432 >> 1 = 0xD8
    const val CL703_SET_MAX_PACKET_SIZE: Int = 0xD9 // enum idx 54 -> Smi 434 >> 1 = 0xD9

    val ALL_CLASSIC_READ_ONLY_OPCODES: Set<Int> = setOf(
        REQ_BOOTLOADER_VER,
        REQ_PROGRAM_VALS,
        REQ_THROTTLE_VALS,
        LINK_REQ_VERSION,
        REQ_LOGGER_DATA,
        REQ_LOGGER_DATA_LENGTH,
        REQ_LOGGER_CURRENT_CAL,
        CL702_SET_BAUD_RATE,
        SET_SESSION,
        GET_SESSION_DATA,
        CL703_SET_MAX_PACKET_SIZE
    )

    val ALL_SETTINGS_WRITE_OPCODES: Set<Int> = setOf(
        ERASE_PROGRAM_VALS,
        SET_PROGRAM_VALS
    )

    val ALL_CURVE_WRITE_OPCODES: Set<Int> = setOf(
        ERASE_THROTTLE_VALS,
        SET_THROTTLE_VALS
    )

    fun labelControl(op: Int): String = when (op and 0xFF) {
        CTRL_REQ_LINK_STATE -> "REQ_LINK_STATE"
        CTRL_REQ_PASSCODE_CHALLENGE -> "REQ_PASSCODE_CHALLENGE"
        CTRL_PASSCODE_ANSWER -> "PASSCODE_ANSWER"
        CTRL_SET_LINK_STATE -> "SET_LINK_STATE"
        else -> "CTRL_0x%02X".format(op and 0xFF)
    }

    fun labelClassic(op: Int): String = when (op and 0xFF) {
        REQ_BOOTLOADER_VER -> "REQ_BOOTLOADER_VER"
        REQ_PROGRAM_VALS -> "REQ_PROGRAM_VALS"
        ERASE_PROGRAM_VALS -> "ERASE_PROGRAM_VALS"
        SET_PROGRAM_VALS -> "SET_PROGRAM_VALS"
        ERASE_THROTTLE_VALS -> "ERASE_THROTTLE_VALS"
        SET_THROTTLE_VALS -> "SET_THROTTLE_VALS"
        REQ_THROTTLE_VALS -> "REQ_THROTTLE_VALS"
        LINK_REQ_VERSION -> "LINK_REQ_VERSION"
        REQ_LOGGER_DATA -> "REQ_LOGGER_DATA"
        REQ_LOGGER_DATA_LENGTH -> "REQ_LOGGER_DATA_LENGTH"
        REQ_LOGGER_CURRENT_CAL -> "REQ_LOGGER_CURRENT_CAL"
        CL702_SET_BAUD_RATE -> "SET_BAUD_RATE"
        SET_SESSION -> "SET_SESSION"
        GET_SESSION_DATA -> "GET_SESSION_DATA"
        CL703_SET_MAX_PACKET_SIZE -> "SET_MAX_PKT_SIZE"
        else -> "OP_0x%02X".format(op and 0xFF)
    }
}

enum class LockState(val raw: Int, val label: String) {
    CLOSED(0x00, "Locked"),
    OPEN(0x01, "Unlocked"),
    ERROR(0xFF, "Auth Error"),
    UNKNOWN(-1, "Unknown");

    companion object {
        fun fromByte(value: Int): LockState =
            entries.firstOrNull { it.raw == (value and 0xFF) } ?: UNKNOWN
    }
}

/**
 * Exact B-Link LinkState wire bytes verified against Castle Link 2's
 * LinkState enum & LinkStateValue::values() (appData.dart:9154-9207):
 *   0: Connecting   -> 0x00
 *   1: Established  -> 0x01  (Castle Link mode — required for Settings & Data Logs!)
 *   2: HotResetLink -> 0x40  (Sent via CTRL_SET_LINK_STATE 0xF7 to switch ESC from RX mode to Established)
 *   3: RX_Norm      -> 0x80  (Normal RC receiver passthrough — ESC is NOT in Castle Link mode)
 *   4: RX_LinkLive  -> 0x81  (RC receiver + Link Live telemetry — ESC is NOT in Castle Link mode)
 *   5: Disconnected -> 0xFF
 */
enum class LinkState(val raw: Int, val label: String) {
    CONNECTING(0x00, "Connecting (0x00)"),
    ESTABLISHED(0x01, "Established (0x01)"),
    HOT_RESET_LINK(0x40, "Hot Reset (0x40)"),
    RX_NORM(0x80, "RX Mode (0x80)"),
    RX_LINK_LIVE(0x81, "RX LinkLive (0x81)"),
    DISCONNECTED(0xFF, "No ESC (0xFF)"),
    ERROR(-1, "Unknown");

    val isRxPassthrough: Boolean
        get() = this == RX_NORM || this == RX_LINK_LIVE

    companion object {
        fun fromByte(value: Int): LinkState =
            entries.firstOrNull { it.raw == (value and 0xFF) } ?: ERROR
    }
}
