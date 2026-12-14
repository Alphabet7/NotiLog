package com.cobralink.app

import com.cobralink.app.ble.CastleOpcodes
import com.cobralink.app.ble.CastlePackets
import com.cobralink.app.ble.LinkState
import com.cobralink.app.ble.PasscodeCrypto
import com.cobralink.app.decoder.CobraCurveCodec
import com.cobralink.app.decoder.CobraCurveKind
import com.cobralink.app.decoder.CobraDatabase
import com.cobralink.app.decoder.CobraSettingsDecoder
import com.cobralink.app.decoder.CurveControlPoint
import com.cobralink.app.decoder.CurveInterpolation
import com.cobralink.app.decoder.CurvePreset
import com.cobralink.app.decoder.GearingConfig
import com.cobralink.app.decoder.LogCalibrationFactors
import com.cobralink.app.decoder.PsocLogParser
import com.cobralink.app.decoder.QuickTunePreset
import com.cobralink.app.decoder.QuickTunePresets
import com.cobralink.app.decoder.TelemetryAnalytics
import com.cobralink.app.storage.DeviceAlias
import com.cobralink.app.storage.DeviceAliasStore
import com.cobralink.app.storage.LogMetadataStore
import com.cobralink.app.storage.TuningProfile
import com.cobralink.app.storage.TuningProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProtocolAndDecoderTest {

    @Test
    fun classicPacketChecksumSumsToZeroMod256AndUsesOpenDrainFfBody() {
        val pkt = CastlePackets.buildClassic(CastleOpcodes.REQ_BOOTLOADER_VER, address = 0x0000)
        assertEquals(13, pkt.size)
        assertEquals(0x43, pkt[0].toInt() and 0xFF)
        assertEquals(CastleOpcodes.REQ_BOOTLOADER_VER, pkt[1].toInt() and 0xFF)
        for (i in 5..12) {
            assertEquals("Unwritten ClassicPacket body[$i] must be 0xFF for open-drain 1-wire bus", 0xFF, pkt[i].toInt() and 0xFF)
        }
        assertTrue("Checksum must validate", CastlePackets.verifyClassicChecksum(pkt))

        val sessionPkt = CastlePackets.buildClassicWithBodyShort(CastleOpcodes.SET_SESSION, 0x1234)
        assertTrue("Session packet checksum must validate", CastlePackets.verifyClassicChecksum(sessionPkt))
        assertEquals(0x1234, CastlePackets.getBodyShortBE(sessionPkt, 0))
        for (i in 7..12) {
            assertEquals("Trailing bytes after setBodyShort must remain 0xFF", 0xFF, sessionPkt[i].toInt() and 0xFF)
        }

        val intPkt = CastlePackets.buildClassicWithBodyInt(CastleOpcodes.CL703_SET_MAX_PACKET_SIZE, 13)
        assertTrue("BodyInt packet checksum must validate", CastlePackets.verifyClassicChecksum(intPkt))
        assertEquals(13, CastlePackets.getBodyIntBE(intPkt, 0))
        for (i in 9..12) {
            assertEquals("Trailing bytes after setBodyInt must remain 0xFF", 0xFF, intPkt[i].toInt() and 0xFF)
        }
    }

    @Test
    fun verifiedWireOpcodesMatchClassicPacketTypeTableAndExcludeAllWritesAndErases() {
        assertEquals(0x05, CastleOpcodes.REQ_BOOTLOADER_VER)
        assertEquals(0x06, CastleOpcodes.REQ_PROGRAM_VALS)
        assertEquals(0x0E, CastleOpcodes.REQ_THROTTLE_VALS)
        assertEquals(0x31, CastleOpcodes.REQ_LOGGER_DATA)
        assertEquals(0x31, CastleOpcodes.REQ_LARGE_LOGGER_DATA)
        assertEquals(0x32, CastleOpcodes.REQ_LOGGER_DATA_LENGTH)
        assertEquals(0x33, CastleOpcodes.REQ_LOGGER_CURRENT_CAL)
        assertEquals(0xF7, CastleOpcodes.CTRL_SET_LINK_STATE)

        // Verify exact LinkStateValue wire bytes from Castle Link 2 appData.dart
        assertEquals(LinkState.CONNECTING, LinkState.fromByte(0x00))
        assertEquals(LinkState.ESTABLISHED, LinkState.fromByte(0x01))
        assertEquals(LinkState.HOT_RESET_LINK, LinkState.fromByte(0x40))
        assertEquals(LinkState.RX_NORM, LinkState.fromByte(0x80))
        assertEquals(LinkState.RX_LINK_LIVE, LinkState.fromByte(0x81))
        assertEquals(LinkState.DISCONNECTED, LinkState.fromByte(0xFF))
        assertTrue(LinkState.RX_NORM.isRxPassthrough)
        assertTrue(LinkState.RX_LINK_LIVE.isRxPassthrough)

        val hotReset = CastlePackets.buildSetLinkState(LinkState.HOT_RESET_LINK)
        assertEquals(
            listOf(0xF7, 0x40, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
            hotReset.map { it.toInt() and 0xFF }
        )

        // Phase 2 verified Program Settings write opcodes (mobileapp/BLE/packet.dart:134-141)
        assertEquals(0x0A, CastleOpcodes.ERASE_PROGRAM_VALS)
        assertEquals(0x0B, CastleOpcodes.SET_PROGRAM_VALS)
        assertEquals(0x81, CastleOpcodes.CLASSIC_ACK)
        assertEquals(setOf(0x0A, 0x0B), CastleOpcodes.ALL_SETTINGS_WRITE_OPCODES)

        val erasePkt = CastlePackets.buildClassic(CastleOpcodes.ERASE_PROGRAM_VALS, address = 0)
        assertEquals(13, erasePkt.size)
        assertEquals(0x43, erasePkt[0].toInt() and 0xFF)
        assertEquals(0x0A, erasePkt[1].toInt() and 0xFF)
        assertEquals(0xBB, erasePkt[2].toInt() and 0xFF) // 256 - ((0x43+0x0A+8*0xFF) & 0xFF)
        assertTrue("ERASE_PROGRAM_VALS checksum must validate", CastlePackets.verifyClassicChecksum(erasePkt))

        val sample40 = ByteArray(40) { (it + 1).toByte() }
        val largeWrite = CastlePackets.buildLargeClassic(
            opcode = CastleOpcodes.SET_PROGRAM_VALS,
            address = 0,
            numBytes = 40,
            payload = sample40
        )
        assertEquals(136, largeWrite.size)
        assertEquals(0x02, largeWrite[0].toInt() and 0xFF)
        assertEquals(0x00, largeWrite[1].toInt() and 0xFF)
        assertEquals(0x00, largeWrite[2].toInt() and 0xFF)
        assertEquals(40, largeWrite[3].toInt() and 0xFF)
        assertEquals(0x0B, largeWrite[4].toInt() and 0xFF)
        assertEquals(0xFF, largeWrite[5].toInt() and 0xFF)
        assertEquals(0xFF, largeWrite[7].toInt() and 0xFF)
        assertEquals(1, largeWrite[8].toInt() and 0xFF)
        assertEquals(40, largeWrite[47].toInt() and 0xFF)
        assertEquals(0xFF, largeWrite[48].toInt() and 0xFF)
        assertEquals(0xFF, largeWrite[135].toInt() and 0xFF)

        // Phase 3 verified Throttle / Brake / Reverse Curve write opcodes
        assertEquals(0x0C, CastleOpcodes.ERASE_THROTTLE_VALS)
        assertEquals(0x0D, CastleOpcodes.SET_THROTTLE_VALS)
        assertEquals(setOf(0x0C, 0x0D), CastleOpcodes.ALL_CURVE_WRITE_OPCODES)

        val eraseThrottlePkt = CastlePackets.buildClassic(CastleOpcodes.ERASE_THROTTLE_VALS, address = 0)
        assertTrue("ERASE_THROTTLE_VALS checksum must validate", CastlePackets.verifyClassicChecksum(eraseThrottlePkt))
        assertEquals(0x0C, eraseThrottlePkt[1].toInt() and 0xFF)

        val forbiddenDangerousOpcodes = setOf(
            0x30,       // ERASE_LOGGER_DATA (8051 only)
            0xD1, 0xD3  // PRG_CMD / SET_TARGET firmware flash
        )
        for (forbidden in forbiddenDangerousOpcodes) {
            assertTrue(
                "Forbidden opcode 0x%02X must NEVER be in read-only, settings-write, or curve-write sets".format(forbidden),
                forbidden !in CastleOpcodes.ALL_CLASSIC_READ_ONLY_OPCODES &&
                    forbidden !in CastleOpcodes.ALL_SETTINGS_WRITE_OPCODES &&
                    forbidden !in CastleOpcodes.ALL_CURVE_WRITE_OPCODES
            )
        }
        assertTrue(0x0A !in CastleOpcodes.ALL_CLASSIC_READ_ONLY_OPCODES)
        assertTrue(0x0B !in CastleOpcodes.ALL_CLASSIC_READ_ONLY_OPCODES)
        assertTrue(0x0C !in CastleOpcodes.ALL_CLASSIC_READ_ONLY_OPCODES)
        assertTrue(0x0D !in CastleOpcodes.ALL_CLASSIC_READ_ONLY_OPCODES)
    }

    @Test
    fun largeClassicPacketUsesLittleEndianAddressAndFfPadding() {
        val pkt = CastlePackets.buildLargeClassic(
            opcode = CastleOpcodes.REQ_LARGE_LOGGER_DATA,
            address = 0x0104,
            numBytes = 128
        )
        assertEquals(136, pkt.size)
        assertEquals(0x02, pkt[0].toInt() and 0xFF)
        assertEquals(0x04, pkt[1].toInt() and 0xFF) // LE low byte
        assertEquals(0x01, pkt[2].toInt() and 0xFF) // LE high byte
        assertEquals(128, pkt[3].toInt() and 0xFF)
        assertEquals(CastleOpcodes.REQ_LARGE_LOGGER_DATA, pkt[4].toInt() and 0xFF)
        for (i in 5 until 136) {
            assertEquals("Byte $i must be 0xFF per LargeClassicPacket::_clear & getDataForLink", 0xFF, pkt[i].toInt() and 0xFF)
        }
    }

    @Test
    fun passcodeCryptoProducesDeterministicDistinctKeysFor1255And1234() {
        val key1255 = PasscodeCrypto.deriveKey("1255")
        val key1234 = PasscodeCrypto.deriveKey("1234")
        assertEquals(8, key1255.size)
        assertEquals(0, key1255[0])
        assertNotEquals(key1255.toList(), key1234.toList())

        val req = PasscodeCrypto.buildChallengeRequest()
        assertEquals(
            listOf(0xF3, 0x95, 0xF2, 0x79, 0x84, 0x42, 0x21, 0xA8),
            req.map { it.toInt() and 0xFF }
        )

        val realChallenge = byteArrayOf(
            0xF3.toByte(), 0x2E, 0x3D, 0x26, 0x6C, 0x53, 0xC3.toByte(), 0x3A
        )
        val ans = PasscodeCrypto.buildPasscodeAnswer(realChallenge, "1255")
        assertEquals(8, ans.size)
        assertEquals(CastleOpcodes.CTRL_PASSCODE_ANSWER, ans[0].toInt() and 0xFF)
        val expectedWire = listOf(
            0xF4,
            0xF4 xor 0x95,
            0x2C xor 0xF2,
            0x41 xor 0x79,
            0xC8 xor 0x84,
            0x90 xor 0x42,
            0x58 xor 0x21,
            0x5E xor 0xA8
        )
        assertEquals(expectedWire, ans.map { it.toInt() and 0xFF })
        val ans2 = PasscodeCrypto.buildPasscodeAnswer(realChallenge, "1255")
        assertEquals(ans.toList(), ans2.toList())
    }

    @Test
    fun psocV7DemoRoundTripDecodesAllCobra5HvChannelsAndCsv() {
        val (raw, session) = PsocLogParser.buildAndParseDemoCobra5HvSession()
        assertTrue("Raw demo binary should be > 1KB", raw.size > 1000)
        assertEquals(7, session.logVersion)
        assertEquals(300, session.points.size)
        assertEquals(10.0, session.sampleRateHz, 0.01)

        val maxVolts = session.stats { it.voltageV }.max
        val maxAmps = session.stats { it.currentA }.max
        val maxRpm = session.stats { it.mechanicalRpm(4) }.max
        val maxEscTempC = session.stats { it.escTempC }.max
        val minBecV = session.stats { it.becVoltageV }.min

        assertTrue("8S voltage should be ~30-34V (was $maxVolts)", maxVolts in 29.0..35.0)
        assertTrue("Peak current with 3.0 A/LSB should be ~200-270A (was $maxAmps)", maxAmps in 180.0..270.0)
        assertTrue("Peak 4P RPM should be > 35,000 (was $maxRpm)", maxRpm > 35_000.0)
        assertTrue("ESC temp should be reasonable °C (was $maxEscTempC)", maxEscTempC in 30.0..90.0)
        assertTrue("BEC voltage should be ~8.3V (was $minBecV)", minBecV in 7.8..8.6)

        val csv = session.toCsv(poleCount = 4, useFahrenheit = true)
        val lines = csv.trim().lines()
        assertEquals(301, lines.size) // header + 300 points
        assertTrue(lines.first().startsWith("Time(s),Voltage(V),Ripple(V),Current(A),Power(W),RPM(4P)"))
    }

    @Test
    fun psocV7ParserHandlesSingleByteChecksumAndRepeatRecords() {
        val factors = LogCalibrationFactors(voltageFactor = 0.2571, becVoltageFactor = 0.0404, currentFactor = 0.0003)
        val buf = ArrayList<Byte>()
        fun add(v: Int) = buf.add((v and 0xFF).toByte())

        // Exact 32-byte Cobra 5HV v7 header (8x FF + 24B header -> byte 32)
        repeat(8) { add(0xFF) }
        add(0x00); add(0x07); add(20) // 20Hz
        add(0x1F); add(0xFF); add(0xFF); add(100)
        repeat(2 + 3 + 1 + 1 + 1 + 6 + 3) { add(0x00) } // lands at byte 32

        // Valid record: Voltage (bit0) = 120 (~30.85V) & Current (bit2) = 50 (50 * 3.0 = 150.0A) -> mask = 0x8005
        val rec = intArrayOf(6, 0x80, 0x05, 120, 50)
        var sum = 0
        for (b in rec) { sum = (sum + b) and 0xFF; add(b) }
        add((256 - sum) and 0xFF)
        // Add two 2-byte repeat records (02 FE) + 4 bytes of 0x00 mid-stream padding + another 02 FE
        add(0x02); add(0xFE)
        add(0x02); add(0xFE)
        repeat(4) { add(0x00) }
        add(0x02); add(0xFE)
        repeat(12) { add(0xFF) }

        val parsed = PsocLogParser.parse(buf.toByteArray(), factors)
        assertEquals(7, parsed.logVersion)
        assertEquals(4, parsed.points.size)
        assertEquals(120 * 0.2571, parsed.points[0].voltageV, 0.02)
        assertEquals(50 * 3.0, parsed.points[0].currentA, 0.02)
        // Repeat record preserves values and advances timestamp
        assertEquals(parsed.points[0].voltageV, parsed.points[3].voltageV, 0.001)
        assertEquals(0.15, parsed.points[3].timeSec, 0.001)
    }

    @Test
    fun realHardwareCobra5Hv1056ByteSessionDecodes100PercentCleanly() {
        val binFile = File("src/test/resources/real_cobra5hv_session1.bin")
        // The captured hardware log is a binary fixture that lives with the original project; skip (not fail) without it.
        org.junit.Assume.assumeTrue("Real Cobra 5HV fixture not present: ${binFile.absolutePath}", binFile.exists())
        val raw = binFile.readBytes()
        assertEquals(1056, raw.size)

        val factors = LogCalibrationFactors(
            voltageFactor = 0.2571,
            becVoltageFactor = 0.0404,
            currentFactor = 0.0003
        )
        val parsed = PsocLogParser.parse(raw, factors = factors, currentCalibration = 0)

        assertEquals("Real Cobra 5HV log must be format v7", 7, parsed.logVersion)
        assertEquals("Sample rate must be 5.0 Hz", 5.0, parsed.sampleRateHz, 0.001)
        assertEquals("Must decode all 453 samples (32 delta + 421 repeat) with zero checksum errors", 453, parsed.points.size)
        assertEquals("Duration should be 90.4s (452 * 0.2s)", 90.4, parsed.durationSec, 0.01)
        assertFalse("Diagnostic note must not report checksum stop: ${parsed.diagnosticNote}", parsed.diagnosticNote.contains("Checksum stop"))

        val vStats = parsed.stats { it.voltageV }
        val becStats = parsed.stats { it.becVoltageV }
        val escTempStats = parsed.stats { it.escTempC }
        val thrStats = parsed.stats { it.throttleMs }

        assertEquals("Min 6S voltage (0x5A * 0.2571)", 0x5A * 0.2571, vStats.min, 0.01)
        assertEquals("Max 6S voltage (0x5B * 0.2571)", 0x5B * 0.2571, vStats.max, 0.01)
        assertEquals("BEC voltage (0xD0 * 0.0404 = 8.40V)", 0xD0 * 0.0404, becStats.avg, 0.01)
        assertEquals("Min ESC temp (0x13 = 19.0°C)", 19.0, escTempStats.min, 0.01)
        assertEquals("Max ESC temp (0x14 = 20.0°C)", 20.0, escTempStats.max, 0.01)
        assertEquals("Neutral throttle (0x7F -> ~1.495ms)", 1.495, thrStats.avg, 0.01)
    }

    @Test
    fun realHardwareCobra5Hv40ByteEepromDecodesCleanlyWithBitmaskAndNoMojibake() {
        val assetFile = File("src/main/assets/cobra_db.json")
        assertTrue("cobra_db.json asset must exist at ${assetFile.absolutePath}", assetFile.exists())
        val db = CobraDatabase.loadFromJson(assetFile.readText())

        val matched = db.matchFirmware("CH00142")
        assertNotNull("CH00142 must match Cobra 5HV", matched)
        assertEquals("Cobra 5HV", matched!!.controller.name)
        assertTrue(matched.exactMatch)

        // Real 40-byte EEPROM captured from user's Cobra 5HV over CLBLE2 (v0.1.4 hardware test)
        val realEeprom = byteArrayOf(
            0xFF.toByte(), 0x1F, 0x10, 0x17, 0x08, 0x26, 0x0C, 0x11,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x64, 0x32, 0x4B,
            0x32, 0x59, 0x00, 0x04, 0x08, 0x00, 0x00, 0x20,
            0xFF.toByte(), 0x00, 0x00, 0x55, 0x05, 0x64, 0x00, 0xFF.toByte()
        )
        val groups = CobraSettingsDecoder.decode(realEeprom, matched.settingGroup)
        val all = groups.flatMap { it.settings }

        // TransmitterCalLabel (type=100, size=0) must be hidden!
        assertFalse("TransmitterCalLabel must be hidden", all.any { it.title.contains("TransmitterCalLabel") })

        // Data Log Enabled (type=534, LE bytes FF 1F = 0x1FFF) must decode all 12 channels cleanly!
        val logEn = all.firstOrNull { it.title == "Data Log Enabled" }
        assertNotNull("Data Log Enabled must exist", logEn)
        assertEquals(0x1FFF, logEn!!.rawInt)
        assertEquals("All 12 Channels Enabled (0x1FFF)", logEn.displayValue)
        assertFalse("All 12 channels enabled is factory default", logEn.isModifiedFromDefault)

        // Spot-check user's real Cobra 5HV settings
        assertEquals("8.5V", all.first { it.title == "BEC Voltage" }.displayValue)
        assertEquals("75%", all.first { it.title == "Brake Amount" }.displayValue)
        assertEquals("Fan Always On", all.first { it.title.contains("Fan Setting") }.displayValue)
        assertEquals("500A", all.first { it.title == "Current Limiting" }.displayValue)
        assertEquals("5 Sample / Sec", all.first { it.title == "Sample Frequency" }.displayValue)

        // Zero UTF-8 degree mojibake anywhere in decoded titles/values/help
        for (s in all) {
            assertFalse("Mojibake in ${s.title}", s.displayValue.contains("Â°") || s.helpText.contains("Â°"))
        }

        // Factory defaults round-trip check
        val defaultEeprom = CobraSettingsDecoder.buildDefaultEeprom(matched.settingGroup)
        assertEquals(40, defaultEeprom.size)
        val defDecoded = CobraSettingsDecoder.decode(defaultEeprom, matched.settingGroup).flatMap { it.settings }
        assertEquals("All 12 Channels Enabled (0x1FFF)", defDecoded.first { it.title == "Data Log Enabled" }.displayValue)
    }

    @Test
    fun phase2SettingsEncoderPatchesOnlyTargetBytesAndPreservesCalibrationAndReserved() {
        val assetFile = File("src/main/assets/cobra_db.json")
        val db = CobraDatabase.loadFromJson(assetFile.readText())
        val matched = db.matchFirmware("CH00142")!!
        val sg = matched.settingGroup

        val realEeprom = byteArrayOf(
            0xFF.toByte(), 0x1F, 0x10, 0x17, 0x08, 0x26, 0x0C, 0x11,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x64, 0x32, 0x4B,
            0x32, 0x59, 0x00, 0x04, 0x08, 0x00, 0x00, 0x20,
            0xFF.toByte(), 0x00, 0x00, 0x55, 0x05, 0x64, 0x00, 0xFF.toByte()
        )
        val initial = CobraSettingsDecoder.decode(realEeprom, sg, realEeprom).flatMap { it.settings }

        // Tx Calibration (type 510) must be strictly non-editable
        val txCalSettings = initial.filter { it.settingType == 510 }
        assertEquals(3, txCalSettings.size)
        assertTrue(txCalSettings.none { it.isEditable })

        var draft = realEeprom.copyOf()
        // 1. BEC Voltage: 8.5V (85) -> 7.4V (74) @ addr 35
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title == "BEC Voltage" }, 74)
        // 2. Brake Amount: 75% (75) -> 50% (50) @ addr 23
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title == "Brake Amount" }, 50)
        // 3. Fan/Beep bitmask (type 105): 0x04 -> 0x05 @ addr 27
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title.contains("Fan Setting") }, 0x05)
        // 4. Motor Type (type 533): 0x00 -> 0x81 (Sensored Only + Sensor Lost Warning) @ addr 17
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title == "Motor Type" }, 0x81)
        // 5. Torque Control (3B BE @ addr 12..14): 0 -> 30 (3.0)
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title == "Torque Control" }, 30)
        // 6. Data Log Enabled (2B LE @ addr 0..1): 0x1FFF -> 0x1F3F (disable Motor RPM 0x00C0)
        draft = CobraSettingsDecoder.encodeSettingValue(draft, initial.first { it.title == "Data Log Enabled" }, 0x1F3F)

        // Verify exact byte-level encoding
        assertEquals(0x3F, draft[0].toInt() and 0xFF) // LE low byte
        assertEquals(0x1F, draft[1].toInt() and 0xFF) // LE high byte
        assertEquals(0x00, draft[12].toInt() and 0xFF)
        assertEquals(0x00, draft[13].toInt() and 0xFF)
        assertEquals(30, draft[14].toInt() and 0xFF)
        assertEquals(0x81, draft[17].toInt() and 0xFF)
        assertEquals(50, draft[23].toInt() and 0xFF)
        assertEquals(0x05, draft[27].toInt() and 0xFF)
        assertEquals(74, draft[35].toInt() and 0xFF)

        // Verify ALL untouched, calibration (2..7), and reserved (39) bytes are bit-for-bit identical!
        val touchedIndices = setOf(0, 1, 12, 13, 14, 17, 23, 27, 35)
        for (i in realEeprom.indices) {
            if (i !in touchedIndices) {
                assertEquals("Untouched byte @$i must stay bit-for-bit identical", realEeprom[i], draft[i])
            }
        }

        // Verify human-readable diff calculation
        val diffs = CobraSettingsDecoder.computeSettingDiffs(realEeprom, draft, sg)
        assertEquals(6, diffs.size)
        assertEquals("8.5V", diffs.first { it.title == "BEC Voltage" }.oldDisplay)
        assertEquals("7.4V", diffs.first { it.title == "BEC Voltage" }.newDisplay)
        assertEquals("Sensored Only (Sensors Required) + Sensor Lost Warning", diffs.first { it.title == "Motor Type" }.newDisplay)

        // Verify staging flags in decoded view
        val stagedDecoded = CobraSettingsDecoder.decode(draft, sg, realEeprom).flatMap { it.settings }
        assertEquals(6, stagedDecoded.count { it.isStagedEdit })
        assertEquals("8.5V", stagedDecoded.first { it.title == "BEC Voltage" }.baselineDisplayValue)

        // Verify factory defaults helper preserves Tx calibration (bytes 2..7) and reserved byte 39
        val factoryWithCal = CobraSettingsDecoder.applyFactoryDefaultsPreservingCalibration(realEeprom, sg)
        for (i in 2..7) {
            assertEquals("Tx Cal byte @$i must be preserved on Factory Defaults", realEeprom[i], factoryWithCal[i])
        }
        assertEquals(realEeprom[39], factoryWithCal[39])
    }

    @Test
    fun phase3CurveCodecRoundTrips1536ByteLittleEndianAndComputesDiffsCleanly() {
        val linear1536 = CobraCurveCodec.buildDefaultLinearBytes()
        assertEquals(1536, linear1536.size)

        // Verify exact little-endian uint16 boundaries for all 3 curves (Forward=0, Brake=512, Reverse=1024)
        val decoded = CobraCurveCodec.decodeAllCurves(linear1536)
        for (kind in CobraCurveKind.entries) {
            val arr = decoded[kind]!!
            assertEquals(256, arr.size)
            assertEquals("Sample 0 must be 0", 0, arr[0])
            assertEquals("Sample 255 must be 65535", 65535, arr[255])
            // Check raw little-endian bytes at sample 255 (0xFF 0xFF) and sample 1 (0x01 0x01 = 257)
            val base = kind.byteOffset
            assertEquals(0x00, linear1536[base].toInt() and 0xFF)
            assertEquals(0x00, linear1536[base + 1].toInt() and 0xFF)
            assertEquals(0xFF, linear1536[base + 510].toInt() and 0xFF)
            assertEquals(0xFF, linear1536[base + 511].toInt() and 0xFF)
        }

        // Verify distinct LE byte order with an asymmetric value (0x1234 -> lo=0x34, hi=0x12)
        val customSamples = IntArray(256) { if (it == 128) 0x1234 else ((it / 255.0) * 65535).toInt() }
        val patched = CobraCurveCodec.patchSingleCurve(linear1536, CobraCurveKind.BRAKE, customSamples)
        assertEquals(0x34, patched[512 + 128 * 2].toInt() and 0xFF)
        assertEquals(0x12, patched[512 + 128 * 2 + 1].toInt() and 0xFF)
        // Forward and Reverse slices must remain 100% untouched!
        for (i in 0 until 512) assertEquals(linear1536[i], patched[i])
        for (i in 1024 until 1536) assertEquals(linear1536[i], patched[i])

        // Evaluate Smooth Spline preset (Soft Launch) and verify monotonic non-overshooting output
        val softPts = CobraCurveCodec.presetControlPoints(CurvePreset.SOFT_LAUNCH)
        val softSamples = CobraCurveCodec.evaluateControlPoints(softPts, CurveInterpolation.SMOOTH_SPLINE)
        assertEquals(256, softSamples.size)
        assertEquals(0, softSamples[0])
        assertEquals(65535, softSamples[255])
        assertTrue("Soft Launch midpoint should be < 50% (was ${softSamples[128]})", softSamples[128] < 30_000)
        for (i in 1 until 256) {
            assertTrue("Monotonic spline must not dip backward at $i", softSamples[i] >= softSamples[i - 1])
        }

        // RDP control point extraction must recover clean editable points (2..7 points)
        val extracted = CobraCurveCodec.extractControlPoints(softSamples)
        assertTrue("Extracted points (${extracted.size}) should be in 3..7", extracted.size in 3..7)
        assertEquals(0f, extracted.first().x, 0.001f)
        assertEquals(1f, extracted.last().x, 0.001f)

        // Curve diffs must flag ONLY Forward when only Forward is patched
        val modifiedFwd = CobraCurveCodec.patchSingleCurve(linear1536, CobraCurveKind.FORWARD, softSamples)
        val diffs = CobraCurveCodec.computeCurveDiffs(linear1536, modifiedFwd)
        assertEquals(1, diffs.size)
        assertEquals(CobraCurveKind.FORWARD, diffs.first().kind)
        assertTrue("Max delta should be > 10%", diffs.first().maxDeltaPct > 10f)
    }

    @Test
    fun phase3ProfileLoadPreservesLiveTransmitterCalibrationAndRoundTripsHex() {
        val assetFile = File("src/main/assets/cobra_db.json")
        val db = CobraDatabase.loadFromJson(assetFile.readText())
        val sg = db.matchFirmware("CH00142")!!.settingGroup

        val liveEsc = byteArrayOf(
            0xFF.toByte(), 0x1F, 0x10, 0x17, 0x08, 0x26, 0x0C, 0x11,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x64, 0x32, 0x4B,
            0x32, 0x59, 0x00, 0x04, 0x08, 0x00, 0x00, 0x22,
            0xFF.toByte(), 0x00, 0x00, 0x55, 0x05, 0x34, 0x00, 0xFF.toByte()
        )
        // Profile saved on a different radio (different Tx Cal at bytes 2..7 & different reserved byte 39) with BEC=7.4V (0x4A) & Current=500A (0x64)
        val profileBytes = liveEsc.copyOf().apply {
            this[2] = 0x11; this[3] = 0x22
            this[4] = 0x07; this[5] = 0x33
            this[6] = 0x0B; this[7] = 0x44
            this[39] = 0x00 // reserved byte differs in profile
            this[35] = 0x4A // 7.4V BEC
            this[37] = 0x64 // 500A Current Limit
        }

        val hex = TuningProfileStore.bytesToCompactHex(profileBytes)
        val roundTripped = TuningProfileStore.hexToBytes(hex)
        assertTrue(profileBytes.contentEquals(roundTripped))

        val merged = CobraSettingsDecoder.applyProfilePreservingCalibration(liveEsc, roundTripped, sg)
        // Radio calibration bytes 2..7 AND reserved byte 39 MUST come from liveEsc, NEVER profileBytes!
        for (i in 2..7) {
            assertEquals("Tx Cal byte @$i must stay from live ESC", liveEsc[i], merged[i])
        }
        assertEquals("Reserved byte @39 must stay from live ESC", liveEsc[39], merged[39])
        // Editable settings from profile MUST apply cleanly!
        assertEquals(0x4A, merged[35].toInt() and 0xFF)
        assertEquals(0x64, merged[37].toInt() and 0xFF)

        val diffs = CobraSettingsDecoder.computeSettingDiffs(liveEsc, merged, sg)
        assertEquals(2, diffs.size)
        assertTrue(diffs.any { it.title == "BEC Voltage" && it.newDisplay == "7.4V" })
        assertTrue(diffs.any { it.title == "Current Limiting" && it.newDisplay == "500A" })
    }

    @Test
    fun phase4GearingSpeedEstimatorAndRunComparisonProduceAccurateAnalytics() {
        val (_, demoRunA) = PsocLogParser.buildAndParseDemoCobra5HvSession()
        val gearing = GearingConfig(
            pinionTeeth = 18,
            spurTeeth = 46,
            diffRatio = 3.31,
            tireDiameterMm = 170.0
        )
        assertTrue(gearing.isValid)
        // FDR = (46/18) * 3.31 = 8.45889
        assertEquals(8.4589, gearing.finalDriveRatio, 0.01)

        val est = TelemetryAnalytics.estimateSpeed(demoRunA, poleCount = 4, gearing = gearing)
        assertTrue("Peak motor RPM should be > 35,000", est.peakMotorRpm > 35_000.0)
        assertTrue("Peak speed on 8S demo should be realistic RC speed (50..130 mph, was ${est.peakMph})", est.peakMph in 50.0..130.0)
        assertEquals(est.peakMph * 1.609344, est.peakKmh, 0.05)

        val sag = TelemetryAnalytics.computeVoltageSag(demoRunA)
        val wh = TelemetryAnalytics.computeEnergyWh(demoRunA)
        assertTrue("Voltage sag should be > 0.5V (was $sag)", sag > 0.5)
        assertTrue("Energy Wh should be > 0.5Wh (was $wh)", wh > 0.5)

        // Compare Run A vs a synthetic cooler/higher-RPM Run B
        val coolerFasterPoints = demoRunA.points.map { p ->
            p.copy(
                escTempC = p.escTempC - 6.0,
                electricalRpm = p.electricalRpm * 1.10,
                voltageV = p.voltageV + 0.4
            )
        }
        val runB = demoRunA.copy(id = "run_b", name = "Geared Up Run B", points = coolerFasterPoints)
        val cmp = TelemetryAnalytics.compareRuns(
            runA = demoRunA,
            runB = runB,
            poleCount = 4,
            useFahrenheit = true,
            gearing = gearing
        )
        val tempRow = cmp.rows.first { it.label == "Peak ESC Temp" }
        assertEquals("Cooler ESC temp must be marked improved", true, tempRow.isImproved)
        val speedRow = cmp.rows.first { it.label == "Est. Top Speed" }
        assertEquals("Higher estimated speed must be marked improved", true, speedRow.isImproved)
        assertTrue("Speed delta should start with +", speedRow.deltaText.startsWith("+"))
    }

    @Test
    fun phase5ExpoCurveProfileImportAndSummaryCardWorkCleanly() {
        // 1. Expo curve generation: negative = softer midpoint, positive = punchier midpoint, 0 = linear
        val soft = CobraCurveCodec.expoControlPoints(-0.50f)
        val punchy = CobraCurveCodec.expoControlPoints(+0.50f)
        val linear = CobraCurveCodec.expoControlPoints(0f)
        assertEquals(2, linear.size)
        assertTrue("Soft expo midpoint must be < 0.50 (was ${soft[2].y})", soft[2].y < 0.45f)
        assertTrue("Punchy expo midpoint must be > 0.50 (was ${punchy[2].y})", punchy[2].y > 0.55f)

        // 2. Profile JSON import validation round-trip
        val sampleProfile = TuningProfile(
            id = "p1",
            name = "8S Speed Run",
            settingsHex = TuningProfileStore.bytesToCompactHex(ByteArray(40) { 0x11 }),
            curvesHex = TuningProfileStore.bytesToCompactHex(CobraCurveCodec.buildDefaultLinearBytes()),
            summary = "500A · BEC 8.5V · +Curves"
        )
        val json = TuningProfileStore.encodeProfileJson(sampleProfile)
        val decoded = TuningProfileStore.decodeProfileJson(json)
        assertEquals("8S Speed Run", decoded.name)
        assertEquals(40, decoded.settingsBytes().size)
        assertEquals(1536, decoded.curvesBytes()?.size)

        // 3. Shareable run summary card formatting
        val (_, demo) = PsocLogParser.buildAndParseDemoCobra5HvSession()
        val card = LogMetadataStore.formatRunSummaryCard(
            session = demo,
            poleCount = 4,
            useFahrenheit = true,
            gearing = GearingConfig(18, 46, 3.31, 170.0),
            tag = "Speed Run"
        )
        assertTrue(card.contains("COBRALINK RUN SUMMARY"))
        assertTrue(card.contains("[Speed Run]"))
        assertTrue(card.contains("mph"))
        assertTrue(card.contains("Sag"))
    }

    @Test
    fun deviceAliasStoreRoundTripsAndHandlesMalformedInput() {
        val original = mapOf(
            DeviceAliasStore.normalizeAddress("aa:bb:cc:dd:ee:ff") to DeviceAlias("Kraton 8S EXB", "23/39 · 1100KV"),
            DeviceAliasStore.normalizeAddress("11:22:33:44:55:66") to DeviceAlias("X-Maxx 8S", "18/46 · 1275KV")
        )
        val encoded = DeviceAliasStore.encode(original)
        val decoded = DeviceAliasStore.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("Kraton 8S EXB", decoded["AA:BB:CC:DD:EE:FF"]?.nickname)
        assertEquals("23/39 · 1100KV", decoded["AA:BB:CC:DD:EE:FF"]?.note)
        assertTrue(DeviceAliasStore.decode(null).isEmpty())
        assertTrue(DeviceAliasStore.decode("not valid json").isEmpty())
    }

    @Test
    fun quickTunePresetsResolveValidEditableChangesOnCobra5Hv() {
        val dbFile = File("src/main/assets/cobra_db.json")
        assertTrue("cobra_db.json must exist at ${dbFile.absolutePath}", dbFile.exists())
        val db = CobraDatabase.loadFromJson(dbFile.readText())
        val matched = db.defaultCobra5Hv()!!
        val realEeprom = byteArrayOf(
            0xFF.toByte(), 0x1F, 0x10, 0x17, 0x08, 0x26, 0x0C, 0x11,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x64, 0x32, 0x4B,
            0x32, 0x59, 0x00, 0x04, 0x08, 0x00, 0x00, 0x20,
            0xFF.toByte(), 0x00, 0x00, 0x55, 0x05, 0x64, 0x00, 0xFF.toByte()
        )
        val groups = CobraSettingsDecoder.decode(realEeprom, matched.settingGroup)

        for (preset in QuickTunePreset.entries) {
            val changes = QuickTunePresets.resolveChanges(preset, groups)
            assertTrue("Preset ${preset.label} should match at least 2 Cobra 5HV settings", changes.size >= 2)
            for ((setting, rawVal) in changes) {
                assertTrue("Quick tune must only touch editable settings (${setting.title})", setting.isEditable)
                assertTrue("Raw value $rawVal must be non-negative", rawVal >= 0)
            }
        }
    }

    @Test
    fun allCobra5HvSettingHelpDescriptionsEndCleanlyWithoutTruncation() {
        val truncatedSample = "This setting controls how much power the controller is allowed to send the motor to start the car rolling from a dead stop. REMEMBER - an electric system is only as good as the batteries powering it. If anything other than LOW is used with low quality or high resistance batteries, the car may appear to â€œstutterâ€\u009D at sta"
        val cleaned = CobraSettingsDecoder.cleanTruncatedHelp(truncatedSample)
        assertTrue("Cleaned help should end with punctuation, got: '$cleaned'", cleaned.endsWith("."))
        assertTrue("Cleaned help should not contain truncated 'at sta'", !cleaned.contains("at sta"))
        assertTrue("Cleaned help should not contain mojibake", !cleaned.contains("â€"))

        val dbFile = File("src/main/assets/cobra_db.json")
        assertTrue(dbFile.exists())
        val db = CobraDatabase.loadFromJson(dbFile.readText())
        val matched = db.defaultCobra5Hv()!!
        val eeprom = ByteArray(40)
        val groups = CobraSettingsDecoder.decode(eeprom, matched.settingGroup)
        val allSettings = groups.flatMap { it.settings }
        assertTrue(allSettings.isNotEmpty())
        for (s in allSettings) {
            if (s.helpText.isNotBlank()) {
                val last = s.helpText.last()
                assertTrue(
                    "Setting '${s.title}' helpText ended awkwardly with '$last': ${s.helpText}",
                    last == '.' || last == '!' || last == '?' || last == ')' || last == '"'
                )
                assertTrue(
                    "Setting '${s.title}' helpText still contains mojibake: ${s.helpText}",
                    !s.helpText.contains("â€") && !s.helpText.contains("Â°")
                )
            }
        }
    }

    @Test
    fun latestVehicleGearingPresetsMatchOfficialFinalDriveRatios() {
        // ARRMA Kraton 6S V6 & Notorious 6S V6 (ARA8608V6 / ARA8611V6): 16T/50T * 4.30 = 13.4375 FDR
        val kraton6sV6 = GearingConfig(pinionTeeth = 16, spurTeeth = 50, diffRatio = 4.30, tireDiameterMm = 169.0)
        assertEquals(13.44, kraton6sV6.finalDriveRatio, 0.02)
        assertTrue(kraton6sV6.isValid)

        // ARRMA Kraton 8S EXB V2 (ARA5808V2T1): 23T/39T * 9.06 = 15.36 FDR
        val kraton8sExbV2 = GearingConfig(pinionTeeth = 23, spurTeeth = 39, diffRatio = 9.06, tireDiameterMm = 203.0)
        assertEquals(15.36, kraton8sExbV2.finalDriveRatio, 0.05)
        assertTrue(kraton8sExbV2.isValid)

        // Traxxas X-Maxx 8S Belted (77096-4): 15T/54T * 8.11 = 29.20 FDR
        val xMaxxBelted = GearingConfig(pinionTeeth = 15, spurTeeth = 54, diffRatio = 8.11, tireDiameterMm = 203.0)
        assertEquals(29.20, xMaxxBelted.finalDriveRatio, 0.05)
        assertTrue(xMaxxBelted.isValid)

        // ARRMA Infraction 6S V2 (ARA7615V2): 15T/46T * 2.80 = 8.59 FDR
        val infractionV2 = GearingConfig(pinionTeeth = 15, spurTeeth = 46, diffRatio = 2.80, tireDiameterMm = 100.0)
        assertEquals(8.59, infractionV2.finalDriveRatio, 0.02)
        assertTrue(infractionV2.isValid)
    }

    @Test
    fun curveCodecHandlesShortMalformedAndDegenerateInputsSafely() {
        assertEquals(null, CobraCurveCodec.decodeAllCurvesOrNull(null))
        assertEquals(null, CobraCurveCodec.decodeAllCurvesOrNull(ByteArray(0)))
        assertEquals(null, CobraCurveCodec.decodeAllCurvesOrNull(ByteArray(512)))

        // Flat / zero / maxed / NaN-filtered control points must never crash or stack-overflow
        val flatPts = CobraCurveCodec.extractControlPoints(IntArray(256) { 0 })
        assertTrue(flatPts.size >= 2)
        val noisyPts = CobraCurveCodec.extractControlPoints(IntArray(256) { if (it % 2 == 0) 0 else 65535 })
        assertTrue(noisyPts.size in 2..8)

        val cleaned = CobraCurveCodec.normalizeControlPoints(
            listOf(
                CurveControlPoint(Float.NaN, 0.5f),
                CurveControlPoint(0.5f, Float.POSITIVE_INFINITY),
                CurveControlPoint(0.3f, 0.4f)
            )
        )
        assertTrue(cleaned.all { it.x.isFinite() && it.y.isFinite() })
        assertEquals(0f, cleaned.first().x, 0.001f)
        assertEquals(1f, cleaned.last().x, 0.001f)
    }
}
