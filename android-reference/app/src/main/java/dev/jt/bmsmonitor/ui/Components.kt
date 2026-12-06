package dev.jt.bmsmonitor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.jt.bmsmonitor.ui.Theme.ACCENT
import dev.jt.bmsmonitor.ui.Theme.AMBER
import dev.jt.bmsmonitor.ui.Theme.BACKGROUND
import dev.jt.bmsmonitor.ui.Theme.GREEN
import dev.jt.bmsmonitor.ui.Theme.MEDIUM
import dev.jt.bmsmonitor.ui.Theme.MUTED
import dev.jt.bmsmonitor.ui.Theme.RED
import dev.jt.bmsmonitor.ui.Theme.REGULAR
import dev.jt.bmsmonitor.ui.Theme.STROKE
import dev.jt.bmsmonitor.ui.Theme.SURFACE
import dev.jt.bmsmonitor.ui.Theme.SURFACE_HIGH
import dev.jt.bmsmonitor.ui.Theme.TEXT

/** Reusable UI building blocks: cards, badges, buttons, tiles and rows. */
internal fun View.card(
    radius: Int = 20,
    paddingH: Int = 18,
    paddingV: Int = 16,
    fill: Int = SURFACE
): LinearLayout {
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(fill, radius, STROKE)
        setPadding(dp(paddingH), dp(paddingV), dp(paddingH), dp(paddingV))
    }
}

internal fun View.metricCard(label: String, sub: String): MetricCard {
    val root = card(radius = 20, paddingH = 16, paddingV = 15).apply {
        minimumHeight = dp(104)
    }
    root.addView(textView(label, 13f, MUTED))
    val valueView = tabular(textView("—", 28f, TEXT, MEDIUM))
    val subView = textView(sub, 12f, MUTED)
    root.addView(valueView, topParams(10))
    root.addView(subView, topParams(4))
    return MetricCard(root, valueView, subView)
}

internal fun View.metricRow(left: LinearLayout, right: LinearLayout): LinearLayout {
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(
            left,
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
        )
        addView(right, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
}

internal fun View.statColumn(label: TextView, value: TextView): LinearLayout {
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        label.gravity = Gravity.CENTER
        value.gravity = Gravity.CENTER
        addView(label)
        addView(value, topParams(4))
    }
}

internal fun View.statValue(): TextView = tabular(textView("—", 16f, TEXT, MEDIUM))

internal fun View.horizontalDivider(): View = View(context).apply { setBackgroundColor(STROKE) }

internal fun View.verticalDivider(): View = View(context).apply { setBackgroundColor(STROKE) }

internal fun View.textView(
    text: String,
    size: Float,
    color: Int,
    face: Typeface = REGULAR
): TextView {
    return TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = face
        includeFontPadding = false
    }
}

/** Fixed-width digits so live values don't jitter as they change. */

internal fun View.badge(): TextView {
    return TextView(context).apply {
        textSize = 12f
        typeface = MEDIUM
        gravity = Gravity.CENTER
        includeFontPadding = false
        compoundDrawablePadding = dp(6)
        setPadding(dp(11), dp(6), dp(12), dp(6))
    }
}

internal fun View.setBadge(view: TextView, text: String, accent: Int, dot: Boolean = false) {
    view.text = text
    view.setTextColor(accent)
    view.background = roundedBg(accent.withAlpha(32), 999, accent.withAlpha(70))
    if (dot) {
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
            setSize(dp(7), dp(7))
        }
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(circle, null, null, null)
    } else {
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
    }
}

internal enum class ButtonStyle { PRIMARY, TONAL, DANGER, TEXT }

internal fun View.actionButton(label: String, style: ButtonStyle, onClick: () -> Unit): Button {
    val fill = when (style) {
        ButtonStyle.PRIMARY -> ACCENT
        ButtonStyle.TONAL -> SURFACE_HIGH
        ButtonStyle.DANGER -> Color.TRANSPARENT
        ButtonStyle.TEXT -> Color.TRANSPARENT
    }
    val stroke = when (style) {
        ButtonStyle.PRIMARY -> null
        ButtonStyle.TONAL -> STROKE
        ButtonStyle.DANGER -> RED.withAlpha(110)
        ButtonStyle.TEXT -> null
    }
    val textColor = when (style) {
        ButtonStyle.PRIMARY -> BACKGROUND
        ButtonStyle.TONAL -> TEXT
        ButtonStyle.DANGER -> RED
        ButtonStyle.TEXT -> ACCENT
    }
    return Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(textColor)
        typeface = MEDIUM
        gravity = Gravity.CENTER
        minHeight = 0
        minWidth = 0
        includeFontPadding = false
        setPadding(dp(14), 0, dp(14), 0)
        background = rippleBg(fill, 14, stroke)
        stateListAnimator = null
        elevation = 0f
        setOnClickListener { onClick() }
    }
}

internal fun View.temperatureTile(item: TempItem): LinearLayout {
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(SURFACE_HIGH, 14)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        val dotColor = when {
            item.value == "—" -> MUTED
            item.color == RED -> RED
            item.color == AMBER -> AMBER
            else -> GREEN
        }
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
            setSize(dp(6), dp(6))
        }
        addView(
            textView(item.label, 12f, MUTED).apply {
                compoundDrawablePadding = dp(6)
                setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
            }
        )
        addView(
            tabular(textView(item.value, 17f, item.color, MEDIUM)),
            topParams(4)
        )
    }
}

internal fun tempColor(value: Double): Int = when {
    value >= 50.0 -> RED
    value >= 40.0 -> AMBER
    else -> TEXT
}

internal fun View.deviceRow(label: String, onClick: () -> Unit): LinearLayout {
    val lines = label.split('\n')
    val first = lines.firstOrNull().orEmpty()
    val isBms = first.contains("[BMS]")
    val name = first.replace("[BMS]", "").trim().ifBlank { "Unknown device" }
    val detail = lines.drop(1).joinToString("  •  ") { it.trim().replace(Regex("\\s{2,}"), "  •  ") }

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(12), dp(14), dp(12))
        background = rippleBg(SURFACE_HIGH, 16, if (isBms) ACCENT.withAlpha(90) else null)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }
    val tint = if (isBms) ACCENT else MUTED
    val avatar = TextView(context).apply {
        text = if (isBms) "BMS" else "BLE"
        textSize = 10f
        typeface = MEDIUM
        setTextColor(tint)
        gravity = Gravity.CENTER
        includeFontPadding = false
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(tint.withAlpha(36))
        }
    }
    row.addView(
        avatar,
        LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
    )
    val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    col.addView(
        textView(name, 15f, TEXT, MEDIUM).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    )
    if (detail.isNotBlank()) col.addView(textView(detail, 12f, MUTED), topParams(3))
    row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    row.addView(
        textView("›", 22f, MUTED),
        LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
    )
    return row
}

internal class MetricCard(
    val root: LinearLayout,
    val value: TextView,
    val sub: TextView
)

internal class TempItem(val label: String, val value: String, val color: Int)

/** Crisp vector power symbol (open ring + stem), drawn so it scales with any size and tint. */
@SuppressLint("ViewConstructor")
internal class PowerGlyph(context: Context, tint: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = tint
    }
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        paint.strokeWidth = size * 0.11f
        val cx = width / 2f
        val cy = height / 2f + size * 0.03f
        val r = size * 0.30f
        oval.set(cx - r, cy - r, cx + r, cy + r)
        // Ring with a 60° gap centred at 12 o'clock, plus the stem through the gap.
        canvas.drawArc(oval, -60f, 300f, false, paint)
        canvas.drawLine(cx, cy - r - size * 0.07f, cx, cy - size * 0.02f, paint)
    }
}
