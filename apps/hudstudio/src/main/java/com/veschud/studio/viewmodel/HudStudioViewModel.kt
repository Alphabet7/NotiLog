package com.veschud.studio.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.veschud.studio.engine.ExportForegroundService
import com.veschud.studio.engine.ExportProgressState
import com.veschud.studio.engine.HudCanvasRenderer
import com.veschud.studio.engine.HudExportEngine
import com.veschud.studio.engine.ParsedTelemetryLog
import com.veschud.studio.engine.ProjectStorageEngine
import com.veschud.studio.engine.StudioAppPresence
import com.veschud.studio.engine.TelemetryEngine
import com.veschud.studio.model.ExportFormat
import com.veschud.studio.model.ExportJob
import com.veschud.studio.model.ExportJobStatus
import com.veschud.studio.model.ExportPreset
import com.veschud.studio.model.ExportedFileItem
import com.veschud.studio.model.HudFrameData
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.QuickPreviewResult
import com.veschud.studio.model.ReferenceVideoInfo
import com.veschud.studio.model.SavedProjectState
import com.veschud.studio.model.StorageCheckResult
import com.veschud.studio.model.TelemetryAnalysisReport
import com.veschud.studio.model.TelemetrySummaryStats
import com.veschud.studio.update.AppUpdater
import com.veschud.studio.update.InstallLaunchResult
import com.veschud.studio.update.RemoteVersionInfo
import com.veschud.studio.update.UpdateNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class ExportDoneNotice(
    val id: String,
    val item: ExportedFileItem,
    val subtitle: String
)

@Immutable
data class AppUpdateUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val available: Boolean = false,
    val latest: RemoteVersionInfo? = null,
    val statusMessage: String? = null,
    val error: String? = null,
    val showDialog: Boolean = false
)

@Immutable
data class HudStudioUiState(
    val config: HudStudioConfig = HudStudioConfig(),
    val frames: List<HudFrameData> = emptyList(),
    val stats: TelemetrySummaryStats = TelemetrySummaryStats(),
    val analysisReport: TelemetryAnalysisReport = TelemetryAnalysisReport(),
    val currentFrameIndex: Int = 0,
    val isPlaying: Boolean = false,
    val playbackRate: Double = 1.0,
    val inTime: Double = 0.0,
    val outTime: Double = 30.0,
    val csvSourceType: String = "asset_72v",
    val csvSourceUriString: String? = null,
    val referenceVideo: ReferenceVideoInfo? = null,
    val telemetrySyncOffsetSec: Double = 0.0,
    val isLoadingCsv: Boolean = false,
    val bannerMessage: String? = null,
    val isErrorBanner: Boolean = false,
    val exportDoneBanner: ExportDoneNotice? = null,
    val exportState: ExportProgressState = ExportProgressState(),
    val exportQueue: List<ExportJob> = emptyList(),
    val exportedFiles: List<ExportedFileItem> = emptyList(),
    val storageCheck: StorageCheckResult = StorageCheckResult(),
    val pendingStorageWarningQuickSample: Boolean? = null,
    val quickPreviewLoading: Boolean = false,
    val quickPreviewResult: QuickPreviewResult? = null,
    val lastAutoSavedMs: Long = 0L,
    val recoveredNotice: String? = null,
    val update: AppUpdateUiState = AppUpdateUiState(),
    // 0 = Style, 1 = Physics, 2 = Export, 3 = Settings
    val selectedTabIndex: Int = 0
) {
    val currentFrame: HudFrameData
        get() = frames.getOrElse(currentFrameIndex.coerceIn(0, max(0, frames.lastIndex))) {
            HudFrameData()
        }
}

class HudStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("vesc_hud_studio_prefs", Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(HudStudioUiState())
    val uiState: StateFlow<HudStudioUiState> = _uiState.asStateFlow()

    // Dedicated high-frequency playback cursor flow so 60/120Hz playback only recomposes the live stage, not the whole tab tree
    private val _playbackFrameIndex = MutableStateFlow(0)
    val playbackFrameIndex: StateFlow<Int> = _playbackFrameIndex.asStateFlow()

    private var activeParsedLog: ParsedTelemetryLog? = null
    private var queueProcessorJob: Job? = null
    private var currentRenderExecutionJob: Job? = null
    private var bannerAutoDismissJob: Job? = null
    private var autoSaveDebounceJob: Job? = null
    private var timelineRebuildJob: Job? = null
    private var lastActionTimeMs: Long = 0L

    init {
        StudioAppPresence.register(application)
        val savedJson = prefs.getString("studio_config_json", null)
        val initialConfig = HudStudioConfig.fromJson(savedJson)
        val initialHistory = ProjectStorageEngine.loadExportHistory(application)

        _uiState.update {
            it.copy(
                config = initialConfig,
                exportedFiles = initialHistory
            )
        }

        viewModelScope.launch {
            ExportForegroundService.cancelRequested.collect {
                cancelActiveExport()
            }
        }

        // A render started by an earlier screen instance may still be running (it outlives the screen):
        // show that, and pick up its result when it lands.
        if (RenderHost.job?.isActive == true) {
            _uiState.update {
                it.copy(exportState = ExportProgressState(isExporting = true, progressPct = 0, statusMessage = "Rendering in the background — progress is in the notification"))
            }
        }
        viewModelScope.launch {
            RenderHost.finished.collect {
                if (queueProcessorJob == null || queueProcessorJob?.isActive != true) {
                    val history = ProjectStorageEngine.loadExportHistory(getApplication())
                    _uiState.update { s -> s.copy(exportedFiles = history, exportState = ExportProgressState()) }
                }
            }
        }

        restoreRecoverableProjectOrLoadDefault()
        checkForUpdates(silent = true)
    }

    private fun restoreRecoverableProjectOrLoadDefault() {
        val app = getApplication<Application>()
        val recovered = ProjectStorageEngine.loadRecoverableProjectState(app)
        if (recovered == null) {
            loadDefaultSamplePull(showBanner = false)
            return
        }

        val validatedVideo = ProjectStorageEngine.validateSavedVideoReference(app, recovered.videoInfo)
        prefs.edit().putString("studio_config_json", recovered.config.toJson()).apply()
        _uiState.update {
            it.copy(
                config = recovered.config,
                telemetrySyncOffsetSec = recovered.telemetrySyncOffsetSec,
                referenceVideo = validatedVideo,
                lastAutoSavedMs = recovered.lastSavedMs
            )
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCsv = true, isPlaying = false) }
            try {
                val (lines, resolvedSourceType, resolvedUri, resolvedName, notice) = withContext(Dispatchers.IO) {
                    restoreCsvSourceLines(app, recovered)
                }
                applyParsedCsvLines(
                    lines = lines,
                    fileName = resolvedName,
                    sourceType = resolvedSourceType,
                    sourceUriString = resolvedUri,
                    showBanner = false,
                    restoreTrimIn = recovered.inTime,
                    restoreTrimOut = recovered.outTime,
                    restoreFrameIndex = recovered.currentFrameIndex,
                    restoreOffsetSec = recovered.telemetrySyncOffsetSec,
                    preserveTrimOnLoad = true,
                    cacheLines = false
                )

                val fullNotice = buildString {
                    if (notice.isNotBlank()) append(notice)
                    if (validatedVideo != null && !validatedVideo.isAccessible) {
                        if (isNotEmpty()) append(" • ")
                        append("Linked video missing — relink in Physics")
                    }
                }.ifBlank { null }

                if (fullNotice != null) {
                    _uiState.update {
                        it.copy(
                            recoveredNotice = fullNotice,
                            bannerMessage = fullNotice,
                            isErrorBanner = validatedVideo != null && !validatedVideo.isAccessible
                        )
                    }
                    if (!(validatedVideo != null && !validatedVideo.isAccessible)) {
                        scheduleBannerAutoDismiss(fullNotice)
                    }
                }
            } catch (_: Exception) {
                loadDefaultSamplePull(showBanner = false)
            }
        }
    }

    private data class RestoredCsvPayload(
        val lines: List<String>,
        val sourceType: String,
        val uriString: String?,
        val displayName: String,
        val notice: String
    )

    private fun restoreCsvSourceLines(app: Application, recovered: SavedProjectState): RestoredCsvPayload {
        if (recovered.csvSourceType == "demo_84v") {
            return RestoredCsvPayload(
                lines = TelemetryEngine.generateCanyonRegenCsvLines(),
                sourceType = "demo_84v",
                uriString = null,
                displayName = recovered.csvDisplayName.ifBlank { "canyon_84v_regen_run.csv" },
                notice = "Recovered session: ${recovered.csvDisplayName}"
            )
        }

        if (recovered.csvSourceType == "saf_uri" || recovered.csvSourceType == "cached_file") {
            val uriStr = recovered.csvUriString
            if (!uriStr.isNullOrBlank() && ProjectStorageEngine.isUriAccessible(app, uriStr)) {
                try {
                    val uri = Uri.parse(uriStr)
                    val lines = ProjectStorageEngine.readCsvLinesFromUri(app, uri)
                    return RestoredCsvPayload(
                        lines = lines,
                        sourceType = "saf_uri",
                        uriString = uriStr,
                        displayName = recovered.csvDisplayName,
                        notice = "Recovered project: ${recovered.csvDisplayName}"
                    )
                } catch (_: Exception) {
                }
            }
            val cached = ProjectStorageEngine.readCachedCsvLines(app)
            if (!cached.isNullOrEmpty()) {
                return RestoredCsvPayload(
                    lines = cached,
                    sourceType = "cached_file",
                    uriString = uriStr,
                    displayName = recovered.csvDisplayName,
                    notice = "Recovered project from auto-save backup: ${recovered.csvDisplayName}"
                )
            }
        }

        val assetLines = app.assets.open("vesc_72v_pull_test.csv").use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readLines()
        }
        val wasUserCustomized = recovered.telemetrySyncOffsetSec != 0.0 ||
            recovered.videoInfo != null ||
            recovered.config != HudStudioConfig()
        return RestoredCsvPayload(
            lines = assetLines,
            sourceType = "asset_72v",
            uriString = null,
            displayName = "vesc_72v_pull_test.csv",
            notice = if (wasUserCustomized) "Restored your HUD layout & calibration settings" else ""
        )
    }

    fun updateConfig(rebuildTimeline: Boolean = false, transform: (HudStudioConfig) -> HudStudioConfig) {
        val current = _uiState.value.config
        val updated = transform(current)
        if (updated == current && !rebuildTimeline) return

        prefs.edit().putString("studio_config_json", updated.toJson()).apply()
        _uiState.update { it.copy(config = updated) }
        refreshStoragePreflight(updated)

        if (rebuildTimeline) {
            rebuildInterpolatedFrames(updated)
        } else {
            recomputeAnalysisOnly(updated)
        }
        scheduleAutoSave()
    }

    fun resetAllSettingsToDefaults() {
        val defaults = HudStudioConfig()
        prefs.edit().putString("studio_config_json", defaults.toJson()).apply()
        _uiState.update {
            it.copy(
                config = defaults,
                bannerMessage = "All studio settings reset to factory defaults.",
                isErrorBanner = false
            )
        }
        refreshStoragePreflight(defaults)
        rebuildInterpolatedFrames(defaults)
        scheduleAutoSave()
        scheduleBannerAutoDismiss("All studio settings reset to factory defaults.")
    }

    fun setSelectedTab(index: Int) {
        val clamped = index.coerceIn(0, 3)
        _uiState.update { it.copy(selectedTabIndex = clamped) }
        if (clamped == 2) {
            refreshStoragePreflight()
        }
    }

    fun dismissBanner() {
        bannerAutoDismissJob?.cancel()
        bannerAutoDismissJob = null
        _uiState.update { it.copy(bannerMessage = null, isErrorBanner = false) }
    }

    fun dismissExportDoneBanner(bannerId: String? = null) {
        _uiState.update { st ->
            if (bannerId == null || st.exportDoneBanner?.id == bannerId) {
                st.copy(exportDoneBanner = null)
            } else {
                st
            }
        }
    }

    private fun scheduleBannerAutoDismiss(message: String?) {
        bannerAutoDismissJob?.cancel()
        bannerAutoDismissJob = null
        if (message.isNullOrBlank()) return
        bannerAutoDismissJob = viewModelScope.launch {
            delay(7_000L)
            if (_uiState.value.bannerMessage == message && !_uiState.value.isLoadingCsv && !_uiState.value.isErrorBanner) {
                _uiState.update { it.copy(bannerMessage = null, isErrorBanner = false) }
            }
        }
    }

    fun scheduleAutoSave() {
        autoSaveDebounceJob?.cancel()
        autoSaveDebounceJob = viewModelScope.launch {
            delay(350L)
            persistProjectNow()
        }
    }

    fun flushAutoSaveNow() {
        autoSaveDebounceJob?.cancel()
        persistProjectNow()
    }

    private fun syncUiFrameFromPlayback(): Int {
        val st = _uiState.value
        val idx = _playbackFrameIndex.value.coerceIn(0, max(0, st.frames.lastIndex))
        if (idx != st.currentFrameIndex) {
            _uiState.update { it.copy(currentFrameIndex = idx) }
        }
        return idx
    }

    private fun persistProjectNow() {
        val syncedIdx = syncUiFrameFromPlayback()
        val app = getApplication<Application>()
        val st = _uiState.value
        val snapshot = SavedProjectState(
            projectId = "active_studio_project",
            lastSavedMs = System.currentTimeMillis(),
            csvSourceType = st.csvSourceType,
            csvUriString = st.csvSourceUriString,
            csvDisplayName = st.stats.activeFileName,
            hasCachedCsvCopy = ProjectStorageEngine.hasCachedCsvCopy(app),
            videoInfo = st.referenceVideo,
            telemetrySyncOffsetSec = st.telemetrySyncOffsetSec,
            inTime = st.inTime,
            outTime = st.outTime,
            currentFrameIndex = syncedIdx,
            config = st.config
        )
        viewModelScope.launch(Dispatchers.IO) {
            if (ProjectStorageEngine.saveProjectState(app, snapshot)) {
                _uiState.update { it.copy(lastAutoSavedMs = snapshot.lastSavedMs) }
            }
        }
    }

    fun loadDefaultSamplePull(showBanner: Boolean = true) {
        viewModelScope.launch {
            bannerAutoDismissJob?.cancel()
            _uiState.update { it.copy(isLoadingCsv = true, isPlaying = false) }
            try {
                val app = getApplication<Application>()
                val lines = withContext(Dispatchers.IO) {
                    app.assets.open("vesc_72v_pull_test.csv").use { input ->
                        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readLines()
                    }
                }
                applyParsedCsvLines(
                    lines = lines,
                    fileName = "vesc_72v_pull_test.csv",
                    sourceType = "asset_72v",
                    sourceUriString = null,
                    showBanner = showBanner
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCsv = false,
                        bannerMessage = "Failed to load bundled 72V pull CSV: ${e.message}",
                        isErrorBanner = true
                    )
                }
            }
        }
    }

    fun loadCanyonRegenDemoRide() {
        viewModelScope.launch {
            bannerAutoDismissJob?.cancel()
            _uiState.update { it.copy(isLoadingCsv = true, isPlaying = false) }
            try {
                val lines = withContext(Dispatchers.Default) {
                    TelemetryEngine.generateCanyonRegenCsvLines()
                }
                applyParsedCsvLines(
                    lines = lines,
                    fileName = "canyon_84v_regen_run.csv",
                    sourceType = "demo_84v",
                    sourceUriString = null,
                    showBanner = true
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCsv = false,
                        bannerMessage = "Failed to generate demo ride: ${e.message}",
                        isErrorBanner = true
                    )
                }
            }
        }
    }

    fun loadCsvFromUri(uri: Uri) {
        viewModelScope.launch {
            bannerAutoDismissJob?.cancel()
            _uiState.update { it.copy(isLoadingCsv = true, isPlaying = false) }
            try {
                val app = getApplication<Application>()
                ProjectStorageEngine.tryTakePersistableReadPermission(app, uri)
                val (fileName, lines) = withContext(Dispatchers.IO) {
                    val resolvedName = ProjectStorageEngine.queryDisplayName(app, uri) ?: "uploaded_vesc_log.csv"
                    val textLines = ProjectStorageEngine.readCsvLinesFromUri(app, uri)
                    Pair(resolvedName, textLines)
                }
                applyParsedCsvLines(
                    lines = lines,
                    fileName = fileName,
                    sourceType = "saf_uri",
                    sourceUriString = uri.toString(),
                    showBanner = true,
                    cacheLines = true
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCsv = false,
                        bannerMessage = "CSV Upload Error: ${e.message}. Check that the file has a telemetry header row and semicolon or comma delimiters.",
                        isErrorBanner = true
                    )
                }
            }
        }
    }

    private suspend fun applyParsedCsvLines(
        lines: List<String>,
        fileName: String,
        sourceType: String,
        sourceUriString: String?,
        showBanner: Boolean,
        restoreTrimIn: Double = 0.0,
        restoreTrimOut: Double = -1.0,
        restoreFrameIndex: Int = 0,
        restoreOffsetSec: Double = 0.0,
        preserveTrimOnLoad: Boolean = false,
        cacheLines: Boolean = false
    ) {
        val app = getApplication<Application>()
        val cfg = _uiState.value.config
        val refVidDur = _uiState.value.referenceVideo?.durationSec?.takeIf { it > 0.1 }

        val (parsed, interp, report) = withContext(Dispatchers.Default) {
            if (cacheLines && lines.size <= 200_000) {
                ProjectStorageEngine.cacheUploadedCsvLines(app, lines)
            }
            val p = TelemetryEngine.parseVescCsvLines(lines, fileName)
            val initOut = ((max(p.logDuration, refVidDur ?: 0.0) * 100.0).roundToInt() / 100.0)
            val res = TelemetryEngine.rebuildInterpolatedTimeline(
                parsedLog = p,
                config = cfg,
                inTime = if (preserveTrimOnLoad) restoreTrimIn else 0.0,
                outTime = if (preserveTrimOnLoad && restoreTrimOut > 0.2) restoreTrimOut else initOut,
                telemetryOffsetSec = restoreOffsetSec,
                timelineDurationOverrideSec = refVidDur
            )
            val analysis = TelemetryEngine.computeAnalysisReport(p, res.frames, cfg)
            Triple(p, res, analysis)
        }

        activeParsedLog = parsed

        val resolvedOut = if (preserveTrimOnLoad && restoreTrimOut > 0.2) {
            restoreTrimOut.coerceIn(0.2, interp.stats.logDuration)
        } else {
            ((interp.stats.logDuration * 100.0).roundToInt() / 100.0)
        }
        val resolvedIn = if (preserveTrimOnLoad) restoreTrimIn.coerceIn(0.0, max(0.0, resolvedOut - 0.2)) else 0.0
        val startFrame = when {
            preserveTrimOnLoad -> restoreFrameIndex.coerceIn(0, max(0, interp.frames.lastIndex))
            cfg.autoJumpToPeakOnLoad -> interp.stats.syncPeakFrameIndex
            else -> 0
        }

        val summaryMsg = if (showBanner) {
            String.format(
                Locale.US,
                "Loaded \"%s\" • %,d rows (%.1fs @ %.1fHz) • Peak %.1f km/h, %.1fA Bat",
                parsed.fileName,
                parsed.rawSamples.size,
                parsed.logDuration,
                parsed.avgSampleRateHz,
                interp.stats.statMaxSpeed,
                interp.stats.statMaxBatAmps
            )
        } else {
            null
        }

        _playbackFrameIndex.value = startFrame
        _uiState.update {
            it.copy(
                frames = interp.frames,
                stats = interp.stats,
                analysisReport = report,
                currentFrameIndex = startFrame,
                inTime = resolvedIn,
                outTime = resolvedOut,
                telemetrySyncOffsetSec = restoreOffsetSec,
                csvSourceType = sourceType,
                csvSourceUriString = sourceUriString,
                isLoadingCsv = false,
                bannerMessage = summaryMsg,
                isErrorBanner = false
            )
        }

        refreshStoragePreflight(cfg)
        scheduleAutoSave()
        if (summaryMsg != null) {
            scheduleBannerAutoDismiss(summaryMsg)
        }
    }

    // Telemetry & Video Synchronization (Directive #24C)

    fun linkReferenceVideoUri(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val info = withContext(Dispatchers.IO) {
                ProjectStorageEngine.inspectReferenceVideo(app, uri)
            }
            _uiState.update {
                it.copy(
                    referenceVideo = info,
                    bannerMessage = "Linked video \"${info.displayName}\" (${String.format(Locale.US, "%.1fs", info.durationSec)})",
                    isErrorBanner = false
                )
            }
            rebuildInterpolatedFrames(_uiState.value.config)
            scheduleAutoSave()
            scheduleBannerAutoDismiss(_uiState.value.bannerMessage)
        }
    }

    fun clearReferenceVideo() {
        _uiState.update {
            it.copy(
                referenceVideo = null,
                telemetrySyncOffsetSec = 0.0,
                bannerMessage = "Reference video unlinked — original video file untouched.",
                isErrorBanner = false
            )
        }
        rebuildInterpolatedFrames(_uiState.value.config)
        scheduleAutoSave()
        scheduleBannerAutoDismiss(_uiState.value.bannerMessage)
    }

    fun setTelemetrySyncOffset(offsetSec: Double) {
        val quantized = ((offsetSec * 100.0).roundToInt() / 100.0).coerceIn(-3600.0, 3600.0)
        if (quantized == _uiState.value.telemetrySyncOffsetSec) return
        _uiState.update { it.copy(telemetrySyncOffsetSec = quantized) }
        rebuildInterpolatedFrames(_uiState.value.config)
        scheduleAutoSave()
    }

    fun nudgeTelemetrySyncOffset(deltaSec: Double) {
        setTelemetrySyncOffset(_uiState.value.telemetrySyncOffsetSec + deltaSec)
    }

    fun alignCsvPeakToCurrentPlayhead() {
        val parsed = activeParsedLog ?: return
        val syncedIdx = syncUiFrameFromPlayback()
        val st = _uiState.value
        val curTimelineSec = st.frames.getOrElse(syncedIdx) { st.currentFrame }.t

        // Locate peak sample directly inside the raw CSV log
        var bestRawTime = 0.0
        var bestScore = -1e12
        for (s in parsed.rawSamples) {
            val watts = s.inputVoltage * s.currentIn
            val score = s.currentIn * 100.0 + watts * 0.05 + s.currentMotor * 10.0
            if (score > bestScore) {
                bestScore = score
                bestRawTime = s.t
            }
        }
        val alignedOffset = curTimelineSec - bestRawTime
        setTelemetrySyncOffset(alignedOffset)
        val msg = String.format(
            Locale.US,
            "Synced CSV peak (%.2fs) to playhead (%.2fs) • Offset %+.2fs",
            bestRawTime,
            curTimelineSec,
            ((alignedOffset * 100.0).roundToInt() / 100.0)
        )
        _uiState.update { it.copy(bannerMessage = msg, isErrorBanner = false) }
        scheduleBannerAutoDismiss(msg)
    }

    private fun rebuildInterpolatedFrames(cfg: HudStudioConfig = _uiState.value.config) {
        val parsed = activeParsedLog ?: return
        timelineRebuildJob?.cancel()
        timelineRebuildJob = viewModelScope.launch {
            val st = _uiState.value
            val refVidDur = st.referenceVideo?.durationSec?.takeIf { it > 0.1 }
            val res = withContext(Dispatchers.Default) {
                TelemetryEngine.rebuildInterpolatedTimeline(
                    parsedLog = parsed,
                    config = cfg,
                    inTime = st.inTime,
                    outTime = st.outTime,
                    telemetryOffsetSec = st.telemetrySyncOffsetSec,
                    timelineDurationOverrideSec = refVidDur
                )
            }
            val report = withContext(Dispatchers.Default) {
                TelemetryEngine.computeAnalysisReport(parsed, res.frames, cfg)
            }
            _uiState.update { cur ->
                val newDur = ((res.stats.logDuration * 100.0).roundToInt() / 100.0)
                val clampedOut = if (cur.outTime > newDur || cur.outTime <= 0.1) newDur else cur.outTime
                val clampedIn = cur.inTime.coerceIn(0.0, max(0.0, clampedOut - 0.2))
                    val clampedFrame = _playbackFrameIndex.value.coerceIn(0, max(0, res.frames.lastIndex))
                    _playbackFrameIndex.value = clampedFrame
                    cur.copy(
                        frames = res.frames,
                        stats = res.stats,
                        analysisReport = report,
                        inTime = clampedIn,
                        outTime = clampedOut,
                        currentFrameIndex = clampedFrame
                    )
            }
            refreshStoragePreflight(cfg)
        }
    }

    private fun recomputeAnalysisOnly(cfg: HudStudioConfig) {
        val parsed = activeParsedLog ?: return
        val curFrames = _uiState.value.frames
        if (curFrames.isEmpty()) return
        viewModelScope.launch(Dispatchers.Default) {
            val report = TelemetryEngine.computeAnalysisReport(parsed, curFrames, cfg)
            _uiState.update { it.copy(analysisReport = report) }
        }
    }

    fun togglePlayPause() {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val nextPlaying = !st.isPlaying
        val synced = _playbackFrameIndex.value.coerceIn(0, st.frames.lastIndex)
        if (!nextPlaying) {
            _uiState.update { it.copy(isPlaying = false, currentFrameIndex = synced) }
        } else {
            _playbackFrameIndex.value = st.currentFrameIndex.coerceIn(0, st.frames.lastIndex)
            _uiState.update { it.copy(isPlaying = true) }
        }
    }

    fun pausePlayback() {
        if (_uiState.value.isPlaying) {
            val synced = _playbackFrameIndex.value.coerceIn(0, max(0, _uiState.value.frames.lastIndex))
            _uiState.update { it.copy(isPlaying = false, currentFrameIndex = synced) }
        }
    }

    fun setPlaybackRate(rate: Double) {
        _uiState.update { it.copy(playbackRate = rate.coerceIn(0.25, 2.0)) }
    }

    fun stepFrame(delta: Int) {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val baseIdx = _playbackFrameIndex.value.coerceIn(0, st.frames.lastIndex)
        val next = (baseIdx + delta).coerceIn(0, st.frames.lastIndex)
        _playbackFrameIndex.value = next
        _uiState.update { it.copy(isPlaying = false, currentFrameIndex = next) }
        scheduleAutoSave()
    }

    fun scrubToFraction(fraction: Float) {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val idx = (fraction.coerceIn(0f, 1f) * st.frames.lastIndex).roundToInt().coerceIn(0, st.frames.lastIndex)
        _playbackFrameIndex.value = idx
        _uiState.update { it.copy(isPlaying = false, currentFrameIndex = idx) }
        scheduleAutoSave()
    }

    fun scrubToFrame(frameIndex: Int) {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val clamped = frameIndex.coerceIn(0, st.frames.lastIndex)
        _playbackFrameIndex.value = clamped
        _uiState.update {
            it.copy(
                isPlaying = false,
                currentFrameIndex = clamped
            )
        }
        scheduleAutoSave()
    }

    fun jumpToAnalyzedEvent(frameIndex: Int, switchToSetupTab: Boolean = false) {
        scrubToFrame(frameIndex)
        if (switchToSetupTab) {
            setSelectedTab(0)
        }
    }

    fun advancePlaybackByDeltaSeconds(dtSeconds: Double, carryAccumulator: Double): Double {
        val st = _uiState.value
        val curIdx = _playbackFrameIndex.value.coerceIn(0, max(0, st.frames.lastIndex))
        if (!st.isPlaying || st.frames.isEmpty()) return curIdx.toDouble()
        val (nextAcc, nextIdx) = TelemetryEngine.stepPlaybackCursor(
            currentFrameIndex = curIdx,
            lastFrameIndex = st.frames.lastIndex,
            targetFps = st.config.targetFps,
            playbackRate = st.playbackRate,
            inTimeSec = st.inTime,
            outTimeSec = st.outTime,
            dtSeconds = dtSeconds,
            carryCursor = carryAccumulator
        )
        if (nextIdx != curIdx) {
            _playbackFrameIndex.value = nextIdx
        }
        return nextAcc
    }

    fun setInPointToCurrent() {
        val syncedIdx = syncUiFrameFromPlayback()
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val curT = st.frames.getOrElse(syncedIdx) { st.currentFrame }.t
        val newIn = ((curT * 100.0).roundToInt() / 100.0).coerceIn(0.0, max(0.0, st.outTime - 0.5))
        updateTrimPoints(newIn, st.outTime)
    }

    fun setOutPointToCurrent() {
        val syncedIdx = syncUiFrameFromPlayback()
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val curT = st.frames.getOrElse(syncedIdx) { st.currentFrame }.t
        val newOut = ((curT * 100.0).roundToInt() / 100.0).coerceIn(min(st.stats.logDuration, st.inTime + 0.5), st.stats.logDuration)
        updateTrimPoints(st.inTime, newOut)
    }

    fun resetTrimToFullLog() {
        val st = _uiState.value
        updateTrimPoints(0.0, ((st.stats.logDuration * 100.0).roundToInt() / 100.0))
    }

    private fun updateTrimPoints(newIn: Double, newOut: Double) {
        val st = _uiState.value
        val peak = TelemetryEngine.findSyncPeakFrame(st.frames, newIn, newOut)
        _uiState.update {
            it.copy(
                inTime = newIn,
                outTime = newOut,
                stats = it.stats.copy(
                    syncPeakFrameIndex = peak?.frame ?: it.stats.syncPeakFrameIndex,
                    syncPeakTimeSec = peak?.t ?: it.stats.syncPeakTimeSec,
                    syncPeakAmps = peak?.currentIn ?: it.stats.syncPeakAmps
                )
            )
        }
        refreshStoragePreflight()
        scheduleAutoSave()
    }

    fun jumpToSyncPeak() {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val target = st.stats.syncPeakFrameIndex.coerceIn(0, st.frames.lastIndex)
        _playbackFrameIndex.value = target
        _uiState.update {
            it.copy(
                isPlaying = false,
                currentFrameIndex = target
            )
        }
        scheduleAutoSave()
    }

    fun applyExportPreset(preset: ExportPreset) {
        val normBg = ExportPreset.normalizeExportBgMode(preset.exportBgMode)
        updateConfig { cfg ->
            cfg.copy(
                selectedPresetId = preset.id,
                exportScope = "panel_only",
                previewPanelOnly = true,
                panelResMode = preset.panelResMode,
                exportFormatId = preset.formatId,
                exportBgMode = normBg,
                previewBackdrop = normBg,
                fullCanvasW = preset.fullCanvasW,
                fullCanvasH = preset.fullCanvasH,
                exportQualityPct = preset.qualityPct,
                exportLossless = preset.lossless,
                antiAliasingLevel = preset.antiAliasingLevel,
                sharpnessPct = preset.sharpnessPct,
                videoBitrateMbps = preset.videoBitrateMbps
            )
        }
    }

    fun saveCurrentAsCustomPreset(name: String) {
        val cleanName = name.trim().ifEmpty { "My HUD Preset" }
        val cfg = _uiState.value.config
        val fmt = ExportFormat.fromId(cfg.exportFormatId)
        val newPreset = ExportPreset(
            id = "custom_${System.currentTimeMillis()}",
            name = cleanName,
            description = "${fmt.shortBadge} • ${cfg.panelResMode} • Q${cfg.exportQualityPct}%",
            exportScope = "panel_only",
            panelResMode = cfg.panelResMode,
            formatId = cfg.exportFormatId,
            exportBgMode = cfg.exportBgMode,
            fullCanvasW = cfg.fullCanvasW,
            fullCanvasH = cfg.fullCanvasH,
            qualityPct = cfg.exportQualityPct,
            lossless = cfg.exportLossless,
            antiAliasingLevel = cfg.antiAliasingLevel,
            sharpnessPct = cfg.sharpnessPct,
            videoBitrateMbps = cfg.videoBitrateMbps,
            isBuiltIn = false
        )
        updateConfig {
            it.copy(
                selectedPresetId = newPreset.id,
                customPresets = it.customPresets + newPreset
            )
        }
    }

    fun deleteCustomPreset(presetId: String) {
        updateConfig { cfg ->
            val remaining = cfg.customPresets.filterNot { it.id == presetId }
            cfg.copy(
                customPresets = remaining,
                selectedPresetId = if (cfg.selectedPresetId == presetId) "high_quality" else cfg.selectedPresetId
            )
        }
    }

    // Storage Preflight Check (Directive #24G)

    fun refreshStoragePreflight(cfg: HudStudioConfig = _uiState.value.config) {
        val st = _uiState.value
        val dims = HudCanvasRenderer.getEffectiveExportDimensions(cfg)
        val dur = max(0.2, st.outTime - st.inTime)
        val check = ProjectStorageEngine.checkExportStoragePreflight(
            context = getApplication(),
            config = cfg,
            width = dims.width,
            height = dims.height,
            clipDurSec = dur
        )
        _uiState.update { it.copy(storageCheck = check) }
    }

    // Quick Render Preview (Directive #24B)

    fun requestQuickPreview(asMotionVideo: Boolean) {
        val stInitial = _uiState.value
        if (stInitial.frames.isEmpty() || stInitial.quickPreviewLoading) return
        pausePlayback()
        val syncedIdx = syncUiFrameFromPlayback()
        val st = _uiState.value
        _uiState.update { it.copy(quickPreviewLoading = true, quickPreviewResult = null) }
        viewModelScope.launch {
            try {
                val res = HudExportEngine.generateQuickPreview(
                    context = getApplication(),
                    frames = st.frames,
                    currentFrameIndex = syncedIdx,
                    config = st.config,
                    stats = st.stats,
                    asMotionVideo = asMotionVideo
                )
                _uiState.update { it.copy(quickPreviewLoading = false, quickPreviewResult = res) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        quickPreviewLoading = false,
                        bannerMessage = "Preview generation failed: ${e.message}",
                        isErrorBanner = true
                    )
                }
            }
        }
    }

    fun dismissQuickPreview() {
        _uiState.update { it.copy(quickPreviewResult = null, quickPreviewLoading = false) }
    }

    // Export Queue, Sequential Execution & Foreground Service (Directive #24D & #24G)

    fun startExport(quick2SecSample: Boolean, bypassStorageWarning: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - lastActionTimeMs < 350L) return
        lastActionTimeMs = now

        val st = _uiState.value
        if (st.frames.isEmpty()) return

        val dims = HudCanvasRenderer.getEffectiveExportDimensions(st.config)
        val dur = if (quick2SecSample) 2.0 else max(0.2, st.outTime - st.inTime)
        val check = ProjectStorageEngine.checkExportStoragePreflight(
            context = getApplication(),
            config = st.config,
            width = dims.width,
            height = dims.height,
            clipDurSec = dur
        )
        _uiState.update { it.copy(storageCheck = check) }

        if (check.isCriticallyInsufficient) {
            _uiState.update {
                it.copy(
                    bannerMessage = check.summaryText + " Free up device storage or lower bitrate/duration before rendering.",
                    isErrorBanner = true
                )
            }
            return
        }

        if (check.isLowStorageWarning && !bypassStorageWarning) {
            _uiState.update { it.copy(pendingStorageWarningQuickSample = quick2SecSample) }
            return
        }

        enqueueExportJob(quick2SecSample = quick2SecSample, showQueueBanner = false)
    }

    fun confirmStorageWarningAndRender() {
        val quick = _uiState.value.pendingStorageWarningQuickSample ?: return
        _uiState.update { it.copy(pendingStorageWarningQuickSample = null) }
        startExport(quick2SecSample = quick, bypassStorageWarning = true)
    }

    fun dismissStorageWarningDialog() {
        _uiState.update { it.copy(pendingStorageWarningQuickSample = null) }
    }

    fun enqueueExportJob(quick2SecSample: Boolean, showQueueBanner: Boolean = true) {
        val st = _uiState.value
        if (st.frames.isEmpty()) return
        val cfg = st.config
        val fmt = ExportFormat.fromId(cfg.exportFormatId)
        val dims = HudCanvasRenderer.getEffectiveExportDimensions(cfg)
        val clipDur = if (quick2SecSample) min(2.0, st.stats.logDuration) else max(0.2, st.outTime - st.inTime)
        val estBytes = ProjectStorageEngine.estimateOutputBytes(cfg, dims.width, dims.height, clipDur)

        val job = ExportJob(
            id = "job_${System.currentTimeMillis()}_${(100..999).random()}",
            title = if (quick2SecSample && fmt.isVideo) {
                "2s Peak Sample • ${fmt.shortBadge}"
            } else if (fmt.isVideo) {
                "${fmt.shortBadge} (${String.format(Locale.US, "%.1fs", clipDur)})"
            } else {
                "Snapshot • ${fmt.shortBadge}"
            },
            subtitle = "${dims.width}×${dims.height} • ${cfg.currentLayout.replace('_', ' ')} • ${if (cfg.exportBgMode == "green") "Green Screen" else "No BG"}",
            csvFileName = st.stats.activeFileName,
            quick2SecSample = quick2SecSample,
            inTime = st.inTime,
            outTime = st.outTime,
            estimatedBytes = estBytes,
            configSnapshot = cfg,
            status = ExportJobStatus.PENDING
        )

        val wasQueueIdle = st.exportQueue.none { it.status == ExportJobStatus.PENDING || it.status == ExportJobStatus.RENDERING }
        _uiState.update { s ->
            val msg = if (!wasQueueIdle || showQueueBanner) {
                "Added to Export Queue (${s.exportQueue.count { it.status == ExportJobStatus.PENDING } + 1} waiting)"
            } else {
                s.bannerMessage
            }
            s.copy(
                exportQueue = s.exportQueue + job,
                bannerMessage = msg,
                isErrorBanner = if (showQueueBanner && msg != null) false else s.isErrorBanner
            )
        }
        if (showQueueBanner) {
            scheduleBannerAutoDismiss(_uiState.value.bannerMessage)
        }

        ensureQueueProcessorRunning()
    }

    private fun ensureQueueProcessorRunning() {
        if (queueProcessorJob?.isActive == true) return
        // Runs in a process-wide scope, not viewModelScope: the foreground service keeps the process alive,
        // so closing or backing out of the app no longer kills a render half way.
        queueProcessorJob = RenderHost.scope.launch {
            val app = getApplication<Application>()
            try {
                while (true) {
                    val nextJob = _uiState.value.exportQueue.firstOrNull { it.status == ExportJobStatus.PENDING }
                        ?: break

                    pausePlayback()
                    val syncedIdx = syncUiFrameFromPlayback()
                    val startedAt = System.currentTimeMillis()
                    updateQueueJob(nextJob.id) {
                        it.copy(
                            status = ExportJobStatus.RENDERING,
                            startedAtMs = startedAt,
                            progressPct = 2,
                            errorMessage = null
                        )
                    }

                    ExportForegroundService.startForegroundRender(
                        context = app,
                        title = "Rendering ${nextJob.title}",
                        detail = "Initializing encoder pipeline..."
                    )

                    _uiState.update {
                        it.copy(
                            exportState = ExportProgressState(
                                isExporting = true,
                                progressPct = 2,
                                statusMessage = "Starting ${nextJob.title}..."
                            )
                        )
                    }

                    val st = _uiState.value
                    try {
                        val exportedItem = withContext(Dispatchers.Default) {
                            HudExportEngine.executeExport(
                                context = app,
                                frames = st.frames,
                                currentFrameIndex = syncedIdx,
                                inTime = nextJob.inTime,
                                outTime = nextJob.outTime,
                                quick2SecSample = nextJob.quick2SecSample,
                                config = nextJob.configSnapshot,
                                stats = st.stats,
                                onProgress = { prog ->
                                    _uiState.update { s -> s.copy(exportState = prog) }
                                    updateQueueJob(nextJob.id) { j ->
                                        j.copy(
                                            progressPct = prog.progressPct,
                                            framesDone = prog.framesDone,
                                            totalFrames = prog.totalFrames,
                                            currentFps = prog.currentFps,
                                            etaSec = prog.etaSec
                                        )
                                    }
                                    val pendingCount = _uiState.value.exportQueue.count { it.status == ExportJobStatus.PENDING }
                                    ExportForegroundService.updateProgressThrottled(
                                        context = app,
                                        title = nextJob.title,
                                        progressState = prog,
                                        queueRemaining = pendingCount
                                    )
                                }
                            )
                        }

                        var updatedHistory = ProjectStorageEngine.recordExportHistoryItem(app, exportedItem)

                        // Matching alpha matte (same frames, same timing) so the overlay keys cleanly in an editor.
                        val jobFmt = ExportFormat.fromId(nextJob.configSnapshot.exportFormatId)
                        if (jobFmt.isVideo && nextJob.configSnapshot.exportAlphaMatte) {
                            updateQueueJob(nextJob.id) { it.copy(progressPct = 0) }
                            val matteItem = withContext(Dispatchers.Default) {
                                HudExportEngine.executeExport(
                                    context = app,
                                    frames = st.frames,
                                    currentFrameIndex = syncedIdx,
                                    inTime = nextJob.inTime,
                                    outTime = nextJob.outTime,
                                    quick2SecSample = nextJob.quick2SecSample,
                                    config = nextJob.configSnapshot,
                                    stats = st.stats,
                                    matte = true,
                                    onProgress = { prog ->
                                        val labelled = prog.copy(statusMessage = "Alpha matte: ${prog.statusMessage}")
                                        _uiState.update { s -> s.copy(exportState = labelled) }
                                        updateQueueJob(nextJob.id) { j -> j.copy(progressPct = prog.progressPct) }
                                        ExportForegroundService.updateProgressThrottled(
                                            context = app,
                                            title = "${nextJob.title} (matte)",
                                            progressState = labelled,
                                            queueRemaining = _uiState.value.exportQueue.count { it.status == ExportJobStatus.PENDING }
                                        )
                                    }
                                )
                            }
                            updatedHistory = ProjectStorageEngine.recordExportHistoryItem(app, matteItem)
                        }
                        updateQueueJob(nextJob.id) {
                            it.copy(
                                status = ExportJobStatus.COMPLETED,
                                finishedAtMs = System.currentTimeMillis(),
                                progressPct = 100,
                                outputFile = exportedItem
                            )
                        }
                        val doneNotice = ExportDoneNotice(
                            id = "${nextJob.id}_${System.currentTimeMillis()}",
                            item = exportedItem,
                            subtitle = "${exportedItem.name} • ${HudExportEngine.formatBytes(exportedItem.sizeBytes)}"
                        )
                        _uiState.update {
                            it.copy(
                                exportedFiles = updatedHistory,
                                exportDoneBanner = doneNotice
                            )
                        }
                        if (!StudioAppPresence.isInForeground) {
                            ExportForegroundService.showExportCompletedNotification(app, exportedItem)
                        }
                    } catch (_: CancellationException) {
                        updateQueueJob(nextJob.id) {
                            it.copy(
                                status = ExportJobStatus.CANCELLED,
                                finishedAtMs = System.currentTimeMillis(),
                                errorMessage = "Cancelled by user"
                            )
                        }
                        _uiState.update {
                            it.copy(
                                exportState = ExportProgressState(
                                    isExporting = false,
                                    progressPct = 0,
                                    statusMessage = "Export cancelled — incomplete files cleaned up safely."
                                )
                            )
                        }
                        break
                    } catch (e: Exception) {
                        updateQueueJob(nextJob.id) {
                            it.copy(
                                status = ExportJobStatus.FAILED,
                                finishedAtMs = System.currentTimeMillis(),
                                errorMessage = e.message ?: "Unknown export error"
                            )
                        }
                        _uiState.update {
                            it.copy(
                                exportState = ExportProgressState(
                                    isExporting = false,
                                    progressPct = 0,
                                    statusMessage = "Export error: ${e.message}",
                                    isError = true
                                ),
                                bannerMessage = "Export failed: ${e.message}. Check available storage and resolution.",
                                isErrorBanner = true
                            )
                        }
                    }
                }
            } finally {
                ExportForegroundService.stopService(app)
                refreshStoragePreflight()
                RenderHost.finished.tryEmit(Unit)
            }
        }
        RenderHost.job = queueProcessorJob
        currentRenderExecutionJob = queueProcessorJob
    }

    private fun updateQueueJob(jobId: String, transform: (ExportJob) -> ExportJob) {
        _uiState.update { st ->
            st.copy(exportQueue = st.exportQueue.map { if (it.id == jobId) transform(it) else it })
        }
    }

    fun cancelActiveExport() {
        queueProcessorJob?.cancel()
        RenderHost.job?.cancel()
        queueProcessorJob = null
        currentRenderExecutionJob = null
        _uiState.update { st ->
            val updatedQueue = st.exportQueue.map {
                if (it.status == ExportJobStatus.RENDERING) {
                    it.copy(
                        status = ExportJobStatus.CANCELLED,
                        finishedAtMs = System.currentTimeMillis(),
                        errorMessage = "Cancelled"
                    )
                } else it
            }
            st.copy(
                exportQueue = updatedQueue,
                exportState = ExportProgressState(
                    isExporting = false,
                    progressPct = 0,
                    statusMessage = "Export cancelled — temporary files cleaned up."
                )
            )
        }
        ExportForegroundService.stopService(getApplication())
    }

    fun removeQueueJob(jobId: String) {
        val target = _uiState.value.exportQueue.firstOrNull { it.id == jobId } ?: return
        if (target.status == ExportJobStatus.RENDERING) {
            cancelActiveExport()
            return
        }
        _uiState.update { st ->
            st.copy(exportQueue = st.exportQueue.filterNot { it.id == jobId })
        }
    }

    fun retryQueueJob(jobId: String) {
        updateQueueJob(jobId) {
            it.copy(
                status = ExportJobStatus.PENDING,
                progressPct = 0,
                framesDone = 0,
                errorMessage = null
            )
        }
        ensureQueueProcessorRunning()
    }

    fun clearFinishedQueueJobs() {
        _uiState.update { st ->
            st.copy(
                exportQueue = st.exportQueue.filter {
                    it.status == ExportJobStatus.PENDING || it.status == ExportJobStatus.RENDERING
                }
            )
        }
    }

    fun refreshExportHistoryIntegrity() {
        viewModelScope.launch(Dispatchers.IO) {
            val reconciled = ProjectStorageEngine.loadExportHistory(getApplication())
            _uiState.update { it.copy(exportedFiles = reconciled) }
        }
    }

    fun deleteExportedFile(item: ExportedFileItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = ProjectStorageEngine.removeExportHistoryEntry(
                context = getApplication(),
                item = item,
                deleteFileFromDisk = true
            )
            _uiState.update { it.copy(exportedFiles = updated) }
            refreshStoragePreflight()
        }
    }

    fun shareExportedFile(context: Context, item: ExportedFileItem) {
        try {
            val file = File(item.path)
            if (!file.exists()) {
                refreshExportHistoryIntegrity()
                _uiState.update {
                    it.copy(
                        bannerMessage = "\"${item.name}\" was moved or deleted from storage.",
                        isErrorBanner = true
                    )
                }
                return
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share VESC HUD Export"))
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Unable to open share sheet: ${e.message}",
                    isErrorBanner = true
                )
            }
        }
    }

    fun openExportedFile(context: Context, item: ExportedFileItem) {
        try {
            ExportForegroundService.cancelCompletedNotification(context)
            val galleryIntent = HudExportEngine.buildOpenInGalleryIntent(context, item)
            if (galleryIntent == null) {
                refreshExportHistoryIntegrity()
                _uiState.update {
                    it.copy(
                        bannerMessage = "\"${item.name}\" is no longer at its saved path on disk.",
                        isErrorBanner = true
                    )
                }
                return
            }
            context.startActivity(galleryIntent)
        } catch (_: Exception) {
            try {
                val file = File(item.path)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, item.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(fallback, "Open in Gallery"))
            } catch (_: Exception) {
                shareExportedFile(context, item)
            }
        }
    }

    fun openUpdateDialog() {
        com.veschud.studio.update.UpdateNotificationManager.clearUpdateNotification(getApplication())
        _uiState.update { it.copy(update = it.update.copy(showDialog = true, error = null)) }
        if (!_uiState.value.update.checking && !_uiState.value.update.downloading) {
            checkForUpdates(silent = false)
        }
    }

    fun dismissUpdateDialog() {
        if (_uiState.value.update.downloading) return
        _uiState.update { it.copy(update = it.update.copy(showDialog = false)) }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.update.checking || _uiState.value.update.downloading) return
        _uiState.update {
            it.copy(
                update = it.update.copy(
                    checking = true,
                    error = if (silent) it.update.error else null,
                    statusMessage = if (silent) it.update.statusMessage else null
                )
            )
        }
        viewModelScope.launch {
            try {
                val info = AppUpdater.fetchLatestVersion()
                val newer = info.isNewerThanInstalled
                _uiState.update {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            available = newer,
                            latest = info,
                            error = null,
                            statusMessage = when {
                                newer -> "Ready to download v${info.versionName}."
                                !silent -> "You're already on the latest version!"
                                else -> null
                            }
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            error = if (silent) null else (e.message ?: "Update check failed")
                        )
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val latest = _uiState.value.update.latest ?: return
        if (_uiState.value.update.downloading) return
        _uiState.update {
            it.copy(
                update = it.update.copy(
                    downloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    error = null,
                    statusMessage = null
                )
            )
        }
        viewModelScope.launch {
            try {
                val apkFile = AppUpdater.downloadApk(context.applicationContext, latest) { downloaded, total ->
                    val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _uiState.update {
                        it.copy(
                            update = it.update.copy(
                                downloadProgress = frac,
                                downloadedBytes = downloaded,
                                totalBytes = total
                            )
                        )
                    }
                }
                val installResult = AppUpdater.launchApkInstaller(context, apkFile)
                _uiState.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            downloadProgress = 1f,
                            statusMessage = when (installResult) {
                                InstallLaunchResult.InstallerOpened ->
                                    "Android installer opened — tap Update to install v${latest.versionName}."
                                InstallLaunchResult.NeedsUnknownSourcesPermission ->
                                    "Allow \"Install unknown apps\" for VESC HUD Studio, then come back and tap Download & Install again."
                                is InstallLaunchResult.Error -> null
                            },
                            error = (installResult as? InstallLaunchResult.Error)?.message
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            error = e.message ?: "Download failed"
                        )
                    )
                }
            }
        }
    }

    override fun onCleared() {
        flushAutoSaveNow()
        // Deliberately NOT cancelling the render: it lives in RenderHost and stops its own service when done.
        super.onCleared()
    }
}

/** Process-wide home for the export queue so renders survive the screen/ViewModel being destroyed. */
object RenderHost {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile var job: Job? = null
    val finished = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    init {
        // The notification's Cancel button must work even when no screen is open.
        scope.launch { ExportForegroundService.cancelRequested.collect { job?.cancel() } }
    }
}
