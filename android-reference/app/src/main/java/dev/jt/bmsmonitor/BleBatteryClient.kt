package dev.jt.bmsmonitor

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.LinkedHashMap

class BleBatteryClient(
    private val activity: Activity,
    private val listener: Listener
) {
    interface Listener {
        fun onPermissionRequired()
        fun onAdapterUnavailable()
        fun onBluetoothDisabled()
        fun onScanChanged(scanning: Boolean)
        fun onDevicesChanged(devices: List<DiscoveredDevice>)
        fun onScanFinished()
        fun onScanFailed(errorCode: Int)
        fun onConnecting(name: String, address: String)
        fun onConnected(name: String, address: String)
        fun onReady()
        fun onBatteryStatus(status: BmsProtocol.BatteryStatus)
        fun onCellVoltages(cells: List<Int>)
        fun onTemperatures(info: BmsProtocol.TemperatureInfo)
        fun onDeviceInfo(info: BmsProtocol.DeviceInfo)
        fun onRawNotification(bytes: ByteArray)
        fun onStatus(message: String)
        fun onDisconnected(message: String)
    }

    data class DiscoveredDevice(
        val device: BluetoothDevice,
        val name: String,
        val address: String,
        val rssi: Int,
        val isBattery: Boolean
    )

    companion object {
        private const val POLL_INTERVAL_MS = 5000L
        private const val SCAN_TIMEOUT_MS = 12000L
        private const val NO_RESPONSE_DELAY_MS = 250L
        private const val REFRESH_TIMEOUT_MS = 4000L
        private const val STATUS_STREAMING = "Live data is streaming from the battery."

        fun requiredPermissions(): Array<String> {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        activity.getSystemService(BluetoothManager::class.java)?.adapter
    private val discovered = LinkedHashMap<String, DiscoveredDevice>()
    private val writeQueue = ArrayDeque<ByteArray>()
    private val assembler = FrameAssembler()

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    private var supportsWriteNoResponse = false
    private var activeWriteFrame: ByteArray? = null
    private var scanning = false
    private var polling = false
    private var paused = false
    private var writeInFlight = false
    private var pollCount = 0
    private var deviceInfoRequested = false
    private var refreshPending = false
    private var session = 0
    private var deviceName = ""
    private var deviceAddress = ""

    private val scanTimeout = Runnable {
        if (!scanning) return@Runnable
        stopScan()
        listener.onScanFinished()
    }

    private val refreshTimeout = Runnable {
        finishRefresh("No response from the battery yet. Waiting for the next update.")
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!polling || gatt == null || writeCharacteristic == null) return
            pollCount++
            enqueueWrite(BmsProtocol.buildReadFrame(0x11, nextSession()))
            if (pollCount % 5 == 0) {
                enqueueWrite(BmsProtocol.buildReadFrame(0x12, nextSession()))
            }
            if (pollCount % 7 == 0) {
                enqueueWrite(BmsProtocol.buildReadFrame(0x14, nextSession()))
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun isScanning(): Boolean = scanning

    fun startScan() {
        if (scanning) return
        if (!hasPermissions()) {
            listener.onPermissionRequired()
            return
        }
        val bluetoothAdapter = adapter
        if (bluetoothAdapter == null) {
            listener.onAdapterUnavailable()
            return
        }
        if (!bluetoothAdapter.isEnabled) {
            listener.onBluetoothDisabled()
            return
        }
        val leScanner = try {
            bluetoothAdapter.bluetoothLeScanner
        } catch (e: SecurityException) {
            null
        }
        if (leScanner == null) {
            listener.onStatus("BLE scanner unavailable. Make sure Bluetooth is on.")
            return
        }
        scanner = leScanner
        scanning = true
        listener.onScanChanged(true)
        discovered.clear()
        listener.onDevicesChanged(emptyList())
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            leScanner.startScan(null, settings, scanCallback)
            handler.removeCallbacks(scanTimeout)
            handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
        } catch (e: SecurityException) {
            scanning = false
            listener.onScanChanged(false)
            listener.onPermissionRequired()
        }
    }

    fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        if (!scanning) return
        scanning = false
        try {
            scanner?.stopScan(scanCallback)
        } catch (e: SecurityException) {
        }
        listener.onScanChanged(false)
    }

    fun connect(device: DiscoveredDevice) {
        if (!hasPermissions()) {
            listener.onPermissionRequired()
            return
        }
        val bluetoothAdapter = adapter
        if (bluetoothAdapter == null) {
            listener.onAdapterUnavailable()
            return
        }
        if (!bluetoothAdapter.isEnabled) {
            listener.onBluetoothDisabled()
            return
        }
        stopScan()
        disconnectInternal(false, "Disconnected.")
        deviceName = device.name.ifBlank { device.address }
        deviceAddress = device.address
        listener.onConnecting(deviceName, deviceAddress)
        @Suppress("DEPRECATION")
        val connection = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                device.device.connectGatt(
                    activity,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK,
                    handler
                )
            } else {
                device.device.connectGatt(
                    activity,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE
                )
            }
        } catch (e: SecurityException) {
            null
        }
        if (connection == null) {
            listener.onDisconnected("Could not start the GATT connection.")
        } else {
            gatt = connection
        }
    }

    fun disconnect() {
        disconnectInternal(true, "Disconnected.")
    }

    fun requestAll() {
        if (gatt == null || writeCharacteristic == null) {
            listener.onStatus("Not connected.")
            return
        }
        requestDeviceInfo()
        enqueueWrite(BmsProtocol.buildReadFrame(0x11, nextSession()))
        enqueueWrite(BmsProtocol.buildReadFrame(0x12, nextSession()))
        enqueueWrite(BmsProtocol.buildReadFrame(0x14, nextSession()))
        refreshPending = true
        listener.onStatus("Refreshing battery data...")
        handler.removeCallbacks(refreshTimeout)
        handler.postDelayed(refreshTimeout, REFRESH_TIMEOUT_MS)
    }

    fun sleepBms() {
        if (gatt == null || writeCharacteristic == null) {
            listener.onStatus("Not connected.")
            return
        }
        cancelRefresh()
        stopPolling()
        writeQueue.clear()
        enqueueWrite(BmsProtocol.buildWriteFrame(0x83, byteArrayOf(1), nextSession()))
        listener.onStatus("Sleep command queued. Reconnect to wake the BMS.")
    }

    /** Replaces the "Refreshing..." status once the refresh is answered (or times out). */
    private fun finishRefresh(message: String) {
        handler.removeCallbacks(refreshTimeout)
        if (!refreshPending) return
        refreshPending = false
        listener.onStatus(message)
    }

    private fun cancelRefresh() {
        refreshPending = false
        handler.removeCallbacks(refreshTimeout)
    }

    fun close() {
        stopScan()
        disconnectInternal(false, "Disconnected.")
        handler.removeCallbacksAndMessages(null)
    }

    private fun hasPermissions(): Boolean {
        return requiredPermissions().all {
            activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun disconnectInternal(notify: Boolean, message: String) {
        stopPolling()
        cancelRefresh()
        writeQueue.clear()
        writeInFlight = false
        deviceInfoRequested = false
        activeWriteFrame = null
        supportsWriteNoResponse = false
        writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        writeCharacteristic = null
        val current = gatt
        gatt = null
        if (current != null) {
            try {
                current.disconnect()
            } catch (e: SecurityException) {
            }
            try {
                current.close()
            } catch (e: SecurityException) {
            } catch (e: Exception) {
            }
        }
        if (notify) listener.onDisconnected(message)
    }

    /** Stops live polling (e.g. app in background) but keeps the connection open. */
    fun pausePolling() {
        paused = true
        stopPolling()
    }

    /** Restarts polling after [pausePolling]; if not yet ready, polling starts when it is. */
    fun resumePolling() {
        paused = false
        if (gatt != null && writeCharacteristic != null) startPolling()
    }

    private fun startPolling() {
        if (polling || paused) return
        polling = true
        pollCount = 0
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
    }

    private fun stopPolling() {
        polling = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun nextSession(): Int {
        session = (session + 1) and 0xFFFF
        if (session == 0) session = 1
        return session
    }

    private fun requestDeviceInfo() {
        deviceInfoRequested = true
        enqueueWrite(BmsProtocol.buildReadFrame(0x10, nextSession()))
    }

    private fun requestDeviceInfoOnce() {
        if (deviceInfoRequested) return
        requestDeviceInfo()
    }

    private fun enqueueWrite(frame: ByteArray) {
        handler.post {
            if (gatt == null || writeCharacteristic == null) return@post
            writeQueue.addLast(frame)
            pumpWrites()
        }
    }

    private fun pumpWrites() {
        if (writeInFlight) return
        val connection = gatt ?: return
        val characteristic = writeCharacteristic ?: return
        val frame = writeQueue.pollFirst() ?: return
        val noResponse = writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        writeInFlight = true
        activeWriteFrame = if (noResponse) null else frame
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                connection.writeCharacteristic(characteristic, frame, writeType) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = frame
                @Suppress("DEPRECATION")
                connection.writeCharacteristic(characteristic)
            }
        } catch (e: SecurityException) {
            false
        }
        if (!started) {
            writeInFlight = false
            activeWriteFrame = null
            if (noResponse) {
                writeQueue.addFirst(frame)
            } else {
                writeQueue.clear()
            }
            listener.onStatus("Write to FF02 failed. Try reconnecting.")
        } else if (noResponse) {
            handler.postDelayed({
                writeInFlight = false
                pumpWrites()
            }, NO_RESPONSE_DELAY_MS)
        }
    }

    private fun handleNotification(bytes: ByteArray) {
        listener.onRawNotification(bytes)
        val frames = assembler.feed(bytes)
        for (frame in frames) {
            for (tlv in BmsProtocol.parseTlv(frame.payload)) {
                when (tlv.command) {
                    0x10 -> BmsProtocol.parseDeviceInfo(tlv.value)?.let {
                        listener.onDeviceInfo(it)
                    }
                    0x11 -> BmsProtocol.parseBatteryStatus(tlv.value)?.let {
                        listener.onBatteryStatus(it)
                        finishRefresh(STATUS_STREAMING)
                    }
                    0x12 -> BmsProtocol.parseCellVoltages(tlv.value)?.let {
                        listener.onCellVoltages(it)
                    }
                    0x14 -> BmsProtocol.parseTemperatureInfo(tlv.value)?.let {
                        listener.onTemperatures(it)
                    }
                }
            }
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = try {
                device.address
            } catch (e: SecurityException) {
                return
            }
            val name = try {
                device.name.orEmpty()
            } catch (e: SecurityException) {
                ""
            }
            val isBattery = result.scanRecord?.serviceUuids?.any {
                it.uuid == BmsProtocol.SERVICE_UUID
            } == true
            if (name.isBlank() && !isBattery) return
            handler.post {
                if (!scanning) return@post
                val existing = discovered[address]
                val item = DiscoveredDevice(device, name, address, result.rssi, isBattery)
                discovered[address] = item
                if (existing == null || existing.rssi != item.rssi) {
                    listener.onDevicesChanged(discovered.values.toList())
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post {
                stopScan()
                listener.onScanFailed(errorCode)
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(
            connection: BluetoothGatt,
            status: Int,
            newState: Int
        ) {
            if (connection !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                handler.post { listener.onConnected(deviceName, deviceAddress) }
                try {
                    connection.discoverServices()
                } catch (e: SecurityException) {
                    closeGatt(connection, "Bluetooth permission is required.", true)
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val message = if (status == BluetoothGatt.GATT_SUCCESS) {
                    "Disconnected."
                } else {
                    "Connection lost (status $status)."
                }
                closeGatt(connection, message, true)
            }
        }

        override fun onServicesDiscovered(connection: BluetoothGatt, status: Int) {
            if (connection !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                closeGatt(connection, "Service discovery failed (status $status).", true)
                return
            }
            val service = connection.getService(BmsProtocol.SERVICE_UUID)
            if (service == null) {
                closeGatt(connection, "BMS service FF00 was not found.", true)
                return
            }
            val notify = service.getCharacteristic(BmsProtocol.NOTIFY_UUID)
            val write = service.getCharacteristic(BmsProtocol.WRITE_UUID)
            if (notify == null || write == null) {
                closeGatt(connection, "FF01/FF02 characteristics were not found.", true)
                return
            }
            val canWriteWithResponse =
                (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
            supportsWriteNoResponse =
                (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            if (!canWriteWithResponse && !supportsWriteNoResponse) {
                closeGatt(connection, "FF02 is not writable.", true)
                return
            }
            writeType = if (canWriteWithResponse) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
            writeInFlight = false
            activeWriteFrame = null
            writeCharacteristic = write
            val notificationsEnabled = try {
                connection.setCharacteristicNotification(notify, true)
            } catch (e: SecurityException) {
                false
            }
            if (!notificationsEnabled) {
                closeGatt(connection, "Could not enable notifications.", true)
                return
            }
            val descriptor = notify.getDescriptor(BmsProtocol.CCCD_UUID)
            if (descriptor == null) {
                closeGatt(connection, "CCCD descriptor 2902 is missing.", true)
                return
            }
            val value =
                if ((notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    connection.writeDescriptor(descriptor, value)
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = value
                    @Suppress("DEPRECATION")
                    connection.writeDescriptor(descriptor)
                }
            } catch (e: SecurityException) {
                closeGatt(connection, "Bluetooth permission is required.", true)
            }
        }

        override fun onDescriptorWrite(
            connection: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (connection !== gatt) return
            if (descriptor.uuid != BmsProtocol.CCCD_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                closeGatt(connection, "Failed to enable notifications (status $status).", true)
                return
            }
            requestDeviceInfoOnce()
            startPolling()
            handler.post {
                listener.onReady()
                listener.onStatus(STATUS_STREAMING)
            }
        }

        override fun onCharacteristicWrite(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handler.post {
                if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) return@post
                writeInFlight = false
                val frame = activeWriteFrame
                activeWriteFrame = null
                if (status == BluetoothGatt.GATT_WRITE_NOT_PERMITTED &&
                    writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT &&
                    supportsWriteNoResponse
                ) {
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    if (frame != null) writeQueue.addFirst(frame)
                    listener.onStatus("FF02 needs write-without-response. Retrying...")
                } else if (status != BluetoothGatt.GATT_SUCCESS) {
                    listener.onStatus("Write failed (status $status).")
                }
                handler.postDelayed({ pumpWrites() }, 200)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val value = characteristic.value
            if (value != null) handler.post { handleNotification(value) }
        }

        override fun onCharacteristicChanged(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handler.post { handleNotification(value) }
        }
    }

    private fun closeGatt(connection: BluetoothGatt, message: String, notify: Boolean) {
        stopPolling()
        cancelRefresh()
        writeQueue.clear()
        writeInFlight = false
        deviceInfoRequested = false
        activeWriteFrame = null
        supportsWriteNoResponse = false
        writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        try {
            connection.close()
        } catch (e: SecurityException) {
        } catch (e: Exception) {
        }
        if (gatt === connection) {
            gatt = null
            writeCharacteristic = null
        }
        if (notify) handler.post { listener.onDisconnected(message) }
    }

    private class FrameAssembler {
        private var buffer = ByteArray(0)

        fun feed(data: ByteArray): List<BmsProtocol.ProtocolFrame> {
            buffer = buffer + data
            val frames = ArrayList<BmsProtocol.ProtocolFrame>()
            while (true) {
                val header = findHeader(buffer)
                if (header < 0) {
                    buffer = if (buffer.size > 1) {
                        buffer.copyOfRange(buffer.size - 1, buffer.size)
                    } else {
                        ByteArray(0)
                    }
                    break
                }
                if (header > 0) {
                    buffer = buffer.copyOfRange(header, buffer.size)
                }
                if (buffer.size < 16) break
                val payloadLength = ((buffer[10].toInt() and 0xFF) shl 8) or
                    (buffer[11].toInt() and 0xFF)
                if (payloadLength > 4096) {
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }
                val total = 16 + payloadLength
                if (buffer.size < total) break
                val candidate = buffer.copyOfRange(0, total)
                val frame = BmsProtocol.parseFrame(candidate)
                if (frame == null) {
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }
                frames.add(frame)
                buffer = buffer.copyOfRange(total, buffer.size)
            }
            if (buffer.size > 8192) {
                buffer = buffer.copyOfRange(buffer.size - 4096, buffer.size)
            }
            return frames
        }

        private fun findHeader(data: ByteArray): Int {
            for (index in 0 until data.size - 1) {
                if (data[index] == 0xAA.toByte() && data[index + 1] == 0x55.toByte()) {
                    return index
                }
            }
            return -1
        }
    }
}

