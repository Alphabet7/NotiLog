package com.veschud.studio.engine

import com.veschud.studio.model.AnalysisMetricEntry
import com.veschud.studio.model.ChannelAvailability
import com.veschud.studio.model.HudFrameData
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.MetricProvenance
import com.veschud.studio.model.RawSample
import com.veschud.studio.model.TelemetryAnalysisReport
import com.veschud.studio.model.TelemetrySummaryStats
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class ParsedTelemetryLog(
    val fileName: String,
    val delimiter: String,
    val detectedHeaders: List<String>,
    val rawSamples: List<RawSample>,
    val logDuration: Double,
    val avgSampleRateHz: Double,
    val channelAvailability: ChannelAvailability = ChannelAvailability()
)

data class InterpolatedTelemetryResult(
    val frames: List<HudFrameData>,
    val stats: TelemetrySummaryStats
)

object TelemetryEngine {

    fun parseVescCsvLines(rawLines: List<String>, fileName: String): ParsedTelemetryLog {
        val lines = ArrayList<String>(rawLines.size)
        for (l in rawLines) {
            val trimmed = l.trim().trimStart('\uFEFF')
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("//")) {
                lines.add(trimmed)
            }
        }
        if (lines.size < 2) {
            throw IllegalArgumentException("CSV must contain a header line and telemetry data rows.")
        }

        var headerIdx = 0
        for (i in 0 until min(10, lines.size)) {
            if (lines[i].any { it.isLetter() }) {
                headerIdx = i
                break
            }
        }

        val headerLine = lines[headerIdx]
        val semiCount = headerLine.count { it == ';' }
        val commaCount = headerLine.count { it == ',' }
        val tabCount = headerLine.count { it == '\t' }
        val delim = when {
            commaCount > semiCount && commaCount >= tabCount -> ','
            tabCount > semiCount && tabCount > commaCount -> '\t'
            else -> ';'
        }

        val activeDelimiter = if (delim == '\t') "TAB" else delim.toString()
        val rawHdrs = headerLine.split(delim)
        val headers = rawHdrs.map { it.trim('"', '\'', ' ').lowercase(Locale.US) }

        val colTime = findCol(headers, listOf("ms_today", "time", "timestamp", "elapsed_s", "elapsed", "seconds", "log_time", "t_ms", "t"))
        val colVolt = findCol(headers, listOf("input_voltage", "v_in", "vin", "inp_voltage", "voltage", "pack_voltage", "v_batt"))
        val colCurIn = findCol(headers, listOf("current_in", "current_in_tot", "i_in", "in_current", "battery_current", "batt_current"))
        val colCurMot = findCol(headers, listOf("current_motor", "current_motor_tot", "i_motor", "mot_current", "motor_current", "phase_current", "iq"))
        val colSpeedMps = findCol(headers, listOf("speed_meters_per_sec", "speed_mps", "speed_m_s"))
        val colSpeedMph = findCol(headers, listOf("speed_mph", "mph"))
        val colSpeedKmh = findCol(headers, listOf("speed_kmh", "speed_kph", "speed", "kmh", "kph", "velocity"))
        val colErpm = findCol(headers, listOf("erpm", "e_rpm", "electrical_rpm", "rpm"))
        val colDuty = findCol(headers, listOf("duty_cycle", "duty_now", "duty", "duty_pct"))
        val colTempMos = findCol(headers, listOf("temp_mosfet", "temp_mos_max", "temp_mos", "temp_mos_1", "temp_mos1", "temp_fet", "mosfet_temp", "fet_temp"))
        val colTempMot = findCol(headers, listOf("temp_motor", "temp_motor_1", "motor_temp", "temp_mot", "mot_temp"))
        // GPS ground speed (VESC Tool logs it as gnss_gVel, m/s). On a mid-drive the motor's speed changes with the
        // bike's gears, so GPS is the only true road speed whenever the log has it.
        val colGpsMps = findCol(headers, listOf("gnss_gvel", "gps_speed_mps", "gps_speed", "gnss_speed"))

        val detList = mutableListOf<String>()
        if (colTime >= 0) detList.add("time=${rawHdrs[colTime].trim()}")
        if (colVolt >= 0) detList.add("volt=${rawHdrs[colVolt].trim()}")
        if (colCurIn >= 0) detList.add("batA=${rawHdrs[colCurIn].trim()}")
        if (colCurMot >= 0) detList.add("phaA=${rawHdrs[colCurMot].trim()}")
        if (colGpsMps >= 0) detList.add("spd(GPS)=${rawHdrs[colGpsMps].trim()}")
        else if (colSpeedMps >= 0) detList.add("spd(m/s)=${rawHdrs[colSpeedMps].trim()}")
        else if (colSpeedKmh >= 0) detList.add("spd=${rawHdrs[colSpeedKmh].trim()}")
        if (colDuty >= 0) detList.add("duty=${rawHdrs[colDuty].trim()}")
        if (colTempMos >= 0) detList.add("mos=${rawHdrs[colTempMos].trim()}")
        if (colTempMot >= 0) detList.add("mot=${rawHdrs[colTempMot].trim()}")

        val parsed = ArrayList<RawSample>(lines.size)
        var maxDutyAbs = 0.0

        // Blank or unreadable cells are NaN here and later filled from the neighbouring real reading;
        // nothing is ever invented (the old parser substituted 72 V, 35/38 °C and 1.6× battery current).
        fun cell(parts: List<String>, col: Int): Double =
            if (col in parts.indices) parseNum(parts[col], Double.NaN) else Double.NaN

        for (i in (headerIdx + 1) until lines.size) {
            val parts = lines[i].split(delim)
            if (parts.size < 2) continue

            val rawTime = if (colTime in parts.indices) parseTimeFlexible(parts[colTime], parsed.size) else parsed.size * 25.0
            val erpm = cell(parts, colErpm)
            val gps = cell(parts, colGpsMps)
            val speedKmh = when {
                colGpsMps >= 0 -> gps * 3.6
                colSpeedMps >= 0 -> cell(parts, colSpeedMps) * 3.6
                colSpeedMph >= 0 -> cell(parts, colSpeedMph) * 1.60934
                colSpeedKmh >= 0 -> cell(parts, colSpeedKmh)
                else -> Double.NaN // no speed channel: derived from ERPM + wheel/gear calibration later, never guessed here
            }

            val duty = abs(cell(parts, colDuty))
            if (!duty.isNaN() && duty > maxDutyAbs) maxDutyAbs = duty

            parsed.add(
                RawSample(
                    t = rawTime,
                    inputVoltage = cell(parts, colVolt),
                    currentIn = cell(parts, colCurIn),
                    currentMotor = cell(parts, colCurMot),
                    speedKmh = abs(speedKmh),
                    erpm = erpm,
                    dutyPct = duty,
                    tempMosfet = cell(parts, colTempMos),
                    tempMotor = cell(parts, colTempMot)
                )
            )
        }

        // Fill gaps with the nearest real reading (hold last value; leading gaps take the first real one).
        // A channel with no readings at all becomes 0 and is reported as unavailable, so the HUD shows "—".
        fun fillGaps(get: (RawSample) -> Double, set: (RawSample, Double) -> Unit): Boolean {
            val first = parsed.firstOrNull { !get(it).isNaN() }?.let(get) ?: run {
                parsed.forEach { set(it, 0.0) }
                return false
            }
            var last = first
            for (r in parsed) {
                val v = get(r)
                if (v.isNaN()) set(r, last) else last = v
            }
            return true
        }
        val gotVolt = fillGaps({ it.inputVoltage }, { r, v -> r.inputVoltage = v })
        val gotCurIn = fillGaps({ it.currentIn }, { r, v -> r.currentIn = v })
        val gotCurMot = fillGaps({ it.currentMotor }, { r, v -> r.currentMotor = v })
        val gotSpeed = fillGaps({ it.speedKmh }, { r, v -> r.speedKmh = v })
        val gotErpm = fillGaps({ it.erpm }, { r, v -> r.erpm = v })
        val gotDuty = fillGaps({ it.dutyPct }, { r, v -> r.dutyPct = v })
        val gotMos = fillGaps({ it.tempMosfet }, { r, v -> r.tempMosfet = v })
        val gotMot = fillGaps({ it.tempMotor }, { r, v -> r.tempMotor = v })

        // VESC Tool's ms_today restarts at midnight: unwrap so a ride through 00:00 stays one continuous timeline.
        if (colTime >= 0 && headers[colTime] == "ms_today") {
            var offset = 0.0
            for (i in 1 until parsed.size) {
                val prev = parsed[i - 1].t
                if (parsed[i].t + offset < prev - 43_200_000.0) offset += 86_400_000.0
                parsed[i].t += offset
            }
        }

        if (parsed.isEmpty()) {
            throw IllegalArgumentException("No valid telemetry rows found.")
        }

        val span = abs(parsed.last().t - parsed.first().t)
        val avgStep = span / max(1, parsed.size - 1)
        val isMs = (colTime >= 0 && headers[colTime].contains("ms")) || avgStep > 1.5 || span > parsed.size * 2
        val isFractionalDuty = maxDutyAbs <= 1.5

        val startRaw = parsed.first().t
        var initialRestV = parsed.first().inputVoltage
        for (i in 0 until min(25, parsed.size)) {
            if (parsed[i].inputVoltage > initialRestV) initialRestV = parsed[i].inputVoltage
        }
        var runningRestV = initialRestV

        for (i in parsed.indices) {
            val delta = parsed[i].t - startRaw
            parsed[i].t = if (span == 0.0) i * 0.033 else if (isMs) delta / 1000.0 else delta
            if (i > 0 && parsed[i].t <= parsed[i - 1].t) {
                parsed[i].t = parsed[i - 1].t + 0.001
            }

            if (abs(parsed[i].currentIn) < 6.0 && parsed[i].inputVoltage > runningRestV - 3.5) {
                runningRestV = runningRestV * 0.82 + parsed[i].inputVoltage * 0.18
            }

            parsed[i].restingVoltage = max(parsed[i].inputVoltage, runningRestV)
            if (isFractionalDuty) parsed[i].dutyPct *= 100.0
            parsed[i].dutyPct = parsed[i].dutyPct.coerceIn(0.0, 100.0)
        }

        val duration = max(0.1, parsed.last().t)
        val rateHz = ((parsed.size / duration) * 10.0).roundToInt() / 10.0

        val availability = ChannelAvailability(
            hasTime = colTime >= 0,
            hasVoltage = gotVolt,
            hasCurrentIn = gotCurIn,
            hasCurrentMotor = gotCurMot,
            hasSpeed = gotSpeed,
            hasErpm = gotErpm,
            hasDuty = gotDuty,
            hasTempMosfet = gotMos,
            hasTempMotor = gotMot
        )

        return ParsedTelemetryLog(
            fileName = fileName,
            delimiter = activeDelimiter,
            detectedHeaders = detList,
            rawSamples = parsed,
            logDuration = duration,
            avgSampleRateHz = rateHz,
            channelAvailability = availability
        )
    }

    fun rebuildInterpolatedTimeline(
        parsedLog: ParsedTelemetryLog,
        config: HudStudioConfig,
        inTime: Double,
        outTime: Double,
        telemetryOffsetSec: Double = 0.0,
        timelineDurationOverrideSec: Double? = null
    ): InterpolatedTelemetryResult {
        val rawSamples = parsedLog.rawSamples
        if (rawSamples.isEmpty()) {
            return InterpolatedTelemetryResult(emptyList(), TelemetrySummaryStats())
        }

        val targetFps = config.targetFps
        val logDuration = parsedLog.logDuration
        val timelineDuration = max(
            logDuration,
            timelineDurationOverrideSec ?: if (telemetryOffsetSec > 0.0) logDuration + telemetryOffsetSec else logDuration
        )
        val total = max(2, floor(timelineDuration * targetFps).toInt() + 1)
        val newFrames = ArrayList<HudFrameData>(total)

        val alpha = if (config.emaSmoothing <= 0.001) {
            1.0
        } else {
            max(0.03, (1.0 - config.emaSmoothing.pow(0.72) * 0.92) * 0.72)
        }
        val packMaxV = config.seriesCells * 4.15
        val packMinV = config.seriesCells * 3.15
        val polePairs = max(1.0, config.motorPoles / 2.0)
        val wheelCircM = (max(50.0, config.wheelDiameterMm) / 1000.0) * Math.PI

        var cursor = 0
        var prev: HudFrameData? = null

        var statMaxSpeed = 0.0
        var statMaxWatts = 0.0
        var statMaxBatAmps = 0.0
        var statMaxMotAmps = 0.0
        var statMaxVolt = 0.0
        var statMinVolt = 9999.0
        var statMaxSag = 0.0
        var runPeakBat = 0.0
        var runPeakMot = 0.0
        var runPeakSpd = 0.0

        for (f in 0 until total) {
            val timelineT = min(timelineDuration, f.toDouble() / targetFps)
            val lookupT = timelineT - telemetryOffsetSec
            val isOutOfRange = lookupT < -0.001 || lookupT > logDuration + 0.001

            val clampedT = lookupT.coerceIn(0.0, logDuration)
            if (cursor > 0 && rawSamples[cursor].t > clampedT) {
                cursor = 0
            }
            while (cursor < rawSamples.size - 2 && rawSamples[cursor + 1].t < clampedT) {
                cursor++
            }

            val s0 = rawSamples[cursor]
            val s1 = rawSamples[min(rawSamples.size - 1, cursor + 1)]
            val span = s1.t - s0.t
            val r = if (span > 1e-6) ((clampedT - s0.t) / span).coerceIn(0.0, 1.0) else 0.0

            val fd = HudFrameData(frame = f, t = timelineT, telemetryOutOfRange = isOutOfRange)

            if (isOutOfRange) {
                // Outside the logged VESC time range: do not invent fake telemetry peaks
                val refV = if (lookupT < 0.0) rawSamples.first().restingVoltage else rawSamples.last().restingVoltage
                fd.inputVoltage = refV
                fd.restingVoltage = refV
                fd.currentIn = 0.0
                fd.currentMotor = 0.0
                fd.speedKmh = 0.0
                fd.erpm = 0
                fd.dutyPct = 0.0
                fd.tempMosfet = if (lookupT < 0.0) rawSamples.first().tempMosfet else rawSamples.last().tempMosfet
                fd.tempMotor = if (lookupT < 0.0) rawSamples.first().tempMotor else rawSamples.last().tempMotor
                prev = null
            } else {
                val rawV = s0.inputVoltage + (s1.inputVoltage - s0.inputVoltage) * r
                val rawRestV = s0.restingVoltage + (s1.restingVoltage - s0.restingVoltage) * r
                val rawCin = s0.currentIn + (s1.currentIn - s0.currentIn) * r
                val rawCmot = s0.currentMotor + (s1.currentMotor - s0.currentMotor) * r
                val rawErpm = s0.erpm + (s1.erpm - s0.erpm) * r
                val rawDuty = s0.dutyPct + (s1.dutyPct - s0.dutyPct) * r
                val rawMos = s0.tempMosfet + (s1.tempMosfet - s0.tempMosfet) * r
                val rawMot = s0.tempMotor + (s1.tempMotor - s0.tempMotor) * r
                var rawSpd = s0.speedKmh + (s1.speedKmh - s0.speedKmh) * r

                if (config.speedOverrideEnabled) {
                    val motorRpm = abs(rawErpm) / polePairs
                    val wheelRpm = motorRpm / max(0.1, config.gearRatio)
                    rawSpd = (wheelRpm * wheelCircM * 60.0) / 1000.0
                }

                val p = prev
                if (p == null) {
                    fd.inputVoltage = rawV
                    fd.restingVoltage = rawRestV
                    fd.currentIn = rawCin
                    fd.currentMotor = rawCmot
                    fd.speedKmh = rawSpd
                    fd.erpm = rawErpm.roundToInt()
                    fd.dutyPct = rawDuty
                    fd.tempMosfet = rawMos
                    fd.tempMotor = rawMot
                } else {
                    fd.inputVoltage = p.inputVoltage + alpha * (rawV - p.inputVoltage)
                    fd.restingVoltage = p.restingVoltage + alpha * (rawRestV - p.restingVoltage)
                    fd.currentIn = p.currentIn + alpha * (rawCin - p.currentIn)
                    fd.currentMotor = p.currentMotor + alpha * (rawCmot - p.currentMotor)
                    fd.speedKmh = p.speedKmh + alpha * (rawSpd - p.speedKmh)
                    fd.erpm = (p.erpm + alpha * (rawErpm - p.erpm)).roundToInt()
                    fd.dutyPct = p.dutyPct + alpha * (rawDuty - p.dutyPct)
                    fd.tempMosfet = p.tempMosfet + alpha * (rawMos - p.tempMosfet)
                    fd.tempMotor = p.tempMotor + alpha * (rawMot - p.tempMotor)
                }
                prev = fd
            }

            fd.watts = fd.inputVoltage * fd.currentIn
            fd.kw = fd.watts / 1000.0
            fd.voltageSag = max(0.0, fd.restingVoltage - fd.inputVoltage)
            fd.cellVoltage = fd.inputVoltage / max(1, config.seriesCells)
            fd.liveBatteryPct = (((fd.inputVoltage - packMinV) / max(1.0, packMaxV - packMinV)) * 100.0).coerceIn(0.0, 100.0)
            fd.restingBatteryPct = (((fd.restingVoltage - packMinV) / max(1.0, packMaxV - packMinV)) * 100.0).coerceIn(fd.liveBatteryPct, 100.0)

            if (!isOutOfRange) {
                if (fd.currentIn > runPeakBat) runPeakBat = fd.currentIn
                if (fd.currentMotor > runPeakMot) runPeakMot = fd.currentMotor
                if (fd.speedKmh > runPeakSpd) runPeakSpd = fd.speedKmh

                if (fd.speedKmh > statMaxSpeed) statMaxSpeed = fd.speedKmh
                if (fd.watts > statMaxWatts) statMaxWatts = fd.watts
                if (fd.currentIn > statMaxBatAmps) statMaxBatAmps = fd.currentIn
                if (fd.currentMotor > statMaxMotAmps) statMaxMotAmps = fd.currentMotor
                if (fd.inputVoltage > statMaxVolt) statMaxVolt = fd.inputVoltage
                if (fd.inputVoltage < statMinVolt) statMinVolt = fd.inputVoltage
                if (fd.voltageSag > statMaxSag) statMaxSag = fd.voltageSag
            }

            fd.peakBatAmpsSoFar = runPeakBat
            fd.peakMotAmpsSoFar = runPeakMot
            fd.peakSpeedSoFar = runPeakSpd

            newFrames.add(fd)
        }

        // Apple-style human fixation pacing (~6.7Hz beat) + Schmitt-trigger deadband hysteresis
        val cadence = when {
            targetFps >= 100 -> 18
            targetFps >= 50 -> 9
            else -> 5
        }
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.24, { it.speedKmh }, { f, v -> f.calmSpeedKmh = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.24, { it.speedKmh * 0.621371 }, { f, v -> f.calmSpeedMph = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.24, { it.currentIn }, { f, v -> f.calmCurrentIn = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.24, { it.currentMotor }, { f, v -> f.calmCurrentMotor = v })
        stabilizeTelemetryChannel(newFrames, cadence, 0.1, 0.24, { it.inputVoltage }, { f, v -> f.calmInputVoltage = v })
        stabilizeTelemetryChannel(newFrames, cadence, 0.1, 0.24, { it.voltageSag }, { f, v -> f.calmVoltageSag = v })
        stabilizeTelemetryChannel(newFrames, cadence, 0.1, 0.24, { it.kw }, { f, v -> f.calmKw = v })
        stabilizeTelemetryChannel(newFrames, cadence, 10.0, 0.24, { it.watts }, { f, v -> f.calmWatts = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.25, { it.tempMosfet }, { f, v -> f.calmTempMosfet = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.25, { it.tempMotor }, { f, v -> f.calmTempMotor = v })
        stabilizeTelemetryChannel(newFrames, cadence, 1.0, 0.24, { it.dutyPct }, { f, v -> f.calmDutyPct = v })

        val syncFrame = findSyncPeakFrame(newFrames, inTime, min(timelineDuration, outTime))

        val stats = TelemetrySummaryStats(
            channelAvailability = parsedLog.channelAvailability,
            activeFileName = parsedLog.fileName,
            activeDelimiter = parsedLog.delimiter,
            detectedHeaderSummary = parsedLog.detectedHeaders,
            rowCount = rawSamples.size,
            frameCount = newFrames.size,
            logDuration = timelineDuration,
            avgSampleRateHz = parsedLog.avgSampleRateHz,
            statMaxSpeed = statMaxSpeed,
            statMaxWatts = statMaxWatts,
            statMaxBatAmps = statMaxBatAmps,
            statMaxMotAmps = statMaxMotAmps,
            statMaxVolt = statMaxVolt,
            statMinVolt = if (statMinVolt > 9000.0) 70.0 else statMinVolt,
            statMaxSag = statMaxSag,
            syncPeakFrameIndex = syncFrame?.frame ?: 0,
            syncPeakTimeSec = syncFrame?.t ?: 0.0,
            syncPeakAmps = syncFrame?.currentIn ?: 0.0
        )

        return InterpolatedTelemetryResult(frames = newFrames, stats = stats)
    }

    fun computeAnalysisReport(
        parsedLog: ParsedTelemetryLog?,
        frames: List<HudFrameData>,
        config: HudStudioConfig
    ): TelemetryAnalysisReport {
        if (parsedLog == null || frames.isEmpty()) {
            return TelemetryAnalysisReport()
        }
        val avail = parsedLog.channelAvailability
        val activeFrames = frames.filter { !it.telemetryOutOfRange }.ifEmpty { frames }
        val useMph = config.speedUnit == "mph"
        val speedFactor = if (useMph) 0.621371 else 1.0

        var maxSpd = -1.0; var maxSpdFrame: HudFrameData? = null
        var sumSpd = 0.0; var movingSumSpd = 0.0; var movingCount = 0
        var maxV = -1.0; var maxVFrame: HudFrameData? = null
        var minV = 1e9; var minVFrame: HudFrameData? = null
        var maxSag = -1.0; var maxSagFrame: HudFrameData? = null
        var maxBat = -1e9; var maxBatFrame: HudFrameData? = null
        var minBat = 1e9
        var maxMot = -1e9; var maxMotFrame: HudFrameData? = null
        var maxWatts = -1e9; var maxWattsFrame: HudFrameData? = null
        var maxErpm = 0; var maxErpmFrame: HudFrameData? = null
        var maxDuty = -1.0; var maxDutyFrame: HudFrameData? = null
        var maxMos = -999.0; var maxMosFrame: HudFrameData? = null
        var maxMotTemp = -999.0; var maxMotTempFrame: HudFrameData? = null

        var sumV = 0.0; var sumBat = 0.0; var sumMot = 0.0; var sumW = 0.0; var sumMos = 0.0; var sumMotT = 0.0

        for (f in activeFrames) {
            val spd = f.speedKmh * speedFactor
            if (spd > maxSpd) { maxSpd = spd; maxSpdFrame = f }
            sumSpd += spd
            if (spd > 1.5) { movingSumSpd += spd; movingCount++ }

            if (f.inputVoltage > maxV) { maxV = f.inputVoltage; maxVFrame = f }
            if (f.inputVoltage < minV) { minV = f.inputVoltage; minVFrame = f }
            if (f.voltageSag > maxSag) { maxSag = f.voltageSag; maxSagFrame = f }

            if (f.currentIn > maxBat) { maxBat = f.currentIn; maxBatFrame = f }
            if (f.currentIn < minBat) minBat = f.currentIn
            if (f.currentMotor > maxMot) { maxMot = f.currentMotor; maxMotFrame = f }
            if (f.watts > maxWatts) { maxWatts = f.watts; maxWattsFrame = f }

            if (abs(f.erpm) > maxErpm) { maxErpm = abs(f.erpm); maxErpmFrame = f }
            if (f.dutyPct > maxDuty) { maxDuty = f.dutyPct; maxDutyFrame = f }
            if (f.tempMosfet > maxMos) { maxMos = f.tempMosfet; maxMosFrame = f }
            if (f.tempMotor > maxMotTemp) { maxMotTemp = f.tempMotor; maxMotTempFrame = f }

            sumV += f.inputVoltage
            sumBat += f.currentIn
            sumMot += f.currentMotor
            sumW += f.watts
            sumMos += f.tempMosfet
            sumMotT += f.tempMotor
        }

        val count = max(1, activeFrames.size).toDouble()
        val avgSpd = sumSpd / count
        val movingAvgSpd = if (movingCount > 0) movingSumSpd / movingCount.toDouble() else 0.0

        val hasSpeedSource = avail.hasSpeed || (config.speedOverrideEnabled && avail.hasErpm) || avail.hasErpm
        val spdProvenance = when {
            config.speedOverrideEnabled && avail.hasErpm -> MetricProvenance.CALCULATED
            avail.hasSpeed -> MetricProvenance.MEASURED
            avail.hasErpm -> MetricProvenance.ESTIMATED
            else -> MetricProvenance.UNAVAILABLE
        }

        // Trip & energy: integrate speed and electrical power over time (frames are evenly spaced, but use
        // real time deltas so gaps and trims stay honest). Regen (negative power) is tracked separately.
        var distKm = 0.0; var whUsed = 0.0; var whRegen = 0.0; var movingSec = 0.0
        for (i in 1 until activeFrames.size) {
            val a = activeFrames[i - 1]; val b = activeFrames[i]
            val dt = (b.t - a.t)
            if (dt <= 0.0 || dt > 2.0) continue
            val v = (a.speedKmh + b.speedKmh) / 2.0
            distKm += v * dt / 3600.0
            if (v > 1.5) movingSec += dt
            val w = (a.watts + b.watts) / 2.0
            if (w >= 0) whUsed += w * dt / 3600.0 else whRegen += -w * dt / 3600.0
        }
        val distShown = distKm * speedFactor
        val distUnit = if (useMph) "mi" else "km"
        val hasPower = avail.hasVoltage && avail.hasCurrentIn
        val netWh = whUsed - whRegen

        val metrics = mutableListOf<AnalysisMetricEntry>()

        metrics.add(
            AnalysisMetricEntry(
                key = "max_speed",
                label = "Maximum Speed",
                formattedValue = if (hasSpeedSource) String.format(Locale.US, "%.1f %s", maxSpd, config.speedUnit) else "N/A",
                provenance = spdProvenance,
                peakTimeSec = if (hasSpeedSource) maxSpdFrame?.t else null,
                peakFrameIndex = if (hasSpeedSource) maxSpdFrame?.frame else null,
                secondaryNote = if (hasSpeedSource && config.speedOverrideEnabled) "Calculated via ERPM & wheel ratio" else if (avail.hasSpeed) "Direct CSV speed channel" else "Derived from ERPM"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "avg_speed",
                label = "Average Speed",
                formattedValue = if (hasSpeedSource) String.format(Locale.US, "%.1f %s", avgSpd, config.speedUnit) else "N/A",
                provenance = if (hasSpeedSource) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                secondaryNote = if (movingCount > 0) String.format(Locale.US, "Moving avg: %.1f %s", movingAvgSpd, config.speedUnit) else ""
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "trip_distance",
                label = "Distance",
                formattedValue = if (hasSpeedSource) String.format(Locale.US, if (distShown < 10) "%.2f %s" else "%.1f %s", distShown, distUnit) else "N/A",
                provenance = if (hasSpeedSource) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                secondaryNote = if (hasSpeedSource) String.format(Locale.US, "Moving for %d:%02d", (movingSec / 60).toInt(), (movingSec % 60).toInt()) else "Needs a speed or ERPM channel"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "energy_used",
                label = "Energy Used",
                formattedValue = if (hasPower) String.format(Locale.US, "%.1f Wh", netWh) else "N/A",
                provenance = if (hasPower) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                secondaryNote = when {
                    !hasPower -> "Needs voltage and battery current"
                    whRegen > 0.05 -> String.format(Locale.US, "%.1f Wh out · %.1f Wh back from regen", whUsed, whRegen)
                    else -> "Battery voltage × current over time"
                }
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "efficiency",
                label = "Efficiency",
                formattedValue = if (hasPower && hasSpeedSource && distShown > 0.05) String.format(Locale.US, "%.1f Wh/%s", netWh / distShown, distUnit) else "N/A",
                provenance = if (hasPower && hasSpeedSource && distShown > 0.05) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                secondaryNote = if (hasPower && hasSpeedSource && distShown > 0.05 && netWh > 0.5)
                    String.format(Locale.US, "At this rate a 1 kWh pack goes ~%.0f %s", 1000.0 / (netWh / distShown), distUnit)
                else "Needs distance and energy"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "peak_power",
                label = "Peak Electrical Power",
                formattedValue = if (avail.hasVoltage && avail.hasCurrentIn) {
                    if (config.powerUnit == "W") String.format(Locale.US, "%.0f W", maxWatts)
                    else String.format(Locale.US, "%.2f kW", maxWatts / 1000.0)
                } else "N/A",
                provenance = if (avail.hasVoltage && avail.hasCurrentIn) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasVoltage && avail.hasCurrentIn) maxWattsFrame?.t else null,
                peakFrameIndex = if (avail.hasVoltage && avail.hasCurrentIn) maxWattsFrame?.frame else null,
                secondaryNote = "Battery Voltage × Battery Current"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "peak_bat_amps",
                label = "Peak Battery Current",
                formattedValue = if (avail.hasCurrentIn) String.format(Locale.US, "%.1f A", maxBat) else "N/A",
                provenance = if (avail.hasCurrentIn) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasCurrentIn) maxBatFrame?.t else null,
                peakFrameIndex = if (avail.hasCurrentIn) maxBatFrame?.frame else null,
                secondaryNote = if (avail.hasCurrentIn && minBat < -1.0) String.format(Locale.US, "Peak regen braking: %.1f A", minBat) else "Battery discharge current"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "peak_mot_amps",
                label = "Peak Motor Phase Current",
                formattedValue = if (avail.hasCurrentMotor) String.format(Locale.US, "%.1f A", maxMot) else "N/A",
                provenance = if (avail.hasCurrentMotor) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasCurrentMotor) maxMotFrame?.t else null,
                peakFrameIndex = if (avail.hasCurrentMotor) maxMotFrame?.frame else null,
                secondaryNote = if (avail.hasCurrentMotor) "Motor winding phase amps" else "Not present in CSV"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_voltage",
                label = "Max Battery Voltage",
                formattedValue = if (avail.hasVoltage) String.format(Locale.US, "%.2f V", maxV) else "N/A",
                provenance = if (avail.hasVoltage) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasVoltage) maxVFrame?.t else null,
                peakFrameIndex = if (avail.hasVoltage) maxVFrame?.frame else null,
                secondaryNote = if (avail.hasVoltage) String.format(Locale.US, "%.2f V/cell (%dS)", maxV / config.seriesCells, config.seriesCells) else ""
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "min_voltage",
                label = "Min Battery Voltage",
                formattedValue = if (avail.hasVoltage) String.format(Locale.US, "%.2f V", minV) else "N/A",
                provenance = if (avail.hasVoltage) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasVoltage) minVFrame?.t else null,
                peakFrameIndex = if (avail.hasVoltage) minVFrame?.frame else null,
                secondaryNote = if (avail.hasVoltage) String.format(Locale.US, "%.2f V/cell (%dS)", minV / config.seriesCells, config.seriesCells) else ""
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_sag",
                label = "Battery Voltage Sag",
                formattedValue = if (avail.hasVoltage) String.format(Locale.US, "-%.2f V", maxSag) else "N/A",
                provenance = if (avail.hasVoltage) MetricProvenance.CALCULATED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasVoltage) maxSagFrame?.t else null,
                peakFrameIndex = if (avail.hasVoltage) maxSagFrame?.frame else null,
                secondaryNote = "Resting pack estimate − Loaded voltage"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_erpm",
                label = "Maximum ERPM",
                formattedValue = if (avail.hasErpm) String.format(Locale.US, "%,d ERPM", maxErpm) else "N/A",
                provenance = if (avail.hasErpm) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasErpm) maxErpmFrame?.t else null,
                peakFrameIndex = if (avail.hasErpm) maxErpmFrame?.frame else null,
                secondaryNote = if (avail.hasErpm) String.format(Locale.US, "%,.0f mech RPM (%dp)", maxErpm / max(1.0, config.motorPoles / 2.0), config.motorPoles) else "Not logged in CSV"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_duty",
                label = "Maximum Duty Cycle",
                formattedValue = if (avail.hasDuty) String.format(Locale.US, "%.1f%%", maxDuty) else "N/A",
                provenance = if (avail.hasDuty) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasDuty) maxDutyFrame?.t else null,
                peakFrameIndex = if (avail.hasDuty) maxDutyFrame?.frame else null,
                secondaryNote = if (avail.hasDuty) "Inverter modulation ceiling" else "Not logged in CSV"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_mos",
                label = "Max MOSFET Temp",
                formattedValue = if (avail.hasTempMosfet) String.format(Locale.US, "%.1f °C", maxMos) else "N/A",
                provenance = if (avail.hasTempMosfet) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasTempMosfet) maxMosFrame?.t else null,
                peakFrameIndex = if (avail.hasTempMosfet) maxMosFrame?.frame else null,
                secondaryNote = if (avail.hasTempMosfet) "Alert threshold: ${config.mosTempWarn.roundToInt()} °C" else "Not logged in CSV"
            )
        )
        metrics.add(
            AnalysisMetricEntry(
                key = "max_mot_temp",
                label = "Max Motor Temp",
                formattedValue = if (avail.hasTempMotor) String.format(Locale.US, "%.1f °C", maxMotTemp) else "N/A",
                provenance = if (avail.hasTempMotor) MetricProvenance.MEASURED else MetricProvenance.UNAVAILABLE,
                peakTimeSec = if (avail.hasTempMotor) maxMotTempFrame?.t else null,
                peakFrameIndex = if (avail.hasTempMotor) maxMotTempFrame?.frame else null,
                secondaryNote = if (avail.hasTempMotor) "Alert threshold: ${config.motTempWarn.roundToInt()} °C" else "Not logged in CSV"
            )
        )

        val averages = buildList {
            if (avail.hasVoltage && avail.hasCurrentIn) {
                add("Avg Power" to if (config.powerUnit == "W") String.format(Locale.US, "%.0f W", sumW / count) else String.format(Locale.US, "%.2f kW", (sumW / count) / 1000.0))
            }
            if (avail.hasCurrentIn) add("Avg Bat Current" to String.format(Locale.US, "%.1f A", sumBat / count))
            if (avail.hasCurrentMotor) add("Avg Phase Current" to String.format(Locale.US, "%.1f A", sumMot / count))
            if (avail.hasVoltage) add("Avg Pack Voltage" to String.format(Locale.US, "%.1f V", sumV / count))
            if (avail.hasTempMosfet) add("Avg MOSFET Temp" to String.format(Locale.US, "%.1f °C", sumMos / count))
            if (avail.hasTempMotor) add("Avg Motor Temp" to String.format(Locale.US, "%.1f °C", sumMotT / count))
        }

        return TelemetryAnalysisReport(
            fileName = parsedLog.fileName,
            durationSec = parsedLog.logDuration,
            sampleCount = parsedLog.rawSamples.size,
            sampleRateHz = parsedLog.avgSampleRateHz,
            metrics = metrics,
            averagesSummary = averages,
            channelAvailability = avail
        )
    }

    fun findSyncPeakFrame(frames: List<HudFrameData>, inTime: Double, outTime: Double): HudFrameData? {
        if (frames.isEmpty()) return null
        var best: HudFrameData? = null
        var bestScore = -1e9
        for (f in frames) {
            if (f.t < inTime || f.t > outTime || f.telemetryOutOfRange) continue
            val score = f.currentIn * 100.0 + f.watts * 0.05 + f.currentMotor * 10.0
            if (score > bestScore) {
                bestScore = score
                best = f
            }
        }
        return best ?: frames.firstOrNull { !it.telemetryOutOfRange } ?: frames.first()
    }

    private fun stabilizeTelemetryChannel(
        list: List<HudFrameData>,
        cadence: Int,
        step: Double,
        deadbandFrac: Double,
        getter: (HudFrameData) -> Double,
        setter: (HudFrameData, Double) -> Unit
    ) {
        if (list.isEmpty()) return
        val threshold = step * (0.5 + deadbandFrac)
        var held = kotlin.math.round(getter(list[0]) / step) * step
        if (abs(held) < step * 0.5) held = 0.0

        var s = 0
        while (s < list.size) {
            val sampleIdx = min(list.size - 1, s + cadence / 2)
            val raw = getter(list[sampleIdx])
            if (abs(raw) < step * 0.20) {
                held = 0.0
            } else if (abs(raw - held) >= threshold) {
                held = kotlin.math.round(raw / step) * step
                if (abs(held) < step * 0.5) held = 0.0
            }
            val end = min(list.size, s + cadence)
            for (k in s until end) {
                setter(list[k], held)
            }
            s += cadence
        }
    }

    private fun findCol(headers: List<String>, aliases: List<String>): Int {
        for (a in aliases) {
            val idx = headers.indexOfFirst { it == a }
            if (idx >= 0) return idx
        }
        for (a in aliases) {
            if (a.length >= 2) {
                val idx = headers.indexOfFirst { it.contains(a) }
                if (idx >= 0) return idx
            }
        }
        return -1
    }

    private fun parseTimeFlexible(s: String?, rowIdx: Int): Double {
        val clean = (s ?: "").trim('"', '\'', ' ').replace(',', '.')
        clean.toDoubleOrNull()?.let { return it }
        return rowIdx * 25.0
    }

    private fun parseNum(s: String?, fallback: Double): Double {
        if (s.isNullOrBlank()) return fallback
        return s.trim('"', '\'', ' ').replace(',', '.').toDoubleOrNull() ?: fallback
    }

    // Additional synthetic demo ride logs for instant testing on mobile & tablet
    fun generateCanyonRegenCsvLines(): List<String> {
        val out = ArrayList<String>(602)
        out.add("ms_today,input_voltage,current_motor,current_in,erpm,duty_cycle,temp_fet,temp_motor,speed_meters_per_sec")
        for (i in 0..600) {
            val tSec = i * 0.04 // 24s @ 25Hz
            val phase = (tSec / 24.0) * Math.PI * 2.0
            val speedMps = (12.0 + 11.5 * sin(phase * 1.3).coerceAtLeast(-0.8)).coerceAtLeast(0.0)
            val batA = when {
                tSec in 3.0..8.5 -> 135.0 * sin(((tSec - 3.0) / 5.5) * Math.PI)
                tSec in 9.5..13.5 -> -54.0 * sin(((tSec - 9.5) / 4.0) * Math.PI) // Hard regenerative braking into hairpin
                tSec in 14.5..20.5 -> 150.0 * sin(((tSec - 14.5) / 6.0) * Math.PI)
                else -> 12.0
            }
            val motA = if (batA >= 0) batA * 1.72 else batA * 2.15
            val restV = 83.6 - (tSec / 24.0) * 1.8
            val vIn = (restV - batA * 0.068).coerceIn(66.0, 84.2)
            val erpm = (speedMps * 3.6 * 285.0).roundToInt()
            val duty = (speedMps / 26.5).coerceIn(0.02, 0.94)
            val tMos = 36.5 + (tSec / 24.0) * 18.0 + (batA.coerceAtLeast(0.0) * 0.04)
            val tMot = 41.0 + (tSec / 24.0) * 24.0
            out.add(
                String.format(
                    Locale.US,
                    "%d,%.2f,%.1f,%.1f,%d,%.3f,%.1f,%.1f,%.2f",
                    (tSec * 1000).roundToInt(), vIn, motA, batA, erpm, duty, tMos, tMot, speedMps
                )
            )
        }
        return out
    }

    /**
     * Advances live playback from the current seeked frame instead of resetting to 0 when
     * carryCursor < 0.0 (initial tick after Play or rate change).
     */
    fun stepPlaybackCursor(
        currentFrameIndex: Int,
        lastFrameIndex: Int,
        targetFps: Int,
        playbackRate: Double,
        inTimeSec: Double,
        outTimeSec: Double,
        dtSeconds: Double,
        carryCursor: Double
    ): Pair<Double, Int> {
        if (lastFrameIndex <= 0) return 0.0 to 0
        val fps = targetFps.coerceAtLeast(1)
        val minF = max(0, floor(inTimeSec * fps).toInt()).coerceAtMost(lastFrameIndex)
        val maxF = min(lastFrameIndex, ceil(outTimeSec * fps).toInt()).coerceAtLeast(minF)
        val stepFrames = dtSeconds * fps * playbackRate

        val baseCursor = if (carryCursor < 0.0) {
            val cur = currentFrameIndex.coerceIn(0, lastFrameIndex).toDouble()
            if (cur in minF.toDouble()..maxF.toDouble()) {
                if (cur >= maxF.toDouble()) minF.toDouble() else cur
            } else if (cur >= lastFrameIndex.toDouble()) {
                minF.toDouble()
            } else {
                cur
            }
        } else {
            carryCursor
        }

        var nextAcc = baseCursor + stepFrames
        val startedInsideTrim = baseCursor in (minF - 0.5)..(maxF + 0.5)
        if (startedInsideTrim) {
            if (nextAcc > maxF || nextAcc < minF) {
                nextAcc = minF.toDouble()
            }
        } else {
            if (nextAcc > lastFrameIndex || nextAcc < 0.0) {
                nextAcc = minF.toDouble()
            }
        }
        val nextIdx = floor(nextAcc).toInt().coerceIn(0, lastFrameIndex)
        return nextAcc to nextIdx
    }
}
