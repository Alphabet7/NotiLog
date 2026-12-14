package com.cobralink.app.storage

import com.cobralink.app.decoder.GearingConfig
import com.cobralink.app.decoder.ParsedLogSession
import com.cobralink.app.decoder.TelemetryAnalytics
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
data class LogCustomMeta(
    val customName: String = "",
    val tag: String = ""
)

@Serializable
data class LogMetadataIndex(
    val entries: Map<String, LogCustomMeta> = emptyMap()
)

object LogMetadataStore {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val META_FILE = "logs_meta.json"

    fun load(logsDir: File): Map<String, LogCustomMeta> {
        val file = File(logsDir, META_FILE)
        if (!file.exists()) return emptyMap()
        return try {
            json.decodeFromString(LogMetadataIndex.serializer(), file.readText()).entries
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveEntry(logsDir: File, fileName: String, customName: String, tag: String): Map<String, LogCustomMeta> {
        logsDir.mkdirs()
        val current = load(logsDir).toMutableMap()
        val cleanName = customName.trim()
        val cleanTag = tag.trim()
        if (cleanName.isEmpty() && cleanTag.isEmpty()) {
            current.remove(fileName)
        } else {
            current[fileName] = LogCustomMeta(customName = cleanName, tag = cleanTag)
        }
        File(logsDir, META_FILE).writeText(
            json.encodeToString(LogMetadataIndex.serializer(), LogMetadataIndex(current))
        )
        return current
    }

    fun removeEntry(logsDir: File, fileName: String) {
        val current = load(logsDir).toMutableMap()
        if (current.remove(fileName) != null) {
            File(logsDir, META_FILE).writeText(
                json.encodeToString(LogMetadataIndex.serializer(), LogMetadataIndex(current))
            )
        }
    }

    fun formatRunSummaryCard(
        session: ParsedLogSession,
        poleCount: Int,
        useFahrenheit: Boolean,
        gearing: GearingConfig?,
        tag: String = ""
    ): String {
        val vStats = session.stats { it.voltageV }
        val iStats = session.stats { it.currentA }
        val pStats = session.stats { it.powerW }
        val rStats = session.stats { it.mechanicalRpm(poleCount) }
        val eStats = session.stats { if (useFahrenheit) it.escTempF else it.escTempC }
        val mStats = session.stats { if (useFahrenheit) it.motorTempF else it.motorTempC }
        val ripStats = session.stats { it.rippleV }
        val becStats = session.stats { it.becVoltageV }
        val sag = TelemetryAnalytics.computeVoltageSag(session)
        val wh = TelemetryAnalytics.computeEnergyWh(session)
        val tUnit = if (useFahrenheit) "°F" else "°C"
        val motorConnected = session.stats { it.motorTempC }.max > 0.5

        return buildString {
            appendLine("🐍 COBRALINK RUN SUMMARY")
            appendLine("━━━━━━━━━━━━━━━━━━━━━━")
            appendLine("Run:      ${session.name}${if (tag.isNotBlank()) " [$tag]" else ""}")
            appendLine(String.format(Locale.US, "Duration: %.1fs · %d pts @ %.0fHz", session.durationSec, session.points.size, session.sampleRateHz))
            if (gearing != null && gearing.isValid && rStats.max > 100.0) {
                val est = TelemetryAnalytics.estimateSpeed(session, poleCount, gearing)
                appendLine(
                    String.format(
                        Locale.US,
                        "Speed:    %.1f mph (%.1f km/h) · %dT/%dT FDR %.2f",
                        est.peakMph, est.peakKmh, gearing.pinionTeeth, gearing.spurTeeth, est.finalDriveRatio
                    )
                )
            }
            appendLine(String.format(Locale.US, "Power:    %.0f W peak · %.0f W avg · %.2f Wh", pStats.max, pStats.avg, wh))
            appendLine(String.format(Locale.US, "Current:  %.1f A peak · %.1f A avg · %.0f mAh", iStats.max, iStats.avg, session.totalMah))
            appendLine(String.format(Locale.US, "Voltage:  %.2f V avg · %.2f V min (Sag %.2f V)", vStats.avg, vStats.min, sag))
            appendLine(String.format(Locale.US, "RPM (%dP): %,.0f peak · %,.0f avg", poleCount, rStats.max, rStats.avg))
            appendLine(String.format(Locale.US, "ESC Temp: %.1f%s peak (avg %.1f%s)", eStats.max, tUnit, eStats.avg, tUnit))
            if (motorConnected) {
                appendLine(String.format(Locale.US, "Motor:    %.1f%s peak (avg %.1f%s)", mStats.max, tUnit, mStats.avg, tUnit))
            }
            appendLine(String.format(Locale.US, "Ripple:   %.2f V max · BEC %.2f V avg", ripStats.max, becStats.avg))
        }.trimEnd()
    }
}
