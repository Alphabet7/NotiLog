package com.cobralink.app.ui

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cobralink.app.BuildConfig
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.ble.BleTraceEntry
import com.cobralink.app.ble.BleTraceLog
import com.cobralink.app.ble.CastleBleClient
import com.cobralink.app.ble.CastlePackets
import com.cobralink.app.ble.LinkState
import com.cobralink.app.ble.LockState
import com.cobralink.app.ble.ScannedBleDevice
import com.cobralink.app.decoder.CobraCurveCodec
import com.cobralink.app.decoder.CobraCurveKind
import com.cobralink.app.decoder.CobraDatabase
import com.cobralink.app.decoder.CobraSettingsDecoder
import com.cobralink.app.decoder.CurveControlPoint
import com.cobralink.app.decoder.CurveDiffSummary
import com.cobralink.app.decoder.CurveInterpolation
import com.cobralink.app.decoder.CurvePreset
import com.cobralink.app.decoder.DecodedSetting
import com.cobralink.app.decoder.DecodedSettingGroup
import com.cobralink.app.decoder.GearingConfig
import com.cobralink.app.decoder.LogCalibrationFactors
import com.cobralink.app.decoder.MatchedController
import com.cobralink.app.decoder.ParsedLogSession
import com.cobralink.app.decoder.PsocLogParser
import com.cobralink.app.decoder.QuickTunePreset
import com.cobralink.app.decoder.QuickTunePresets
import com.cobralink.app.decoder.SettingDiff
import com.cobralink.app.protocol.CastleProtocol
import com.cobralink.app.protocol.SessionHeaderInfo
import com.cobralink.app.storage.DeviceAlias
import com.cobralink.app.storage.DeviceAliasStore
import com.cobralink.app.storage.LogMetadataStore
import com.cobralink.app.storage.PublicStorageHelper
import com.cobralink.app.storage.TuningProfile
import com.cobralink.app.storage.TuningProfileStore
import com.cobralink.app.update.AppUpdater
import com.cobralink.app.update.InstallLaunchResult
import com.cobralink.app.update.RemoteVersionInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import android.net.Uri
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedLogMeta(
    val id: String,
    val fileName: String,
    val displayName: String,
    val tag: String = "",
    val sizeBytes: Int,
    val timestampMs: Long
)

data class DownloadProgress(
    val sessionIndex: Int,
    val downloadedBytes: Int,
    val totalBytes: Int
) {
    val fraction: Float get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

class CobraLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("cobralink_prefs", Context.MODE_PRIVATE)
    private val logsDir = File(application.filesDir, "logs").apply { mkdirs() }
    private val profilesDir = File(application.filesDir, "profiles").apply { mkdirs() }

    val trace = BleTraceLog()
    private val ble = CastleBleClient(application, trace)
    private val protocol = CastleProtocol(ble, trace)

    private var cobraDb: CobraDatabase? = null
    private var autoReconnectJob: Job? = null
    private var lastTargetAddress: String? = null
    private var lastTargetName: String? = null

    val traceEntries: StateFlow<List<BleTraceEntry>> = trace.entries
    val isScanning: StateFlow<Boolean> = ble.isScanning
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = ble.scannedDevices
    val connectionState: StateFlow<BleConnectionState> = ble.connectionState
    val connectedDeviceName: StateFlow<String?> = ble.connectedDeviceName
    val negotiatedMtu: StateFlow<Int> = ble.negotiatedMtu

    private val _pin = MutableStateFlow(prefs.getString(KEY_PIN, "1255") ?: "1255")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _showAllBleDevices = MutableStateFlow(false)
    val showAllBleDevices: StateFlow<Boolean> = _showAllBleDevices.asStateFlow()

    private val _linkState = MutableStateFlow(LinkState.ERROR)
    val linkState: StateFlow<LinkState> = _linkState.asStateFlow()

    private val _lockState = MutableStateFlow(LockState.UNKNOWN)
    val lockState: StateFlow<LockState> = _lockState.asStateFlow()

    private val _blinkVersion = MutableStateFlow<String?>(null)
    val blinkVersion: StateFlow<String?> = _blinkVersion.asStateFlow()

    private val _firmwareId = MutableStateFlow<String?>(null)
    val firmwareId: StateFlow<String?> = _firmwareId.asStateFlow()

    private val _matchedController = MutableStateFlow<MatchedController?>(null)
    val matchedController: StateFlow<MatchedController?> = _matchedController.asStateFlow()

    /**
     * Why writing is blocked, or null when it is allowed. Only an ESC whose firmware prefix is in the
     * bundled database (exact match) may be written: a "closest family" or default Cobra 5HV layout is
     * fine for *showing* settings but would put bytes at the wrong addresses if written.
     */
    val writeBlockedReason: StateFlow<String?> = _matchedController
        .map { writeBlockReasonFor(it, _firmwareId.value) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Set when a write failed AND the automatic restore failed: the ESC may hold partial data. */
    data class PendingRestore(val isCurves: Boolean, val bytes: ByteArray, val backupPath: String?)
    private val _pendingRestore = MutableStateFlow<PendingRestore?>(null)
    val pendingRestore: StateFlow<PendingRestore?> = _pendingRestore.asStateFlow()

    /**
     * Writes run here instead of viewModelScope so leaving the screen can never cancel an
     * erase→write→verify sequence half way; onCleared waits for it before dropping Bluetooth.
     */
    private val criticalScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var criticalJob: Job? = null

    private val _baselineSettingsBytes = MutableStateFlow<ByteArray?>(null)
    val baselineSettingsBytes: StateFlow<ByteArray?> = _baselineSettingsBytes.asStateFlow()

    private val _rawSettingsBytes = MutableStateFlow<ByteArray?>(null)
    val rawSettingsBytes: StateFlow<ByteArray?> = _rawSettingsBytes.asStateFlow()

    private val _decodedSettings = MutableStateFlow<List<DecodedSettingGroup>>(emptyList())
    val decodedSettings: StateFlow<List<DecodedSettingGroup>> = _decodedSettings.asStateFlow()

    private val _pendingChanges = MutableStateFlow<List<SettingDiff>>(emptyList())
    val pendingChanges: StateFlow<List<SettingDiff>> = _pendingChanges.asStateFlow()

    private val _isSettingsPreviewMode = MutableStateFlow(false)
    val isSettingsPreviewMode: StateFlow<Boolean> = _isSettingsPreviewMode.asStateFlow()

    // Phase 3: 1536B Throttle / Brake / Reverse Curves state
    private val _baselineCurveBytes = MutableStateFlow<ByteArray?>(null)
    val baselineCurveBytes: StateFlow<ByteArray?> = _baselineCurveBytes.asStateFlow()

    private val _draftCurveBytes = MutableStateFlow<ByteArray?>(null)
    val draftCurveBytes: StateFlow<ByteArray?> = _draftCurveBytes.asStateFlow()

    private val _curveControlPoints = MutableStateFlow<Map<CobraCurveKind, List<CurveControlPoint>>>(emptyMap())
    val curveControlPoints: StateFlow<Map<CobraCurveKind, List<CurveControlPoint>>> = _curveControlPoints.asStateFlow()

    private val _curveInterpolation = MutableStateFlow(
        CobraCurveKind.entries.associateWith { CurveInterpolation.SMOOTH_SPLINE }
    )
    val curveInterpolation: StateFlow<Map<CobraCurveKind, CurveInterpolation>> = _curveInterpolation.asStateFlow()

    private val _pendingCurveDiffs = MutableStateFlow<List<CurveDiffSummary>>(emptyList())
    val pendingCurveDiffs: StateFlow<List<CurveDiffSummary>> = _pendingCurveDiffs.asStateFlow()

    private val _isCurvesPreviewMode = MutableStateFlow(false)
    val isCurvesPreviewMode: StateFlow<Boolean> = _isCurvesPreviewMode.asStateFlow()

    private val _curveTransferFraction = MutableStateFlow<Float?>(null)
    val curveTransferFraction: StateFlow<Float?> = _curveTransferFraction.asStateFlow()

    private val _curveErrorMessage = MutableStateFlow<String?>(null)
    val curveErrorMessage: StateFlow<String?> = _curveErrorMessage.asStateFlow()

    // Phase 3: Saved Tuning Profiles
    private val _savedProfiles = MutableStateFlow<List<TuningProfile>>(emptyList())
    val savedProfiles: StateFlow<List<TuningProfile>> = _savedProfiles.asStateFlow()

    private val _escSessions = MutableStateFlow<List<SessionHeaderInfo>>(emptyList())
    val escSessions: StateFlow<List<SessionHeaderInfo>> = _escSessions.asStateFlow()

    private val _savedLogs = MutableStateFlow<List<SavedLogMeta>>(emptyList())
    val savedLogs: StateFlow<List<SavedLogMeta>> = _savedLogs.asStateFlow()

    private val _activeLog = MutableStateFlow<ParsedLogSession?>(null)
    val activeLog: StateFlow<ParsedLogSession?> = _activeLog.asStateFlow()

    private val _compareLog = MutableStateFlow<ParsedLogSession?>(null)
    val compareLog: StateFlow<ParsedLogSession?> = _compareLog.asStateFlow()

    private val _activeRawBytes = MutableStateFlow<ByteArray?>(null)
    val activeRawBytes: StateFlow<ByteArray?> = _activeRawBytes.asStateFlow()

    private val _gearingConfig = MutableStateFlow(
        GearingConfig(
            pinionTeeth = prefs.getInt(KEY_GEAR_PINION, 18),
            spurTeeth = prefs.getInt(KEY_GEAR_SPUR, 46),
            diffRatio = prefs.getFloat(KEY_GEAR_DIFF, 3.31f).toDouble(),
            tireDiameterMm = prefs.getFloat(KEY_GEAR_TIRE_MM, 170.0f).toDouble()
        )
    )
    val gearingConfig: StateFlow<GearingConfig> = _gearingConfig.asStateFlow()

    private val _rememberedDeviceAddress = MutableStateFlow(prefs.getString(KEY_LAST_ADDR, null))
    val rememberedDeviceAddress: StateFlow<String?> = _rememberedDeviceAddress.asStateFlow()

    private val _rememberedDeviceName = MutableStateFlow(prefs.getString(KEY_LAST_NAME, null))
    val rememberedDeviceName: StateFlow<String?> = _rememberedDeviceName.asStateFlow()

    private val _autoConnectLastBlink = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CONNECT, true))
    val autoConnectLastBlink: StateFlow<Boolean> = _autoConnectLastBlink.asStateFlow()

    private val _autoScanOnLaunch = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SCAN_ON_LAUNCH, false))
    val autoScanOnLaunch: StateFlow<Boolean> = _autoScanOnLaunch.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(prefs.getBoolean(KEY_HAPTICS_ENABLED, true))
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _deviceAliases = MutableStateFlow(DeviceAliasStore.decode(prefs.getString(KEY_DEVICE_ALIASES, null)))
    val deviceAliases: StateFlow<Map<String, DeviceAlias>> = _deviceAliases.asStateFlow()

    private var launchAutoConnectJob: Job? = null

    private val _lastSavedPublicPath = MutableStateFlow<String?>(null)
    val lastSavedPublicPath: StateFlow<String?> = _lastSavedPublicPath.asStateFlow()

    private val _awaitingPowerCycleReconnect = MutableStateFlow(false)
    val awaitingPowerCycleReconnect: StateFlow<Boolean> = _awaitingPowerCycleReconnect.asStateFlow()

    private val _downloadProgress = MutableStateFlow<DownloadProgress?>(null)
    val downloadProgress: StateFlow<DownloadProgress?> = _downloadProgress.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyMessage = MutableStateFlow<String?>(null)
    val busyMessage: StateFlow<String?> = _busyMessage.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _poleCount = MutableStateFlow(prefs.getInt(KEY_POLES, 4))
    val poleCount: StateFlow<Int> = _poleCount.asStateFlow()

    private val _useFahrenheit = MutableStateFlow(prefs.getBoolean(KEY_FAHRENHEIT, true))
    val useFahrenheit: StateFlow<Boolean> = _useFahrenheit.asStateFlow()

    private val _useFastLargeDownload = MutableStateFlow(prefs.getBoolean(KEY_FAST_LARGE, true))
    val useFastLargeDownload: StateFlow<Boolean> = _useFastLargeDownload.asStateFlow()

    private val _remoteUpdate = MutableStateFlow<RemoteVersionInfo?>(null)
    val remoteUpdate: StateFlow<RemoteVersionInfo?> = _remoteUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _updateDownloadFraction = MutableStateFlow<Float?>(null)
    val updateDownloadFraction: StateFlow<Float?> = _updateDownloadFraction.asStateFlow()

    private var cachedDownloadedApk: File? = null
    private var cachedLoggerCal: Int = 0

    init {
        CobraHaptics.enabled = _hapticsEnabled.value
        viewModelScope.launch(Dispatchers.IO) {
            trace.info("APP", "CobraLink v${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE}) on ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            try {
                val db = CobraDatabase.loadFromAssets(getApplication())
                cobraDb = db
                trace.info("COBRA_DB", "Loaded offline Castle DB v${db.dbVersion} (Cobra 5HV ready)")
            } catch (e: Exception) {
                trace.error("COBRA_DB", "Failed loading cobra_db.json: ${e.message}")
            }
            refreshSavedLogs()
            refreshSavedProfiles()
            checkForAppUpdate(silent = true)
        }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            try {
                val info = AppUpdater.fetchLatestVersion()
                _remoteUpdate.value = info
                if (info.isNewerThanInstalled) {
                    trace.info("OTA", "Update available: v${info.versionName} (code=${info.versionCode})")
                    if (!silent) {
                        _statusBanner.value = "Update available: CobraLink v${info.versionName}"
                    }
                } else {
                    trace.info("OTA", "Up to date (local=${BuildConfig.VERSION_CODE}, remote=${info.versionCode})")
                    if (!silent) {
                        _statusBanner.value = "You're on the latest version (v${BuildConfig.VERSION_NAME})"
                    }
                }
            } catch (e: Exception) {
                if (!silent) {
                    trace.warn("OTA", "Update check failed: ${e.message}")
                    _statusBanner.value = "Update check failed: ${e.message}"
                }
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    fun downloadAndInstallAppUpdate(context: Context) {
        val info = _remoteUpdate.value ?: return
        if (_updateDownloadFraction.value != null) return

        // If we already downloaded this exact version (e.g. user just enabled Unknown Sources), install directly!
        val existing = cachedDownloadedApk
        if (existing != null && existing.exists() && existing.name.contains(info.versionName)) {
            viewModelScope.launch { when (val res = AppUpdater.launchApkInstaller(context, existing)) {
                InstallLaunchResult.InstallerOpened -> {
                    _statusBanner.value = "Opening installer for CobraLink v${info.versionName}…"
                }
                InstallLaunchResult.NeedsUnknownSourcesPermission -> {
                    _statusBanner.value = "Allow 'Install unknown apps' for CobraLink, then tap Install again"
                }
                is InstallLaunchResult.Error -> {
                    _statusBanner.value = "Install error: ${res.message}"
                }
            } }
            return
        }

        viewModelScope.launch {
            _updateDownloadFraction.value = 0f
            try {
                trace.info("OTA", "Downloading CobraLink v${info.versionName} from ${info.apkUrl}…")
                val apkFile = AppUpdater.downloadApk(context, info) { done, total ->
                    _updateDownloadFraction.value = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                }
                cachedDownloadedApk = apkFile
                trace.info("OTA", "Downloaded ${apkFile.name} (${apkFile.length()}B) — launching installer")
                when (val res = AppUpdater.launchApkInstaller(context, apkFile)) {
                    InstallLaunchResult.InstallerOpened -> {
                        _statusBanner.value = "Downloaded v${info.versionName} — tap Update in Android installer"
                    }
                    InstallLaunchResult.NeedsUnknownSourcesPermission -> {
                        _statusBanner.value = "Enable 'Allow from this source', return, and tap Download & Install again"
                    }
                    is InstallLaunchResult.Error -> {
                        _statusBanner.value = "Install error: ${res.message}"
                    }
                }
            } catch (e: Exception) {
                trace.error("OTA", "Update download failed: ${e.message}")
                _statusBanner.value = "Update download failed: ${e.message}"
            } finally {
                _updateDownloadFraction.value = null
            }
        }
    }

    fun isBluetoothEnabled(): Boolean = ble.isBluetoothEnabled()

    fun updatePin(newPin: String) {
        val digitsOnly = newPin.filter { it.isDigit() }.take(4)
        _pin.value = digitsOnly
        if (digitsOnly.length == 4) {
            prefs.edit().putString(KEY_PIN, digitsOnly).apply()
        }
    }

    fun setShowAllBleDevices(show: Boolean) {
        _showAllBleDevices.value = show
    }

    fun setPoleCount(poles: Int) {
        _poleCount.value = poles
        prefs.edit().putInt(KEY_POLES, poles).apply()
    }

    fun setUseFahrenheit(useF: Boolean) {
        _useFahrenheit.value = useF
        prefs.edit().putBoolean(KEY_FAHRENHEIT, useF).apply()
    }

    fun setUseFastLargeDownload(enabled: Boolean) {
        _useFastLargeDownload.value = enabled
        prefs.edit().putBoolean(KEY_FAST_LARGE, enabled).apply()
    }

    fun updateGearingConfig(config: GearingConfig) {
        _gearingConfig.value = config
        prefs.edit()
            .putInt(KEY_GEAR_PINION, config.pinionTeeth)
            .putInt(KEY_GEAR_SPUR, config.spurTeeth)
            .putFloat(KEY_GEAR_DIFF, config.diffRatio.toFloat())
            .putFloat(KEY_GEAR_TIRE_MM, config.tireDiameterMm.toFloat())
            .apply()
    }

    fun ensureSettingsLoaded() {
        if (_rawSettingsBytes.value == null || _isSettingsPreviewMode.value) {
            if (connectionState.value == BleConnectionState.READY && !_isBusy.value) {
                refreshSettings()
            }
        }
    }

    fun postBanner(message: String) {
        _statusBanner.value = message
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun logUiAction(action: String, detail: String) {
        trace.info("UI_$action", detail)
    }

    fun setAutoConnectLastBlink(enabled: Boolean) {
        _autoConnectLastBlink.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_CONNECT, enabled).apply()
        if (!enabled) {
            launchAutoConnectJob?.cancel()
            launchAutoConnectJob = null
        }
    }

    fun setAutoScanOnLaunch(enabled: Boolean) {
        _autoScanOnLaunch.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SCAN_ON_LAUNCH, enabled).apply()
        if (!enabled) {
            launchAutoConnectJob?.cancel()
            launchAutoConnectJob = null
        }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        CobraHaptics.enabled = enabled
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
    }

    fun setDeviceAlias(address: String, nickname: String, note: String) {
        val key = DeviceAliasStore.normalizeAddress(address)
        val cleanNick = nickname.trim()
        val cleanNote = note.trim()
        val next = _deviceAliases.value.toMutableMap()
        if (cleanNick.isEmpty() && cleanNote.isEmpty()) {
            next.remove(key)
        } else {
            next[key] = DeviceAlias(nickname = cleanNick, note = cleanNote)
        }
        _deviceAliases.value = next
        prefs.edit().putString(KEY_DEVICE_ALIASES, DeviceAliasStore.encode(next)).apply()
        _statusBanner.value = if (cleanNick.isNotEmpty()) "Saved rig name \"$cleanNick\"" else "Cleared custom rig name"
    }

    fun tryAutoConnectLastBlink() {
        if (!_autoScanOnLaunch.value || !_autoConnectLastBlink.value) return
        val targetAddr = _rememberedDeviceAddress.value ?: return
        if (connectionState.value != BleConnectionState.DISCONNECTED || _isBusy.value) return
        if (launchAutoConnectJob?.isActive == true) return
        launchAutoConnectJob = viewModelScope.launch {
            trace.info("AUTO_CONNECT", "Scanning for last B-Link ($targetAddr)…")
            ble.startScan()
            val match = withTimeoutOrNull(10_000L) {
                scannedDevices.first { list ->
                    list.any { it.address.equals(targetAddr, ignoreCase = true) }
                }.first { it.address.equals(targetAddr, ignoreCase = true) }
            }
            if (match != null && connectionState.value == BleConnectionState.DISCONNECTED && !_isBusy.value) {
                trace.info("AUTO_CONNECT", "Found ${match.name} (${match.address}) — auto-linking")
                connectAndUnlock(match)
            } else {
                ble.stopScan()
            }
        }
    }

    fun applyQuickTunePreset(preset: QuickTunePreset) {
        val changes = QuickTunePresets.resolveChanges(preset, _decodedSettings.value)
        if (changes.isEmpty()) {
            _statusBanner.value = "No matching editable settings found for ${preset.label}"
            return
        }
        for ((setting, rawVal) in changes) {
            stageSettingChange(setting, rawVal)
        }
        trace.info("QUICK_TUNE", "Staged '${preset.label}' (${changes.size} settings)")
        _statusBanner.value = "Staged ${preset.label} (${changes.size} settings) — tap Apply to write"
    }

    fun exportProfileToCacheFile(profile: TuningProfile): File {
        val safeName = profile.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40).ifBlank { "tune" }
        val jsonText = TuningProfileStore.encodeProfileJson(profile)
        return writeExportFile("CobraLink_${safeName}.json", jsonText.toByteArray())
    }

    fun startScan() {
        ble.startScan()
        val targetAddr = _rememberedDeviceAddress.value
        if (_autoConnectLastBlink.value && targetAddr != null &&
            connectionState.value == BleConnectionState.DISCONNECTED && !_isBusy.value
        ) {
            launchAutoConnectJob?.cancel()
            launchAutoConnectJob = viewModelScope.launch {
                val match = withTimeoutOrNull(12_000L) {
                    scannedDevices.first { list ->
                        list.any { it.address.equals(targetAddr, ignoreCase = true) }
                    }.first { it.address.equals(targetAddr, ignoreCase = true) }
                }
                if (match != null && connectionState.value == BleConnectionState.DISCONNECTED && !_isBusy.value) {
                    trace.info("AUTO_CONNECT", "Found ${match.name} (${match.address}) during scan — auto-linking")
                    connectAndUnlock(match)
                }
            }
        }
    }
    fun stopScan() {
        launchAutoConnectJob?.cancel()
        launchAutoConnectJob = null
        ble.stopScan()
    }

    fun cancelPowerCycleAutoReconnect() {
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        _awaitingPowerCycleReconnect.value = false
    }

    fun disconnect() {
        cancelPowerCycleAutoReconnect()
        ble.disconnect()
        _linkState.value = LinkState.ERROR
        _lockState.value = LockState.UNKNOWN
        _blinkVersion.value = null
        _statusBanner.value = "Disconnected from B-Link"
    }

    fun connectAndUnlock(device: ScannedBleDevice) {
        val currentPin = _pin.value
        if (currentPin.length != 4) {
            _statusBanner.value = "Enter a 4-digit B-Link PIN first (default 1255)"
            return
        }
        cancelPowerCycleAutoReconnect()
        lastTargetAddress = device.address
        lastTargetName = device.name
        if (device.isCastleBlink) {
            _rememberedDeviceAddress.value = device.address
            _rememberedDeviceName.value = device.name
            prefs.edit()
                .putString(KEY_LAST_ADDR, device.address)
                .putString(KEY_LAST_NAME, device.name)
                .apply()
        }
        runExclusive("Connecting to ${device.name}…") {
            _blinkVersion.value = null
            _firmwareId.value = null
            _matchedController.value = null
            _decodedSettings.value = emptyList()
            _baselineSettingsBytes.value = null
            _rawSettingsBytes.value = null
            _pendingChanges.value = emptyList()
            _isSettingsPreviewMode.value = false
            _baselineCurveBytes.value = null
            _draftCurveBytes.value = null
            _curveControlPoints.value = emptyMap()
            _pendingCurveDiffs.value = emptyList()
            _isCurvesPreviewMode.value = false
            ble.connect(device)
            unlockAndLoadEsc(currentPin)
        }
    }

    fun retryUnlock() {
        val currentPin = _pin.value
        if (currentPin.length != 4) {
            _statusBanner.value = "Enter a 4-digit B-Link PIN first"
            return
        }
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        runExclusive("Unlocking B-Link (PIN $currentPin)…") {
            unlockAndLoadEsc(currentPin)
        }
    }

    fun enterCastleLinkModeAndLoad() {
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        runExclusive("Switching ESC to Castle Link mode…") {
            val established = protocol.ensureCastleLinkEstablished(_linkState.value) { l, k ->
                _linkState.value = l
                _lockState.value = k
            }
            if (established.linkState != LinkState.ESTABLISHED) {
                armPowerCycleAutoReconnect()
                _statusBanner.value = "ESC stayed in ${established.linkState.label} — unplug & replug battery (auto-reconnecting…)"
                return@runExclusive
            }
            cancelPowerCycleAutoReconnect()
            loadEscIdentityAndSettings()
        }
    }

    private suspend fun unlockAndLoadEsc(currentPin: String) {
        _busyMessage.value = "Unlocking B-Link (PIN $currentPin)…"
        val status = protocol.unlockWithPin(currentPin)
        _linkState.value = status.linkState
        _lockState.value = status.lockState

        // Start 1.0s CTRL_REQ_LINK_STATE keepalive immediately so CLBLE2 never drops the 1-wire ESC session
        ble.startKeepalive { liveLink, liveLock ->
            _linkState.value = liveLink
            _lockState.value = liveLock
        }

        if (status.lockState != LockState.OPEN) {
            _statusBanner.value = "Connected, but B-Link remained locked (${status.lockState.label}). Try another 4-digit PIN and tap Unlock."
            return
        }

        // CRITICAL ORDER FIX (v0.1.5):
        // Send SET_LINK_STATE(HotResetLink = 0x40) IMMEDIATELY while CLBLE2 is still in RX Mode (0x80),
        // BEFORE sending any CLSC commands (0x12 / 0x05) that can kick B2.100 into Connecting (0x00)!
        if (_linkState.value != LinkState.ESTABLISHED) {
            _busyMessage.value = "Switching ESC into Castle Link mode (Hot Reset)…"
            val resetStatus = protocol.ensureCastleLinkEstablished(_linkState.value) { l, k ->
                _linkState.value = l
                _lockState.value = k
            }
            if (resetStatus.linkState != LinkState.ESTABLISHED) {
                // Still grab diagnostic FW IDs if cached, then arm hands-free power-cycle auto-reconnect!
                try { _blinkVersion.value = protocol.queryBlinkVersion() } catch (_: Exception) {}
                try {
                    val fw = protocol.queryFirmwareVersion()
                    if (fw.isNotBlank()) {
                        _firmwareId.value = fw
                        _matchedController.value = cobraDb?.matchFirmware(fw)
                    }
                } catch (_: Exception) {}
                armPowerCycleAutoReconnect()
                _statusBanner.value = "Unlocked, waiting for ESC power cycle — unplug & replug battery (auto-reconnecting…)"
                return
            }
        }

        cancelPowerCycleAutoReconnect()

        // Read B-Link dongle firmware version (non-fatal diagnostic info)
        try {
            _blinkVersion.value = protocol.queryBlinkVersion()
        } catch (e: Exception) {
            trace.warn("BLINK_FW", "B-Link version query skipped: ${e.message}")
        }

        loadEscIdentityAndSettings()
    }

    /**
     * Hands-free ESC Power-Cycle Auto-Reconnect:
     * Watches for GATT disconnect (when user unplugs ESC battery), automatically scans for the
     * same B-Link MAC address, reconnects the instant the ESC boots back up, unlocks with saved
     * PIN, and loads settings automatically!
     */
    private fun armPowerCycleAutoReconnect() {
        val targetAddr = lastTargetAddress ?: return
        val targetName = lastTargetName ?: "CLBLE2"
        autoReconnectJob?.cancel()
        _awaitingPowerCycleReconnect.value = true
        trace.info("AUTO_RECONNECT", "Armed power-cycle auto-reconnect for $targetName [$targetAddr]")

        autoReconnectJob = viewModelScope.launch {
            try {
                // 1. Wait until the current BLE link either becomes ESTABLISHED on its own OR drops (user unplugged battery)
                while (_awaitingPowerCycleReconnect.value) {
                    if (ble.connectionState.value == BleConnectionState.DISCONNECTED) break
                    if (_linkState.value == LinkState.ESTABLISHED) {
                        trace.info("AUTO_RECONNECT", "Link reached Established (0x01) without disconnect — loading ESC!")
                        _awaitingPowerCycleReconnect.value = false
                        if (!_isBusy.value) {
                            runExclusive("Loading Cobra 5HV settings…") {
                                try { _blinkVersion.value = protocol.queryBlinkVersion() } catch (_: Exception) {}
                                loadEscIdentityAndSettings()
                            }
                        }
                        return@launch
                    }
                    delay(250L)
                }

                if (!_awaitingPowerCycleReconnect.value) return@launch

                // 2. Battery was unplugged — wait for B-Link 2 to finish booting and advertise as CLBLE/CLBLE2
                // CRITICAL: Ignore transient "ANNA-B4-*" pre-init u-blox boot advertisements (which expose empty GATT Characteristics: [])!
                trace.info("AUTO_RECONNECT", "ESC power drop detected — waiting for $targetName [$targetAddr] (ignoring ANNA-B4 boot ads)…")
                _statusBanner.value = "Power cycle detected — waiting for $targetName to finish booting…"
                delay(700L)
                ble.startScan()

                val rediscovered: ScannedBleDevice? = withTimeoutOrNull(45_000L) {
                    ble.scannedDevices.first { list ->
                        list.any {
                            it.address.equals(targetAddr, ignoreCase = true) &&
                                it.isCastleBlink &&
                                (it.name.equals("CLBLE2", ignoreCase = true) || it.name.equals("CLBLE", ignoreCase = true))
                        }
                    }.firstOrNull {
                        it.address.equals(targetAddr, ignoreCase = true) &&
                            it.isCastleBlink &&
                            (it.name.equals("CLBLE2", ignoreCase = true) || it.name.equals("CLBLE", ignoreCase = true))
                    }
                }
                ble.stopScan()

                if (!_awaitingPowerCycleReconnect.value) return@launch
                _awaitingPowerCycleReconnect.value = false

                if (rediscovered != null) {
                    trace.info("AUTO_RECONNECT", "Rediscovered ${rediscovered.name} [${rediscovered.address}] — settling 250ms then auto-connecting!")
                    _statusBanner.value = "ESC rebooted (${rediscovered.name}) — auto-connecting & loading settings…"
                    delay(250L)
                    connectAndUnlock(rediscovered)
                } else {
                    trace.warn("AUTO_RECONNECT", "Timed out waiting 45s for $targetName to power back on")
                    _statusBanner.value = "Auto-reconnect timed out — tap Scan once ESC is powered on."
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                ble.stopScan()
            } catch (e: Exception) {
                trace.warn("AUTO_RECONNECT", "Auto-reconnect stopped: ${e.message}")
                _awaitingPowerCycleReconnect.value = false
            }
        }
    }

    private suspend fun loadEscIdentityAndSettings() {
        var fw = _firmwareId.value.orEmpty()
        if (fw.isBlank()) {
            _busyMessage.value = "Identifying Cobra ESC…"
            fw = protocol.queryFirmwareVersion()
            _firmwareId.value = fw
        }
        val matched = cobraDb?.matchFirmware(fw)
        _matchedController.value = matched

        val escLabel = matched?.let { "${it.controller.name} v${it.firmware.version}" } ?: fw.ifBlank { "Castle ESC" }
        trace.info("ESC", "Identified: $escLabel (raw='$fw', exact=${matched?.exactMatch})")

        _busyMessage.value = "Reading ESC settings…"
        val memSize = matched?.settingGroup?.settingsMemSize ?: 40
        val rawSettings = protocol.readSettingsMemory(memSize)
        val allFf = rawSettings.all { (it.toInt() and 0xFF) == 0xFF }
        _isSettingsPreviewMode.value = false
        _baselineSettingsBytes.value = rawSettings.copyOf()
        _rawSettingsBytes.value = rawSettings.copyOf()
        _pendingChanges.value = emptyList()
        if (matched != null && !allFf) {
            _decodedSettings.value = CobraSettingsDecoder.decode(rawSettings, matched.settingGroup, rawSettings)
            _statusBanner.value = "Linked & loaded: $escLabel"
        } else if (allFf) {
            _decodedSettings.value = emptyList()
            _statusBanner.value = "Linked to $escLabel, but EEPROM returned all 0xFF — check Console."
        } else {
            _statusBanner.value = "Linked to $escLabel (${rawSettings.size}B raw settings read)"
        }
    }

    fun refreshSettings() {
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        runExclusive("Reading Cobra 5HV settings…") {
            if (_linkState.value != LinkState.ESTABLISHED) {
                _busyMessage.value = "Switching ESC into Castle Link mode…"
                val st = protocol.ensureCastleLinkEstablished(_linkState.value) { l, k ->
                    _linkState.value = l
                    _lockState.value = k
                }
                if (st.linkState != LinkState.ESTABLISHED) {
                    armPowerCycleAutoReconnect()
                    _statusBanner.value = "ESC is still in ${st.linkState.label} — power-cycle ESC (auto-reconnecting…)"
                    return@runExclusive
                }
            }
            val matched = _matchedController.value
            val memSize = matched?.settingGroup?.settingsMemSize ?: 40
            val raw = protocol.readSettingsMemory(memSize)
            val allFf = raw.all { (it.toInt() and 0xFF) == 0xFF }
            _isSettingsPreviewMode.value = false
            _baselineSettingsBytes.value = raw.copyOf()
            _rawSettingsBytes.value = raw.copyOf()
            _pendingChanges.value = emptyList()
            if (matched != null && !allFf) {
                _decodedSettings.value = CobraSettingsDecoder.decode(raw, matched.settingGroup, raw)
                _statusBanner.value = "Settings refreshed (${raw.size} bytes read)"
            } else if (allFf) {
                _decodedSettings.value = emptyList()
                _statusBanner.value = "EEPROM returned all 0xFF — ESC may need a power cycle"
            } else {
                _statusBanner.value = "Settings refreshed (${raw.size} bytes read)"
            }
        }
    }

    fun stageSettingChange(setting: DecodedSetting, newRawInt: Int) {
        val currentDraft = _rawSettingsBytes.value ?: return
        val baseline = _baselineSettingsBytes.value ?: currentDraft
        val groupDef = _matchedController.value?.settingGroup ?: return
        if (!setting.isEditable) return

        val updated = CobraSettingsDecoder.encodeSettingValue(currentDraft, setting, newRawInt)
        _rawSettingsBytes.value = updated
        _decodedSettings.value = CobraSettingsDecoder.decode(updated, groupDef, baseline)
        _pendingChanges.value = CobraSettingsDecoder.computeSettingDiffs(baseline, updated, groupDef)
    }

    fun discardDraftChanges() {
        val baseline = _baselineSettingsBytes.value ?: return
        val groupDef = _matchedController.value?.settingGroup ?: return
        val restored = baseline.copyOf()
        _rawSettingsBytes.value = restored
        _decodedSettings.value = CobraSettingsDecoder.decode(restored, groupDef, baseline)
        _pendingChanges.value = emptyList()
        _statusBanner.value = "Discarded unsaved edits"
    }

    fun stageFactoryDefaults() {
        val currentDraft = _rawSettingsBytes.value ?: return
        val baseline = _baselineSettingsBytes.value ?: currentDraft
        val groupDef = _matchedController.value?.settingGroup ?: return
        val defaulted = CobraSettingsDecoder.applyFactoryDefaultsPreservingCalibration(currentDraft, groupDef)
        _rawSettingsBytes.value = defaulted
        _decodedSettings.value = CobraSettingsDecoder.decode(defaulted, groupDef, baseline)
        val diffs = CobraSettingsDecoder.computeSettingDiffs(baseline, defaulted, groupDef)
        _pendingChanges.value = diffs
        _statusBanner.value = if (diffs.isEmpty()) {
            "Settings are already at factory defaults"
        } else {
            "Staged factory defaults (${diffs.size} change(s)) — review & save to write"
        }
    }

    fun backupCurrentSettingsToDownloads() {
        val baseline = _baselineSettingsBytes.value ?: _rawSettingsBytes.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "cobra5hv_eeprom_$ts.bin"
            val res = PublicStorageHelper.saveToPublicDownloads(
                context = getApplication(),
                fileName = fileName,
                mimeType = "application/octet-stream",
                bytes = baseline
            )
            if (res.success) {
                _lastSavedPublicPath.value = res.displayPath
                trace.info("STORAGE", "Saved EEPROM backup to ${res.displayPath}")
                _statusBanner.value = "Saved 40B EEPROM backup to ${res.displayPath}"
            } else {
                _statusBanner.value = "Backup failed: ${res.error}"
            }
        }
    }

    fun commitStagedSettingsToEsc() {
        if (_isSettingsPreviewMode.value) {
            _statusBanner.value = "Preview mode is read-only — connect to your Cobra 5HV to save settings"
            return
        }
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        val baseline = _baselineSettingsBytes.value ?: return
        val draft = _rawSettingsBytes.value ?: return
        val matched = _matchedController.value ?: return
        val diffs = _pendingChanges.value
        if (diffs.isEmpty()) {
            _statusBanner.value = "No unsaved changes to write"
            return
        }

        writeBlockedReason.value?.let {
            _statusBanner.value = it
            return
        }

        runCritical("Backing up & writing ${diffs.size} setting(s)…") {
            // 1. Read what is on the ESC *right now*: that is what we back up and, if needed, restore.
            _busyMessage.value = "Reading current ESC settings for backup…"
            val onEsc = protocol.readSettingsMemory(baseline.size)
            if (onEsc.all { (it.toInt() and 0xFF) == 0xFF }) {
                error("ESC returned blank (0xFF) settings — power-cycle the ESC and reconnect before writing")
            }
            if (!onEsc.contentEquals(baseline)) {
                _baselineSettingsBytes.value = onEsc.copyOf()
                _pendingChanges.value = CobraSettingsDecoder.computeSettingDiffs(onEsc, draft, matched.settingGroup)
                _decodedSettings.value = CobraSettingsDecoder.decode(draft, matched.settingGroup, onEsc)
                error("Settings on the ESC changed since they were loaded. Your edits were kept — review the changes and save again.")
            }

            // 2. No backup, no erase.
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val backupPath = saveBackupOrNull("cobralink_settings_backup_$ts.bin", onEsc)
                ?: error("Couldn't save the pre-write backup to Downloads/CobraLink — nothing was written")
            trace.info("SETTINGS_WRITE", "Pre-write backup saved: $backupPath")
            for (d in diffs) {
                trace.info("SETTINGS_WRITE", "Change: ${d.title}: '${d.oldDisplay}' -> '${d.newDisplay}' (addr=${d.address})")
            }

            // 3. Erase -> write -> verify. Any failure after this point restores the original bytes.
            val verified = try {
                protocol.writeSettingsMemoryAndVerify(draft) { _busyMessage.value = it }
            } catch (e: Exception) {
                trace.error("SETTINGS_WRITE", "Write failed (${e.message}); restoring original settings")
                _busyMessage.value = "Write failed — restoring your original settings…"
                val restored = runCatching { protocol.writeSettingsMemoryAndVerify(onEsc) { _busyMessage.value = "Restoring: $it" } }
                if (restored.isSuccess) {
                    _pendingRestore.value = null
                    error("Write failed (${e.message}). Your original settings were restored and verified; nothing changed.")
                }
                _pendingRestore.value = PendingRestore(isCurves = false, bytes = onEsc, backupPath = backupPath)
                error("Write failed and the automatic restore did not verify. Keep the ESC powered and tap Restore. Backup: $backupPath")
            }

            _baselineSettingsBytes.value = verified.copyOf()
            _rawSettingsBytes.value = verified.copyOf()
            _pendingChanges.value = emptyList()
            _decodedSettings.value = CobraSettingsDecoder.decode(verified, matched.settingGroup, verified)
            _statusBanner.value = "Saved & verified ${diffs.size} change(s) on ${matched.controller.name}"
        }
    }

    /** Retries writing the pre-write snapshot after a failed write + failed automatic restore. */
    fun retryPendingRestore() {
        val pending = _pendingRestore.value ?: return
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Reconnect to the B-Link, then tap Restore again"
            return
        }
        runCritical("Restoring ESC ${if (pending.isCurves) "curves" else "settings"} from backup…") {
            val verified = if (pending.isCurves) {
                protocol.writeThrottleCurvesAndVerify(pending.bytes, onProgress = { _busyMessage.value = it })
            } else {
                protocol.writeSettingsMemoryAndVerify(pending.bytes) { _busyMessage.value = it }
            }
            _pendingRestore.value = null
            if (pending.isCurves) {
                loadCurveBufferIntoState(verified, isPreview = false)
            } else {
                val group = _matchedController.value?.settingGroup
                _baselineSettingsBytes.value = verified.copyOf()
                _rawSettingsBytes.value = verified.copyOf()
                _pendingChanges.value = emptyList()
                if (group != null) _decodedSettings.value = CobraSettingsDecoder.decode(verified, group, verified)
            }
            _statusBanner.value = "Restored and verified the backup on the ESC"
        }
    }

    /**
     * Loads a .bin backup (made by CobraLink) as unsaved edits: nothing is written until you review
     * the diff and tap Save, which then goes through the normal backup → write → verify path.
     */
    fun stageBackupFile(uri: Uri) {
        viewModelScope.launch {
            val bytes = runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readNBytes(4096) }
                }
            }.getOrNull()
            if (bytes == null) {
                _statusBanner.value = "Couldn't read that file"
                return@launch
            }
            val settingsBaseline = _baselineSettingsBytes.value
            val group = _matchedController.value?.settingGroup
            when {
                bytes.all { (it.toInt() and 0xFF) == 0xFF } -> _statusBanner.value = "That backup is blank (all 0xFF) — not loaded"
                bytes.size == CobraCurveCodec.TOTAL_CURVE_BYTES -> {
                    val baseline = _baselineCurveBytes.value
                    if (baseline == null) {
                        _statusBanner.value = "Read the curves from the ESC first, then load the curve backup"
                        return@launch
                    }
                    val decoded = CobraCurveCodec.decodeAllCurvesOrNull(bytes)
                    if (decoded == null) {
                        _statusBanner.value = "That file isn't a valid curve backup"
                        return@launch
                    }
                    _draftCurveBytes.value = bytes.copyOf()
                    _curveControlPoints.value = decoded.mapValues { (_, samples) -> CobraCurveCodec.extractControlPoints(samples) }
                    _pendingCurveDiffs.value = CobraCurveCodec.computeCurveDiffs(baseline, bytes)
                    _statusBanner.value = "Curve backup loaded as unsaved edits — review, then Save to write it"
                }
                settingsBaseline != null && group != null && bytes.size == settingsBaseline.size -> {
                    _rawSettingsBytes.value = bytes.copyOf()
                    _decodedSettings.value = CobraSettingsDecoder.decode(bytes, group, settingsBaseline)
                    _pendingChanges.value = CobraSettingsDecoder.computeSettingDiffs(settingsBaseline, bytes, group)
                    _statusBanner.value = "Backup loaded: ${_pendingChanges.value.size} difference(s) staged — review, then Save to write it"
                }
                settingsBaseline == null -> _statusBanner.value = "Connect and read the ESC first, then load the backup"
                else -> _statusBanner.value = "That backup is ${bytes.size} B; this ESC's settings are ${settingsBaseline.size} B — wrong ESC model?"
            }
        }
    }

    // ==================== PHASE 3: THROTTLE / BRAKE / REVERSE CURVES ====================

    fun dismissCurveError() {
        _curveErrorMessage.value = null
    }

    fun readCurvesFromEsc() {
        if (connectionState.value != BleConnectionState.READY) {
            val msg = "Connect to your B-Link first"
            _curveErrorMessage.value = msg
            _statusBanner.value = msg
            return
        }
        _curveErrorMessage.value = null
        runExclusive("Reading Throttle / Brake / Reverse curves (1536 B)…") {
            try {
                if (_linkState.value != LinkState.ESTABLISHED) {
                    _busyMessage.value = "Switching ESC into Castle Link mode…"
                    val st = protocol.ensureCastleLinkEstablished(_linkState.value) { l, k ->
                        _linkState.value = l
                        _lockState.value = k
                    }
                    if (st.linkState != LinkState.ESTABLISHED) {
                        armPowerCycleAutoReconnect()
                        val msg = "ESC is in ${st.linkState.label} — power-cycle ESC (auto-reconnecting…)"
                        _curveErrorMessage.value = msg
                        _statusBanner.value = msg
                        return@runExclusive
                    }
                }
                val memSize = (_matchedController.value?.settingGroup?.throttleMemSize ?: 0)
                    .takeIf { it >= CobraCurveCodec.TOTAL_CURVE_BYTES }
                    ?: CobraCurveCodec.TOTAL_CURVE_BYTES
                _curveTransferFraction.value = 0f
                val raw = protocol.readThrottleCurvesMemory(
                    memSize = memSize,
                    preferLargePackets = _useFastLargeDownload.value
                ) { done, total ->
                    _curveTransferFraction.value = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                }
                if (raw.size < CobraCurveCodec.TOTAL_CURVE_BYTES) {
                    val msg = "Incomplete curve data received (${raw.size} B of ${CobraCurveCodec.TOTAL_CURVE_BYTES} B). Retry or power-cycle ESC."
                    trace.error("CURVES", msg)
                    _curveErrorMessage.value = msg
                    _statusBanner.value = msg
                    return@runExclusive
                }
                val allFf = raw.all { (it.toInt() and 0xFF) == 0xFF }
                if (allFf) {
                    val msg = "Curve memory returned all 0xFF — ESC may need a power cycle"
                    trace.warn("CURVES", msg)
                    _curveErrorMessage.value = msg
                    _statusBanner.value = msg
                    return@runExclusive
                }
                val extractedPts = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    val decoded = CobraCurveCodec.decodeAllCurves(raw)
                    decoded.mapValues { (_, samples) ->
                        CobraCurveCodec.extractControlPoints(samples)
                    }
                }
                _isCurvesPreviewMode.value = false
                _baselineCurveBytes.value = raw.copyOf()
                _draftCurveBytes.value = raw.copyOf()
                _curveControlPoints.value = extractedPts
                _pendingCurveDiffs.value = emptyList()
                _curveErrorMessage.value = null
                _statusBanner.value = "Loaded Forward, Brake & Reverse curves (${raw.size} B)"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                val msg = "Could not read curves: ${t.message ?: t.javaClass.simpleName}"
                trace.error("CURVES", msg)
                _curveErrorMessage.value = msg
                _statusBanner.value = msg
            } finally {
                _curveTransferFraction.value = null
            }
        }
    }

    fun loadDemoLinearCurves() {
        _curveErrorMessage.value = null
        val raw = CobraCurveCodec.buildDefaultLinearBytes()
        loadCurveBufferIntoState(raw, isPreview = true)
        _statusBanner.value = "Loaded linear curve preview (connect ESC to read & save live)"
    }

    private fun loadCurveBufferIntoState(raw1536: ByteArray, isPreview: Boolean) {
        if (raw1536.size < CobraCurveCodec.TOTAL_CURVE_BYTES) {
            val msg = "Invalid curve table size (${raw1536.size} B, expected ${CobraCurveCodec.TOTAL_CURVE_BYTES} B)"
            trace.error("CURVES", msg)
            _curveErrorMessage.value = msg
            _statusBanner.value = msg
            return
        }
        val decoded = CobraCurveCodec.decodeAllCurvesOrNull(raw1536)
        if (decoded == null) {
            val msg = "Failed to decode curve table data"
            trace.error("CURVES", msg)
            _curveErrorMessage.value = msg
            _statusBanner.value = msg
            return
        }
        val extractedPts = decoded.mapValues { (_, samples) ->
            CobraCurveCodec.extractControlPoints(samples)
        }
        _isCurvesPreviewMode.value = isPreview
        _baselineCurveBytes.value = raw1536.copyOf()
        _draftCurveBytes.value = raw1536.copyOf()
        _curveControlPoints.value = extractedPts
        _pendingCurveDiffs.value = emptyList()
        _curveErrorMessage.value = null
    }

    fun updateCurveControlPoints(kind: CobraCurveKind, points: List<CurveControlPoint>) {
        val currentDraft = _draftCurveBytes.value ?: return
        val baseline = _baselineCurveBytes.value ?: currentDraft
        val normalized = CobraCurveCodec.normalizeControlPoints(points)
        val interp = _curveInterpolation.value[kind] ?: CurveInterpolation.SMOOTH_SPLINE
        val samples = CobraCurveCodec.evaluateControlPoints(normalized, interp)
        val updated = CobraCurveCodec.patchSingleCurve(currentDraft, kind, samples)

        _curveControlPoints.value = _curveControlPoints.value + (kind to normalized)
        _draftCurveBytes.value = updated
        _pendingCurveDiffs.value = CobraCurveCodec.computeCurveDiffs(baseline, updated)
    }

    fun setCurveInterpolation(kind: CobraCurveKind, mode: CurveInterpolation) {
        _curveInterpolation.value = _curveInterpolation.value + (kind to mode)
        val pts = _curveControlPoints.value[kind] ?: return
        updateCurveControlPoints(kind, pts)
    }

    fun applyCurvePreset(kind: CobraCurveKind, preset: CurvePreset) {
        val pts = CobraCurveCodec.presetControlPoints(preset)
        val mode = if (preset == CurvePreset.LINEAR) CurveInterpolation.LINEAR else CurveInterpolation.SMOOTH_SPLINE
        _curveInterpolation.value = _curveInterpolation.value + (kind to mode)
        updateCurveControlPoints(kind, pts)
        trace.info("UI_CURVE", "Applied preset '${preset.label}' to ${kind.shortLabel}")
    }

    fun applyCurveExpo(kind: CobraCurveKind, expo: Float) {
        val pts = CobraCurveCodec.expoControlPoints(expo)
        val mode = if (kotlin.math.abs(expo) < 0.02f) CurveInterpolation.LINEAR else CurveInterpolation.SMOOTH_SPLINE
        _curveInterpolation.value = _curveInterpolation.value + (kind to mode)
        updateCurveControlPoints(kind, pts)
    }

    fun resetCurveToBaseline(kind: CobraCurveKind) {
        val baseline = _baselineCurveBytes.value ?: return
        val currentDraft = _draftCurveBytes.value ?: return
        val baseSamples = CobraCurveCodec.decodeAllCurves(baseline)[kind] ?: return
        val updated = CobraCurveCodec.patchSingleCurve(currentDraft, kind, baseSamples)
        _curveControlPoints.value = _curveControlPoints.value + (kind to CobraCurveCodec.extractControlPoints(baseSamples))
        _draftCurveBytes.value = updated
        _pendingCurveDiffs.value = CobraCurveCodec.computeCurveDiffs(baseline, updated)
        _statusBanner.value = "Reverted ${kind.label} to ESC baseline"
    }

    fun discardAllCurveChanges() {
        val baseline = _baselineCurveBytes.value ?: return
        loadCurveBufferIntoState(baseline, isPreview = _isCurvesPreviewMode.value)
        _statusBanner.value = "Discarded unsaved curve edits"
    }

    fun backupCurrentCurvesToDownloads() {
        val buf = _baselineCurveBytes.value ?: _draftCurveBytes.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val res = PublicStorageHelper.saveToPublicDownloads(
                context = getApplication(),
                fileName = "cobra5hv_curves_$ts.bin",
                mimeType = "application/octet-stream",
                bytes = buf
            )
            if (res.success) {
                _lastSavedPublicPath.value = res.displayPath
                trace.info("STORAGE", "Saved 1536B curves backup to ${res.displayPath}")
                _statusBanner.value = "Saved 1536B curves backup to ${res.displayPath}"
            } else {
                _statusBanner.value = "Curve backup failed: ${res.error}"
            }
        }
    }

    fun commitStagedCurvesToEsc() {
        if (_isCurvesPreviewMode.value) {
            _statusBanner.value = "Preview mode is read-only — connect to your Cobra 5HV to write curves"
            return
        }
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        val baseline = _baselineCurveBytes.value ?: return
        val draft = _draftCurveBytes.value ?: return
        val diffs = _pendingCurveDiffs.value
        if (diffs.isEmpty()) {
            _statusBanner.value = "No unsaved curve changes to write"
            return
        }

        writeBlockedReason.value?.let {
            _statusBanner.value = it
            return
        }

        runCritical("Backing up & writing ${diffs.size} curve(s)…") {
            _curveTransferFraction.value = 0f
            try {
                _busyMessage.value = "Reading current ESC curves for backup…"
                val onEsc = protocol.readThrottleCurvesMemory(memSize = baseline.size, preferLargePackets = true)
                if (onEsc.all { (it.toInt() and 0xFF) == 0xFF }) {
                    error("ESC returned blank (0xFF) curves — power-cycle the ESC and reconnect before writing")
                }
                if (!onEsc.contentEquals(baseline)) {
                    _baselineCurveBytes.value = onEsc.copyOf()
                    _pendingCurveDiffs.value = CobraCurveCodec.computeCurveDiffs(onEsc, draft)
                    error("Curves on the ESC changed since they were loaded. Your edits were kept — review and save again.")
                }
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val backupPath = saveBackupOrNull("cobralink_curves_backup_$ts.bin", onEsc)
                    ?: error("Couldn't save the pre-write curve backup to Downloads/CobraLink — nothing was written")
                trace.info("CURVES_WRITE", "Pre-write curve backup saved: $backupPath")
                for (d in diffs) {
                    trace.info(
                        "CURVES_WRITE",
                        "Curve change: ${d.kind.label} (${d.changedSamples}/256 pts, max delta %.1f%%)".format(Locale.US, d.maxDeltaPct)
                    )
                }

                val verified = try {
                    protocol.writeThrottleCurvesAndVerify(
                        newCurves = draft,
                        onProgress = { msg -> _busyMessage.value = msg },
                        onFraction = { frac -> _curveTransferFraction.value = frac }
                    )
                } catch (e: Exception) {
                    trace.error("CURVES_WRITE", "Write failed (${e.message}); restoring original curves")
                    _busyMessage.value = "Write failed — restoring your original curves…"
                    val restored = runCatching {
                        protocol.writeThrottleCurvesAndVerify(onEsc, onProgress = { _busyMessage.value = "Restoring: $it" })
                    }
                    if (restored.isSuccess) {
                        _pendingRestore.value = null
                        error("Curve write failed (${e.message}). Your original curves were restored and verified; nothing changed.")
                    }
                    _pendingRestore.value = PendingRestore(isCurves = true, bytes = onEsc, backupPath = backupPath)
                    error("Curve write failed and the automatic restore did not verify. Keep the ESC powered and tap Restore. Backup: $backupPath")
                }
                loadCurveBufferIntoState(verified, isPreview = false)
                val escName = _matchedController.value?.controller?.name ?: "ESC"
                _statusBanner.value = "Saved & verified ${diffs.size} curve(s) on $escName"
            } finally {
                _curveTransferFraction.value = null
            }
        }
    }

    // ==================== PHASE 3: SAVED TUNING PROFILES ====================

    fun saveCurrentAsProfile(rawName: String) {
        val settingsBytes = _rawSettingsBytes.value ?: return
        val cleanName = rawName.trim().ifBlank { "Cobra 5HV Setup" }
        val curvesBytes = _draftCurveBytes.value
        val matched = _matchedController.value
        val decoded = _decodedSettings.value.flatMap { it.settings }
        val summaryParts = buildList {
            decoded.firstOrNull { it.title == "Current Limiting" }?.let { add(it.displayValue) }
            decoded.firstOrNull { it.title == "BEC Voltage" }?.let { add("BEC ${it.displayValue}") }
            decoded.firstOrNull { it.title == "Brake Amount" }?.let { add("Brake ${it.displayValue}") }
            decoded.firstOrNull { it.title == "Auto-Lipo Volts/Cell" }?.let { add(it.displayValue.replace(" Volts/Cell", "V/c")) }
            if (curvesBytes != null) add("+Curves")
        }

        val safeSlug = cleanName.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifBlank { "profile" }
        val id = "${safeSlug}_${System.currentTimeMillis()}"

        val profile = TuningProfile(
            id = id,
            name = cleanName,
            controllerName = matched?.controller?.name ?: "Cobra 5HV",
            firmwareId = _firmwareId.value ?: matched?.firmware?.prefix ?: "",
            createdAtMs = System.currentTimeMillis(),
            settingsHex = TuningProfileStore.bytesToCompactHex(settingsBytes),
            curvesHex = curvesBytes?.let { TuningProfileStore.bytesToCompactHex(it) },
            summary = summaryParts.joinToString(" · ")
        )

        viewModelScope.launch(Dispatchers.IO) {
            TuningProfileStore.saveProfile(profilesDir, profile)
            val jsonBytes = TuningProfileStore.encodeProfileJson(profile).toByteArray()
            val pub = PublicStorageHelper.saveToPublicDownloads(
                context = getApplication(),
                fileName = "cobra5hv_profile_${safeSlug}.json",
                mimeType = "application/json",
                bytes = jsonBytes
            )
            if (pub.success) {
                _lastSavedPublicPath.value = pub.displayPath
            }
            refreshSavedProfiles()
            trace.info("PROFILES", "Saved profile '$cleanName' (settings=${settingsBytes.size}B, curves=${curvesBytes?.size ?: 0}B)")
            _statusBanner.value = "Saved profile '$cleanName'${if (curvesBytes != null) " (Settings + Curves)" else ""}"
        }
    }

    fun stageProfileToEditor(profile: TuningProfile) {
        val currentSettings = _rawSettingsBytes.value
        val baselineSettings = _baselineSettingsBytes.value ?: currentSettings
        val groupDef = _matchedController.value?.settingGroup
        if (currentSettings == null || baselineSettings == null || groupDef == null) {
            _statusBanner.value = "Connect to your Cobra 5HV (or open Preview) before loading a profile"
            return
        }
        try {
            val profileBytes = profile.settingsBytes()
            val merged = CobraSettingsDecoder.applyProfilePreservingCalibration(
                currentEeprom = currentSettings,
                profileEeprom = profileBytes,
                groupDef = groupDef
            )
            _rawSettingsBytes.value = merged
            _decodedSettings.value = CobraSettingsDecoder.decode(merged, groupDef, baselineSettings)
            val settingsDiffs = CobraSettingsDecoder.computeSettingDiffs(baselineSettings, merged, groupDef)
            _pendingChanges.value = settingsDiffs

            var curveMsg = ""
            val profileCurves = profile.curvesBytes()
            val baseCurves = _baselineCurveBytes.value
            if (profileCurves != null && profileCurves.size == CobraCurveCodec.TOTAL_CURVE_BYTES) {
                if (baseCurves != null) {
                    val decoded = CobraCurveCodec.decodeAllCurves(profileCurves)
                    _curveControlPoints.value = decoded.mapValues { (_, s) -> CobraCurveCodec.extractControlPoints(s) }
                    _draftCurveBytes.value = profileCurves.copyOf()
                    val cDiffs = CobraCurveCodec.computeCurveDiffs(baseCurves, profileCurves)
                    _pendingCurveDiffs.value = cDiffs
                    if (cDiffs.isNotEmpty()) curveMsg = " + ${cDiffs.size} curve(s)"
                } else {
                    loadCurveBufferIntoState(profileCurves, isPreview = _isSettingsPreviewMode.value)
                    curveMsg = " (curves loaded)"
                }
            }

            trace.info("PROFILES", "Staged profile '${profile.name}': ${settingsDiffs.size} setting change(s)$curveMsg (Tx Cal preserved)")
            _statusBanner.value = if (settingsDiffs.isEmpty() && curveMsg.isEmpty()) {
                "Profile '${profile.name}' already matches current ESC settings"
            } else {
                "Staged '${profile.name}': ${settingsDiffs.size} setting change(s)$curveMsg (radio cal preserved) — tap Review & Save"
            }
        } catch (e: Exception) {
            _statusBanner.value = "Could not load profile: ${e.message}"
        }
    }

    fun deleteProfile(profile: TuningProfile) {
        viewModelScope.launch(Dispatchers.IO) {
            TuningProfileStore.deleteProfile(profilesDir, profile.id)
            refreshSavedProfiles()
            trace.info("PROFILES", "Deleted profile '${profile.name}'")
            _statusBanner.value = "Deleted profile '${profile.name}'"
        }
    }

    fun importProfileFromJson(rawJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val parsed = TuningProfileStore.decodeProfileJson(rawJson)
                val imported = parsed.copy(
                    id = "imp_${System.currentTimeMillis()}",
                    createdAtMs = System.currentTimeMillis()
                )
                TuningProfileStore.saveProfile(profilesDir, imported)
                refreshSavedProfiles()
                trace.info(
                    "PROFILES",
                    "Imported profile '${imported.name}' (settings=${imported.settingsBytes().size}B, curves=${imported.curvesBytes()?.size ?: 0}B)"
                )
                _statusBanner.value = "Imported profile '${imported.name}'"
            } catch (e: Exception) {
                trace.warn("PROFILES", "Profile import failed: ${e.message}")
                _statusBanner.value = "Invalid profile JSON: ${e.message}"
            }
        }
    }

    private fun refreshSavedProfiles() {
        _savedProfiles.value = TuningProfileStore.listProfiles(profilesDir)
    }

    fun queryEscDataLogs() {
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        runExclusive("Querying ESC data log sessions…") {
            if (_linkState.value != LinkState.ESTABLISHED) {
                _busyMessage.value = "Switching ESC into Castle Link mode…"
                val st = protocol.ensureCastleLinkEstablished(_linkState.value) { l, k ->
                    _linkState.value = l
                    _lockState.value = k
                }
                if (st.linkState != LinkState.ESTABLISHED) {
                    armPowerCycleAutoReconnect()
                    _statusBanner.value = "ESC is still in ${st.linkState.label} — power-cycle ESC before scanning logs."
                    return@runExclusive
                }
            }
            cachedLoggerCal = try {
                protocol.queryLoggerCalibration()
            } catch (e: Exception) {
                trace.warn("DATALOG", "Calibration query skipped: ${e.message}")
                0
            }
            val sessions = protocol.querySessionHeaders()
            _escSessions.value = sessions
            _statusBanner.value = if (sessions.isEmpty()) {
                "No recorded data log sessions found on ESC"
            } else {
                "Found ${sessions.size} data log session(s) on ESC"
            }
        }
    }

    fun downloadAllEscSessions() {
        val sessions = _escSessions.value
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        if (sessions.isEmpty()) {
            _statusBanner.value = "Tap Scan ESC Logs first"
            return
        }
        runExclusive("Pulling all ${sessions.size} ESC session(s)…") {
            val t0 = System.currentTimeMillis()
            var pulled = 0
            try {
                for ((i, header) in sessions.withIndex()) {
                    _busyMessage.value = "Pulling session ${i + 1}/${sessions.size} (#${header.index}, ${header.byteLength} B)…"
                    _downloadProgress.value = DownloadProgress(header.index, 0, header.byteLength)
                    val raw = protocol.downloadSessionRaw(
                        session = header,
                        preferLargePackets = _useFastLargeDownload.value
                    ) { done, total ->
                        _downloadProgress.value = DownloadProgress(header.index, done, total)
                    }
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val baseName = "cobra5hv_s${header.index}_$ts"
                    val fileName = "$baseName.bin"
                    withContext(Dispatchers.IO) { File(logsDir, fileName).writeBytes(raw) }

                    val parsed = withContext(Dispatchers.Default) {
                        PsocLogParser.parse(
                            raw = raw,
                            factors = currentLogFactors(),
                            currentCalibration = cachedLoggerCal,
                            sessionId = fileName,
                            sessionName = "ESC Session #${header.index} ($ts)"
                        )
                    }
                    withContext(Dispatchers.IO) {
                        val app = getApplication<Application>()
                        val b = PublicStorageHelper.saveToPublicDownloads(app, fileName, "application/octet-stream", raw)
                        val csvBytes = parsed.toCsv(poleCount = _poleCount.value, useFahrenheit = _useFahrenheit.value).toByteArray()
                        PublicStorageHelper.saveToPublicDownloads(app, "$baseName.csv", "text/csv", csvBytes)
                        if (b.success) _lastSavedPublicPath.value = b.displayPath
                    }
                    _activeRawBytes.value = raw
                    _activeLog.value = parsed
                    pulled++
                }
                refreshSavedLogs()
                val elapsedSec = (System.currentTimeMillis() - t0) / 1000.0
                trace.info("DATALOG", "Batch pulled $pulled/${sessions.size} sessions in %.1fs".format(Locale.US, elapsedSec))
                _statusBanner.value = "Pulled all $pulled session(s) in %.1fs · Saved to ${PublicStorageHelper.DISPLAY_FOLDER}/".format(Locale.US, elapsedSec)
            } finally {
                _downloadProgress.value = null
            }
        }
    }

    fun renameSavedLog(meta: SavedLogMeta, newName: String, newTag: String) {
        viewModelScope.launch(Dispatchers.IO) {
            LogMetadataStore.saveEntry(logsDir, meta.fileName, newName, newTag)
            val clean = newName.trim().ifBlank { meta.fileName.removeSuffix(".bin").replace('_', ' ') }
            if (_activeLog.value?.id == meta.id) {
                _activeLog.value = _activeLog.value?.copy(name = clean)
            }
            if (_compareLog.value?.id == meta.id) {
                _compareLog.value = _compareLog.value?.copy(name = clean)
            }
            refreshSavedLogs()
            trace.info("UI_DATALOG", "Renamed log '${meta.fileName}' -> '$clean' [tag='${newTag.trim()}']")
            _statusBanner.value = "Updated log label: $clean"
        }
    }

    fun buildActiveRunSummaryText(): String? {
        val active = _activeLog.value ?: return null
        val tag = _savedLogs.value.firstOrNull { it.id == active.id }?.tag.orEmpty()
        trace.info("UI_DATALOG", "Generated shareable run summary for '${active.name}'")
        return LogMetadataStore.formatRunSummaryCard(
            session = active,
            poleCount = _poleCount.value,
            useFahrenheit = _useFahrenheit.value,
            gearing = _gearingConfig.value,
            tag = tag
        )
    }

    fun downloadEscSession(header: SessionHeaderInfo) {
        if (connectionState.value != BleConnectionState.READY) {
            _statusBanner.value = "Connect to your B-Link first"
            return
        }
        runExclusive("Downloading Session #${header.index} (${header.byteLength} B)…") {
            try {
                _downloadProgress.value = DownloadProgress(header.index, 0, header.byteLength)
                val raw = protocol.downloadSessionRaw(
                    session = header,
                    preferLargePackets = _useFastLargeDownload.value
                ) { done, total ->
                    _downloadProgress.value = DownloadProgress(header.index, done, total)
                }

                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val baseName = "cobra5hv_s${header.index}_$ts"
                val fileName = "$baseName.bin"
                val outFile = File(logsDir, fileName)
                withContext(Dispatchers.IO) { outFile.writeBytes(raw) }
                refreshSavedLogs()

                val factors = currentLogFactors()
                val parsed = withContext(Dispatchers.Default) {
                    PsocLogParser.parse(
                        raw = raw,
                        factors = factors,
                        currentCalibration = cachedLoggerCal,
                        sessionId = fileName,
                        sessionName = "ESC Session #${header.index} ($ts)"
                    )
                }

                // Automatically save BOTH raw .bin AND decoded .csv to public Downloads/CobraLink/
                val (binRes, csvRes) = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val b = PublicStorageHelper.saveToPublicDownloads(
                        context = app,
                        fileName = fileName,
                        mimeType = "application/octet-stream",
                        bytes = raw
                    )
                    val csvBytes = parsed.toCsv(poleCount = _poleCount.value, useFahrenheit = _useFahrenheit.value).toByteArray()
                    val c = PublicStorageHelper.saveToPublicDownloads(
                        context = app,
                        fileName = "$baseName.csv",
                        mimeType = "text/csv",
                        bytes = csvBytes
                    )
                    b to c
                }

                if (binRes.success) {
                    _lastSavedPublicPath.value = binRes.displayPath
                    trace.info("STORAGE", "Saved raw log to ${binRes.displayPath}")
                } else {
                    trace.warn("STORAGE", "Public .bin save failed: ${binRes.error}")
                }
                if (csvRes.success) {
                    trace.info("STORAGE", "Saved decoded CSV to ${csvRes.displayPath}")
                }

                _activeRawBytes.value = raw
                _activeLog.value = parsed
                trace.info("DATALOG", "Decoded Session #${header.index}: ${parsed.diagnosticNote}")
                val whereNote = if (binRes.success) " · Saved to ${PublicStorageHelper.DISPLAY_FOLDER}/" else ""
                _statusBanner.value = "Decoded ${parsed.points.size} samples (%.1fs)$whereNote".format(Locale.US, parsed.durationSec)
            } finally {
                _downloadProgress.value = null
            }
        }
    }

    fun selectCompareLog(meta: SavedLogMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(logsDir, meta.fileName)
            if (!file.exists()) return@launch
            val raw = file.readBytes()
            val parsed = PsocLogParser.parse(
                raw = raw,
                factors = currentLogFactors(),
                sessionId = meta.id,
                sessionName = meta.displayName
            )
            _compareLog.value = parsed
            _statusBanner.value = "Comparing against ${meta.displayName}"
        }
    }

    fun clearCompareLog() {
        _compareLog.value = null
    }

    fun openSavedLog(meta: SavedLogMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(logsDir, meta.fileName)
            if (!file.exists()) return@launch
            val raw = file.readBytes()
            val parsed = PsocLogParser.parse(
                raw = raw,
                factors = currentLogFactors(),
                sessionId = meta.id,
                sessionName = meta.displayName
            )
            _activeRawBytes.value = raw
            _activeLog.value = parsed
            _statusBanner.value = "Loaded ${meta.displayName}: ${parsed.points.size} samples (%.1fs)".format(Locale.US, parsed.durationSec)
        }
    }

    fun exportSavedLogToDownloads(meta: SavedLogMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(logsDir, meta.fileName)
            if (!file.exists()) return@launch
            val raw = file.readBytes()
            val parsed = PsocLogParser.parse(
                raw = raw,
                factors = currentLogFactors(),
                sessionId = meta.id,
                sessionName = meta.displayName
            )
            val baseName = meta.fileName.removeSuffix(".bin")
            val app = getApplication<Application>()
            val binRes = PublicStorageHelper.saveToPublicDownloads(app, meta.fileName, "application/octet-stream", raw)
            val csvRes = PublicStorageHelper.saveToPublicDownloads(
                app,
                "$baseName.csv",
                "text/csv",
                parsed.toCsv(poleCount = _poleCount.value, useFahrenheit = _useFahrenheit.value).toByteArray()
            )
            if (binRes.success) {
                _lastSavedPublicPath.value = binRes.displayPath
                trace.info("STORAGE", "Exported ${meta.fileName} & $baseName.csv to ${PublicStorageHelper.DISPLAY_FOLDER}/")
                _statusBanner.value = "Saved ${meta.fileName} & .csv to ${PublicStorageHelper.DISPLAY_FOLDER}/"
            } else {
                _statusBanner.value = "Export failed: ${binRes.error}"
            }
        }
    }

    fun exportActiveLogToDownloads() {
        val active = _activeLog.value ?: return
        val raw = _activeRawBytes.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val baseName = active.id.removeSuffix(".bin").replace(Regex("[^A-Za-z0-9_\\-]"), "_")
            val app = getApplication<Application>()
            val binRes = PublicStorageHelper.saveToPublicDownloads(app, "$baseName.bin", "application/octet-stream", raw)
            val csvRes = PublicStorageHelper.saveToPublicDownloads(
                app,
                "$baseName.csv",
                "text/csv",
                active.toCsv(poleCount = _poleCount.value, useFahrenheit = _useFahrenheit.value).toByteArray()
            )
            if (binRes.success && csvRes.success) {
                _lastSavedPublicPath.value = binRes.displayPath
                trace.info("STORAGE", "Exported $baseName.bin & .csv to ${PublicStorageHelper.DISPLAY_FOLDER}/")
                _statusBanner.value = "Saved .bin & .csv to ${PublicStorageHelper.DISPLAY_FOLDER}/"
            } else {
                _statusBanner.value = "Export error: ${binRes.error ?: csvRes.error}"
            }
        }
    }

    fun saveDiagnosticReportToDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "CobraLink_Debug_v${BuildConfig.VERSION_NAME}_$ts.txt"
            val report = buildFullDiagnosticReport()
            val res = PublicStorageHelper.saveToPublicDownloads(
                context = getApplication(),
                fileName = fileName,
                mimeType = "text/plain",
                bytes = report.toByteArray()
            )
            if (res.success) {
                _lastSavedPublicPath.value = res.displayPath
                trace.info("STORAGE", "Saved debug report to ${res.displayPath}")
                _statusBanner.value = "Saved debug report to ${res.displayPath}"
            } else {
                _statusBanner.value = "Failed to save debug report: ${res.error}"
            }
        }
    }

    fun getSavedLogFile(meta: SavedLogMeta): File = File(logsDir, meta.fileName)

    fun deleteSavedLog(meta: SavedLogMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            File(logsDir, meta.fileName).delete()
            LogMetadataStore.removeEntry(logsDir, meta.fileName)
            if (_activeLog.value?.id == meta.id) {
                _activeLog.value = null
                _activeRawBytes.value = null
            }
            if (_compareLog.value?.id == meta.id) {
                _compareLog.value = null
            }
            refreshSavedLogs()
        }
    }

    fun loadDemoCobra5HvLog() {
        viewModelScope.launch(Dispatchers.Default) {
            val (raw, parsed) = PsocLogParser.buildAndParseDemoCobra5HvSession()
            _activeRawBytes.value = raw
            _activeLog.value = parsed
            trace.info("DEMO", "Generated & parsed real v7 PSOC demo binary (${raw.size}B -> ${parsed.points.size} samples)")
            _statusBanner.value = "Loaded Demo Cobra 5HV 8S Run (${parsed.points.size} samples @ 10Hz)"
        }
    }

    fun loadDemoCobra5HvSettings() {
        viewModelScope.launch(Dispatchers.Default) {
            val matched = cobraDb?.defaultCobra5Hv() ?: return@launch
            val defaults = CobraSettingsDecoder.buildDefaultEeprom(matched.settingGroup)
            _matchedController.value = matched
            _firmwareId.value = "${matched.firmware.prefix} (Preview)"
            _isSettingsPreviewMode.value = true
            _baselineSettingsBytes.value = defaults.copyOf()
            _rawSettingsBytes.value = defaults.copyOf()
            _pendingChanges.value = emptyList()
            _decodedSettings.value = CobraSettingsDecoder.decode(defaults, matched.settingGroup, defaults)
            _statusBanner.value = "Loaded Cobra 5HV factory-default preview"
        }
    }

    fun clearTrace() = trace.clear()
    fun exportTraceText(): String = trace.exportText()

    fun buildFullDiagnosticReport(): String {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        val matched = _matchedController.value
        val rawSettings = _rawSettingsBytes.value
        val decodedGroups = _decodedSettings.value
        val escSessionsList = _escSessions.value
        val active = _activeLog.value
        val activeRaw = _activeRawBytes.value
        val gattChars = ble.gattCharacteristicsSummary.value.ifEmpty { ble.lastGattCharacteristicsSummary.value }
        val devLabel = connectedDeviceName.value ?: ble.lastConnectedDeviceName.value?.let { "$it (last session)" } ?: "<none>"
        val mtuVal = if (connectionState.value == BleConnectionState.READY) negotiatedMtu.value else ble.lastNegotiatedMtu.value

        val dm = getApplication<Application>().resources.displayMetrics
        val cfg = getApplication<Application>().resources.configuration
        sb.appendLine("====================================================")
        sb.appendLine("COBRALINK DIAGNOSTIC REPORT")
        sb.appendLine("====================================================")
        sb.appendLine("Generated:       $now")
        sb.appendLine("App Version:     v${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE})")
        sb.appendLine("Device:          ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("Android OS:      Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        sb.appendLine("Display:         ${dm.widthPixels}x${dm.heightPixels} @ ${String.format(Locale.US, "%.2f", dm.density)}x (fontScale=${String.format(Locale.US, "%.2f", cfg.fontScale)})")
        sb.appendLine("Offline DB:      v${cobraDb?.dbVersion ?: -1}")
        val g = _gearingConfig.value
        sb.appendLine("Gearing Prefs:   ${g.pinionTeeth}T/${g.spurTeeth}T · Diff ${String.format(Locale.US, "%.2f", g.diffRatio)} · Tire ${g.tireDiameterMm.toInt()}mm (FDR ${String.format(Locale.US, "%.2f", g.finalDriveRatio)})")
        sb.appendLine()

        sb.appendLine("--- BLE CONNECTION & GATT ---")
        sb.appendLine("State:           ${connectionState.value}")
        sb.appendLine("Device:          $devLabel")
        sb.appendLine("Negotiated MTU:  $mtuVal B")
        sb.appendLine("Keepalive Polls: ${ble.keepaliveCount.value} (1.0s CTRL_REQ_LINK_STATE)")
        sb.appendLine("Link State:      ${_linkState.value.label}")
        sb.appendLine("Lock State:      ${_lockState.value.label}")
        sb.appendLine("Transfer Mode:   ${if (_useFastLargeDownload.value) "Fast 128B (LARG)" else "Safe 8B (CLSC)"}")
        if (gattChars.isEmpty()) {
            sb.appendLine("GATT Chars:      <none discovered>")
        } else {
            sb.appendLine("GATT Chars (${gattChars.size}):")
            gattChars.forEach { sb.appendLine("  - $it") }
        }
        sb.appendLine()

        sb.appendLine("--- ESC IDENTITY ---")
        sb.appendLine("B-Link FW:       ${_blinkVersion.value ?: "<unknown>"}")
        sb.appendLine("Raw FW ID:       ${_firmwareId.value ?: "<none>"}")
        if (matched != null) {
            sb.appendLine("Controller:      ${matched.controller.name} (exactMatch=${matched.exactMatch})")
            sb.appendLine("Firmware:        v${matched.firmware.version} (prefix=${matched.firmware.prefix})")
            sb.appendLine("Settings Size:   ${matched.settingGroup.settingsMemSize} B")
        } else {
            sb.appendLine("Controller:      <unmatched>")
        }
        sb.appendLine()

        sb.appendLine("--- SETTINGS EEPROM ---")
        if (rawSettings == null) {
            sb.appendLine("Status:          <not read yet>")
        } else {
            val totalSettings = decodedGroups.sumOf { it.settings.size }
            val modifiedCount = decodedGroups.sumOf { g -> g.settings.count { it.isModifiedFromDefault } }
            sb.appendLine("Bytes Read:      ${rawSettings.size} B")
            sb.appendLine("Raw Hex:         ${CastlePackets.toHex(rawSettings, rawSettings.size)}")
            sb.appendLine("Decoded:         $totalSettings settings across ${decodedGroups.size} groups ($modifiedCount modified)")
            for (g in decodedGroups) {
                for (s in g.settings) {
                    val modTag = if (s.isModifiedFromDefault) " *" else ""
                    sb.appendLine("  [${g.name}] ${s.title} = ${s.displayValue}$modTag (raw=${s.rawHex}/${s.rawInt})")
                }
            }
        }
        sb.appendLine()

        sb.appendLine("--- CURVES & PROFILES ---")
        val curveBuf = _draftCurveBytes.value
        if (curveBuf == null) {
            sb.appendLine("Curves Loaded:   <not read yet>")
        } else {
            sb.appendLine("Curves Loaded:   ${curveBuf.size} B (preview=${_isCurvesPreviewMode.value}, pendingDiffs=${_pendingCurveDiffs.value.size})")
            sb.appendLine("Curves Head 16B: ${CastlePackets.toHex(curveBuf, 16)}")
        }
        sb.appendLine("Saved Profiles:  ${_savedProfiles.value.size}")
        sb.appendLine()

        sb.appendLine("--- DATA LOGS ---")
        sb.appendLine("Logger Cal Raw:  0x%06X ($cachedLoggerCal)".format(cachedLoggerCal))
        sb.appendLine("Public Folder:   ${PublicStorageHelper.DISPLAY_FOLDER}/")
        sb.appendLine("ESC Sessions:    ${escSessionsList.size}")
        for (s in escSessionsList) {
            sb.appendLine("  #${s.index}: head=0x%04X len=${s.byteLength}B b11=0x%02X b12=0x%02X".format(s.head, s.extraByte11, s.extraByte12))
        }
        sb.appendLine("Saved on Phone:  ${_savedLogs.value.size}")
        if (active != null) {
            sb.appendLine("Active Log:      ${active.name}")
            sb.appendLine("  Version/Rate:  v${active.logVersion} @ ${active.sampleRateHz} Hz (${active.points.size} pts, ${String.format(Locale.US, "%.1f", active.durationSec)}s)")
            sb.appendLine("  Parser Note:   ${active.diagnosticNote}")
            if (activeRaw != null) {
                sb.appendLine("  Raw Head 64B:  ${CastlePackets.toHex(activeRaw, 64)}")
            }
            active.points.take(3).forEachIndexed { idx, pt ->
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  Sample[%d]: t=%.2fs V=%.2fV I=%.1fA RPM=%.0f ESC=%.1fC MOT=%.1fC BEC=%.2fV Thr=%.2fms",
                        idx, pt.timeSec, pt.voltageV, pt.currentA, pt.mechanicalRpm(_poleCount.value),
                        pt.escTempC, pt.motorTempC, pt.becVoltageV, pt.throttleMs
                    )
                )
            }
        }
        sb.appendLine()

        sb.appendLine("--- FULL BLE TRACE (${traceEntries.value.size} events) ---")
        sb.append(trace.exportText())
        return sb.toString()
    }

    fun createDiagnosticReportFile(): File {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val report = buildFullDiagnosticReport()
        return writeExportFile("CobraLink_Debug_v${BuildConfig.VERSION_NAME}_$ts.txt", report.toByteArray())
    }

    fun writeExportFile(fileName: String, bytes: ByteArray): File {
        val exportDir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, fileName)
        file.writeBytes(bytes)
        return file
    }

    private fun currentLogFactors(): LogCalibrationFactors {
        return _matchedController.value?.settingGroup?.logFactors?.toCalibrationFactors()
            ?: cobraDb?.defaultCobra5Hv()?.settingGroup?.logFactors?.toCalibrationFactors()
            ?: LogCalibrationFactors()
    }

    private fun refreshSavedLogs() {
        val metaMap = LogMetadataStore.load(logsDir)
        val files = logsDir.listFiles { f -> f.isFile && f.name.endsWith(".bin") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        _savedLogs.value = files.map { f ->
            val custom = metaMap[f.name]
            SavedLogMeta(
                id = f.name,
                fileName = f.name,
                displayName = custom?.customName?.takeIf { it.isNotBlank() }
                    ?: f.name.removeSuffix(".bin").replace('_', ' '),
                tag = custom?.tag.orEmpty(),
                sizeBytes = f.length().toInt(),
                timestampMs = f.lastModified()
            )
        }
    }

    private fun runExclusive(message: String, block: suspend () -> Unit) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = message
            try {
                block()
            } catch (e: Exception) {
                trace.error("OP_ERROR", e.message ?: e.javaClass.simpleName)
                _statusBanner.value = "Error: ${e.message ?: "Operation failed"}"
            } finally {
                _isBusy.value = false
                _busyMessage.value = null
            }
        }
    }

    override fun onCleared() {
        cancelPowerCycleAutoReconnect()
        ble.stopScan()
        val running = criticalJob
        if (running != null && running.isActive) {
            // Never drop the link in the middle of an ESC write: disconnect once it has finished.
            running.invokeOnCompletion { ble.disconnect() }
        } else {
            ble.disconnect()
        }
        super.onCleared()
    }

    private fun writeBlockReasonFor(m: MatchedController?, fw: String?): String? = when {
        m == null -> "ESC not identified yet — writing is disabled"
        !m.exactMatch -> "Firmware '${fw.orEmpty().trim()}' isn't in CobraLink's database. Settings are shown with the closest " +
            "${m.controller.name} layout for reference only; writing is disabled so nothing lands at the wrong address."
        else -> null
    }

    /** Like runExclusive, but immune to screen/ViewModel teardown (see criticalScope). */
    private fun runCritical(message: String, block: suspend () -> Unit) {
        if (_isBusy.value) return
        criticalJob = criticalScope.launch {
            _isBusy.value = true
            _busyMessage.value = message
            try {
                withContext(NonCancellable) { block() }
            } catch (e: Exception) {
                trace.error("OP_ERROR", e.message ?: e.javaClass.simpleName)
                _statusBanner.value = "Error: ${e.message ?: "Operation failed"}"
            } finally {
                _isBusy.value = false
                _busyMessage.value = null
            }
        }
    }

    private suspend fun saveBackupOrNull(fileName: String, bytes: ByteArray): String? {
        val res = withContext(Dispatchers.IO) {
            PublicStorageHelper.saveToPublicDownloads(
                context = getApplication(),
                fileName = fileName,
                mimeType = "application/octet-stream",
                bytes = bytes
            )
        }
        return if (res.success) res.displayPath.also { _lastSavedPublicPath.value = it } else {
            trace.error("BACKUP", "Backup '$fileName' failed: ${res.error}")
            null
        }
    }

    companion object {
        private const val KEY_PIN = "blink_pin"
        private const val KEY_POLES = "motor_pole_count"
        private const val KEY_FAHRENHEIT = "use_fahrenheit"
        private const val KEY_FAST_LARGE = "use_fast_large_download_v2"
        private const val KEY_LAST_ADDR = "last_blink_addr"
        private const val KEY_LAST_NAME = "last_blink_name"
        private const val KEY_GEAR_PINION = "gear_pinion"
        private const val KEY_GEAR_SPUR = "gear_spur"
        private const val KEY_GEAR_DIFF = "gear_diff_ratio"
        private const val KEY_GEAR_TIRE_MM = "gear_tire_mm"
        private const val KEY_AUTO_CONNECT = "auto_connect_last_blink"
        private const val KEY_AUTO_SCAN_ON_LAUNCH = "auto_scan_on_launch"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_DEVICE_ALIASES = "blink_device_aliases_json"
    }
}
