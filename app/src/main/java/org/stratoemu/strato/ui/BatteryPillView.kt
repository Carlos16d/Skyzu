package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Switch-style battery icon with the percentage text rendered inside.
 * Green when > 20%, Red when <= 20%.
 */
class BatteryPillView @JvmOverloads constructor(
    context : Context,
    attrs : AttributeSet? = null
) : View(context, attrs) {

    var levelPct : Int = 100
        set(value) {
            field = value.coerceIn(0, 100)
            invalidate()
        }

    var strokeColor : Int = Color.GRAY
        set(value) {
            field = value
            invalidate()
        }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.6f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = resources.displayMetrics.scaledDensity * 10.5f
    }

    private val bodyRect = RectF()
    private val fillRect = RectF()
    private val tipRect = RectF()

    override fun onMeasure(widthMeasureSpec : Int, heightMeasureSpec : Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension((42 * d).toInt(), (20 * d).toInt())
    }

    override fun onDraw(canvas : Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val pad = 1.5f * d
        val tipW = 3f * d
        val bodyW = width - tipW - pad * 2
        val bodyH = height - pad * 2
        val radius = 4f * d

        bodyRect.set(pad, pad, pad + bodyW, pad + bodyH)

        val isLow = levelPct <= 20
        val activeColor = if (isLow) Color.parseColor("#EF4444") else Color.parseColor("#22C55E")

        // Subtle dark backing so white text inside is always crisp
        fillPaint.color = Color.argb(180, 22, 24, 30)
        canvas.drawRoundRect(bodyRect, radius, radius, fillPaint)

        // Colored level fill
        val inset = 1.8f * d
        val maxFillW = (bodyW - inset * 2).coerceAtLeast(1f)
        val curFillW = (maxFillW * (levelPct / 100f)).coerceAtLeast(3f * d)
        fillRect.set(bodyRect.left + inset, bodyRect.top + inset, bodyRect.left + inset + curFillW, bodyRect.bottom - inset)
        fillPaint.color = activeColor
        canvas.drawRoundRect(fillRect, radius * 0.65f, radius * 0.65f, fillPaint)

        // Outer border + battery nub
        borderPaint.color = strokeColor
        canvas.drawRoundRect(bodyRect, radius, radius, borderPaint)

        fillPaint.color = strokeColor
        val tipH = bodyH * 0.44f
        tipRect.set(bodyRect.right + 0.5f * d, bodyRect.centerY() - tipH / 2f, bodyRect.right + tipW, bodyRect.centerY() + tipH / 2f)
        canvas.drawRoundRect(tipRect, 1.5f * d, 1.5f * d, fillPaint)

        // Percentage inside
        textPaint.color = Color.WHITE
        val fm = textPaint.fontMetrics
        val textY = bodyRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText("$levelPct%", bodyRect.centerX(), textY, textPaint)
    }
}
