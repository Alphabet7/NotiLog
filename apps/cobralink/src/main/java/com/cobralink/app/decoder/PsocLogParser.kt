package com.cobralink.app.decoder

import java.util.Locale
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

data class LogCalibrationFactors(
    val voltageFactor: Double = 0.2571,
    val becVoltageFactor: Double = 0.0404,
    val currentFactor: Double = 0.0003,
    val ntcPullupResistance: Double = 10200.0,
    val tempLinearSlope: Double = 0.0,
    val excessiveCurrent: Double = 350.0
)

data class TelemetryPoint(
    val timeSec: Double,
    val voltageV: Double,
    val rippleV: Double,
    val currentA: Double,
    val powerW: Double,
    val escTempC: Double,
    val motorTempC: Double,
    val throttleMs: Double,
    val powerOutPct: Double,
    val electricalRpm: Double,
    val becVoltageV: Double,
    val auxWire: Double,
    val accelG: Double,
    val motorTiming: Double,
    val cumulativeMah: Double
) {
    val escTempF: Double get() = escTempC * 1.8 + 32.0
    val motorTempF: Double get() = motorTempC * 1.8 + 32.0
    fun mechanicalRpm(poleCount: Int): Double {
        val pairs = max(1.0, poleCount / 2.0)
        return electricalRpm / pairs
    }
}

data class ChannelStats(
    val min: Double,
    val avg: Double,
    val max: Double
)

data class ParsedLogSession(
    val id: String,
    val name: String,
    val logVersion: Int,
    val sampleIntervalSec: Double,
    val rawByteCount: Int,
    val points: List<TelemetryPoint>,
    val diagnosticNote: String = "",
    val isDemo: Boolean = false
) {
    val durationSec: Double get() = points.lastOrNull()?.timeSec ?: 0.0
    val sampleRateHz: Double get() = if (sampleIntervalSec > 0.0) 1.0 / sampleIntervalSec else 0.0
    val totalMah: Double get() = points.lastOrNull()?.cumulativeMah ?: 0.0

    fun stats(selector: (TelemetryPoint) -> Double): ChannelStats {
        if (points.isEmpty()) return ChannelStats(0.0, 0.0, 0.0)
        var mn = Double.POSITIVE_INFINITY
        var mx = Double.NEGATIVE_INFINITY
        var sum = 0.0
        for (p in points) {
            val v = selector(p)
            if (v < mn) mn = v
            if (v > mx) mx = v
            sum += v
        }
        return ChannelStats(mn, sum / points.size, mx)
    }

    fun toCsv(poleCount: Int = 4, useFahrenheit: Boolean = true): String {
        val tempUnit = if (useFahrenheit) "F" else "C"
        val sb = StringBuilder(points.size * 80 + 256)
        sb.append("Time(s),Voltage(V),Ripple(V),Current(A),Power(W),RPM(${poleCount}P),ESCTemp($tempUnit),MotorTemp($tempUnit),BEC(V),Throttle(ms),PowerOut(%),Accel(G),Timing,Used(mAh)\n")
        for (p in points) {
            val eTemp = if (useFahrenheit) p.escTempF else p.escTempC
            val mTemp = if (useFahrenheit) p.motorTempF else p.motorTempC
            sb.append(
                String.format(
                    Locale.US,
                    "%.3f,%.2f,%.2f,%.2f,%.1f,%.0f,%.1f,%.1f,%.2f,%.3f,%.1f,%.2f,%.0f,%.1f\n",
                    p.timeSec,
                    p.voltageV,
                    p.rippleV,
                    p.currentA,
                    p.powerW,
                    p.mechanicalRpm(poleCount),
                    eTemp,
                    mTemp,
                    p.becVoltageV,
                    p.throttleMs,
                    p.powerOutPct,
                    p.accelG,
                    p.motorTiming,
                    p.cumulativeMah
                )
            )
        }
        return sb.toString()
    }
}

/**
 * Exact Kotlin port of Castle Link 2's DataLog::getDataPoints() binary decoder.
 * Verified byte-for-byte against ARM64 assembly (dataLog.dart:22025-24950) AND a real
 * 1,056-byte Cobra 5HV (CH00142, FW 1.42) PSOC v7 session downloaded over CLBLE2.
 */
object PsocLogParser {

    fun parse(
        raw: ByteArray,
        factors: LogCalibrationFactors = LogCalibrationFactors(),
        currentCalibration: Int = 0,
        sessionId: String = "session_${System.currentTimeMillis()}",
        sessionName: String = "Cobra 5HV Log",
        isDemo: Boolean = false
    ): ParsedLogSession {
        if (raw.size < 16) {
            return ParsedLogSession(
                id = sessionId,
                name = sessionName,
                logVersion = -1,
                sampleIntervalSec = 0.0,
                rawByteCount = raw.size,
                points = emptyList(),
                diagnosticNote = "Buffer too short (${raw.size} bytes)",
                isDemo = isDemo
            )
        }

        val len = raw.size
        fun u8(idx: Int): Int = raw[idx].toInt() and 0xFF
        fun s8(idx: Int): Int = raw[idx].toInt() // signed byte, matching ARM64 ldrsb

        // 1. Skip leading 0xFF erase-fill bytes (typically 8 bytes on Cobra 5HV)
        var i = 0
        while (i < len && u8(i) == 0xFF) i++
        if (i >= len - 8) {
            return ParsedLogSession(
                id = sessionId,
                name = sessionName,
                logVersion = -1,
                sampleIntervalSec = 0.0,
                rawByteCount = len,
                points = emptyList(),
                diagnosticNote = "Session contains only erased 0xFF flash bytes",
                isDemo = isDemo
            )
        }

        // 2. Detect format version (0x00, version)
        var version = 0
        if (i + 1 < len && u8(i) == 0x00 && u8(i + 1) in 1..7) {
            version = u8(i + 1)
            i += 2
        } else if (i == 0 && len > 12 && u8(8) == 0x00 && u8(9) in 1..7) {
            version = u8(9)
            i = 10
        }

        // 3. Sample time
        if (i >= len) {
            return emptySession(sessionId, sessionName, version, len, "Unexpected EOF reading sample rate", isDemo)
        }
        val rateByte = u8(i++)
        val sampleIntervalSec = when {
            version == 7 -> if (rateByte > 0) 1.0 / rateByte.toDouble() else 0.1
            else -> if (rateByte > 0) rateByte.toDouble() / 50.0 else 0.1
        }

        // 4. Header channel mask & calibration bytes (exact byte offsets matching getDataPoints())
        if (version >= 2) {
            if (i + 2 > len) return emptySession(sessionId, sessionName, version, len, "EOF in channel mask", isDemo)
            i += 2 // 16-bit BE enabled channel mask (e.g. 1F FF on Cobra 5HV)
        }
        if (i + 2 > len) return emptySession(sessionId, sessionName, version, len, "EOF in flags/voltage", isDemo)
        i += 1 // flags byte
        val initVoltRaw = u8(i++)

        val voltageScale = if (version == 7) factors.voltageFactor else 0.264
        val becScale = if (version == 7) factors.becVoltageFactor else 1.0

        // Current scaling from PSOCdatalog.dart:1791 + DataLog::getDataPoints() (dataLog.dart:22069-22142)
        // Cobra 5HV: currentFactor = 0.0003 -> round(0.0003 * 10000) = 3.0 A/LSB (0..765A)
        // Cobra 5HV Ace: currentFactor = 0.0005 -> round(0.0005 * 10000) = 5.0 A/LSB
        val baseCurrentScale = if (factors.currentFactor > 0.0) {
            round(factors.currentFactor * 10_000.0).coerceAtLeast(0.001)
        } else {
            0.264
        }
        var currentScale = if (currentCalibration > 0) {
            val calLow = (currentCalibration and 0xFF).toDouble()
            val calHigh = ((currentCalibration ushr 8) and 0xFF).toDouble()
            if (calLow > 0.0) {
                var s = 40.0 / calLow
                if (calHigh == 0.0) s = (s * 245.0) / 256.0
                s
            } else {
                baseCurrentScale
            }
        } else {
            baseCurrentScale
        }
        var currentOffsetA = 0.0

        // Header current calibration fields (cal0/cal1, calA/calB/calC)
        var cal1Val = 0.0
        if (version == 6) {
            if (i + 3 <= len) {
                i += 1
                cal1Val = (s8(i) * 256.0 + s8(i + 1))
                i += 2
            }
        } else {
            if (i + 2 <= len) {
                i += 1 // cal0
                cal1Val = s8(i++).toDouble()
            }
        }

        var calA = 0.0
        var calB = 0.0
        var calC = 0.0
        if (version in 4..7) {
            if (version == 6) {
                if (i + 6 <= len) {
                    calA = s8(i) * 256.0 + s8(i + 1)
                    calB = s8(i + 2) * 256.0 + s8(i + 3)
                    calC = s8(i + 4) * 256.0 + s8(i + 5)
                    i += 6
                }
            } else {
                if (i + 3 <= len) {
                    calA = s8(i++).toDouble()
                    calB = s8(i++).toDouble()
                    calC = s8(i++).toDouble()
                }
            }
            if (i < len) i += 1 // initial ESC temp (byte 20 on Cobra 5HV)

            // Apply linear current calibration only if header calibration bytes are populated
            // (On Cobra 5HV, calA/calB/calC are 0,0,0 so we keep baseCurrentScale = 3.0 A/LSB)
            if (calC != 0.0 && calC != 255.0 && cal1Val != 0.0 && calA != calC) {
                val slope = cal1Val / (calA - calC)
                val intercept = cal1Val - calA * slope
                val factor = 40.0 / cal1Val
                currentScale = slope * factor
                currentOffsetA = intercept * factor
            } else if (calB != 0.0 && cal1Val != 0.0 && calA != calB) {
                val num = cal1Val - (cal1Val / 40.0) * 15.0
                val slope = num / (calA - calB)
                val intercept = cal1Val - calA * slope
                val factor = 40.0 / cal1Val
                currentScale = slope * factor
                currentOffsetA = intercept * factor
            }

            // Remaining v4..v7 header: status(1) + initMotorTemp(1) + 3x u16(6) = 8 bytes (bytes 21..28)
            if (i + 8 <= len) i += 8

            // CRITICAL (dataLog.dart:23115): Dart used pre-increment so `i` sat on byte 28 (last u16 byte),
            // then executed `i += 4` -> byte 32 (skipping the 3 header pad bytes [29, 30, 31]).
            // Since Kotlin post-increments `i` to 29, advancing by 3 lands cleanly on byte 32 (Record 0)!
            if (version == 7 && i + 3 <= len) i += 3
        } else {
            if (i < len) i += 1 // initial ESC temp
        }

        // State carried forward across delta-compressed records
        var curVoltage = initVoltRaw * voltageScale
        var curRipple = 0.0
        var curCurrentHigh = 0
        var curCurrentLow = 0
        var curCurrentA = 0.0
        var curEscTempC = 0.0
        var curThrottleMs = 1.5
        var curPowerOutPct = 0.0
        var curRpmHigh = 0
        var curRpmLow = 0
        var curElecRpm = 0.0
        var curAuxWire = 0.0
        var curBecV = 0.0
        var curMotorTempC = 0.0
        var curAccelG = 0.0
        var curTiming = 0.0
        var cumulativeMah = 0.0

        val points = ArrayList<TelemetryPoint>(max(64, len / 4))
        var stopNote = "Parsed cleanly"
        var sampleIndex = 0
        var deltaRecords = 0
        var repeatRecords = 0

        while (i < len) {
            // Skip any 0x00 alignment/padding bytes (e.g. mid-session 00 00 00 00 at block 67 & trailing zeros)
            while (i < len && u8(i) == 0x00) i++
            if (i >= len) {
                stopNote = "Parsed complete session cleanly"
                break
            }

            // Stop on 8 consecutive 0xFF bytes (flash end-of-session marker)
            if (i + 8 <= len) {
                var allFf = true
                for (k in 0 until 8) {
                    if (u8(i + k) != 0xFF) {
                        allFf = false
                        break
                    }
                }
                if (allFf) {
                    stopNote = "Reached 0xFF end-of-session marker at byte $i"
                    break
                }
            }

            if (version == 7) {
                if (i + 2 > len) {
                    stopNote = "Parsed complete session cleanly"
                    break
                }

                val recordStart = i
                val recordLen = u8(recordStart)
                if (recordLen < 2 || recordStart + recordLen > len) {
                    stopNote = "End of valid v7 records at byte $recordStart (len=$recordLen)"
                    break
                }

                // Verify 2's-complement checksum at last byte of record (sum of all record bytes == 0 mod 256)
                val checksumIdx = recordStart + recordLen - 1
                var sum = 0
                for (k in recordStart until checksumIdx) {
                    sum = (sum + u8(k)) and 0xFF
                }
                val expectedCsum = (256 - sum) and 0xFF
                val actualCsum = u8(checksumIdx)
                if (actualCsum != expectedCsum) {
                    stopNote = "Checksum stop at byte $recordStart (got 0x%02X, exp 0x%02X)".format(actualCsum, expectedCsum)
                    break
                }

                if (recordLen == 2) {
                    // 2-byte repeat ("no-change") record: 02 FE -> carry all previous channel values forward!
                    repeatRecords++
                    i = recordStart + 2
                } else {
                    deltaRecords++
                    i = recordStart + 1
                    val b0 = u8(i++)
                    val mask = if ((b0 and 0x80) != 0) {
                        if (i >= checksumIdx) break
                        (b0 shl 8) or u8(i++)
                    } else {
                        b0 shl 8
                    }

                    // Exact v7 bitmask -> channel sequence verified from DataLog::getDataPoints()
                    if ((mask and 0x0001) != 0 && i < checksumIdx) {
                        curVoltage = max(0.0, u8(i++) * voltageScale)
                    }
                    if ((mask and 0x0002) != 0 && i < checksumIdx) {
                        curRipple = max(0.0, u8(i++) * voltageScale)
                    }
                    if ((mask and 0x0004) != 0 && i < checksumIdx) {
                        curCurrentLow = u8(i++)
                        val scaledI = curCurrentLow.toDouble() * currentScale
                        curCurrentA = max(0.0, if (scaledI != 0.0) scaledI + currentOffsetA else 0.0)
                    }
                    if ((mask and 0x0008) != 0 && i < checksumIdx) {
                        curEscTempC = decodeTempC(u8(i++), version, factors, isMotor = false)
                    }
                    if ((mask and 0x0010) != 0 && i < checksumIdx) {
                        curThrottleMs = max(0.0, u8(i++) / 127.604167 + 0.5)
                    }
                    if ((mask and 0x0020) != 0 && i < checksumIdx) {
                        curPowerOutPct = (u8(i++) / 2.55).coerceIn(0.0, 100.0)
                    }
                    if ((mask and 0x0040) != 0 && i < checksumIdx) {
                        curRpmHigh = u8(i++)
                    }
                    if ((mask and 0x0080) != 0 && i < checksumIdx) {
                        curRpmLow = u8(i++)
                    }
                    if ((mask and 0x00C0) != 0) {
                        val raw16 = (curRpmHigh shl 8) or curRpmLow
                        curElecRpm = raw16 * 10.0
                    }
                    if ((mask and 0x0100) != 0 && i < checksumIdx) {
                        curAuxWire = u8(i++).toDouble()
                    }
                    if ((mask and 0x0200) != 0 && i < checksumIdx) {
                        curBecV = max(0.0, u8(i++) * becScale)
                    }
                    if ((mask and 0x0400) != 0 && i < checksumIdx) {
                        curMotorTempC = decodeTempC(u8(i++), version, factors, isMotor = true)
                    }
                    if ((mask and 0x0800) != 0 && i < checksumIdx) {
                        curAccelG = u8(i++) / 16.0
                    }
                    if ((mask and 0x1000) != 0 && i < checksumIdx) {
                        curTiming = u8(i++).toDouble()
                    }

                    // Advance past checksum byte
                    i = recordStart + recordLen
                }
            } else {
                // Legacy PSOC v0..v6 record parsing
                if (i >= len - 1) break
                val b0 = u8(i++)
                val mask = if ((b0 and 0x80) != 0 && i < len) {
                    (b0 shl 8) or u8(i++)
                } else {
                    b0 shl 8
                }
                if ((mask and 0x0001) != 0 && i < len) curVoltage = max(0.0, u8(i++) * voltageScale)
                if ((mask and 0x0002) != 0 && i < len) curRipple = max(0.0, u8(i++) * voltageScale)
                if (version == 6) {
                    if ((mask and 0x0004) != 0 && i < len) curCurrentHigh = u8(i++)
                    if ((mask and 0x0008) != 0 && i < len) curCurrentLow = u8(i++)
                    val scaledI = (curCurrentHigh * 256.0 + curCurrentLow) * currentScale
                    curCurrentA = max(0.0, if (scaledI != 0.0) scaledI + currentOffsetA else 0.0)
                    if ((mask and 0x0010) != 0 && i < len) curEscTempC = decodeTempC(u8(i++), version, factors, false)
                    if ((mask and 0x0020) != 0 && i < len) curThrottleMs = max(0.0, u8(i++) / 127.604167 + 0.5)
                    if ((mask and 0x0040) != 0 && i < len) curPowerOutPct = (u8(i++) / 2.55).coerceIn(0.0, 100.0)
                    if ((mask and 0x0080) != 0 && i < len) curRpmHigh = u8(i++)
                    if ((mask and 0x0100) != 0 && i < len) curRpmLow = u8(i++)
                    val raw16 = (curRpmHigh shl 8) or curRpmLow
                    curElecRpm = if (raw16 in 1..65534) 20_416_666.66666667 / raw16 else 0.0
                    if ((mask and 0x0400) != 0 && i < len) curBecV = max(0.0, u8(i++) * becScale)
                    if ((mask and 0x0800) != 0 && i < len) curMotorTempC = decodeTempC(u8(i++), version, factors, true)
                } else {
                    if ((mask and 0x0004) != 0 && i < len) {
                        curCurrentLow = u8(i++)
                        val scaledI = curCurrentLow * currentScale
                        curCurrentA = max(0.0, if (scaledI != 0.0) scaledI + currentOffsetA else 0.0)
                    }
                    if ((mask and 0x0008) != 0 && i < len) curEscTempC = decodeTempC(u8(i++), version, factors, false)
                    if ((mask and 0x0010) != 0 && i < len) curThrottleMs = max(0.0, u8(i++) / 127.604167 + 0.5)
                    if ((mask and 0x0020) != 0 && i < len) curPowerOutPct = (u8(i++) / 2.55).coerceIn(0.0, 100.0)
                    if ((mask and 0x0040) != 0 && i < len) curRpmHigh = u8(i++)
                    if ((mask and 0x0080) != 0 && i < len) curRpmLow = u8(i++)
                    val raw16 = (curRpmHigh shl 8) or curRpmLow
                    curElecRpm = if (raw16 in 1..65534) 20_416_666.66666667 / raw16 else 0.0
                    if (version >= 3 && (mask and 0x0200) != 0 && i < len) curBecV = max(0.0, u8(i++) * becScale)
                    if (version >= 4 && (mask and 0x0400) != 0 && i < len) curMotorTempC = decodeTempC(u8(i++), version, factors, true)
                }
                deltaRecords++
            }

            val powerW = curVoltage * curCurrentA
            cumulativeMah += curCurrentA * (sampleIntervalSec / 3.6) // A * s / 3.6 = mAh

            points.add(
                TelemetryPoint(
                    timeSec = sampleIndex * sampleIntervalSec,
                    voltageV = curVoltage,
                    rippleV = curRipple,
                    currentA = curCurrentA,
                    powerW = powerW,
                    escTempC = curEscTempC,
                    motorTempC = curMotorTempC,
                    throttleMs = curThrottleMs,
                    powerOutPct = curPowerOutPct,
                    electricalRpm = curElecRpm,
                    becVoltageV = curBecV,
                    auxWire = curAuxWire,
                    accelG = curAccelG,
                    motorTiming = curTiming,
                    cumulativeMah = cumulativeMah
                )
            )
            sampleIndex++
        }

        val detailSuffix = if (version == 7 && points.isNotEmpty()) {
            " (${points.size} pts: $deltaRecords delta, $repeatRecords repeat, v$version @ %.1fHz)".format(
                Locale.US,
                if (sampleIntervalSec > 0) 1.0 / sampleIntervalSec else 0.0
            )
        } else {
            " (${points.size} samples, v$version @ %.1fHz)".format(
                Locale.US,
                if (sampleIntervalSec > 0) 1.0 / sampleIntervalSec else 0.0
            )
        }

        return ParsedLogSession(
            id = sessionId,
            name = sessionName,
            logVersion = version,
            sampleIntervalSec = sampleIntervalSec,
            rawByteCount = len,
            points = points,
            diagnosticNote = "$stopNote$detailSuffix",
            isDemo = isDemo
        )
    }

    private fun decodeTempC(
        raw: Int,
        version: Int,
        factors: LogCalibrationFactors,
        isMotor: Boolean
    ): Double {
        if (version == 7) {
            // Verified in DataLog::getDataPoints() (dataLog.dart:24011-24087 & 24410-24535)
            // and confirmed on real Cobra 5HV bench data (0x13 = 19°C / 66.2°F, 0x14 = 20°C / 68.0°F)
            return raw.toDouble().coerceAtLeast(0.0)
        }
        if (!isMotor && factors.tempLinearSlope > 0.0) {
            return (raw / factors.tempLinearSlope).coerceAtLeast(0.0)
        }
        if (!isMotor && (version == 4 || version == 5)) {
            return ((raw * 2.6 - 219.136) / 0.85248).coerceAtLeast(0.0)
        }
        val safeRaw = if (raw == 0) 1.0 else raw.toDouble().coerceAtMost(255.0)
        val r = safeRaw * factors.ntcPullupResistance / (256.0 - safeRaw)
        if (r <= 0.0) return 0.0
        val tempC = 1.0 / (ln(r / 10000.0) / 3455.0 + 1.0 / 298.0) - 273.0
        return tempC.coerceAtLeast(0.0)
    }

    private fun emptySession(
        id: String,
        name: String,
        version: Int,
        len: Int,
        note: String,
        isDemo: Boolean
    ) = ParsedLogSession(id, name, version, 0.0, len, emptyList(), note, isDemo)

    /**
     * Synthesizes an authentic v7 Cobra 5HV PSOC binary session (matching the exact 32-byte
     * real-hardware header layout, 16-bit delta bitmasks, 3.0 A/LSB scaling, and 2's-complement
     * checksums) and decodes it through `parse(...)`.
     */
    fun buildAndParseDemoCobra5HvSession(): Pair<ByteArray, ParsedLogSession> {
        val factors = LogCalibrationFactors()
        val currentScale = round(factors.currentFactor * 10_000.0) // 3.0 A/LSB for Cobra 5HV
        val buf = ArrayList<Byte>(4096)
        fun addByte(v: Int) = buf.add((v and 0xFF).toByte())

        // Exact 32-byte Cobra 5HV v7 header:
        // [0..7] 8x 0xFF, [8..9] 00 07, [10] rate=10Hz, [11..12] 1F FF, [13] FF, [14] initVolt,
        // [15..16] 01 F4, [17..19] 00 00 00, [20] initEscT, [21] status, [22] initMotT,
        // [23..28] 3x u16, [29..31] 3x 0x00 pad -> Record 0 starts at byte 32!
        repeat(8) { addByte(0xFF) }
        addByte(0x00); addByte(0x07)
        addByte(10) // 10 Hz
        addByte(0x1F); addByte(0xFF)
        addByte(0xFF) // flags
        addByte(129) // ~33.17V
        addByte(0x01); addByte(0xF4) // cal0, cal1
        repeat(3) { addByte(0x00) } // calA, calB, calC
        addByte(0x5F) // init ESC temp
        addByte(0x00); addByte(0x00) // status, init motor temp
        addByte(0xFE); addByte(0x03); addByte(0xE9); addByte(0x05); addByte(0xE2); addByte(0x07)
        repeat(3) { addByte(0x00) } // 3-byte pad -> byte 32

        val totalSamples = 300 // 30.0 seconds @ 10Hz
        for (s in 0 until totalSamples) {
            val t = s / 10.0
            val throttleNorm = when {
                t < 2.0 -> 0.0
                t < 7.5 -> ((t - 2.0) / 1.4).coerceAtMost(1.0)
                t < 11.0 -> 0.15
                t < 18.5 -> (0.3 + 0.7 * sin(((t - 11.0) / 7.5) * PI)).coerceIn(0.0, 1.0)
                t < 22.0 -> 0.0
                t < 26.5 -> 0.92
                else -> 0.0
            }

            val powerPct = (throttleNorm * 100.0).coerceIn(0.0, 100.0)
            val amps = (6.0 + throttleNorm * 235.0 + 12.0 * sin(t * 2.7)).coerceIn(0.0, 260.0)
            val sagV = (amps / 250.0) * 2.8 + (t / 30.0) * 1.1
            val volts = (33.4 - sagV).coerceIn(26.0, 33.6)
            val ripple = (0.25 + throttleNorm * 1.85).coerceIn(0.1, 3.2)
            val escTempC = (31.0 + t * 0.85 + throttleNorm * 4.0).coerceIn(25.0, 78.0)
            val motorTempC = (29.0 + t * 1.05 + throttleNorm * 3.0).coerceIn(25.0, 82.0)
            val becV = (8.44 - throttleNorm * 0.08).coerceIn(5.0, 8.6)
            val mechRpm = throttleNorm * 46_000.0
            val elecRpm = mechRpm * 2.0 // 4-pole motor
            val accelG = (throttleNorm * 2.8 + 0.15 * sin(t * 5.0)).coerceIn(0.0, 6.0)

            val rawVolt = (volts / factors.voltageFactor).toInt().coerceIn(0, 255)
            val rawRipple = (ripple / factors.voltageFactor).toInt().coerceIn(0, 255)
            val rawCurr = (amps / currentScale).toInt().coerceIn(0, 255)
            val rawEscT = escTempC.toInt().coerceIn(0, 255)
            val rawThrot = (((1.5 + throttleNorm * 0.5) - 0.5) * 127.604167).toInt().coerceIn(0, 255)
            val rawPwr = (powerPct * 2.55).toInt().coerceIn(0, 255)
            val rawRpm16 = (elecRpm / 10.0).toInt().coerceIn(0, 65535)
            val rawBec = (becV / factors.becVoltageFactor).toInt().coerceIn(0, 255)
            val rawMotT = motorTempC.toInt().coerceIn(0, 255)
            val rawAcc = (accelG * 16.0).toInt().coerceIn(0, 255)
            val rawTiming = 15

            val mask = 0x9FFF
            val payload = intArrayOf(
                (mask ushr 8) and 0xFF,
                mask and 0xFF,
                rawVolt,
                rawRipple,
                rawCurr,
                rawEscT,
                rawThrot,
                rawPwr,
                (rawRpm16 ushr 8) and 0xFF,
                rawRpm16 and 0xFF,
                0, // aux
                rawBec,
                rawMotT,
                rawAcc,
                rawTiming
            )
            val recordLen = 1 + payload.size + 1
            var sum = recordLen and 0xFF
            addByte(recordLen)
            for (b in payload) {
                sum = (sum + (b and 0xFF)) and 0xFF
                addByte(b)
            }
            addByte((256 - sum) and 0xFF)
        }
        repeat(16) { addByte(0xFF) }

        val rawBytes = buf.toByteArray()
        val parsed = parse(
            raw = rawBytes,
            factors = factors,
            sessionId = "demo_cobra5hv_8s",
            sessionName = "Demo: Cobra 5HV 8S Bash Run",
            isDemo = true
        )
        return rawBytes to parsed
    }
}
