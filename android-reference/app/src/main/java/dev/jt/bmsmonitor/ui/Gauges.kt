package dev.jt.bmsmonitor.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.min
import dev.jt.bmsmonitor.ui.Theme.ACCENT
import dev.jt.bmsmonitor.ui.Theme.AMBER
import dev.jt.bmsmonitor.ui.Theme.MEDIUM
import dev.jt.bmsmonitor.ui.Theme.MUTED
import dev.jt.bmsmonitor.ui.Theme.REGULAR
import dev.jt.bmsmonitor.ui.Theme.TEXT
import dev.jt.bmsmonitor.ui.Theme.TRACK

/** 270° ring gauge with an animated progress arc. */
internal class RingGauge(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val strokeWidth = 16f * density
    private val rect = RectF()
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = this@RingGauge.strokeWidth
        strokeCap = Paint.Cap.ROUND
        color = TRACK
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = this@RingGauge.strokeWidth
        strokeCap = Paint.Cap.ROUND
        color = MUTED
    }

    var color: Int = MUTED
        set(value) {
            field = value
            arcPaint.color = value
            invalidate()
        }

    fun setFraction(target: Float, animate: Boolean) {
        val clamped = target.coerceIn(0f, 1f)
        animator?.cancel()
        if (!animate || abs(clamped - fraction) < 0.001f) {
            fraction = clamped
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(fraction, clamped).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val inset = strokeWidth / 2f + 2f * density
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawArc(rect, 135f, 270f, false, trackPaint)
        if (fraction > 0f) {
            canvas.drawArc(rect, 135f, 270f * fraction, false, arcPaint)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Vertical bar per cell, with value above and index below. */
internal class CellBars(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaleDensity = density * resources.configuration.fontScale
    private val rect = RectF()
    private var cells: List<Int> = emptyList()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TRACK }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        typeface = MEDIUM
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MUTED
        typeface = REGULAR
        textAlign = Paint.Align.CENTER
        textSize = 11f * scaleDensity
    }

    fun setCells(list: List<Int>) {
        cells = list
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            (140f * density).toInt()
        )
    }

    override fun onDraw(canvas: Canvas) {
        val n = cells.size
        if (n == 0) {
            labelPaint.textSize = 13f * scaleDensity
            canvas.drawText("Waiting for cell data…", width / 2f, height / 2f, labelPaint)
            labelPaint.textSize = 11f * scaleDensity
            return
        }
        val valueH = 20f * density
        val labelH = 20f * density
        val top = valueH
        val bottom = height - labelH
        val areaH = bottom - top

        val gap = (if (n > 8) 5f else 10f) * density
        val barW = min((width - gap * (n - 1)) / n, 64f * density)
        val startX = (width - (barW * n + gap * (n - 1))) / 2f
        val radius = min(barW / 2f, 10f * density)

        val high = cells.maxOrNull() ?: 0
        val low = cells.minOrNull() ?: 0
        val unbalanced = n > 1 && high - low > 30
        val showAllValues = barW >= 30f * density
        valuePaint.textSize = min(13f * scaleDensity, barW * 0.4f)

        cells.forEachIndexed { index, mv ->
            val x = startX + index * (barW + gap)
            rect.set(x, top, x + barW, bottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            // Scale 2.5–4.3 V covers LFP through NMC packs.
            val fill = ((mv - 2500f) / 1800f).coerceIn(0.05f, 1f)
            rect.set(x, bottom - areaH * fill, x + barW, bottom)
            barPaint.color = if (unbalanced && (mv == high || mv == low)) AMBER else ACCENT
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            val cx = x + barW / 2f
            val highlight = unbalanced && (mv == high || mv == low)
            if (showAllValues || highlight) {
                canvas.drawText("$mv", cx, top - 6f * density, valuePaint)
            }
            canvas.drawText("${index + 1}", cx, height - 4f * density, labelPaint)
        }
    }
}
