package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import kotlin.math.roundToInt

/**
 * Ícone de bateria refinado estilo iOS com a porcentagem dentro da cápsula preenchida.
 */
class BatteryPillView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var levelPercent: Int = 100
        set(value) {
            field = value.coerceIn(0, 100)
            invalidate()
        }

    var isCharging: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bodyRect = RectF()
    private val fillRect = RectF()
    private val capRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun resolveOnBg(): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(com.google.android.material.R.attr.colorOnBackground, tv, true)) {
            tv.data
        } else {
            Color.WHITE
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = dp(31f).roundToInt()
        val h = dp(16f).roundToInt()
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val capW = dp(2.3f)
        val gap = dp(1.4f)
        val bodyW = w - capW - gap
        val radius = dp(4.5f)
        val onBg = resolveOnBg()
        val isDarkTextOnBg = Color.luminance(onBg) < 0.5f

        // Fundo suave da cápsula (sem borda grossa feia)
        bgPaint.color = if (isDarkTextOnBg) {
            Color.argb(48, 0, 0, 0)
        } else {
            Color.argb(72, 255, 255, 255)
        }
        bodyRect.set(0f, dp(1f), bodyW, h - dp(1f))
        canvas.drawRoundRect(bodyRect, radius, radius, bgPaint)

        // Terminal positivo arredondado
        capPaint.color = if (isDarkTextOnBg) {
            Color.argb(105, 0, 0, 0)
        } else {
            Color.argb(128, 255, 255, 255)
        }
        val capH = dp(6.2f)
        capRect.set(bodyW + gap, (h - capH) / 2f, w, (h + capH) / 2f)
        canvas.drawRoundRect(capRect, dp(1.4f), dp(1.4f), capPaint)

        // Preenchimento proporcional
        val pct = levelPercent / 100f
        val fillColor = when {
            isCharging -> Color.parseColor("#30D158")
            levelPercent <= 20 -> Color.parseColor("#FF453A")
            levelPercent >= 45 -> Color.parseColor("#34C759")
            else -> onBg
        }
        fillPaint.color = fillColor
        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(bodyRect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        fillRect.set(bodyRect.left, bodyRect.top, bodyRect.left + bodyRect.width() * pct, bodyRect.bottom)
        canvas.drawRect(fillRect, fillPaint)
        canvas.restore()

        // Número centralizado dentro da bateria
        textPaint.textSize = dp(9.3f)
        textPaint.color = if (levelPercent > 40 || isCharging || levelPercent <= 20) {
            Color.WHITE
        } else {
            if (isDarkTextOnBg) Color.parseColor("#18181D") else Color.WHITE
        }
        val fm = textPaint.fontMetrics
        val textY = bodyRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(levelPercent.toString(), bodyRect.centerX(), textY, textPaint)
    }
}

/**
 * Ícone de Wi-Fi espesso e limpo com arcos arredondados estilo Switch 2 / iOS.
 */
class WifiBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var connected: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val arcRect = RectF()

    private fun resolveOnBg(): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(com.google.android.material.R.attr.colorOnBackground, tv, true)) {
            tv.data
        } else {
            Color.WHITE
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = dp(19f).roundToInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * 0.80f
        val color = resolveOnBg()
        val alpha = if (connected) 242 else 95

        arcPaint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        dotPaint.color = arcPaint.color
        arcPaint.strokeWidth = dp(2.25f)

        val radii = floatArrayOf(dp(11.4f), dp(7.6f), dp(3.9f))
        radii.forEach { r ->
            arcRect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(arcRect, -135f, 90f, false, arcPaint)
        }
        canvas.drawCircle(cx, cy, dp(1.75f), dotPaint)
    }
}
