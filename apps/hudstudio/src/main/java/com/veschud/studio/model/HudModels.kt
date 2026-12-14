package com.veschud.studio.model

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

data class RawSample(
    var t: Double = 0.0,
    var inputVoltage: Double = 72.0,
    var restingVoltage: Double = 72.0,
    var currentIn: Double = 0.0,
    var currentMotor: Double = 0.0,
    var speedKmh: Double = 0.0,
    var erpm: Double = 0.0,
    var dutyPct: Double = 0.0,
    var tempMosfet: Double = 35.0,
    var tempMotor: Double = 38.0
)

data class HudFrameData(
    val frame: Int = 0,
    val t: Double = 0.0,
    var inputVoltage: Double = 72.0,
    var restingVoltage: Double = 72.0,
    var voltageSag: Double = 0.0,
    var cellVoltage: Double = 3.6,
    var liveBatteryPct: Double = 50.0,
    var restingBatteryPct: Double = 50.0,
    var currentIn: Double = 0.0,
    var currentMotor: Double = 0.0,
    var peakBatAmpsSoFar: Double = 0.0,
    var peakMotAmpsSoFar: Double = 0.0,
    var peakSpeedSoFar: Double = 0.0,
    var watts: Double = 0.0,
    var kw: Double = 0.0,
    var speedKmh: Double = 0.0,
    var erpm: Int = 0,
    var dutyPct: Double = 0.0,
    var tempMosfet: Double = 35.0,
    var tempMotor: Double = 38.0,

    // Apple telemetry-paced channels (~6.7Hz unified beat + Schmitt-trigger deadband hysteresis)
    var calmSpeedKmh: Double = 0.0,
    var calmSpeedMph: Double = 0.0,
    var calmCurrentIn: Double = 0.0,
    var calmCurrentMotor: Double = 0.0,
    var calmInputVoltage: Double = 72.0,
    var calmVoltageSag: Double = 0.0,
    var calmKw: Double = 0.0,
    var calmWatts: Double = 0.0,
    var calmTempMosfet: Double = 35.0,
    var calmTempMotor: Double = 38.0,
    var calmDutyPct: Double = 0.0,
    var telemetryOutOfRange: Boolean = false
)

data class HudTheme(
    val name: String,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val peakArgb: Int,
    val goodArgb: Int,
    val warnArgb: Int,
    val cardTintArgb: Int
) {
    val primaryColor: Color get() = Color(primaryArgb)
    val secondaryColor: Color get() = Color(secondaryArgb)
    val peakColor: Color get() = Color(peakArgb)
    val goodColor: Color get() = Color(goodArgb)
    val warnColor: Color get() = Color(warnArgb)
    val cardTintColor: Color get() = Color(cardTintArgb)
}

object BuiltInThemes {
    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    val list: List<HudTheme> = listOf(
        HudTheme(
            name = "Showtime Purple & Gold",
            primaryArgb = rgb(214, 62, 232),     // Magenta-Purple (Speed / BAT / Power)
            secondaryArgb = rgb(253, 185, 39),   // Championship Lakers Gold (Phase / Torque)
            peakArgb = rgb(244, 63, 94),         // Hot Coral Red (Thermal / Overload Tip)
            goodArgb = rgb(34, 211, 154),        // Crisp Regen Emerald
            warnArgb = rgb(253, 185, 39),        // Lakers Gold Sag Warning
            cardTintArgb = rgb(16, 12, 24)       // Deep Royal Obsidian Smoked Glass
        ),
        HudTheme(
            name = "Porsche GT Slate",
            primaryArgb = rgb(56, 189, 248),     // Ice Telemetry Blue
            secondaryArgb = rgb(245, 158, 11),   // Warm Amber (Phase Torque)
            peakArgb = rgb(239, 68, 68),
            goodArgb = rgb(16, 185, 129),
            warnArgb = rgb(245, 158, 11),
            cardTintArgb = rgb(12, 14, 19)
        ),
        HudTheme(
            name = "Editorial Monochrome",
            primaryArgb = rgb(244, 246, 250),    // Pure White
            secondaryArgb = rgb(249, 115, 22),   // Signal Orange (Phase)
            peakArgb = rgb(239, 68, 68),
            goodArgb = rgb(34, 197, 94),
            warnArgb = rgb(249, 115, 22),
            cardTintArgb = rgb(10, 11, 14)
        ),
        HudTheme(
            name = "MotoGP Carbon",
            primaryArgb = rgb(14, 165, 233),     // Sky Blue
            secondaryArgb = rgb(239, 68, 68),    // Racing Red
            peakArgb = rgb(250, 204, 21),        // Gold Peak
            goodArgb = rgb(16, 185, 129),
            warnArgb = rgb(250, 204, 21),
            cardTintArgb = rgb(14, 14, 16)
        ),
        HudTheme(
            name = "Polestar Nordic",
            primaryArgb = rgb(250, 204, 21),     // Polestar Gold
            secondaryArgb = rgb(96, 165, 250),   // Glacier Blue
            peakArgb = rgb(244, 63, 94),
            goodArgb = rgb(52, 211, 153),
            warnArgb = rgb(250, 204, 21),
            cardTintArgb = rgb(15, 17, 21)
        ),
        HudTheme(
            name = "Stealth Trail",
            primaryArgb = rgb(226, 232, 240),    // Matte Silver
            secondaryArgb = rgb(52, 211, 153),   // Trail Mint
            peakArgb = rgb(251, 146, 60),
            goodArgb = rgb(52, 211, 153),
            warnArgb = rgb(251, 146, 60),
            cardTintArgb = rgb(11, 13, 15)
        )
    )
}

enum class AppThemeMode(val label: String) {
    DARK("Dark Mode (Showtime Signature)"),
    LIGHT("Light Mode (Editorial Daylight)"),
    SYSTEM("Follow System Appearance")
}

enum class ExportFormat(
    val id: String,
    val label: String,
    val ext: String,
    val mimeType: String,
    val isVideo: Boolean,
    val supportsTrueAlpha: Boolean
) {
    MP4_HEVC("hevc_hw", "MP4 Video — Hardware H.265 (HEVC)", "mp4", "video/mp4", true, false),
    MP4_H264("h264_hw", "MP4 Video — Hardware H.264 (AVC)", "mp4", "video/mp4", true, false),
    PNG_ALPHA("png_alpha", "PNG Frame — 32-bit Lossless RGBA Alpha", "png", "image/png", false, true),
    WEBP_ALPHA("webp_alpha", "WebP Frame — Lossless / Lossy Alpha", "webp", "image/webp", false, true),
    JPEG_FAST("jpeg_fast", "JPEG Frame — High-Speed Keyed Image", "jpg", "image/jpeg", false, false),
    SVG_VECTOR("svg_vector", "SVG Vector — Infinite Resolution HUD", "svg", "image/svg+xml", false, true),
    PDF_SHEET("pdf_sheet", "PDF Document — HUD + Telemetry Spec Sheet", "pdf", "application/pdf", false, false);

    val shortBadge: String
        get() = when (this) {
            MP4_HEVC -> "MP4 (HEVC)"
            MP4_H264 -> "MP4 (H.264)"
            PNG_ALPHA -> "PNG Alpha"
            WEBP_ALPHA -> "WebP Alpha"
            JPEG_FAST -> "JPEG Fast"
            SVG_VECTOR -> "SVG Vector"
            PDF_SHEET -> "PDF Sheet"
        }

    companion object {
        fun fromId(id: String): ExportFormat = entries.firstOrNull { it.id == id } ?: MP4_HEVC
    }
}

data class ExportPreset(
    val id: String,
    val name: String,
    val description: String,
    val exportScope: String,
    val panelResMode: String,
    val formatId: String,
    val exportBgMode: String,
    val fullCanvasW: Int,
    val fullCanvasH: Int,
    val qualityPct: Int,
    val lossless: Boolean,
    val antiAliasingLevel: Int,
    val sharpnessPct: Int,
    val videoBitrateMbps: Int,
    val isBuiltIn: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("description", description)
        put("exportScope", exportScope)
        put("panelResMode", panelResMode)
        put("formatId", formatId)
        put("exportBgMode", exportBgMode)
        put("fullCanvasW", fullCanvasW)
        put("fullCanvasH", fullCanvasH)
        put("qualityPct", qualityPct)
        put("lossless", lossless)
        put("antiAliasingLevel", antiAliasingLevel)
        put("sharpnessPct", sharpnessPct)
        put("videoBitrateMbps", videoBitrateMbps)
        put("isBuiltIn", isBuiltIn)
    }

    companion object {
        fun normalizeExportBgMode(raw: String): String =
            if (raw == "green") "green" else "none"

        fun fromJson(obj: JSONObject): ExportPreset = ExportPreset(
            id = obj.optString("id", "custom_${System.currentTimeMillis()}"),
            name = obj.optString("name", "Custom Preset"),
            description = obj.optString("description", "User saved preset"),
            exportScope = obj.optString("exportScope", "panel_only"),
            panelResMode = obj.optString("panelResMode", "1080p"),
            formatId = obj.optString("formatId", ExportFormat.MP4_HEVC.id),
            exportBgMode = normalizeExportBgMode(obj.optString("exportBgMode", "none")),
            fullCanvasW = obj.optInt("fullCanvasW", 1920),
            fullCanvasH = obj.optInt("fullCanvasH", 1080),
            qualityPct = obj.optInt("qualityPct", 95),
            lossless = obj.optBoolean("lossless", true),
            antiAliasingLevel = obj.optInt("antiAliasingLevel", 2),
            sharpnessPct = obj.optInt("sharpnessPct", 25),
            videoBitrateMbps = obj.optInt("videoBitrateMbps", 24),
            isBuiltIn = obj.optBoolean("isBuiltIn", false)
        )

        val builtInPresets = listOf(
            ExportPreset(
                id = "high_quality",
                name = "1080p HEVC Panel",
                description = "Vector-scaled >=1080p tight panel crop in H.265 MP4 at 24 Mbps.",
                exportScope = "panel_only",
                panelResMode = "1080p",
                formatId = ExportFormat.MP4_HEVC.id,
                exportBgMode = "none",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 94,
                lossless = false,
                antiAliasingLevel = 2,
                sharpnessPct = 25,
                videoBitrateMbps = 24
            ),
            ExportPreset(
                id = "maximum_quality",
                name = "1080p Pro Bitrate HEVC",
                description = "Maximum-bitrate 48 Mbps >=1080p tight panel crop in H.265 MP4.",
                exportScope = "panel_only",
                panelResMode = "1080p",
                formatId = ExportFormat.MP4_HEVC.id,
                exportBgMode = "none",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 100,
                lossless = true,
                antiAliasingLevel = 2,
                sharpnessPct = 35,
                videoBitrateMbps = 48
            ),
            ExportPreset(
                id = "standard_quality",
                name = "HD 2x H.264 Fast",
                description = "Fast 2x HD panel crop in universal H.264 MP4 at 14 Mbps.",
                exportScope = "panel_only",
                panelResMode = "2x",
                formatId = ExportFormat.MP4_H264.id,
                exportBgMode = "none",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 85,
                lossless = false,
                antiAliasingLevel = 1,
                sharpnessPct = 15,
                videoBitrateMbps = 14
            ),
            ExportPreset(
                id = "davinci_alpha_png",
                name = "Alpha PNG Overlay",
                description = "True 0% transparent 32-bit RGBA PNG at >=1080p vector scale.",
                exportScope = "panel_only",
                panelResMode = "1080p",
                formatId = ExportFormat.PNG_ALPHA.id,
                exportBgMode = "none",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 100,
                lossless = true,
                antiAliasingLevel = 2,
                sharpnessPct = 30,
                videoBitrateMbps = 24
            ),
            ExportPreset(
                id = "green_screen_hevc",
                name = "Green Screen HEVC",
                description = "Pure #00FF00 chroma green key 1080p HEVC panel clip.",
                exportScope = "panel_only",
                panelResMode = "1080p",
                formatId = ExportFormat.MP4_HEVC.id,
                exportBgMode = "green",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 95,
                lossless = false,
                antiAliasingLevel = 2,
                sharpnessPct = 25,
                videoBitrateMbps = 24
            ),
            ExportPreset(
                id = "web_optimized",
                name = "Web Lossless WebP",
                description = "Lightweight transparent WebP panel crop for instant sharing.",
                exportScope = "panel_only",
                panelResMode = "2x",
                formatId = ExportFormat.WEBP_ALPHA.id,
                exportBgMode = "none",
                fullCanvasW = 1920,
                fullCanvasH = 1080,
                qualityPct = 88,
                lossless = false,
                antiAliasingLevel = 1,
                sharpnessPct = 20,
                videoBitrateMbps = 10
            )
        )
    }
}

enum class ExportJobStatus(val label: String) {
    PENDING("Pending"),
    RENDERING("Rendering"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class ExportHistoryStatus(val label: String) {
    VERIFIED("Ready"),
    MISSING("Moved / Deleted"),
    FAILED("Failed")
}

data class ExportedFileItem(
    val id: String = "",
    val path: String,
    val name: String,
    val formatLabel: String,
    val codecLabel: String = formatLabel,
    val dimensions: String,
    val fps: Int = 60,
    val durationSec: Double = 0.0,
    val sizeBytes: Long,
    val timestampMs: Long,
    val mimeType: String,
    val status: ExportHistoryStatus = ExportHistoryStatus.VERIFIED,
    val isFileMissing: Boolean = false,
    val errorMessage: String? = null,
    val mediaStoreUri: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("path", path)
        put("name", name)
        put("formatLabel", formatLabel)
        put("codecLabel", codecLabel)
        put("dimensions", dimensions)
        put("fps", fps)
        put("durationSec", durationSec)
        put("sizeBytes", sizeBytes)
        put("timestampMs", timestampMs)
        put("mimeType", mimeType)
        put("status", status.name)
        put("isFileMissing", isFileMissing)
        if (errorMessage != null) put("errorMessage", errorMessage)
        if (mediaStoreUri != null) put("mediaStoreUri", mediaStoreUri)
    }

    companion object {
        fun fromJson(o: JSONObject): ExportedFileItem {
            val stStr = o.optString("status", ExportHistoryStatus.VERIFIED.name)
            val st = ExportHistoryStatus.entries.firstOrNull { it.name == stStr } ?: ExportHistoryStatus.VERIFIED
            return ExportedFileItem(
                id = o.optString("id", o.optString("path")),
                path = o.optString("path", ""),
                name = o.optString("name", "VESC_HUD_Export"),
                formatLabel = o.optString("formatLabel", "MP4"),
                codecLabel = o.optString("codecLabel", o.optString("formatLabel", "MP4")),
                dimensions = o.optString("dimensions", "Custom"),
                fps = o.optInt("fps", 60),
                durationSec = o.optDouble("durationSec", 0.0),
                sizeBytes = o.optLong("sizeBytes", 0L),
                timestampMs = o.optLong("timestampMs", 0L),
                mimeType = o.optString("mimeType", "video/mp4"),
                status = st,
                isFileMissing = o.optBoolean("isFileMissing", false),
                errorMessage = if (o.has("errorMessage")) o.optString("errorMessage") else null,
                mediaStoreUri = o.optString("mediaStoreUri", "").takeIf { it.isNotBlank() }
            )
        }
    }
}

data class ExportJob(
    val id: String,
    val title: String,
    val subtitle: String,
    val csvFileName: String,
    val quick2SecSample: Boolean,
    val inTime: Double,
    val outTime: Double,
    val estimatedBytes: Long,
    val configSnapshot: HudStudioConfig,
    val status: ExportJobStatus = ExportJobStatus.PENDING,
    val createdAtMs: Long = System.currentTimeMillis(),
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val progressPct: Int = 0,
    val framesDone: Int = 0,
    val totalFrames: Int = 0,
    val currentFps: Double = 0.0,
    val etaSec: Double = 0.0,
    val errorMessage: String? = null,
    val outputFile: ExportedFileItem? = null
)

data class ChannelAvailability(
    val hasTime: Boolean = false,
    val hasVoltage: Boolean = false,
    val hasCurrentIn: Boolean = false,
    val hasCurrentMotor: Boolean = false,
    val hasSpeed: Boolean = false,
    val hasErpm: Boolean = false,
    val hasDuty: Boolean = false,
    val hasTempMosfet: Boolean = false,
    val hasTempMotor: Boolean = false
)

enum class MetricProvenance(val badgeText: String) {
    MEASURED("MEASURED"),
    CALCULATED("CALCULATED"),
    ESTIMATED("ESTIMATED"),
    UNAVAILABLE("N/A")
}

data class AnalysisMetricEntry(
    val key: String,
    val label: String,
    val formattedValue: String,
    val provenance: MetricProvenance,
    val peakTimeSec: Double? = null,
    val peakFrameIndex: Int? = null,
    val secondaryNote: String = ""
)

data class TelemetryAnalysisReport(
    val fileName: String = "",
    val durationSec: Double = 0.0,
    val sampleCount: Int = 0,
    val sampleRateHz: Double = 0.0,
    val metrics: List<AnalysisMetricEntry> = emptyList(),
    val averagesSummary: List<Pair<String, String>> = emptyList(),
    val channelAvailability: ChannelAvailability = ChannelAvailability()
)

data class ReferenceVideoInfo(
    val uriString: String = "",
    val displayName: String = "",
    val durationSec: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val isAccessible: Boolean = false,
    val statusNote: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("uriString", uriString)
        put("displayName", displayName)
        put("durationSec", durationSec)
        put("width", width)
        put("height", height)
        put("fps", fps)
    }

    companion object {
        fun fromJson(o: JSONObject?): ReferenceVideoInfo? {
            if (o == null) return null
            val uri = o.optString("uriString", "")
            if (uri.isBlank()) return null
            return ReferenceVideoInfo(
                uriString = uri,
                displayName = o.optString("displayName", "Linked Video"),
                durationSec = o.optDouble("durationSec", 0.0),
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                fps = o.optInt("fps", 0),
                isAccessible = false,
                statusNote = ""
            )
        }
    }
}

data class SavedProjectState(
    val schemaVersion: Int = 1,
    val projectId: String = "default_project",
    val lastSavedMs: Long = System.currentTimeMillis(),
    val csvSourceType: String = "asset_72v", // asset_72v | demo_84v | saf_uri | cached_file
    val csvUriString: String? = null,
    val csvDisplayName: String = "vesc_72v_pull_test.csv",
    val hasCachedCsvCopy: Boolean = false,
    val videoInfo: ReferenceVideoInfo? = null,
    val telemetrySyncOffsetSec: Double = 0.0,
    val inTime: Double = 0.0,
    val outTime: Double = 30.0,
    val currentFrameIndex: Int = 0,
    val config: HudStudioConfig = HudStudioConfig()
) {
    fun toJson(): String = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("projectId", projectId)
        put("lastSavedMs", lastSavedMs)
        put("csvSourceType", csvSourceType)
        if (csvUriString != null) put("csvUriString", csvUriString)
        put("csvDisplayName", csvDisplayName)
        put("hasCachedCsvCopy", hasCachedCsvCopy)
        if (videoInfo != null) put("videoInfo", videoInfo.toJson())
        put("telemetrySyncOffsetSec", telemetrySyncOffsetSec)
        put("inTime", inTime)
        put("outTime", outTime)
        put("currentFrameIndex", currentFrameIndex)
        put("config", JSONObject(config.toJson()))
    }.toString()

    companion object {
        fun fromJson(raw: String?): SavedProjectState? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                val cfgObj = o.optJSONObject("config")
                SavedProjectState(
                    schemaVersion = o.optInt("schemaVersion", 1),
                    projectId = o.optString("projectId", "default_project"),
                    lastSavedMs = o.optLong("lastSavedMs", System.currentTimeMillis()),
                    csvSourceType = o.optString("csvSourceType", "asset_72v"),
                    csvUriString = if (o.has("csvUriString")) o.optString("csvUriString") else null,
                    csvDisplayName = o.optString("csvDisplayName", "vesc_72v_pull_test.csv"),
                    hasCachedCsvCopy = o.optBoolean("hasCachedCsvCopy", false),
                    videoInfo = ReferenceVideoInfo.fromJson(o.optJSONObject("videoInfo")),
                    telemetrySyncOffsetSec = o.optDouble("telemetrySyncOffsetSec", 0.0).coerceIn(-3600.0, 3600.0),
                    inTime = o.optDouble("inTime", 0.0).coerceAtLeast(0.0),
                    outTime = o.optDouble("outTime", 30.0).coerceAtLeast(0.2),
                    currentFrameIndex = o.optInt("currentFrameIndex", 0).coerceAtLeast(0),
                    config = HudStudioConfig.fromJson(cfgObj?.toString())
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class StorageCheckResult(
    val estimatedBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val requiredWithHeadroomBytes: Long = 0L,
    val isLowStorageWarning: Boolean = false,
    val isCriticallyInsufficient: Boolean = false,
    val summaryText: String = ""
)

data class QuickPreviewResult(
    val isVideoPreview: Boolean = false,
    val filePath: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val renderTimeMs: Long = 0L,
    val timestampSec: Double = 0.0,
    val isGreenScreen: Boolean = false,
    val hasTrueAlpha: Boolean = false,
    val resolutionNote: String = ""
)

data class TelemetrySummaryStats(
    val activeFileName: String = "vesc_72v_pull_test.csv",
    val activeDelimiter: String = ";",
    val detectedHeaderSummary: List<String> = emptyList(),
    val rowCount: Int = 0,
    val frameCount: Int = 0,
    val logDuration: Double = 30.0,
    val avgSampleRateHz: Double = 29.6,
    val statMaxSpeed: Double = 52.0,
    val statMaxWatts: Double = 8600.0,
    val statMaxBatAmps: Double = 120.0,
    val statMaxMotAmps: Double = 202.0,
    val statMaxVolt: Double = 82.0,
    val statMinVolt: Double = 72.0,
    val statMaxSag: Double = 9.5,
    val syncPeakFrameIndex: Int = 0,
    val syncPeakTimeSec: Double = 6.8,
    val syncPeakAmps: Double = 120.0,
    /** Which channels the loaded log really has; the HUD shows "—" for the rest instead of made-up numbers. */
    val channelAvailability: ChannelAvailability = ChannelAvailability(
        hasTime = true, hasVoltage = true, hasCurrentIn = true, hasCurrentMotor = true, hasSpeed = true,
        hasErpm = true, hasDuty = true, hasTempMosfet = true, hasTempMotor = true
    )
)

object StudioCredits {
    const val CREATOR_NAME = "Prabhjot Lidhar"
    const val CREATOR_DISPLAY_BADGE = "\uD83C\uDDE8\uD83C\uDDE6  Prabhjot Lidhar  \u262C"
    const val DONATE_PAYPAL_URL = "https://www.paypal.com/qrcodes/p2pqrc/A7C5GN5LSV256"
}

data class HudStudioConfig(
    val configVersion: Int = 5,

    // 1. Visual & Customizability (1:1 with Desktop)
    val currentLayout: String = "corner_pod",          // corner_pod | bottom_bar | side_pillar | minimal_float
    val selectedThemeIndex: Int = 0,
    val customAccentArgb: Int? = null,
    val customSecondaryArgb: Int? = null,
    val fontStyleIndex: Int = 0,                       // 0 = Motorsport DIN | 1 = Swiss Sans | 2 = Technical Mono
    val panelOpacityPct: Int = 44,                     // 0% to 95%
    val cornerRadiusPx: Int = 16,                      // 0px to 28px
    val haloStrengthPct: Int = 80,                     // 0% to 100%
    val useSmoothBars: Boolean = true,                 // true = Smooth Editorial Pill, false = Segmented Ticks
    val animateNumbers: Boolean = true,                // Apple Telemetry Pacing (~7Hz Tabular Anti-Flicker)
    val showVoltageSag: Boolean = true,
    val showTempsDuty: Boolean = true,
    val showPeakHold: Boolean = true,
    val showErpm: Boolean = false,
    val showSyncBadge: Boolean = false,
    val speedUnit: String = "km/h",                    // km/h | mph
    val powerUnit: String = "W",                       // W | kW

    // 2. Preview Stage Config (Default: Zoomed Panel Crop with No Background)
    val previewBackdrop: String = "none",              // none | green
    val podAnchor: String = "bottom-left",             // bottom-left | bottom-right | top-left | top-right | left-pillar | right-pillar
    val hudScaleOnCanvasPct: Int = 18,                 // 10% to 42%
    val previewPanelOnly: Boolean = true,

    // 3. Physics & Calibration Config (1:1 with Desktop)
    val targetFps: Int = 60,                           // 60 | 30 | 120
    val emaSmoothing: Double = 0.42,                   // 0.0 to 0.85
    val seriesCells: Int = 20,                         // 4 to 36
    val speedOverrideEnabled: Boolean = false,
    val wheelDiameterMm: Double = 280.0,
    val gearRatio: Double = 1.0,
    val motorPoles: Int = 30,
    val mosTempWarn: Double = 60.0,
    val motTempWarn: Double = 70.0,
    val dutyWarn: Double = 90.0,
    val manualScaleMaxSpeed: Int = 0,
    val manualScaleMaxBat: Int = 0,
    val manualScaleMaxPhase: Int = 0,

    // 4. Advanced Export Config (Only None or Green Screen background)
    val exportScope: String = "panel_only",            // panel_only | full_frame
    val panelResMode: String = "1080p",                // 1080p | 2x | native | custom
    val exportFormatId: String = ExportFormat.MP4_HEVC.id,
    val exportBgMode: String = "none",                 // none (Alpha on PNG/WebP/SVG, Black key on MP4/JPEG) | green (#00FF00)
    // MP4 can't carry transparency, so video exports also write a matching "_MATTE" video (white = HUD,
    // black = clear). In DaVinci Resolve/Premiere use it as the overlay's alpha/luma matte: no green fringes.
    val exportAlphaMatte: Boolean = true,
    val customExportBgArgb: Int = (0xFF shl 24) or (0 shl 16) or (255 shl 8) or 0,
    val fullCanvasW: Int = 1920,
    val fullCanvasH: Int = 1080,
    val customExportW: Int = 2160,
    val customExportH: Int = 1080,
    val lockAspectRatio: Boolean = true,
    val customScaleFactor: Float = 1.0f,
    val exportQualityPct: Int = 95,
    val exportLossless: Boolean = true,
    val antiAliasingLevel: Int = 2,                    // 0 = Fast, 1 = Standard AA, 2 = Ultra Subpixel AA
    val sharpnessPct: Int = 25,                        // 0% to 100%
    val colorProfile: String = "sRGB IEC61966-2.1",    // sRGB IEC61966-2.1 | Display P3 Wide Gamut
    val colorDepthBits: Int = 8,                       // 8-bit | 10-bit HDR Ready
    val videoBitrateMbps: Int = 24,                    // 4 to 60 Mbps
    val fileNamingPrefix: String = "VESC_HUD",
    val autoShareAfterExport: Boolean = false,
    val selectedPresetId: String = "high_quality",
    val customPresets: List<ExportPreset> = emptyList(),

    // 5. App Appearance, Performance & General Settings (Requirements 16, 17, 19)
    val advancedMode: Boolean = false,                  // Simple clean UI by default; Pro Mode reveals deep telemetry & encoder controls
    val appThemeMode: AppThemeMode = AppThemeMode.DARK, // Launches in DARK mode by default!
    val useDynamicColor: Boolean = false,               // Material You Dynamic Color toggle
    val uiAccentOverrideArgb: Int? = null,
    val enableUiAnimations: Boolean = true,
    val enableScrollMotionBlur: Boolean = false,
    val scrollMotionBlurPct: Int = 100,                 // 0% to 200%
    val uiScaleFactor: Float = 1.0f,                    // 0.9f to 1.15f
    val compactDensity: Boolean = false,
    val previewRenderQuality: Int = 2,                  // 1 = Balanced, 2 = Ultra 60/120Hz
    val enableHaptics: Boolean = true,
    val keepScreenOnDuringPlayback: Boolean = true,
    val autoJumpToPeakOnLoad: Boolean = true
) {
    fun activeHudTheme(): HudTheme {
        val base = BuiltInThemes.list.getOrElse(selectedThemeIndex.coerceIn(0, BuiltInThemes.list.lastIndex)) {
            BuiltInThemes.list.first()
        }
        if (customAccentArgb == null && customSecondaryArgb == null) return base
        return base.copy(
            name = "Custom",
            primaryArgb = customAccentArgb ?: base.primaryArgb,
            secondaryArgb = customSecondaryArgb ?: base.secondaryArgb,
            warnArgb = customSecondaryArgb ?: base.warnArgb
        )
    }

    fun toJson(): String {
        val o = JSONObject()
        o.put("configVersion", configVersion)
        o.put("currentLayout", currentLayout)
        o.put("selectedThemeIndex", selectedThemeIndex)
        if (customAccentArgb != null) o.put("customAccentArgb", customAccentArgb)
        if (customSecondaryArgb != null) o.put("customSecondaryArgb", customSecondaryArgb)
        o.put("fontStyleIndex", fontStyleIndex)
        o.put("panelOpacityPct", panelOpacityPct)
        o.put("cornerRadiusPx", cornerRadiusPx)
        o.put("haloStrengthPct", haloStrengthPct)
        o.put("useSmoothBars", useSmoothBars)
        o.put("animateNumbers", animateNumbers)
        o.put("showVoltageSag", showVoltageSag)
        o.put("showTempsDuty", showTempsDuty)
        o.put("showPeakHold", showPeakHold)
        o.put("showErpm", showErpm)
        o.put("showSyncBadge", showSyncBadge)
        o.put("speedUnit", speedUnit)
        o.put("powerUnit", powerUnit)

        o.put("previewBackdrop", previewBackdrop)
        o.put("podAnchor", podAnchor)
        o.put("hudScaleOnCanvasPct", hudScaleOnCanvasPct)
        o.put("previewPanelOnly", previewPanelOnly)

        o.put("targetFps", targetFps)
        o.put("emaSmoothing", emaSmoothing)
        o.put("seriesCells", seriesCells)
        o.put("speedOverrideEnabled", speedOverrideEnabled)
        o.put("wheelDiameterMm", wheelDiameterMm)
        o.put("gearRatio", gearRatio)
        o.put("motorPoles", motorPoles)
        o.put("mosTempWarn", mosTempWarn)
        o.put("motTempWarn", motTempWarn)
        o.put("dutyWarn", dutyWarn)
        o.put("manualScaleMaxSpeed", manualScaleMaxSpeed)
        o.put("manualScaleMaxBat", manualScaleMaxBat)
        o.put("manualScaleMaxPhase", manualScaleMaxPhase)

        o.put("exportScope", exportScope)
        o.put("panelResMode", panelResMode)
        o.put("exportFormatId", exportFormatId)
        o.put("exportBgMode", exportBgMode)
        o.put("exportAlphaMatte", exportAlphaMatte)
        o.put("customExportBgArgb", customExportBgArgb)
        o.put("fullCanvasW", fullCanvasW)
        o.put("fullCanvasH", fullCanvasH)
        o.put("customExportW", customExportW)
        o.put("customExportH", customExportH)
        o.put("lockAspectRatio", lockAspectRatio)
        o.put("customScaleFactor", customScaleFactor.toDouble())
        o.put("exportQualityPct", exportQualityPct)
        o.put("exportLossless", exportLossless)
        o.put("antiAliasingLevel", antiAliasingLevel)
        o.put("sharpnessPct", sharpnessPct)
        o.put("colorProfile", colorProfile)
        o.put("colorDepthBits", colorDepthBits)
        o.put("videoBitrateMbps", videoBitrateMbps)
        o.put("fileNamingPrefix", fileNamingPrefix)
        o.put("autoShareAfterExport", autoShareAfterExport)
        o.put("selectedPresetId", selectedPresetId)

        val arr = JSONArray()
        customPresets.forEach { arr.put(it.toJson()) }
        o.put("customPresets", arr)

        o.put("advancedMode", advancedMode)
        o.put("appThemeMode", appThemeMode.name)
        o.put("useDynamicColor", useDynamicColor)
        if (uiAccentOverrideArgb != null) o.put("uiAccentOverrideArgb", uiAccentOverrideArgb)
        o.put("enableUiAnimations", enableUiAnimations)
        o.put("enableScrollMotionBlur", enableScrollMotionBlur)
        o.put("scrollMotionBlurPct", scrollMotionBlurPct)
        o.put("uiScaleFactor", uiScaleFactor.toDouble())
        o.put("compactDensity", compactDensity)
        o.put("previewRenderQuality", previewRenderQuality)
        o.put("enableHaptics", enableHaptics)
        o.put("keepScreenOnDuringPlayback", keepScreenOnDuringPlayback)
        o.put("autoJumpToPeakOnLoad", autoJumpToPeakOnLoad)
        return o.toString()
    }

    companion object {
        fun fromJson(jsonStr: String?): HudStudioConfig {
            if (jsonStr.isNullOrBlank()) return HudStudioConfig()
            return try {
                val o = JSONObject(jsonStr)
                val presetsList = mutableListOf<ExportPreset>()
                val pArr = o.optJSONArray("customPresets")
                if (pArr != null) {
                    for (i in 0 until pArr.length()) {
                        pArr.optJSONObject(i)?.let { presetsList.add(ExportPreset.fromJson(it)) }
                    }
                }
                val themeModeStr = o.optString("appThemeMode", AppThemeMode.DARK.name)
                val themeMode = AppThemeMode.entries.firstOrNull { it.name == themeModeStr } ?: AppThemeMode.DARK

                val ver = o.optInt("configVersion", 1)
                val rawPreviewBg = o.optString("previewBackdrop", "none")
                val resolvedPreviewBg = if (rawPreviewBg == "green") "green" else "none"
                val rawExportBg = o.optString("exportBgMode", "none")
                val resolvedExportBg = ExportPreset.normalizeExportBgMode(rawExportBg)

                val rawFont = o.optInt("fontStyleIndex", 0)
                val resolvedFont = if (ver == 4) {
                    if (rawFont <= 1) 0 else (rawFont - 1).coerceIn(0, 2)
                } else {
                    rawFont.coerceIn(0, 2)
                }

                HudStudioConfig(
                    configVersion = 5,
                    currentLayout = o.optString("currentLayout", "corner_pod"),
                    selectedThemeIndex = o.optInt("selectedThemeIndex", 0).coerceIn(0, BuiltInThemes.list.lastIndex),
                    customAccentArgb = if (o.has("customAccentArgb")) o.optInt("customAccentArgb") else null,
                    customSecondaryArgb = if (o.has("customSecondaryArgb")) o.optInt("customSecondaryArgb") else null,
                    fontStyleIndex = resolvedFont,
                    panelOpacityPct = o.optInt("panelOpacityPct", 44).coerceIn(0, 95),
                    cornerRadiusPx = o.optInt("cornerRadiusPx", 16).coerceIn(0, 28),
                    haloStrengthPct = o.optInt("haloStrengthPct", 80).coerceIn(0, 100),
                    useSmoothBars = o.optBoolean("useSmoothBars", true),
                    animateNumbers = o.optBoolean("animateNumbers", true),
                    showVoltageSag = o.optBoolean("showVoltageSag", true),
                    showTempsDuty = o.optBoolean("showTempsDuty", true),
                    showPeakHold = o.optBoolean("showPeakHold", true),
                    showErpm = o.optBoolean("showErpm", false),
                    showSyncBadge = o.optBoolean("showSyncBadge", false),
                    speedUnit = o.optString("speedUnit", "km/h"),
                    powerUnit = if (ver < 3) "W" else o.optString("powerUnit", "W"),

                    previewBackdrop = resolvedPreviewBg,
                    podAnchor = "bottom-left",
                    hudScaleOnCanvasPct = 18,
                    previewPanelOnly = true,

                    targetFps = o.optInt("targetFps", 60).let { if (it in listOf(30, 60, 120)) it else 60 },
                    emaSmoothing = o.optDouble("emaSmoothing", 0.42).coerceIn(0.0, 0.85),
                    seriesCells = o.optInt("seriesCells", 20).coerceIn(4, 36),
                    speedOverrideEnabled = o.optBoolean("speedOverrideEnabled", false),
                    wheelDiameterMm = o.optDouble("wheelDiameterMm", 280.0).coerceIn(50.0, 900.0),
                    gearRatio = o.optDouble("gearRatio", 1.0).coerceIn(0.2, 50.0),
                    motorPoles = o.optInt("motorPoles", 30).coerceIn(2, 120),
                    mosTempWarn = o.optDouble("mosTempWarn", 60.0).coerceIn(30.0, 130.0),
                    motTempWarn = o.optDouble("motTempWarn", 70.0).coerceIn(30.0, 150.0),
                    dutyWarn = o.optDouble("dutyWarn", 90.0).coerceIn(50.0, 100.0),
                    manualScaleMaxSpeed = o.optInt("manualScaleMaxSpeed", 0).coerceIn(0, 300),
                    manualScaleMaxBat = o.optInt("manualScaleMaxBat", 0).coerceIn(0, 1000),
                    manualScaleMaxPhase = o.optInt("manualScaleMaxPhase", 0).coerceIn(0, 2000),

                    exportScope = "panel_only",
                    panelResMode = o.optString("panelResMode", "1080p"),
                    exportFormatId = o.optString("exportFormatId", ExportFormat.MP4_HEVC.id),
                    exportBgMode = resolvedExportBg,
                    exportAlphaMatte = o.optBoolean("exportAlphaMatte", true),
                    customExportBgArgb = o.optInt("customExportBgArgb", (0xFF shl 24) or (14 shl 16) or (12 shl 8) or 22),
                    fullCanvasW = o.optInt("fullCanvasW", 1920).coerceIn(320, 3840),
                    fullCanvasH = o.optInt("fullCanvasH", 1080).coerceIn(320, 3840),
                    customExportW = o.optInt("customExportW", 2160).coerceIn(320, 3840),
                    customExportH = o.optInt("customExportH", 1080).coerceIn(160, 2160),
                    lockAspectRatio = o.optBoolean("lockAspectRatio", true),
                    customScaleFactor = o.optDouble("customScaleFactor", 1.0).toFloat().coerceIn(0.5f, 3.0f),
                    exportQualityPct = o.optInt("exportQualityPct", 95).coerceIn(10, 100),
                    exportLossless = o.optBoolean("exportLossless", true),
                    antiAliasingLevel = o.optInt("antiAliasingLevel", 2).coerceIn(0, 2),
                    sharpnessPct = o.optInt("sharpnessPct", 25).coerceIn(0, 100),
                    colorProfile = o.optString("colorProfile", "sRGB IEC61966-2.1"),
                    colorDepthBits = o.optInt("colorDepthBits", 8),
                    videoBitrateMbps = o.optInt("videoBitrateMbps", 24).coerceIn(4, 60),
                    fileNamingPrefix = o.optString("fileNamingPrefix", "VESC_HUD").ifBlank { "VESC_HUD" },
                    autoShareAfterExport = o.optBoolean("autoShareAfterExport", false),
                    selectedPresetId = o.optString("selectedPresetId", "high_quality"),
                    customPresets = presetsList,

                    advancedMode = o.optBoolean("advancedMode", false),
                    appThemeMode = themeMode,
                    useDynamicColor = o.optBoolean("useDynamicColor", false),
                    uiAccentOverrideArgb = if (o.has("uiAccentOverrideArgb")) o.optInt("uiAccentOverrideArgb") else null,
                    enableUiAnimations = o.optBoolean("enableUiAnimations", true),
                    enableScrollMotionBlur = o.optBoolean("enableScrollMotionBlur", false),
                    scrollMotionBlurPct = o.optInt("scrollMotionBlurPct", 100).coerceIn(0, 200),
                    uiScaleFactor = o.optDouble("uiScaleFactor", 1.0).toFloat().coerceIn(0.85f, 1.2f),
                    compactDensity = o.optBoolean("compactDensity", false),
                    previewRenderQuality = o.optInt("previewRenderQuality", 2).coerceIn(1, 2),
                    enableHaptics = o.optBoolean("enableHaptics", true),
                    keepScreenOnDuringPlayback = o.optBoolean("keepScreenOnDuringPlayback", true),
                    autoJumpToPeakOnLoad = o.optBoolean("autoJumpToPeakOnLoad", true)
                )
            } catch (_: Exception) {
                HudStudioConfig()
            }
        }
    }
}
