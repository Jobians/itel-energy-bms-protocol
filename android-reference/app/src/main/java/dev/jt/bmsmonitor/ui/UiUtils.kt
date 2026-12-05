package dev.jt.bmsmonitor.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.min
import dev.jt.bmsmonitor.ui.Theme.MUTED

/** Small layout, drawable, text and number-formatting helpers. */
internal const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP_CONTENT = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun View.dp(value: Int): Int {
    return (value * resources.displayMetrics.density).toInt()
}

internal fun fmt(value: Double, decimals: Int): String {
    return String.format(Locale.US, "%.${decimals}f", value)
}

internal fun formatDuration(hours: Double): String {
    return when {
        hours >= 24.0 -> {
            val totalHours = hours.roundToInt()
            val days = totalHours / 24
            val rest = totalHours % 24
            if (rest == 0) "${days}d" else "${days}d ${rest}h"
        }
        hours >= 1.0 -> String.format(Locale.US, "%.1f h", hours)
        else -> "${(hours * 60).roundToInt().coerceAtLeast(1)} min"
    }
}

internal fun formatHex(bytes: ByteArray): String {
    val shown = bytes.take(512)
    val builder = StringBuilder()
    shown.forEachIndexed { index, value ->
        if (index > 0) {
            if (index % 16 == 0) builder.append('\n') else builder.append(' ')
        }
        builder.append(String.format(Locale.US, "%02X", value.toInt() and 0xFF))
    }
    if (bytes.size > shown.size) builder.append("\n…")
    return builder.toString()
}

internal fun Int.withAlpha(alpha: Int): Int {
    return Color.argb(alpha, Color.red(this), Color.green(this), Color.blue(this))
}

internal fun View.roundedBg(
    fill: Int,
    radius: Int,
    strokeColor: Int? = null,
    strokeWidth: Int = 1
): GradientDrawable {
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        if (strokeColor != null) setStroke(dp(strokeWidth), strokeColor)
    }
}

internal fun View.rippleBg(fill: Int, radius: Int, strokeColor: Int? = null): RippleDrawable {
    return RippleDrawable(
        ColorStateList.valueOf(0x28FFFFFF),
        roundedBg(fill, radius, strokeColor),
        roundedBg(Color.WHITE, radius)
    )
}

internal fun spanned(
    number: String,
    unit: String,
    unitScale: Float,
    spaced: Boolean = true
): CharSequence {
    if (unit.isEmpty()) return number
    val full = if (spaced) "$number $unit" else "$number$unit"
    return SpannableString(full).apply {
        setSpan(
            RelativeSizeSpan(unitScale),
            number.length,
            full.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        setSpan(
            ForegroundColorSpan(MUTED),
            number.length,
            full.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}

internal fun tabular(view: TextView): TextView {
    view.fontFeatureSettings = "tnum"
    return view
}

internal fun View.matchWrap(bottomMargin: Int = 0): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        this.bottomMargin = dp(bottomMargin)
    }
}

internal fun View.topParams(topMargin: Int = 0): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        this.topMargin = dp(topMargin)
    }
}

internal fun View.buttonParams(endMargin: Int): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(0, dp(46), 1f).apply {
        marginEnd = dp(endMargin)
    }
}

internal fun View.dividerParams(): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(dp(1), dp(32))
}
