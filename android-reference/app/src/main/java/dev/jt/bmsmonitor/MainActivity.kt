package dev.jt.bmsmonitor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import dev.jt.bmsmonitor.ui.DashboardView

class MainActivity : Activity(), BleBatteryClient.Listener {
    companion object {
        private const val REQ_PERMISSIONS = 1
        private const val REQ_ENABLE_BLUETOOTH = 2
    }

    private lateinit var dashboard: DashboardView
    private lateinit var ble: BleBatteryClient
    private var devices: List<BleBatteryClient.DiscoveredDevice> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ble = BleBatteryClient(this, this)
        dashboard = DashboardView(
            this,
            onScan = {
                if (ble.isScanning()) ble.stopScan() else ble.startScan()
            },
            onRefresh = { ble.requestAll() },
            onBmsPowerOff = { confirmBmsPowerOff() },
            onDisconnect = { ble.disconnect() },
            onDeviceSelected = { index ->
                devices.getOrNull(index)?.let { ble.connect(it) }
            }
        )
        setContentView(dashboard)
        applySystemBars()
        dashboard.setStatus("Ready. Scan for your battery.")
    }

    private fun confirmBmsPowerOff() {
        AlertDialog.Builder(this)
            .setTitle("Power off BMS?")
            .setMessage(
                "This sends 0x83=1, turning off the battery output and display. " +
                    "BLE may remain connectable, and reconnecting can wake the " +
                    "BMS and restore output. Do not reconnect if it must stay off."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Power off") { _, _ -> ble.powerOffBms() }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars() {
        window.statusBarColor = DashboardView.BACKGROUND
        window.navigationBarColor = DashboardView.BACKGROUND
        // Dark bars need light icons.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val view = window.decorView
            var flags = view.systemUiVisibility
            flags = flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            flags = flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            view.systemUiVisibility = flags
        }
    }

    private fun deviceLabels(): List<String> {
        return devices.map { item ->
            buildString {
                append(item.name.ifBlank { "Unknown device" })
                if (item.isBattery) append("  [BMS]")
                append('\n')
                append(item.address)
                append("   RSSI ")
                append(item.rssi)
            }
        }
    }

    override fun onPermissionRequired() {
        dashboard.setStatus("Bluetooth permission is required to scan and connect.")
        requestPermissions(BleBatteryClient.requiredPermissions(), REQ_PERMISSIONS)
    }

    override fun onAdapterUnavailable() {
        dashboard.setStatus("Bluetooth LE is not supported on this device.")
    }

    override fun onBluetoothDisabled() {
        dashboard.setStatus("Bluetooth is off. Please enable it.")
        try {
            startActivityForResult(
                Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE),
                REQ_ENABLE_BLUETOOTH
            )
        } catch (e: SecurityException) {
            dashboard.setStatus("Bluetooth permission is required.")
        }
    }

    override fun onScanChanged(scanning: Boolean) {
        dashboard.setScanning(scanning)
        dashboard.setStatus(
            if (scanning) {
                "Scanning for BLE devices..."
            } else if (devices.isEmpty()) {
                "Scan stopped. Tap Scan to search again."
            } else {
                "Scan stopped. Tap a battery to connect."
            }
        )
    }

    override fun onDevicesChanged(devices: List<BleBatteryClient.DiscoveredDevice>) {
        val previousCount = this.devices.size
        this.devices = devices
        dashboard.showDevices(deviceLabels())
        if (devices.size != previousCount) {
            dashboard.setStatus(
                when {
                    devices.isNotEmpty() ->
                        "Found ${devices.size} device(s). Tap your battery to connect."
                    ble.isScanning() -> "Scanning for BLE devices..."
                    else -> "No devices found yet."
                }
            )
        }
    }

    override fun onScanFinished() {
        dashboard.setScanning(false)
        dashboard.setStatus(
            if (devices.isEmpty()) {
                "No BLE devices found. Keep the battery awake and try again."
            } else {
                "Scan finished. Tap your battery to connect."
            }
        )
    }

    override fun onScanFailed(errorCode: Int) {
        dashboard.setScanning(false)
        dashboard.setStatus("Scan failed (error $errorCode).")
    }

    override fun onConnecting(name: String, address: String) {
        dashboard.clearDeviceInfo()
        dashboard.setDevice(name, address)
        dashboard.setStatus("Connecting to $name...")
    }

    override fun onConnected(name: String, address: String) {
        dashboard.setDevice(name, address)
        dashboard.setConnected(true)
        dashboard.setStatus("Connected. Discovering services...")
    }

    override fun onReady() {
        dashboard.setReady(true)
        dashboard.setStatus("Live data is streaming from the battery.")
    }

    override fun onBatteryStatus(status: BmsProtocol.BatteryStatus) {
        dashboard.bindBattery(status)
    }

    override fun onCellVoltages(cells: List<Int>) {
        dashboard.bindCells(cells)
    }

    override fun onTemperatures(info: BmsProtocol.TemperatureInfo) {
        dashboard.bindTemperatures(info)
    }

    override fun onDeviceInfo(info: BmsProtocol.DeviceInfo) {
        dashboard.bindDeviceInfo(info)
    }

    override fun onRawNotification(bytes: ByteArray) {
        dashboard.setRaw(bytes)
    }

    override fun onStatus(message: String) {
        dashboard.setStatus(message)
    }

    override fun onDisconnected(message: String) {
        dashboard.setConnected(false)
        dashboard.setReady(false)
        dashboard.showDevices(deviceLabels())
        dashboard.setStatus(message)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMISSIONS) return
        if (grantResults.isNotEmpty() &&
            grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
        ) {
            ble.startScan()
        } else {
            dashboard.setStatus("Bluetooth permission was denied.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_ENABLE_BLUETOOTH) return
        if (resultCode == RESULT_OK) {
            ble.startScan()
        } else {
            dashboard.setStatus("Bluetooth must be enabled to scan.")
        }
    }

    override fun onStart() {
        super.onStart()
        if (::ble.isInitialized) ble.resumePolling()
    }

    override fun onStop() {
        super.onStop()
        if (::ble.isInitialized) ble.pausePolling()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::ble.isInitialized) ble.close()
    }
}
