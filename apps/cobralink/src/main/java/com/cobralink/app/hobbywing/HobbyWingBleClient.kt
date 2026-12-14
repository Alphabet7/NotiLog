package com.cobralink.app.hobbywing

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class HobbyWingConnState(val label: String) {
    DISCONNECTED("Disconnected"),
    SCANNING("Scanning"),
    CONNECTING("Connecting"),
    AUTHENTICATING("Authenticating"),
    READY("Connected"),
    DEMO("Bench Demo")
}

enum class HobbyWingProtocolMode(val label: String) {
    AUTO("Auto"),
    CLASSIC("Classic OTA"),
    HBUS("HBUS G2/G3")
}

data class HobbyWingBleDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val hasF1F0Service: Boolean,
    val device: BluetoothDevice
)

data class HobbyWingEscInfo(
    val modelName: String = "Not probed",
    val hardwareId: String = "—",
    val firmwareVersion: String = "—",
    val detectedProtocol: String = "Auto",
    val deviceId: Int = 1
)

data class HobbyWingLiveMonitor(
    val voltageV: Float = 0f,
    val throttlePct: Int = 0,
    val rpm: Int = 0,
    val escTempC: Float = 0f,
    val motorTempC: Float = 0f,
    val updatedAt: String = "—"
)

data class HobbyWingTraceEntry(
    val id: Long,
    val time: String,
    val dir: String, // TX, RX, INFO, ERR
    val message: String,
    val hex: String = ""
)

/**
 * Isolated ViewModel + BLE GATT client for Experimental HobbyWing ESC integration.
 * Never touches Castle/CobraLink BLE state or storage.
 */
@SuppressLint("MissingPermission")
class HobbyWingViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx: Context = application.applicationContext
    private val btManager = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter

    private val _connState = MutableStateFlow(HobbyWingConnState.DISCONNECTED)
    val connState: StateFlow<HobbyWingConnState> = _connState.asStateFlow()

    private val _devices = MutableStateFlow<List<HobbyWingBleDevice>>(emptyList())
    val devices: StateFlow<List<HobbyWingBleDevice>> = _devices.asStateFlow()

    private val _showAllBle = MutableStateFlow(false)
    val showAllBle: StateFlow<Boolean> = _showAllBle.asStateFlow()

    private val _otaPassword = MutableStateFlow(HobbyWingProtocol.DEFAULT_OTA_PASSWORD)
    val otaPassword: StateFlow<String> = _otaPassword.asStateFlow()

    private val _protocolMode = MutableStateFlow(HobbyWingProtocolMode.AUTO)
    val protocolMode: StateFlow<HobbyWingProtocolMode> = _protocolMode.asStateFlow()

    private val _escInfo = MutableStateFlow(HobbyWingEscInfo())
    val escInfo: StateFlow<HobbyWingEscInfo> = _escInfo.asStateFlow()

    private val _catalogProfiles = MutableStateFlow<List<HobbyWingEscProfile>>(emptyList())
    val catalogProfiles: StateFlow<List<HobbyWingEscProfile>> = _catalogProfiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<HobbyWingEscProfile?>(null)
    val activeProfile: StateFlow<HobbyWingEscProfile?> = _activeProfile.asStateFlow()

    private val _paramValues = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val paramValues: StateFlow<Map<Int, Int>> = _paramValues.asStateFlow()

    private val _pendingChanges = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val pendingChanges: StateFlow<Map<Int, Int>> = _pendingChanges.asStateFlow()

    private val _liveMonitor = MutableStateFlow(HobbyWingLiveMonitor())
    val liveMonitor: StateFlow<HobbyWingLiveMonitor> = _liveMonitor.asStateFlow()

    private val _monitorPolling = MutableStateFlow(false)
    val monitorPolling: StateFlow<Boolean> = _monitorPolling.asStateFlow()

    private val _trace = MutableStateFlow<List<HobbyWingTraceEntry>>(emptyList())
    val trace: StateFlow<List<HobbyWingTraceEntry>> = _trace.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var dataTxChar: BluetoothGattCharacteristic? = null
    private var dataRxChar: BluetoothGattCharacteristic? = null
    private var cmdTxChar: BluetoothGattCharacteristic? = null
    private var cmdRxChar: BluetoothGattCharacteristic? = null
    private var pendingEnableDataRx = false
    private var traceSeq = 0L
    private var scanStopJob: Job? = null
    private var monitorJob: Job? = null
    private val rxStreamBuffer = ArrayList<Byte>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = HobbyWingCatalog.loadProfiles(ctx)
            _catalogProfiles.value = loaded
            if (_activeProfile.value == null && loaded.isNotEmpty()) {
                _activeProfile.value = loaded.first()
            }
        }
    }

    fun setShowAllBle(showAll: Boolean) {
        _showAllBle.value = showAll
    }

    fun setOtaPassword(pwd: String) {
        _otaPassword.value = pwd.take(12)
    }

    fun setProtocolMode(mode: HobbyWingProtocolMode) {
        _protocolMode.value = mode
        log("INFO", "Protocol mode set to ${mode.label}")
    }

    fun selectCatalogProfile(profile: HobbyWingEscProfile) {
        _activeProfile.value = profile
        val defaults = profile.items.associate { it.index to it.min }
        _paramValues.value = defaults
        _pendingChanges.value = emptyMap()
        log("INFO", "Selected catalog profile: ${profile.displayName} (${profile.items.size} items)")
    }

    fun setPendingParam(index: Int, value: Int) {
        val current = _paramValues.value[index]
        val next = _pendingChanges.value.toMutableMap()
        if (current == value) {
            next.remove(index)
        } else {
            next[index] = value
        }
        _pendingChanges.value = next
    }

    fun startScan() {
        val scanner = btAdapter?.bluetoothLeScanner
        if (scanner == null || btAdapter?.isEnabled != true) {
            log("ERR", "Bluetooth adapter is disabled or unavailable.")
            return
        }
        stopScan()
        _devices.value = emptyList()
        _connState.value = HobbyWingConnState.SCANNING
        log("INFO", "Scanning for HobbyWing OTA BLE modules (F1F0 / HW-* / BLE-LINK)...")

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching {
            scanner.startScan(null, settings, scanCallback)
        }.onFailure {
            log("ERR", "BLE scan failed: ${it.message}")
            _connState.value = HobbyWingConnState.DISCONNECTED
            return
        }

        scanStopJob = viewModelScope.launch {
            delay(12_000L)
            stopScan()
        }
    }

    fun stopScan() {
        scanStopJob?.cancel()
        scanStopJob = null
        runCatching { btAdapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        if (_connState.value == HobbyWingConnState.SCANNING) {
            _connState.value = HobbyWingConnState.DISCONNECTED
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val name = result.scanRecord?.deviceName ?: dev.name ?: "Unnamed BLE"
            val uuids = result.scanRecord?.serviceUuids.orEmpty()
            val hasF1F0 = uuids.any { it == ParcelUuid(HobbyWingProtocol.DATA_SERVICE_UUID) }
            val looksHw = hasF1F0 ||
                name.startsWith("HW-", ignoreCase = true) ||
                name.startsWith("HW_", ignoreCase = true) ||
                name.contains("HOBBYWING", ignoreCase = true) ||
                name.contains("BLE-LINK", ignoreCase = true) ||
                name.contains("OTA", ignoreCase = true)

            if (!_showAllBle.value && !looksHw) return

            val entry = HobbyWingBleDevice(
                name = name,
                address = dev.address,
                rssi = result.rssi,
                hasF1F0Service = hasF1F0,
                device = dev
            )
            val current = _devices.value.toMutableList()
            val idx = current.indexOfFirst { it.address == entry.address }
            if (idx >= 0) current[idx] = entry else current.add(entry)
            _devices.value = current.sortedByDescending { it.rssi }
        }
    }

    fun connect(target: HobbyWingBleDevice) {
        stopScan()
        disconnect()
        _connState.value = HobbyWingConnState.CONNECTING
        log("INFO", "Connecting to ${target.name} (${target.address})...")
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            target.device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            target.device.connectGatt(ctx, false, gattCallback)
        }
    }

    fun connectDemo(profileId: String) {
        stopScan()
        disconnect()
        val profiles = _catalogProfiles.value.ifEmpty { HobbyWingCatalog.builtInDemoProfiles }
        val profile = profiles.firstOrNull { it.id == profileId } ?: profiles.first()
        _activeProfile.value = profile
        _paramValues.value = profile.items.associate { it.index to it.min }
        _pendingChanges.value = emptyMap()
        _escInfo.value = HobbyWingEscInfo(
            modelName = profile.displayName,
            hardwareId = profile.id,
            firmwareVersion = "HW-V4.2.0-DEMO",
            detectedProtocol = "Bench Demo (HBUS)",
            deviceId = 1
        )
        _liveMonitor.value = HobbyWingLiveMonitor(
            voltageV = 22.8f,
            throttlePct = 0,
            rpm = 0,
            escTempC = 34.5f,
            motorTempC = 31.0f,
            updatedAt = timeFmt.format(Date())
        )
        _connState.value = HobbyWingConnState.DEMO
        log("INFO", "Connected to Bench Demo: ${profile.displayName}")
    }

    fun disconnect() {
        stopMonitorPolling()
        pendingEnableDataRx = false
        dataTxChar = null
        dataRxChar = null
        cmdTxChar = null
        cmdRxChar = null
        synchronized(rxStreamBuffer) { rxStreamBuffer.clear() }
        runCatching {
            gatt?.disconnect()
            gatt?.close()
        }
        gatt = null
        if (_connState.value != HobbyWingConnState.DISCONNECTED) {
            _connState.value = HobbyWingConnState.DISCONNECTED
            log("INFO", "Disconnected.")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("INFO", "GATT connected (status=$status). Requesting MTU ${HobbyWingProtocol.PREFERRED_MTU}...")
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                if (!g.requestMtu(HobbyWingProtocol.PREFERRED_MTU)) {
                    g.discoverServices()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log("INFO", "GATT disconnected (status=$status).")
                _connState.value = HobbyWingConnState.DISCONNECTED
                stopMonitorPolling()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log("INFO", "MTU negotiated: $mtu (status=$status). Discovering services...")
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("ERR", "Service discovery failed (status=$status)")
                disconnect()
                return
            }
            val dataSvc = g.getService(HobbyWingProtocol.DATA_SERVICE_UUID)
            val cmdSvc = g.getService(HobbyWingProtocol.CMD_SERVICE_UUID)
            dataTxChar = dataSvc?.getCharacteristic(HobbyWingProtocol.DATA_TX_UUID)
            dataRxChar = dataSvc?.getCharacteristic(HobbyWingProtocol.DATA_RX_UUID)
            cmdTxChar = cmdSvc?.getCharacteristic(HobbyWingProtocol.CMD_TX_UUID)
            cmdRxChar = cmdSvc?.getCharacteristic(HobbyWingProtocol.CMD_RX_UUID)

            log(
                "INFO",
                "Services ready: F1F0=${dataSvc != null} (tx=${dataTxChar != null}, rx=${dataRxChar != null}), " +
                    "F2F0=${cmdSvc != null} (tx=${cmdTxChar != null}, rx=${cmdRxChar != null})"
            )

            if (dataTxChar == null || dataRxChar == null) {
                log("ERR", "Missing HobbyWing F1F0 data service/characteristics on this BLE device.")
                disconnect()
                return
            }

            _connState.value = HobbyWingConnState.AUTHENTICATING
            if (cmdRxChar != null) {
                pendingEnableDataRx = true
                enableNotifications(g, cmdRxChar!!)
            } else {
                pendingEnableDataRx = false
                enableNotifications(g, dataRxChar!!)
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (pendingEnableDataRx && dataRxChar != null) {
                pendingEnableDataRx = false
                enableNotifications(g, dataRxChar!!)
            } else {
                // Both notifications enabled -> send AT+PWD[<pwd>] handshake
                sendPasswordHandshake()
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            handleIncoming(characteristic.uuid, value)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncoming(characteristic.uuid, value)
        }
    }

    private fun enableNotifications(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(ch, true)
        val cccd = ch.getDescriptor(HobbyWingProtocol.CCCD_UUID) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
    }

    private fun sendPasswordHandshake() {
        val pwdCmd = HobbyWingProtocol.buildPasswordAuthCommand(_otaPassword.value)
        val target = cmdTxChar ?: dataTxChar
        if (target == null) {
            _connState.value = HobbyWingConnState.READY
            return
        }
        writeRawCharacteristic(target, pwdCmd, "CMD_AUTH (${pwdCmd.toString(Charsets.UTF_8)})")
        viewModelScope.launch {
            delay(650L)
            if (_connState.value == HobbyWingConnState.AUTHENTICATING) {
                _connState.value = HobbyWingConnState.READY
                log("INFO", "Auth window complete — ready to probe ESC.")
                probeEsc()
            }
        }
    }

    private fun handleIncoming(uuid: UUID, bytes: ByteArray) {
        val ascii = HobbyWingProtocol.parseAsciiInfo(bytes)
        val label = if (uuid == HobbyWingProtocol.CMD_RX_UUID) "CMD_RX" else "DATA_RX"
        log("RX", "$label${if (ascii.isNotEmpty()) " \"$ascii\"" else ""}", HobbyWingProtocol.toHex(bytes))

        if (uuid == HobbyWingProtocol.CMD_RX_UUID) {
            if (HobbyWingProtocol.isPasswordAuthAccepted(bytes)) {
                _connState.value = HobbyWingConnState.READY
                log("INFO", "OTA Programmer password accepted.")
                probeEsc()
            }
            return
        }

        // Check for HBUS SLIP frames (0xC0 delimited)
        synchronized(rxStreamBuffer) {
            for (b in bytes) rxStreamBuffer.add(b)
            if (rxStreamBuffer.size > 4096) rxStreamBuffer.clear()
            if (bytes.contains(HobbyWingProtocol.SLIP_END)) {
                val decoded = HobbyWingProtocol.slipDecodeFrames(rxStreamBuffer.toByteArray())
                rxStreamBuffer.clear()
                for (raw in decoded) {
                    val frame = HobbyWingProtocol.parseHbusFrame(raw)
                    if (frame != null) {
                        handleHbusFrame(frame)
                    }
                }
            }
        }

        // Check for Classic Modbus-style response (verified CRC16-MODBUS)
        if (bytes.size >= 8 && HobbyWingProtocol.verifyModbusCrc(bytes)) {
            handleClassicFrame(bytes)
        }
    }

    private fun handleHbusFrame(frame: HobbyWingProtocol.HbusFrame) {
        val funcHex = "0x%04X".format(frame.funcCode)
        log("INFO", "HBUS frame: devId=${frame.deviceId} type=${frame.frameType} func=$funcHex (${frame.data.size}B)")
        when (frame.funcCode) {
            HobbyWingProtocol.FUNC_ID_RECOGNIZE, HobbyWingProtocol.FUNC_ID_HAND -> {
                _escInfo.value = _escInfo.value.copy(
                    detectedProtocol = "HBUS",
                    deviceId = frame.deviceId
                )
            }
            HobbyWingProtocol.FUNC_INFO_MODEL -> {
                val model = HobbyWingProtocol.parseAsciiInfo(frame.data)
                if (model.isNotEmpty()) {
                    _escInfo.value = _escInfo.value.copy(modelName = model, detectedProtocol = "HBUS")
                }
            }
            HobbyWingProtocol.FUNC_INFO_HARDWARE -> {
                val hw = HobbyWingProtocol.parseAsciiInfo(frame.data)
                if (hw.isNotEmpty()) {
                    _escInfo.value = _escInfo.value.copy(hardwareId = hw, detectedProtocol = "HBUS")
                    matchCatalogForHardware(hw)
                }
            }
            HobbyWingProtocol.FUNC_INFO_FIRMWARE -> {
                val fw = HobbyWingProtocol.parseAsciiInfo(frame.data)
                if (fw.isNotEmpty()) {
                    _escInfo.value = _escInfo.value.copy(firmwareVersion = fw, detectedProtocol = "HBUS")
                }
            }
            HobbyWingProtocol.FUNC_PARAM_GET_USER_PARAM -> {
                val map = mutableMapOf<Int, Int>()
                frame.data.forEachIndexed { idx, b -> map[idx + 1] = b.toInt() and 0xFF }
                if (map.isNotEmpty()) {
                    _paramValues.value = map
                    if (!verifyingWrite) _pendingChanges.value = emptyMap()
                    _paramFrameSeq.value = _paramFrameSeq.value + 1
                }
            }
        }
    }

    private fun handleClassicFrame(bytes: ByteArray) {
        val ascii = HobbyWingProtocol.parseAsciiInfo(bytes.copyOfRange(4, bytes.size - 2))
        if (ascii.contains("HW", ignoreCase = true) && ascii.length >= 6) {
            _escInfo.value = _escInfo.value.copy(
                hardwareId = ascii.take(24),
                detectedProtocol = "Classic OTA"
            )
            matchCatalogForHardware(ascii)
        }
    }

    private fun matchCatalogForHardware(hwId: String) {
        val matched = HobbyWingCatalog.findBestMatch(_catalogProfiles.value, hwId)
        if (matched != null) {
            _activeProfile.value = matched
            log("INFO", "Matched ESC catalog: ${matched.displayName} (${matched.items.size} settings)")
        }
    }

    fun probeEsc() {
        if (_connState.value == HobbyWingConnState.DEMO) {
            log("INFO", "Bench Demo active: ${_escInfo.value.modelName}")
            return
        }
        viewModelScope.launch {
            val mode = _protocolMode.value
            if (mode == HobbyWingProtocolMode.AUTO || mode == HobbyWingProtocolMode.HBUS) {
                writeData(HobbyWingProtocol.buildHbusRecognize(), "HBUS Recognize")
                delay(180L)
                val devId = _escInfo.value.deviceId
                writeData(HobbyWingProtocol.buildHbusGetInfo(devId, HobbyWingProtocol.FUNC_INFO_HARDWARE), "HBUS Get Hardware")
                delay(150L)
                writeData(HobbyWingProtocol.buildHbusGetInfo(devId, HobbyWingProtocol.FUNC_INFO_FIRMWARE), "HBUS Get Firmware")
                delay(150L)
            }
            if (mode == HobbyWingProtocolMode.AUTO || mode == HobbyWingProtocolMode.CLASSIC) {
                writeData(HobbyWingProtocol.buildClassicRead(0x01, HobbyWingProtocol.ADDR_HAND, 1), "Classic ADDR_HAND")
                delay(180L)
                writeData(HobbyWingProtocol.buildClassicRead(0x01, HobbyWingProtocol.ADDR_INFO, 32), "Classic ADDR_INFO")
            }
        }
    }

    fun readParameters() {
        if (_connState.value == HobbyWingConnState.DEMO) {
            val prof = _activeProfile.value ?: return
            _paramValues.value = prof.items.associate { it.index to it.min }
            _pendingChanges.value = emptyMap()
            log("INFO", "Read ${prof.items.size} parameters (Bench Demo).")
            return
        }
        viewModelScope.launch {
            val mode = _protocolMode.value
            if (mode == HobbyWingProtocolMode.HBUS || _escInfo.value.detectedProtocol == "HBUS") {
                writeData(HobbyWingProtocol.buildHbusGetUserParams(_escInfo.value.deviceId), "HBUS Get User Params")
            } else {
                writeData(HobbyWingProtocol.buildClassicRead(0x01, HobbyWingProtocol.ADDR_ESC_M_PARAMS_S, 32), "Classic Read User Params")
            }
        }
    }

    /** Bumped every time a full user-parameter frame arrives, so a write can wait for its read-back. */
    private val _paramFrameSeq = MutableStateFlow(0)
    @Volatile private var verifyingWrite = false

    private val _writeStatus = MutableStateFlow<String?>(null)
    /** Result of the last write: verified, mismatched, or sent without read-back. Shown in the lab. */
    val writeStatus: StateFlow<String?> = _writeStatus.asStateFlow()

    fun writePendingChanges() {
        val changes = _pendingChanges.value
        if (changes.isEmpty()) return
        if (_connState.value == HobbyWingConnState.DEMO) {
            val merged = _paramValues.value.toMutableMap()
            merged.putAll(changes)
            _paramValues.value = merged
            _pendingChanges.value = emptyMap()
            log("INFO", "Applied ${changes.size} parameter change(s) in Bench Demo.")
            return
        }
        viewModelScope.launch {
            val isHbus = _protocolMode.value == HobbyWingProtocolMode.HBUS || _escInfo.value.detectedProtocol == "HBUS"
            for ((index, value) in changes) {
                if (isHbus) {
                    writeData(
                        HobbyWingProtocol.buildHbusSetSingleParam(_escInfo.value.deviceId, index, value),
                        "HBUS Set Param #$index=$value"
                    )
                } else {
                    writeData(
                        HobbyWingProtocol.buildClassicWriteSingle(
                            0x01,
                            HobbyWingProtocol.ADDR_ESC_M_PARAMS_S + (index - 1),
                            value.toByte()
                        ),
                        "Classic Set Param #$index=$value"
                    )
                }
                delay(120L)
            }

            if (!isHbus) {
                // Classic replies aren't decoded into parameter values yet, so there is nothing to compare.
                // Keep the edits visible as "sent" rather than pretending they were confirmed.
                _writeStatus.value = "Sent ${changes.size} change(s) over Classic — NOT verified (no read-back on this protocol yet). Re-read on the ESC's own programmer to confirm."
                log("WARN", "Classic write sent without read-back verification (${changes.size} param(s)).")
                val merged = _paramValues.value.toMutableMap()
                merged.putAll(changes)
                _paramValues.value = merged
                _pendingChanges.value = emptyMap()
                return@launch
            }

            // HBUS: read the parameters back and only clear what the ESC actually reports.
            verifyingWrite = true
            try {
                val before = _paramFrameSeq.value
                writeData(HobbyWingProtocol.buildHbusGetUserParams(_escInfo.value.deviceId), "HBUS Verify Read")
                val got = withTimeoutOrNull(2_500L) { _paramFrameSeq.first { it > before } }
                if (got == null) {
                    _writeStatus.value = "Sent ${changes.size} change(s), but the ESC didn't answer the verify read. Tap Read to check."
                    log("ERR", "No read-back after write; edits kept as pending.")
                    return@launch
                }
                val now = _paramValues.value
                val failed = changes.filter { (idx, v) -> now[idx] != v }
                _pendingChanges.value = failed
                _writeStatus.value = if (failed.isEmpty()) {
                    "Wrote and verified ${changes.size} change(s)"
                } else {
                    "${failed.size} of ${changes.size} change(s) did not stick (still pending): #${failed.keys.joinToString(", #")}"
                }
                log(if (failed.isEmpty()) "INFO" else "ERR", _writeStatus.value!!)
            } finally {
                verifyingWrite = false
            }
        }
    }

    fun resetFactoryDefaults() {
        if (_connState.value == HobbyWingConnState.DEMO) {
            val prof = _activeProfile.value ?: return
            _paramValues.value = prof.items.associate { it.index to it.min }
            _pendingChanges.value = emptyMap()
            log("INFO", "Factory defaults restored (Bench Demo).")
            return
        }
        val isHbus = _protocolMode.value == HobbyWingProtocolMode.HBUS || _escInfo.value.detectedProtocol == "HBUS"
        if (isHbus) {
            writeData(HobbyWingProtocol.buildHbusResetFactory(_escInfo.value.deviceId), "HBUS Factory Reset")
        } else {
            writeData(HobbyWingProtocol.buildClassicWriteSingle(0x01, HobbyWingProtocol.ADDR_ESC_FACTORY, 0x01), "Classic Factory Reset")
        }
    }

    fun toggleMonitorPolling() {
        if (_monitorPolling.value) {
            stopMonitorPolling()
        } else {
            _monitorPolling.value = true
            monitorJob = viewModelScope.launch {
                var tick = 0
                while (_monitorPolling.value) {
                    if (_connState.value == HobbyWingConnState.DEMO) {
                        tick++
                        val wave = kotlin.math.sin(tick * 0.4).toFloat()
                        _liveMonitor.value = HobbyWingLiveMonitor(
                            voltageV = (22.6f - (wave * 0.3f)),
                            throttlePct = ((wave * 0.5f + 0.5f) * 85f).toInt(),
                            rpm = ((wave * 0.5f + 0.5f) * 28400f).toInt(),
                            escTempC = 36.0f + (wave * 3.2f),
                            motorTempC = 33.5f + (wave * 2.5f),
                            updatedAt = timeFmt.format(Date())
                        )
                    } else if (_connState.value == HobbyWingConnState.READY) {
                        writeData(HobbyWingProtocol.buildClassicRead(0x01, HobbyWingProtocol.ADDR_MONITOR, 16), "Poll ADDR_MONITOR")
                    }
                    delay(500L)
                }
            }
        }
    }

    private fun stopMonitorPolling() {
        _monitorPolling.value = false
        monitorJob?.cancel()
        monitorJob = null
    }

    fun sendRawHex(hexInput: String) {
        val bytes = HobbyWingProtocol.parseHexString(hexInput)
        if (bytes == null) {
            log("ERR", "Invalid hex string: $hexInput")
            return
        }
        writeData(bytes, "Manual Raw TX")
    }

    fun clearTrace() {
        _trace.value = emptyList()
    }

    fun buildTraceReport(): String = buildString {
        appendLine("=== CobraLink HobbyWing Experimental Trace ===")
        appendLine("State: ${_connState.value.label} | Protocol: ${_protocolMode.value.label}")
        appendLine("ESC: ${_escInfo.value.modelName} | HW: ${_escInfo.value.hardwareId} | FW: ${_escInfo.value.firmwareVersion}")
        appendLine("---")
        _trace.value.forEach { e ->
            appendLine("${e.time} [${e.dir}] ${e.message}${if (e.hex.isNotEmpty()) " :: ${e.hex}" else ""}")
        }
    }

    private fun writeData(bytes: ByteArray, label: String) {
        val ch = dataTxChar
        if (ch == null) {
            log("ERR", "Not connected to HobbyWing BLE DATA_TX ($label)")
            return
        }
        writeRawCharacteristic(ch, bytes, label)
    }

    private fun writeRawCharacteristic(
        ch: BluetoothGattCharacteristic,
        bytes: ByteArray,
        label: String
    ) {
        val g = gatt ?: return
        log("TX", label, HobbyWingProtocol.toHex(bytes))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            @Suppress("DEPRECATION")
            ch.value = bytes
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    private fun log(dir: String, message: String, hex: String = "") {
        val entry = HobbyWingTraceEntry(
            id = ++traceSeq,
            time = timeFmt.format(Date()),
            dir = dir,
            message = message,
            hex = hex
        )
        _trace.value = (_trace.value + entry).takeLast(250)
    }

    override fun onCleared() {
        super.onCleared()
        stopScan()
        disconnect()
    }
}
