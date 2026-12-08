package com.prabhjot.vesc

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.UUID

/**
 * Talks to a VESC over BLE (VESC Express or an NRF module) using the Nordic UART Service:
 * we write request frames to RX and get replies as notifications on TX.
 * Permissions (BLUETOOTH_CONNECT) are requested by the UI before this is used.
 */
@SuppressLint("MissingPermission")
class VescBle(
    private val context: Context,
    private val onValues: (VescValues) -> Unit,
    private val onState: (connected: Boolean) -> Unit,
) {
    companion object {
        val NUS: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e") // phone -> VESC
        val TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e") // VESC -> phone
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private val decoder = VescProtocol.Decoder()
    @Volatile var ready = false
        private set

    fun connect(address: String) {
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter ?: return
        val device: BluetoothDevice = adapter.getRemoteDevice(address)
        // autoConnect = true: Android reconnects by itself whenever the controller comes back in range.
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun requestValues() {
        val g = gatt ?: return
        val c = rx ?: return
        if (!ready) return
        g.writeCharacteristic(c, VescProtocol.getValues, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
    }

    fun close() {
        ready = false
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false
                rx = null
                onState(false)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(NUS) ?: return
            rx = service.getCharacteristic(RX)
            val tx = service.getCharacteristic(TX) ?: return
            g.setCharacteristicNotification(tx, true)
            val cccd = tx.getDescriptor(CCCD) ?: return
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == CCCD && status == BluetoothGatt.GATT_SUCCESS) {
                ready = true
                onState(true)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid != TX) return
            for (payload in decoder.feed(value)) {
                VescProtocol.parseValues(payload)?.let(onValues)
            }
        }
    }
}
