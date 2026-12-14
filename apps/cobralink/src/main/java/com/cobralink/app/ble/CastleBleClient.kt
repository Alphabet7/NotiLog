package com.cobralink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.UUID

data class ScannedBleDevice(
    val address: String,
    val name: String,
    val rssi: Int,
    val isCastleBlink: Boolean,
    val advertisedEscPrefix: String?,
    val lastSeenMs: Long,
    val device: BluetoothDevice
)

enum class BleConnectionState {
    DISCONNECTED,
    CONNECTING,
    DISCOVERING_SERVICES,
    READY
}

@SuppressLint("MissingPermission")
class CastleBleClient(
    private val context: Context,
    private val trace: BleTraceLog
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = _scannedDevices.asStateFlow()

    private val _connectionState = MutableStateFlow(BleConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _connectedDeviceAddress = MutableStateFlow<String?>(null)
    val connectedDeviceAddress: StateFlow<String?> = _connectedDeviceAddress.asStateFlow()

    private val _negotiatedMtu = MutableStateFlow(23)
    val negotiatedMtu: StateFlow<Int> = _negotiatedMtu.asStateFlow()

    private val _gattCharacteristicsSummary = MutableStateFlow<List<String>>(emptyList())
    val gattCharacteristicsSummary: StateFlow<List<String>> = _gattCharacteristicsSummary.asStateFlow()

    // Preserved across disconnects so diagnostic reports always retain hardware session details
    private val _lastConnectedDeviceName = MutableStateFlow<String?>(null)
    val lastConnectedDeviceName: StateFlow<String?> = _lastConnectedDeviceName.asStateFlow()

    private val _lastNegotiatedMtu = MutableStateFlow(23)
    val lastNegotiatedMtu: StateFlow<Int> = _lastNegotiatedMtu.asStateFlow()

    private val _lastGattCharacteristicsSummary = MutableStateFlow<List<String>>(emptyList())
    val lastGattCharacteristicsSummary: StateFlow<List<String>> = _lastGattCharacteristicsSummary.asStateFlow()

    private val _keepaliveCount = MutableStateFlow(0)
    val keepaliveCount: StateFlow<Int> = _keepaliveCount.asStateFlow()

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var keepaliveJob: Job? = null
    @Volatile private var lastIoActivityMs: Long = 0L

    private val deviceMap = linkedMapOf<String, ScannedBleDevice>()
    private val ioMutex = Mutex()

    private var gatt: BluetoothGatt? = null
    private val characteristics = mutableMapOf<UUID, BluetoothGattCharacteristic>()
    @Volatile private var serviceDiscoveryRetries: Int = 0

    @Volatile private var connectDeferred: CompletableDeferred<Unit>? = null
    @Volatile private var mtuDeferred: CompletableDeferred<Int>? = null
    @Volatile private var writeDeferred: CompletableDeferred<Int>? = null
    @Volatile private var readDeferred: CompletableDeferred<Result<ByteArray>>? = null

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val advName = result.scanRecord?.deviceName ?: dev.name ?: ""
            val isBootingUblox = advName.startsWith("ANNA-B4", ignoreCase = true)
            val isCastle = !isBootingUblox && (
                advName.equals(CastleUuids.NAME_BLINK_V1, ignoreCase = true) ||
                    advName.equals(CastleUuids.NAME_BLINK_V2, ignoreCase = true) ||
                    result.scanRecord?.serviceUuids?.any { it.uuid == CastleUuids.SERVICE_UUID } == true
                )

            val escPrefix = extractEscPrefixFromScan(result)
            val entry = ScannedBleDevice(
                address = dev.address,
                name = advName.ifBlank { "Unnamed BLE" },
                rssi = result.rssi,
                isCastleBlink = isCastle,
                advertisedEscPrefix = escPrefix,
                lastSeenMs = System.currentTimeMillis(),
                device = dev
            )
            synchronized(deviceMap) {
                deviceMap[dev.address] = entry
                _scannedDevices.value = deviceMap.values.sortedWith(
                    compareByDescending<ScannedBleDevice> { it.isCastleBlink }
                        .thenByDescending { it.rssi }
                )
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            trace.error("BLE_SCAN", "Scan failed with Android errorCode=$errorCode")
        }
    }

    private fun extractEscPrefixFromScan(result: ScanResult): String? {
        val mfg = result.scanRecord?.manufacturerSpecificData ?: return null
        for (i in 0 until mfg.size()) {
            val data = mfg.valueAt(i) ?: continue
            if (data.isNotEmpty() && data[0].toInt() != 0) {
                val len = minOf(8, data.size)
                val ascii = buildString {
                    for (j in 0 until len) {
                        val b = data[j].toInt() and 0xFF
                        if (b in 0x20..0x7E) append(b.toChar()) else break
                    }
                }.trim()
                if (ascii.length >= 4) return ascii
            }
        }
        return null
    }

    fun startScan() {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || !isBluetoothEnabled()) {
            trace.error("BLE_SCAN", "Bluetooth is disabled or BLE scanner unavailable")
            return
        }
        stopScan()
        synchronized(deviceMap) {
            deviceMap.clear()
            _scannedDevices.value = emptyList()
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, scanCallback)
        _isScanning.value = true
        trace.info("BLE_SCAN", "Scanning for Castle B-Link (CLBLE / CLBLE2)…")
    }

    fun stopScan() {
        if (!_isScanning.value) return
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        _isScanning.value = false
        trace.info("BLE_SCAN", "Scan stopped")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            // Callbacks from an old connection must never tear down the current one.
            if (gatt !== this@CastleBleClient.gatt) {
                trace.warn("GATT", "Ignoring state change from a stale connection (status=$status, state=$newState)")
                if (newState == BluetoothProfile.STATE_DISCONNECTED) runCatching { gatt.close() }
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_DISCONNECTED) {
                trace.error("GATT", "Disconnected with status=$status")
                lastDisconnectStatus = status
                cleanupGattLocked()
                // Root cause of "status 133 / stack busy" on later connects: an unclosed BluetoothGatt keeps
                // its client slot. Always close() what Android disconnected.
                runCatching { gatt.close() }
                connectDeferred?.completeExceptionally(IllegalStateException("GATT disconnected (status=$status)"))
                writeDeferred?.completeExceptionally(IllegalStateException("GATT disconnected"))
                readDeferred?.complete(Result.failure(IllegalStateException("GATT disconnected")))
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val highPrioOk = try {
                        gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                    } catch (_: Exception) {
                        false
                    }
                    trace.info(
                        "GATT",
                        "Connected to ${gatt.device.address}, requested HIGH priority (ok=$highPrioOk) & MTU ${CastleUuids.REQUESTED_MTU}…"
                    )
                    _connectionState.value = BleConnectionState.DISCOVERING_SERVICES
                    val requested = gatt.requestMtu(CastleUuids.REQUESTED_MTU)
                    if (!requested) {
                        mtuDeferred?.complete(23)
                        gatt.discoverServices()
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    trace.info("GATT", "Disconnected cleanly")
                    cleanupGattLocked()
                    runCatching { gatt.close() }
                    connectDeferred?.completeExceptionally(IllegalStateException("Disconnected"))
                    writeDeferred?.completeExceptionally(IllegalStateException("Disconnected"))
                    readDeferred?.complete(Result.failure(IllegalStateException("Disconnected")))
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            _negotiatedMtu.value = mtu
            _lastNegotiatedMtu.value = mtu
            trace.info("GATT", "MTU negotiated: $mtu (status=$status)")
            mtuDeferred?.complete(mtu)
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                trace.error("GATT", "Service discovery failed status=$status")
                connectDeferred?.completeExceptionally(IllegalStateException("Service discovery failed ($status)"))
                return
            }
            val service = gatt.getService(CastleUuids.SERVICE_UUID)
            characteristics.clear()
            val summaryLines = mutableListOf<String>()
            if (service != null) {
                for (ch in service.characteristics) {
                    characteristics[ch.uuid] = ch
                    val short = CastleUuids.shortName(ch.uuid)
                    val props = formatProperties(ch.properties)
                    val descCount = ch.descriptors?.size ?: 0
                    summaryLines.add("$short (${ch.uuid}) props=[$props] (0x%02X) descs=$descCount".format(ch.properties))
                }
            }

            // Guard against Android's stale GATT cache or u-blox ANNA-B4 mid-boot empty table (Characteristics: [])
            val hasRequiredChars = characteristics.containsKey(CastleUuids.CHAR_CONTROL) &&
                characteristics.containsKey(CastleUuids.CHAR_CLASSIC)
            if (!hasRequiredChars) {
                val attempt = ++serviceDiscoveryRetries
                if (attempt <= 3) {
                    val refreshed = refreshGattCache(gatt)
                    trace.warn(
                        "GATT",
                        "Incomplete Castle GATT table (chars=${characteristics.size}, service=${service != null}) — refreshedCache=$refreshed, retrying discovery ($attempt/3)…"
                    )
                    bgScope.launch {
                        delay(450L)
                        if (this@CastleBleClient.gatt === gatt) {
                            gatt.discoverServices()
                        }
                    }
                    return
                }
                trace.error("GATT", "Castle GATT characteristics still missing after 3 cache-refresh retries")
                connectDeferred?.completeExceptionally(
                    IllegalStateException("B-Link GATT table incomplete (still booting?) — retry in 2 seconds")
                )
                return
            }

            _gattCharacteristicsSummary.value = summaryLines
            _lastGattCharacteristicsSummary.value = summaryLines
            val found = characteristics.keys.joinToString(", ") { chUuid ->
                val ch = characteristics[chUuid]
                "${CastleUuids.shortName(chUuid)}(${formatProperties(ch?.properties ?: 0)})"
            }
            trace.info("GATT", "Castle service ready. Characteristics: [$found]")
            _connectionState.value = BleConnectionState.READY
            connectDeferred?.complete(Unit)
        }

        private fun refreshGattCache(gatt: BluetoothGatt): Boolean {
            return try {
                val method = gatt.javaClass.getMethod("refresh")
                (method.invoke(gatt) as? Boolean) ?: true
            } catch (_: Exception) {
                false
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            writeDeferred?.complete(status)
        }

        // API 33+
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                readDeferred?.complete(Result.success(value.copyOf()))
            } else {
                readDeferred?.complete(Result.failure(IllegalStateException("Read failed status=$status")))
            }
        }

        // Legacy API < 33
        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                readDeferred?.complete(Result.success((characteristic.value ?: ByteArray(0)).copyOf()))
            } else {
                readDeferred?.complete(Result.failure(IllegalStateException("Read failed status=$status")))
            }
        }
    }

    /** Status of the last unexpected disconnect, used to retry Android's transient 133 (GATT_ERROR). */
    @Volatile private var lastDisconnectStatus = 0

    suspend fun connect(device: ScannedBleDevice) {
        try {
            connectOnce(device)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            // Status 133 on the first attempt is common on Pixels right after a previous session; one clean retry fixes it.
            if (lastDisconnectStatus == 133 || e is kotlinx.coroutines.TimeoutCancellationException) {
                trace.warn("GATT", "Connect failed (${e.message}); retrying once after a short pause…")
                lastDisconnectStatus = 0
                delay(600L)
                connectOnce(device)
            } else {
                throw e
            }
        }
    }

    private suspend fun connectOnce(device: ScannedBleDevice) {
        stopScan()
        disconnect()
        _connectionState.value = BleConnectionState.CONNECTING
        val devSummary = "${device.name} (${device.address})"
        _connectedDeviceName.value = devSummary
        _lastConnectedDeviceName.value = devSummary
        _connectedDeviceAddress.value = device.address
        _keepaliveCount.value = 0
        serviceDiscoveryRetries = 0
        lastIoActivityMs = System.currentTimeMillis()
        trace.info("GATT", "Connecting to ${device.name} [${device.address}]…")

        val connDef = CompletableDeferred<Unit>()
        val mDef = CompletableDeferred<Int>()
        connectDeferred = connDef
        mtuDeferred = mDef

        gatt = device.device.connectGatt(
            context,
            false,
            gattCallback,
            BluetoothDevice.TRANSPORT_LE
        )

        try {
            withTimeout(15_000L) {
                connDef.await()
            }
        } catch (e: Exception) {
            disconnect()
            throw e
        }
    }

    /**
     * Starts Castle Link 2's 1.0-second CTRL_REQ_LINK_STATE keepalive (BLELink::checkLinkActive).
     * Without periodic 1s F0 polls while idle, CLBLE2 drops the 1-wire Castle Link session after ~1.5s,
     * causing the Cobra 5HV to cycle its fan and connect/disconnect chime repeatedly.
     */
    fun startKeepalive(onStateUpdate: (LinkState, LockState) -> Unit) {
        keepaliveJob?.cancel()
        lastIoActivityMs = System.currentTimeMillis()
        trace.info("KEEPALIVE", "Started 1.0s CTRL_REQ_LINK_STATE keepalive timer")
        keepaliveJob = bgScope.launch {
            var lastLoggedLink: LinkState? = null
            var lastLoggedLock: LockState? = null
            val keepalivePacket = CastlePackets.buildControl(CastleOpcodes.CTRL_REQ_LINK_STATE)

            while (isActive && _connectionState.value == BleConnectionState.READY) {
                delay(200L)
                val idleMs = System.currentTimeMillis() - lastIoActivityMs
                if (idleMs < 850L) continue
                if (!ioMutex.tryLock()) continue

                try {
                    if (_connectionState.value != BleConnectionState.READY) break
                    if (System.currentTimeMillis() - lastIoActivityMs < 800L) continue

                    val activeGatt = gatt ?: break
                    val ctrlChar = characteristics[CastleUuids.CHAR_CONTROL] ?: break

                    val wDef = CompletableDeferred<Int>()
                    writeDeferred = wDef
                    val writeErr = writeCharCompat(activeGatt, ctrlChar, keepalivePacket)
                    if (writeErr != null) {
                        writeDeferred = null
                        trace.warn("KEEPALIVE", "CTRL write skipped ($writeErr)")
                        if (writeErr.contains("201")) delay(1000L)
                        continue
                    }
                    val writeStatus = withTimeout(2000L) { wDef.await() }
                    if (writeStatus != BluetoothGatt.GATT_SUCCESS) continue

                    delay(15L)

                    val rDef = CompletableDeferred<Result<ByteArray>>()
                    readDeferred = rDef
                    if (!activeGatt.readCharacteristic(ctrlChar)) {
                        readDeferred = null
                        continue
                    }
                    val resp = withTimeout(2000L) { rDef.await() }.getOrThrow()
                    val count = _keepaliveCount.value + 1
                    _keepaliveCount.value = count

                    if (resp.size >= 3) {
                        val link = LinkState.fromByte(resp[1].toInt())
                        val lock = LockState.fromByte(resp[2].toInt())
                        onStateUpdate(link, lock)
                        if (count == 1 || link != lastLoggedLink || lock != lastLoggedLock) {
                            trace.info("KEEPALIVE", "Heartbeat #$count OK: Link=${link.label}, Lock=${lock.label}")
                            lastLoggedLink = link
                            lastLoggedLock = lock
                        }
                    }
                } catch (e: Throwable) {
                    writeDeferred = null
                    readDeferred = null
                    if (_connectionState.value == BleConnectionState.READY) {
                        trace.warn("KEEPALIVE", "Heartbeat skipped: ${e.message}")
                    }
                } finally {
                    lastIoActivityMs = System.currentTimeMillis()
                    ioMutex.unlock()
                }
            }
        }
    }

    fun stopKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = null
    }

    fun disconnect() {
        val current = gatt
        cleanupGattLocked()
        try {
            current?.disconnect()
            current?.close()
        } catch (_: Exception) {
        }
    }

    private fun cleanupGattLocked() {
        stopKeepalive()
        gatt = null
        characteristics.clear()
        _connectionState.value = BleConnectionState.DISCONNECTED
        _connectedDeviceName.value = null
        _connectedDeviceAddress.value = null
        _negotiatedMtu.value = 23
        _gattCharacteristicsSummary.value = emptyList()
    }

    fun hasCharacteristic(uuid: UUID): Boolean = characteristics.containsKey(uuid)

    /**
     * Serialized B-Link transaction: write packet with response -> short settle delay -> read reply
     * from the same GATT characteristic, matching Castle Link 2's exact BLE exchange pattern.
     */
    suspend fun transact(
        characteristicUuid: UUID,
        request: ByteArray,
        label: String,
        settleDelayMs: Long = 20L,
        timeoutMs: Long = 3500L,
        retries: Int = 2
    ): ByteArray = ioMutex.withLock {
        var lastError: Throwable? = null
        val chShort = CastleUuids.shortName(characteristicUuid)
        var consecutiveBusy201 = 0

        for (attempt in 0..retries) {
            var stage = "INIT"
            val tStart = System.currentTimeMillis()
            lastIoActivityMs = tStart
            try {
                val activeGatt = gatt ?: error("Not connected")
                val char = characteristics[characteristicUuid]
                    ?: error("Characteristic $chShort unavailable on this B-Link")

                trace.tx(chShort, if (attempt == 0) label else "$label (retry $attempt)", request)

                // 1. Write with response
                stage = "WRITE_ENQUEUE"
                val wDef = CompletableDeferred<Int>()
                writeDeferred = wDef
                val writeErr = writeCharCompat(activeGatt, char, request)
                if (writeErr != null) {
                    if (writeErr.contains("201")) consecutiveBusy201++
                    error("writeCharacteristic($chShort) rejected ($writeErr)")
                }
                consecutiveBusy201 = 0

                stage = "WRITE_WAIT"
                val writeStatus = withTimeout(timeoutMs) { wDef.await() }
                val writeElapsed = System.currentTimeMillis() - tStart
                if (writeStatus != BluetoothGatt.GATT_SUCCESS) {
                    error("GATT write failed on $chShort (status=$writeStatus after ${writeElapsed}ms)")
                }

                if (settleDelayMs > 0) delay(settleDelayMs)

                // 2. Read response from same characteristic
                stage = "READ_ENQUEUE"
                val tRead = System.currentTimeMillis()
                val rDef = CompletableDeferred<Result<ByteArray>>()
                readDeferred = rDef
                val readOk = activeGatt.readCharacteristic(char)
                if (!readOk) error("readCharacteristic($chShort) rejected by Android stack (after write=${writeElapsed}ms)")

                stage = "READ_WAIT"
                val response = withTimeout(timeoutMs) { rDef.await() }.getOrThrow()
                val readElapsed = System.currentTimeMillis() - tRead
                lastIoActivityMs = System.currentTimeMillis()
                trace.rx(chShort, "$label [W:${writeElapsed}ms R:${readElapsed}ms]", response)
                return@withLock response
            } catch (e: Throwable) {
                lastIoActivityMs = System.currentTimeMillis()
                val elapsed = lastIoActivityMs - tStart
                val msg = if (e is kotlinx.coroutines.TimeoutCancellationException) {
                    "$stage timed out after ${elapsed}ms on $chShort"
                } else {
                    "${e.message} (stage=$stage, ${elapsed}ms)"
                }
                lastError = IllegalStateException(msg, e)
                writeDeferred = null
                readDeferred = null
                trace.warn(label, "Attempt ${attempt + 1} failed: $msg")

                if (consecutiveBusy201 >= 2) {
                    val busyHint = "Android BLE stack busy (code=201) — tap Disconnect & reconnect"
                    trace.error("GATT_BUSY", busyHint)
                    throw IllegalStateException(busyHint)
                }
                if (attempt < retries) delay(if (consecutiveBusy201 > 0) 500L else 300L)
            }
        }
        throw lastError ?: IllegalStateException("BLE transaction failed: $label")
    }

    private fun formatProperties(props: Int): String {
        val parts = mutableListOf<String>()
        if (props and BluetoothGattCharacteristic.PROPERTY_READ != 0) parts.add("R")
        if (props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) parts.add("W")
        if (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) parts.add("WNR")
        if (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) parts.add("N")
        if (props and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) parts.add("I")
        return if (parts.isEmpty()) "NONE" else parts.joinToString("|")
    }

    @Suppress("DEPRECATION")
    private fun writeCharCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        data: ByteArray
    ): String? {
        val writeType = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val code = gatt.writeCharacteristic(
                characteristic,
                data,
                writeType
            )
            if (code == android.bluetooth.BluetoothStatusCodes.SUCCESS) null else "code=$code"
        } else {
            characteristic.writeType = writeType
            characteristic.value = data
            if (gatt.writeCharacteristic(characteristic)) null else "legacy=false"
        }
    }
}
