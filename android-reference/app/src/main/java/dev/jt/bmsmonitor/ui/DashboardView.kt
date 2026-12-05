package dev.jt.bmsmonitor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import kotlin.math.roundToInt
import kotlin.math.abs
import dev.jt.bmsmonitor.BmsProtocol
import dev.jt.bmsmonitor.ui.Theme.ACCENT
import dev.jt.bmsmonitor.ui.Theme.AMBER
import dev.jt.bmsmonitor.ui.Theme.GREEN
import dev.jt.bmsmonitor.ui.Theme.LIGHT
import dev.jt.bmsmonitor.ui.Theme.MEDIUM
import dev.jt.bmsmonitor.ui.Theme.MUTED
import dev.jt.bmsmonitor.ui.Theme.RED
import dev.jt.bmsmonitor.ui.Theme.STROKE
import dev.jt.bmsmonitor.ui.Theme.SURFACE
import dev.jt.bmsmonitor.ui.Theme.TEXT

/**
 * Battery dashboard.
 *
 * Screen wiring and the public API used by MainActivity.
 * Look and feel lives in Theme.kt, UiUtils.kt, Components.kt, Gauges.kt.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class DashboardView(
    context: Context,
    private val onScan: () -> Unit,
    private val onRefresh: () -> Unit,
    private val onDisconnect: () -> Unit,
    private val onDeviceSelected: (Int) -> Unit
) : ScrollView(context) {

    companion object {
        /** Exposed so MainActivity can colour the system bars. */
        val BACKGROUND: Int = Theme.BACKGROUND
    }

    // Header
    private lateinit var deviceNameText: TextView
    private lateinit var deviceAddressText: TextView
    private lateinit var connectionBadge: TextView
    private lateinit var statusText: TextView
    private lateinit var scanButton: Button
    private lateinit var refreshButton: Button
    private lateinit var disconnectButton: Button
    private lateinit var devicesSection: LinearLayout
    private lateinit var devicesContainer: LinearLayout
    private lateinit var devicesCount: TextView

    // Device details
    private lateinit var deviceBrandValue: TextView
    private lateinit var deviceModelValue: TextView
    private lateinit var deviceSerialValue: TextView
    private lateinit var deviceManufacturerValue: TextView
    private lateinit var deviceFirmwareValue: TextView

    // Charge hero
    private lateinit var socRing: RingGauge
    private lateinit var socValue: TextView
    private lateinit var socUnit: TextView
    private lateinit var socStatusBadge: TextView
    private lateinit var remainingValue: TextView
    private lateinit var fullValue: TextView
    private lateinit var runtimeLabel: TextView
    private lateinit var runtimeValue: TextView

    // Metrics
    private lateinit var voltageValue: TextView
    private lateinit var voltageSub: TextView
    private lateinit var currentValue: TextView
    private lateinit var currentSub: TextView
    private lateinit var powerValue: TextView
    private lateinit var powerSub: TextView
    private lateinit var healthValue: TextView
    private lateinit var healthSub: TextView

    // Cells
    private lateinit var balanceBadge: TextView
    private lateinit var cellBars: CellBars
    private lateinit var cellHigh: TextView
    private lateinit var cellLow: TextView
    private lateinit var cellSpread: TextView

    // Temperatures + debug
    private lateinit var tempsContainer: LinearLayout
    private lateinit var rawToggle: Button
    private lateinit var rawText: TextView

    private var connected = false
    private var ready = false
    private var scanning = false
    private var rawVisible = false

    init {
        isFillViewport = true
        clipToPadding = false
        overScrollMode = OVER_SCROLL_NEVER
        setBackgroundColor(BACKGROUND)
        fitsSystemWindows = true
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        addView(root, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        buildHeader(root)
        buildDevices(root)
        buildDeviceInfo(root)
        buildSoc(root)
        buildMetrics(root)
        buildCells(root)
        buildTemperatures(root)
        buildDebug(root)
        setConnected(false)
        setReady(false)
    }

    // ───────────────────────── Sections ─────────────────────────

    private fun buildHeader(root: LinearLayout) {
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        info.addView(textView("Battery monitor", 13f, ACCENT, MEDIUM))
        deviceNameText = textView("No battery connected", 22f, TEXT, MEDIUM).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        deviceAddressText = textView("Tap Scan to begin", 13f, MUTED)
        info.addView(deviceNameText, topParams(4))
        info.addView(deviceAddressText, topParams(3))
        top.addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        connectionBadge = badge()
        top.addView(
            connectionBadge,
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) }
        )
        root.addView(top, matchWrap(16))

        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        scanButton = actionButton("Scan", ButtonStyle.PRIMARY) { onScan() }
        refreshButton = actionButton("Refresh", ButtonStyle.TONAL) { onRefresh() }
        disconnectButton = actionButton("Disconnect", ButtonStyle.DANGER) { onDisconnect() }
        controls.addView(scanButton, buttonParams(8))
        controls.addView(refreshButton, buttonParams(8))
        controls.addView(disconnectButton, buttonParams(0))
        root.addView(controls, matchWrap(10))

        statusText = textView("Ready. Scan for your battery.", 12f, MUTED).apply {
            background = roundedBg(SURFACE, 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setLineSpacing(0f, 1.1f)
        }
        root.addView(statusText, matchWrap(16))
    }

    private fun buildDevices(root: LinearLayout) {
        devicesSection = card(radius = 20)
        root.addView(devicesSection, matchWrap(16))

        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            textView("Nearby devices", 15f, TEXT, MEDIUM),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        devicesCount = textView("", 12f, MUTED)
        head.addView(devicesCount)
        devicesSection.addView(head)

        devicesContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        devicesSection.addView(devicesContainer, topParams(12))
        showDevices(emptyList())
    }

    private fun buildDeviceInfo(root: LinearLayout) {
        val card = card(radius = 20)
        root.addView(card, matchWrap(16))
        card.addView(textView("Device details", 15f, TEXT, MEDIUM))

        deviceBrandValue = infoValue()
        deviceModelValue = infoValue()
        deviceSerialValue = infoValue()
        deviceManufacturerValue = infoValue()
        deviceFirmwareValue = infoValue()

        addDeviceInfoRow(card, "Brand", deviceBrandValue, divider = false)
        addDeviceInfoRow(card, "Model", deviceModelValue, divider = true)
        addDeviceInfoRow(card, "Serial", deviceSerialValue, divider = true)
        addDeviceInfoRow(card, "Manufacturer", deviceManufacturerValue, divider = true)
        addDeviceInfoRow(card, "Firmware", deviceFirmwareValue, divider = true)
    }

    private fun infoValue(): TextView {
        return textView("—", 14f, TEXT, MEDIUM).apply {
            gravity = Gravity.END
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }

    private fun addDeviceInfoRow(
        card: LinearLayout,
        label: String,
        value: TextView,
        divider: Boolean
    ) {
        if (divider) {
            card.addView(
                horizontalDivider(),
                LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(12)
                    bottomMargin = dp(12)
                }
            )
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(textView(label, 13f, MUTED))
            addView(
                value,
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) }
            )
        }
        if (divider) {
            card.addView(row)
        } else {
            card.addView(row, topParams(12))
        }
    }

    private fun buildSoc(root: LinearLayout) {
        val card = card(radius = 28, paddingH = 20, paddingV = 22)
        root.addView(card, matchWrap(16))

        val ringFrame = FrameLayout(context)
        socRing = RingGauge(context)
        ringFrame.addView(
            socRing,
            FrameLayout.LayoutParams(dp(216), dp(216), Gravity.CENTER)
        )

        val center = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        socValue = textView("—", 56f, TEXT, LIGHT)
        tabular(socValue)
        socUnit = textView("%", 24f, MUTED, LIGHT).apply { visibility = GONE }
        val socRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = true
            addView(socValue)
            addView(
                socUnit,
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    marginStart = dp(3)
                }
            )
        }
        center.addView(
            socRow,
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )
        socStatusBadge = badge()
        setBadge(socStatusBadge, "Idle", MUTED, dot = true)
        center.addView(
            socStatusBadge,
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                topMargin = dp(8)
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )
        ringFrame.addView(
            center,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER)
        )
        card.addView(
            ringFrame,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = -dp(24)
            }
        )

        card.addView(
            horizontalDivider(),
            LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                topMargin = dp(18)
                bottomMargin = dp(16)
            }
        )

        remainingValue = statValue()
        fullValue = statValue()
        runtimeLabel = textView("Est. runtime", 12f, MUTED)
        runtimeValue = statValue()

        val stats = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stats.addView(
            statColumn(textView("Remaining", 12f, MUTED), remainingValue),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        stats.addView(verticalDivider(), dividerParams())
        stats.addView(
            statColumn(textView("Full capacity", 12f, MUTED), fullValue),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        stats.addView(verticalDivider(), dividerParams())
        stats.addView(
            statColumn(runtimeLabel, runtimeValue),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        card.addView(stats, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun buildMetrics(root: LinearLayout) {
        val voltage = metricCard("Voltage", "Pack voltage")
        voltageValue = voltage.value
        voltageSub = voltage.sub
        val current = metricCard("Current", "Idle")
        currentValue = current.value
        currentSub = current.sub
        val power = metricCard("Power", "Instant load")
        powerValue = power.value
        powerSub = power.sub
        val health = metricCard("Health", "0 cycles")
        healthValue = health.value
        healthSub = health.sub

        root.addView(metricRow(voltage.root, current.root), matchWrap(12))
        root.addView(metricRow(power.root, health.root), matchWrap(16))
    }

    private fun buildCells(root: LinearLayout) {
        val card = card(radius = 20)
        root.addView(card, matchWrap(16))

        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            textView("Cells", 15f, TEXT, MEDIUM),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        balanceBadge = badge()
        setBadge(balanceBadge, "Waiting", MUTED)
        head.addView(balanceBadge)
        card.addView(head)

        cellBars = CellBars(context)
        card.addView(cellBars, topParams(14))

        card.addView(
            horizontalDivider(),
            LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                topMargin = dp(14)
                bottomMargin = dp(14)
            }
        )

        cellHigh = statValue()
        cellLow = statValue()
        cellSpread = statValue()
        val stats = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stats.addView(
            statColumn(textView("Highest", 12f, MUTED), cellHigh),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        stats.addView(verticalDivider(), dividerParams())
        stats.addView(
            statColumn(textView("Lowest", 12f, MUTED), cellLow),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        stats.addView(verticalDivider(), dividerParams())
        stats.addView(
            statColumn(textView("Spread", 12f, MUTED), cellSpread),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        )
        card.addView(stats)
    }

    private fun buildTemperatures(root: LinearLayout) {
        val card = card(radius = 20)
        root.addView(card, matchWrap(8))
        card.addView(textView("Temperatures", 15f, TEXT, MEDIUM))
        tempsContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(tempsContainer, topParams(12))
        renderTemperatures(
            listOf(
                TempItem("Sensors", "—", TEXT),
                TempItem("MOS", "—", TEXT),
                TempItem("Ambient", "—", TEXT),
                TempItem("Balance", "—", TEXT)
            )
        )
    }

    private fun buildDebug(root: LinearLayout) {
        rawToggle = actionButton("Show raw data", ButtonStyle.TEXT) { toggleRaw() }
        root.addView(
            rawToggle,
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(4)
            }
        )
        rawText = TextView(context).apply {
            text = "No raw data yet"
            textSize = 11f
            setTextColor(MUTED)
            typeface = Typeface.MONOSPACE
            background = roundedBg(SURFACE, 14, STROKE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setLineSpacing(0f, 1.2f)
            setTextIsSelectable(true)
            visibility = GONE
        }
        root.addView(rawText, topParams(8))
    }

    // ───────────────────────── Public API ─────────────────────────

    fun setStatus(message: String) {
        statusText.text = message
    }

    fun setDevice(name: String, address: String) {
        deviceNameText.text = name.ifBlank { "No battery connected" }
        deviceAddressText.text = address.ifBlank { "Tap Scan to begin" }
    }

    fun clearDeviceInfo() {
        deviceBrandValue.text = "—"
        deviceModelValue.text = "—"
        deviceSerialValue.text = "—"
        deviceManufacturerValue.text = "—"
        deviceFirmwareValue.text = "—"
    }

    fun bindDeviceInfo(info: BmsProtocol.DeviceInfo) {
        deviceBrandValue.text = info.brand ?: "—"
        deviceModelValue.text = info.productId ?: "—"
        deviceSerialValue.text = info.serialNumber ?: "—"
        deviceManufacturerValue.text = info.manufacturer ?: "—"
        deviceFirmwareValue.text = info.softwareVersion ?: "—"
    }

    fun setConnected(connected: Boolean) {
        this.connected = connected
        if (connected) {
            setBadge(connectionBadge, "Connected", GREEN, dot = true)
            ready = false
            devicesSection.visibility = GONE
        } else {
            setBadge(
                connectionBadge,
                if (scanning) "Scanning" else "Disconnected",
                if (scanning) AMBER else MUTED,
                dot = true
            )
            ready = false
            devicesSection.visibility = VISIBLE
        }
        updateButtons()
    }

    fun setReady(ready: Boolean) {
        this.ready = ready
        updateButtons()
    }

    fun setScanning(scanning: Boolean) {
        this.scanning = scanning
        scanButton.text = if (scanning) "Stop scan" else "Scan"
        if (!connected) {
            setBadge(
                connectionBadge,
                if (scanning) "Scanning" else "Disconnected",
                if (scanning) AMBER else MUTED,
                dot = true
            )
        }
        updateButtons()
    }

    private fun updateButtons() {
        setEnabledLook(scanButton, !connected)
        setEnabledLook(refreshButton, connected && ready)
        setEnabledLook(disconnectButton, connected)
    }

    private fun setEnabledLook(button: Button, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.38f
    }

    fun showDevices(labels: List<String>) {
        devicesContainer.removeAllViews()
        devicesCount.text = if (labels.isEmpty()) "" else "${labels.size} found"
        if (labels.isEmpty()) {
            devicesContainer.addView(
                textView(
                    if (scanning) "Searching for nearby batteries…" else "No devices yet. Tap Scan to search.",
                    13f,
                    MUTED
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(18), 0, dp(10))
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            )
        } else {
            labels.forEachIndexed { index, label ->
                devicesContainer.addView(
                    deviceRow(label) { onDeviceSelected(index) },
                    matchWrap(if (index < labels.lastIndex) 8 else 0)
                )
            }
        }
        devicesSection.visibility = if (connected) GONE else VISIBLE
    }

    fun bindBattery(status: BmsProtocol.BatteryStatus) {
        val soc = status.soc.coerceIn(0.0, 100.0)
        val socColor = when {
            soc >= 50.0 -> GREEN
            soc >= 20.0 -> AMBER
            else -> RED
        }
        socValue.text = "${soc.roundToInt()}"
        socUnit.visibility = VISIBLE
        socRing.color = socColor
        socRing.setFraction((soc / 100.0).toFloat(), animate = true)

        val current = status.totalCurrent
        val charging = current > 0.05
        val discharging = current < -0.05
        val state = when {
            charging -> "Charging"
            discharging -> "Discharging"
            else -> "Idle"
        }
        val stateColor = when {
            charging -> GREEN
            discharging -> AMBER
            else -> MUTED
        }
        setBadge(socStatusBadge, state, stateColor, dot = true)

        remainingValue.text = spanned(fmt(status.remainingCapacity, 2), "Ah", 0.75f)
        fullValue.text = spanned(fmt(status.fullCapacity, 2), "Ah", 0.75f)
        runtimeLabel.text = if (charging) "Est. to full" else "Est. runtime"
        val runtimeHours = when {
            discharging -> status.remainingCapacity / abs(current)
            charging -> (status.fullCapacity - status.remainingCapacity).coerceAtLeast(0.0) / current
            else -> -1.0
        }
        runtimeValue.text = if (runtimeHours > 0.0) formatDuration(runtimeHours) else "—"

        voltageValue.text = spanned(fmt(status.totalVoltage, 2), "V", 0.55f)
        voltageSub.text = "Pack voltage"
        currentValue.setTextColor(if (state == "Idle") TEXT else stateColor)
        currentValue.text = spanned(fmt(current, 2), "A", 0.55f)
        currentSub.text = state
        powerValue.setTextColor(if (state == "Idle") TEXT else stateColor)
        powerValue.text = spanned(fmt(status.totalVoltage * current, 1), "W", 0.55f)
        powerSub.text = state
        healthValue.setTextColor(
            when {
                status.soh >= 80.0 -> GREEN
                status.soh >= 60.0 -> AMBER
                else -> RED
            }
        )
        healthValue.text = spanned("${status.soh.roundToInt()}", "%", 0.55f, spaced = false)
        healthSub.text = "${status.cycleCount} cycles"
    }

    fun bindCells(cells: List<Int>) {
        cellBars.setCells(cells)
        if (cells.isEmpty()) {
            setBadge(balanceBadge, "No data", MUTED)
            cellHigh.text = "—"
            cellLow.text = "—"
            cellSpread.text = "—"
            return
        }
        val high = cells.maxOrNull() ?: 0
        val low = cells.minOrNull() ?: 0
        val delta = high - low
        val balanced = delta <= 30
        setBadge(
            balanceBadge,
            if (balanced) "Balanced" else "Check balance",
            if (balanced) GREEN else AMBER,
            dot = true
        )
        cellHigh.text = spanned("$high", "mV", 0.75f)
        cellLow.text = spanned("$low", "mV", 0.75f)
        cellSpread.text = spanned("$delta", "mV", 0.75f)
        cellSpread.setTextColor(if (balanced) TEXT else AMBER)
    }

    fun bindTemperatures(info: BmsProtocol.TemperatureInfo) {
        val items = ArrayList<TempItem>()
        info.sensors.forEachIndexed { index, value ->
            val label = if (info.sensors.size == 1) "Sensor" else "Sensor ${index + 1}"
            items.add(TempItem(label, "${fmt(value, 1)}°C", tempColor(value)))
        }
        info.mosTemperature?.let { items.add(TempItem("MOS", "${fmt(it, 1)}°C", tempColor(it))) }
        info.ambientTemperature?.let {
            items.add(TempItem("Ambient", "${fmt(it, 1)}°C", tempColor(it)))
        }
        info.balanceTemperature?.let {
            items.add(TempItem("Balance", "${fmt(it, 1)}°C", tempColor(it)))
        }
        info.prechargeTemperature?.let {
            if (abs(it) > 0.05) items.add(TempItem("Precharge", "${fmt(it, 1)}°C", tempColor(it)))
        }
        renderTemperatures(items)
    }

    fun setRaw(bytes: ByteArray) {
        rawText.text = formatHex(bytes)
    }

    // ───────────────────────── Internals ─────────────────────────

    private fun toggleRaw() {
        rawVisible = !rawVisible
        rawText.visibility = if (rawVisible) VISIBLE else GONE
        rawToggle.text = if (rawVisible) "Hide raw data" else "Show raw data"
    }

    private fun renderTemperatures(items: List<TempItem>) {
        tempsContainer.removeAllViews()
        if (items.isEmpty()) {
            tempsContainer.addView(textView("Waiting for temperature data…", 13f, MUTED))
            return
        }
        items.chunked(2).forEachIndexed { rowIndex, rowItems ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEachIndexed { index, item ->
                row.addView(
                    temperatureTile(item),
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                        if (index == 0) marginEnd = dp(8)
                    }
                )
            }
            if (rowItems.size == 1) {
                row.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
            }
            tempsContainer.addView(
                row,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    if (rowIndex > 0) topMargin = dp(8)
                }
            )
        }
    }
}
