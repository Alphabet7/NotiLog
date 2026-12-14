package com.cobralink.app.decoder

import kotlin.math.PI
import kotlin.math.abs

/**
 * RC drivetrain gearing configuration for estimating peak & average ground speed
 * directly from Cobra 5HV mechanical motor RPM data logs.
 */
data class GearingConfig(
    val pinionTeeth: Int = 18,
    val spurTeeth: Int = 46,
    val diffRatio: Double = 3.31,
    val tireDiameterMm: Double = 170.0
) {
    val finalDriveRatio: Double
        get() = if (pinionTeeth > 0 && spurTeeth > 0 && diffRatio > 0.0) {
            (spurTeeth.toDouble() / pinionTeeth.toDouble()) * diffRatio
        } else {
            1.0
        }

    val isValid: Boolean
        get() = pinionTeeth in 6..80 && spurTeeth in 16..150 && diffRatio in 0.5..12.0 && tireDiameterMm in 30.0..300.0
}

data class SpeedEstimate(
    val finalDriveRatio: Double,
    val peakMotorRpm: Double,
    val peakWheelRpm: Double,
    val peakMph: Double,
    val peakKmh: Double,
    val avgMph: Double,
    val avgKmh: Double
)

enum class DeltaPolarity {
    HIGHER_IS_BETTER,
    LOWER_IS_BETTER,
    NEUTRAL
}

data class RunComparisonRow(
    val label: String,
    val runAValue: String,
    val runBValue: String,
    val deltaText: String,
    val rawDelta: Double,
    val polarity: DeltaPolarity
) {
    val isImproved: Boolean?
        get() = when {
            abs(rawDelta) < 1e-6 -> null
            polarity == DeltaPolarity.NEUTRAL -> null
            polarity == DeltaPolarity.HIGHER_IS_BETTER -> rawDelta > 0.0
            else -> rawDelta < 0.0
        }
}

data class RunComparisonSummary(
    val runAName: String,
    val runBName: String,
    val rows: List<RunComparisonRow>
)

object TelemetryAnalytics {

    private const val KM_PER_MILE = 1.609344

    fun computeVoltageSag(session: ParsedLogSession): Double {
        if (session.points.isEmpty()) return 0.0
        val st = session.stats { it.voltageV }
        return (st.max - st.min).coerceAtLeast(0.0)
    }

    fun computeEnergyWh(session: ParsedLogSession): Double {
        if (session.points.size < 2) return 0.0
        var wh = 0.0
        for (i in 1 until session.points.size) {
            val dt = (session.points[i].timeSec - session.points[i - 1].timeSec).coerceIn(0.0, 5.0)
            wh += session.points[i].powerW * dt / 3600.0
        }
        return wh
    }

    fun estimateSpeed(
        session: ParsedLogSession,
        poleCount: Int,
        gearing: GearingConfig
    ): SpeedEstimate {
        val fdr = gearing.finalDriveRatio.coerceAtLeast(0.01)
        val rStats = session.stats { it.mechanicalRpm(poleCount) }
        val peakWheelRpm = rStats.max / fdr
        val avgWheelRpm = rStats.avg / fdr
        val circumferenceKm = (PI * gearing.tireDiameterMm) / 1_000_000.0
        val peakKmh = peakWheelRpm * circumferenceKm * 60.0
        val avgKmh = avgWheelRpm * circumferenceKm * 60.0
        return SpeedEstimate(
            finalDriveRatio = fdr,
            peakMotorRpm = rStats.max,
            peakWheelRpm = peakWheelRpm,
            peakMph = peakKmh / KM_PER_MILE,
            peakKmh = peakKmh,
            avgMph = avgKmh / KM_PER_MILE,
            avgKmh = avgKmh
        )
    }

    fun compareRuns(
        runA: ParsedLogSession,
        runB: ParsedLogSession,
        poleCount: Int,
        useFahrenheit: Boolean,
        gearing: GearingConfig? = null
    ): RunComparisonSummary {
        val tUnit = if (useFahrenheit) "°F" else "°C"

        val vA = runA.stats { it.voltageV }
        val vB = runB.stats { it.voltageV }
        val sagA = computeVoltageSag(runA)
        val sagB = computeVoltageSag(runB)
        val iA = runA.stats { it.currentA }
        val iB = runB.stats { it.currentA }
        val pA = runA.stats { it.powerW }
        val pB = runB.stats { it.powerW }
        val whA = computeEnergyWh(runA)
        val whB = computeEnergyWh(runB)
        val rA = runA.stats { it.mechanicalRpm(poleCount) }
        val rB = runB.stats { it.mechanicalRpm(poleCount) }
        val eA = runA.stats { if (useFahrenheit) it.escTempF else it.escTempC }
        val eB = runB.stats { if (useFahrenheit) it.escTempF else it.escTempC }
        val mA = runA.stats { if (useFahrenheit) it.motorTempF else it.motorTempC }
        val mB = runB.stats { if (useFahrenheit) it.motorTempF else it.motorTempC }
        val ripA = runA.stats { it.rippleV }
        val ripB = runB.stats { it.rippleV }

        fun fmtDelta(d: Double, pattern: String, suffix: String = ""): String {
            val sign = if (d > 0.0005) "+" else ""
            return "$sign${String.format(java.util.Locale.US, pattern, d)}$suffix"
        }

        val rows = mutableListOf(
            RunComparisonRow(
                label = "Peak Power",
                runAValue = String.format(java.util.Locale.US, "%.0f W", pA.max),
                runBValue = String.format(java.util.Locale.US, "%.0f W", pB.max),
                deltaText = fmtDelta(pB.max - pA.max, "%.0f", " W"),
                rawDelta = pB.max - pA.max,
                polarity = DeltaPolarity.NEUTRAL
            ),
            RunComparisonRow(
                label = "Peak Current",
                runAValue = String.format(java.util.Locale.US, "%.1f A", iA.max),
                runBValue = String.format(java.util.Locale.US, "%.1f A", iB.max),
                deltaText = fmtDelta(iB.max - iA.max, "%.1f", " A"),
                rawDelta = iB.max - iA.max,
                polarity = DeltaPolarity.NEUTRAL
            ),
            RunComparisonRow(
                label = "Voltage Sag",
                runAValue = String.format(java.util.Locale.US, "%.2f V", sagA),
                runBValue = String.format(java.util.Locale.US, "%.2f V", sagB),
                deltaText = fmtDelta(sagB - sagA, "%.2f", " V"),
                rawDelta = sagB - sagA,
                polarity = DeltaPolarity.LOWER_IS_BETTER
            ),
            RunComparisonRow(
                label = "Min Voltage",
                runAValue = String.format(java.util.Locale.US, "%.2f V", vA.min),
                runBValue = String.format(java.util.Locale.US, "%.2f V", vB.min),
                deltaText = fmtDelta(vB.min - vA.min, "%.2f", " V"),
                rawDelta = vB.min - vA.min,
                polarity = DeltaPolarity.HIGHER_IS_BETTER
            ),
            RunComparisonRow(
                label = "Peak RPM (${poleCount}P)",
                runAValue = String.format(java.util.Locale.US, "%,.0f", rA.max),
                runBValue = String.format(java.util.Locale.US, "%,.0f", rB.max),
                deltaText = fmtDelta(rB.max - rA.max, "%,.0f"),
                rawDelta = rB.max - rA.max,
                polarity = DeltaPolarity.HIGHER_IS_BETTER
            ),
            RunComparisonRow(
                label = "Peak ESC Temp",
                runAValue = String.format(java.util.Locale.US, "%.1f%s", eA.max, tUnit),
                runBValue = String.format(java.util.Locale.US, "%.1f%s", eB.max, tUnit),
                deltaText = fmtDelta(eB.max - eA.max, "%.1f", tUnit),
                rawDelta = eB.max - eA.max,
                polarity = DeltaPolarity.LOWER_IS_BETTER
            ),
            RunComparisonRow(
                label = "Max Ripple",
                runAValue = String.format(java.util.Locale.US, "%.2f V", ripA.max),
                runBValue = String.format(java.util.Locale.US, "%.2f V", ripB.max),
                deltaText = fmtDelta(ripB.max - ripA.max, "%.2f", " V"),
                rawDelta = ripB.max - ripA.max,
                polarity = DeltaPolarity.LOWER_IS_BETTER
            ),
            RunComparisonRow(
                label = "Energy Used",
                runAValue = String.format(java.util.Locale.US, "%.2f Wh", whA),
                runBValue = String.format(java.util.Locale.US, "%.2f Wh", whB),
                deltaText = fmtDelta(whB - whA, "%.2f", " Wh"),
                rawDelta = whB - whA,
                polarity = DeltaPolarity.NEUTRAL
            )
        )

        if (mA.max > 0.5 || mB.max > 0.5) {
            rows.add(
                6,
                RunComparisonRow(
                    label = "Peak Motor Temp",
                    runAValue = if (mA.max > 0.5) String.format(java.util.Locale.US, "%.1f%s", mA.max, tUnit) else "N/C",
                    runBValue = if (mB.max > 0.5) String.format(java.util.Locale.US, "%.1f%s", mB.max, tUnit) else "N/C",
                    deltaText = if (mA.max > 0.5 && mB.max > 0.5) fmtDelta(mB.max - mA.max, "%.1f", tUnit) else "—",
                    rawDelta = if (mA.max > 0.5 && mB.max > 0.5) mB.max - mA.max else 0.0,
                    polarity = DeltaPolarity.LOWER_IS_BETTER
                )
            )
        }

        if (gearing != null && gearing.isValid && (rA.max > 100.0 || rB.max > 100.0)) {
            val sA = estimateSpeed(runA, poleCount, gearing)
            val sB = estimateSpeed(runB, poleCount, gearing)
            rows.add(
                5,
                RunComparisonRow(
                    label = "Est. Top Speed",
                    runAValue = String.format(java.util.Locale.US, "%.1f mph", sA.peakMph),
                    runBValue = String.format(java.util.Locale.US, "%.1f mph", sB.peakMph),
                    deltaText = fmtDelta(sB.peakMph - sA.peakMph, "%.1f", " mph"),
                    rawDelta = sB.peakMph - sA.peakMph,
                    polarity = DeltaPolarity.HIGHER_IS_BETTER
                )
            )
        }

        return RunComparisonSummary(
            runAName = runA.name,
            runBName = runB.name,
            rows = rows
        )
    }
}
