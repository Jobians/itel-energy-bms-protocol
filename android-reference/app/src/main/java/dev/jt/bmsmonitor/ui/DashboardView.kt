package dev.jt.bmsmonitor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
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
import dev.jt.bmsmonitor.ui.Theme.SURFACE_HIGH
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
    private val onBmsPowerOff: () -> Unit,
    private val onDisconnect: () -> Unit,
    private val onDeviceSelected: (Int) -> Unit
) : ScrollView(context) {

    companion object {
        /** Exposed so MainActivity can colour the system bars. */
        val BACKGROUND: Int = Theme.BACKGROUND

        private const val NO_DEVICE_NAME = "No battery connected"
        private const val NO_DEVICE_HINT = "Tap Scan to begin"
        private const val INITIAL_STATUS = "Ready. Scan for your battery."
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
    private lateinit var deviceInfoCard: LinearLayout
    private lateinit var deviceInfoBody: LinearLayout
    private lateinit var deviceInfoToggle: TextView
    private var deviceInfoExpanded = false

    // Header text: scan name/address until device info arrives, then "Brand Model" + serial.
    private var scanName = ""
    private var scanAddress = ""
    private var infoTitle: String? = null
    private var serial: String? = null
    private var serialRevealed = false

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
    private lateinit var powerOffButton: Button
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
        buildSoc(root)
        buildMetrics(root)
        buildCells(root)
        buildTemperatures(root)
        buildDeviceInfo(root)
        buildPowerOff(root)
        buildDebug(root)
        setConnected(false)
        setReady(false)
    }

    // ───────────────────────── Sections ─────────────────────────

    private fun buildHeader(root: LinearLayout) {
        root.addView(buildTitleRow(), matchWrap(16))
        root.addView(buildControls(), matchWrap(10))
        root.addView(buildStatus(), matchWrap(16))
    }

    private fun buildTitleRow(): LinearLayout {
        deviceNameText = textView(NO_DEVICE_NAME, 22f, TEXT, MEDIUM).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        deviceAddressText = textView(NO_DEVICE_HINT, 13f, MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setOnClickListener { toggleSerial() }
        }
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(textView("Battery monitor", 13f, ACCENT, MEDIUM))
            addView(deviceNameText, topParams(4))
            addView(deviceAddressText, topParams(3))
        }

        connectionBadge = badge()

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Weighted info column lets long names ellipsize instead of pushing the badge off-screen.
            addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(
                connectionBadge,
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) }
            )
        }
    }

    private fun buildControls(): LinearLayout {
        scanButton = actionButton("Scan", ButtonStyle.PRIMARY) { onScan() }
        refreshButton = actionButton("Refresh", ButtonStyle.TONAL) { onRefresh() }
        disconnectButton = actionButton("Disconnect", ButtonStyle.DANGER) { onDisconnect() }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(scanButton, buttonParams(0))
            addView(refreshButton, buttonParams(8))
            addView(disconnectButton, buttonParams(0))
        }
    }

    private fun buildStatus(): TextView {
        statusText = textView(INITIAL_STATUS, 12f, MUTED).apply {
            setPadding(dp(2), 0, dp(2), 0)
            setLineSpacing(0f, 1.1f)
            // Let screen readers announce status changes (scanning, errors, connected).
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        return statusText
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
        deviceInfoCard = card(radius = 20).apply { visibility = GONE }
        root.addView(deviceInfoCard, matchWrap(8))

        deviceModelValue = infoValue()
        deviceBrandValue = infoValue()
        deviceManufacturerValue = infoValue()
        deviceFirmwareValue = infoValue()
        deviceSerialValue = infoValue().apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }

        // Tappable header; details stay collapsed until the person asks for them.
        deviceInfoToggle = textView("Show", 12f, ACCENT, MEDIUM)
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setOnClickListener { toggleDeviceInfo() }
            addView(
                textView("Device details", 15f, TEXT, MEDIUM),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            )
            addView(deviceInfoToggle)
        }
        deviceInfoCard.addView(head)

        deviceInfoBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = GONE
            addView(
                infoRow("Model", deviceModelValue, "Brand", deviceBrandValue),
                topParams(12)
            )
            addView(
                infoRow("Manufacturer", deviceManufacturerValue, "Firmware", deviceFirmwareValue),
                topParams(8)
            )
            addView(infoTile("Serial number", deviceSerialValue), topParams(8))
        }
        deviceInfoCard.addView(deviceInfoBody)
    }

    private fun toggleDeviceInfo() {
        deviceInfoExpanded = !deviceInfoExpanded
        deviceInfoBody.visibility = if (deviceInfoExpanded) VISIBLE else GONE
        deviceInfoToggle.text = if (deviceInfoExpanded) "Hide" else "Show"
    }

    private fun infoValue(): TextView {
        return textView("—", 15f, TEXT, MEDIUM).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }

    private fun infoTile(label: String, value: TextView): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(SURFACE_HIGH, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(textView(label, 12f, MUTED))
            addView(value, topParams(4))
        }
    }

    private fun infoRow(
        leftLabel: String,
        leftValue: TextView,
        rightLabel: String,
        rightValue: TextView
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                infoTile(leftLabel, leftValue),
                LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = dp(8) }
            )
            addView(infoTile(rightLabel, rightValue), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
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
        root.addView(card, matchWrap(16))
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

    private fun buildPowerOff(root: LinearLayout) {
        val card = card(radius = 20)
        root.addView(card, matchWrap(8))

        // Action row: icon  |  what it does  |  compact pill button.
        val iconCircle = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(RED.withAlpha(30))
            }
            addView(
                PowerGlyph(context, RED),
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            )
        }
        val text = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(textView("Shut down BMS", 14f, TEXT, MEDIUM))
            addView(
                textView(
                    "Turns off output and display. BLE may stay connectable; " +
                        "reconnecting can wake it. Do not reconnect if it must stay off.",
                    12f,
                    MUTED
                ).apply { setLineSpacing(0f, 1.1f) },
                topParams(3)
            )
        }
        powerOffButton = actionButton("Power off", ButtonStyle.DANGER) {
            onBmsPowerOff()
        }.apply {
            // Soft red fill + hairline outline reads as a deliberate, contained action.
            background = rippleBg(RED.withAlpha(34), 999, RED.withAlpha(90))
            setPadding(dp(16), 0, dp(16), 0)
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            iconCircle,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        )
        row.addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(
            powerOffButton,
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(36)).apply { marginStart = dp(12) }
        )
        card.addView(row)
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
        scanName = name
        scanAddress = address
        refreshHeaderText()
    }

    fun clearDeviceInfo() {
        deviceModelValue.text = "—"
        deviceBrandValue.text = "—"
        deviceManufacturerValue.text = "—"
        deviceFirmwareValue.text = "—"
        serial = null
        serialRevealed = false
        deviceSerialValue.text = "—"
        deviceInfoCard.visibility = GONE
        infoTitle = null
        refreshHeaderText()
    }

    fun bindDeviceInfo(info: BmsProtocol.DeviceInfo) {
        deviceModelValue.text = info.productId ?: "—"
        deviceBrandValue.text = info.brand ?: "—"
        deviceManufacturerValue.text = info.manufacturer ?: "—"
        deviceFirmwareValue.text = info.softwareVersion ?: "—"
        serial = info.serialNumber?.takeIf { it.isNotBlank() }
        deviceSerialValue.text = serial ?: "—"
        val hasAny = listOf(
            info.productId, info.brand, info.manufacturer, info.softwareVersion, info.serialNumber
        ).any { !it.isNullOrBlank() }
        deviceInfoCard.visibility = if (hasAny) VISIBLE else GONE

        infoTitle = listOf(info.brand, info.productId)
            .filter { !it.isNullOrBlank() }
            .joinToString(" ")
            .ifBlank { null }
        refreshHeaderText()
    }

    private fun refreshHeaderText() {
        deviceNameText.text = infoTitle ?: scanName.ifBlank { NO_DEVICE_NAME }
        deviceAddressText.text = serialText() ?: scanAddress.ifBlank { NO_DEVICE_HINT }
        deviceAddressText.contentDescription = when {
            serial == null -> null
            serialRevealed -> "Serial number. Tap to hide."
            else -> "Serial number hidden. Tap to show."
        }
    }

    /** The serial as it should currently be shown: masked until the person taps it. */
    private fun serialText(): String? {
        val value = serial ?: return null
        return if (serialRevealed) value else maskSerial(value)
    }

    private fun toggleSerial() {
        if (serial == null) return
        serialRevealed = !serialRevealed
        refreshHeaderText()
    }

    /** Keeps the ends and hides the middle, e.g. 7B06•••••••5F32. */
    private fun maskSerial(value: String): String {
        val keep = when {
            value.length >= 10 -> 4
            value.length >= 6 -> 2
            else -> 0
        }
        if (keep == 0) return "•".repeat(value.length)
        return value.take(keep) + "•".repeat(value.length - keep * 2) + value.takeLast(keep)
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
        // Show only the actions that make sense: Scan alone when disconnected,
        // Refresh + Disconnect when connected.
        scanButton.visibility = if (connected) GONE else VISIBLE
        refreshButton.visibility = if (connected) VISIBLE else GONE
        disconnectButton.visibility = if (connected) VISIBLE else GONE
        setEnabledLook(scanButton, true)
        setEnabledLook(refreshButton, ready)
        setEnabledLook(powerOffButton, ready)
        setEnabledLook(disconnectButton, true)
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
