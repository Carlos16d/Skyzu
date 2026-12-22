package org.stratoemu.strato.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/**
 * Anel de foco oficial do Nintendo Switch 2 (ciano elétrico -> azul intenso -> branco suave),
 * com traço nítido e brilho sutil sem borrão pesado — fiel aos menus reais do Switch 2.
 */
class Switch2FocusRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var isCircle: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var cornerRadiusDp: Float = 14f
        set(value) {
            field = value
            invalidate()
        }

    var strokeWidthDp: Float = 2.8f
        set(value) {
            field = value
            ringPaint.strokeWidth = dp(value)
            glowPaint.strokeWidth = dp(value + 2.2f)
            invalidate()
        }

    var showWhiteInnerRim: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val gradientColors = intArrayOf(
        Color.parseColor("#007BFF"),
        Color.parseColor("#00A3FF"),
        Color.parseColor("#35E0FF"),
        Color.parseColor("#A5F3FF"),
        Color.parseColor("#2CD4FF"),
        Color.parseColor("#007BFF")
    )

    private val ringMatrix = Matrix()
    private var ringShader: SweepGradient? = null

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5.0f)
        color = Color.parseColor("#3300A8FF")
    }

    private val whiteRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
        color = Color.parseColor("#EBFFFFFF")
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.8f)
    }

    private val boundsRect = RectF()
    private val innerRect = RectF()

    private var angleDeg: Float = 0f
    private var pulsePhase: Float = 0f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            ringShader = SweepGradient(w / 2f, h / 2f, gradientColors, null)
            ringPaint.shader = ringShader
            glowPaint.shader = ringShader
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        syncAnimation()
    }

    private fun syncAnimation() {
        if (isAttachedToWindow && visibility == VISIBLE) {
            if (animator == null) {
                animator = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration = 2800L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener { va ->
                        angleDeg = va.animatedValue as Float
                        pulsePhase = (angleDeg / 360f) * (Math.PI.toFloat() * 2f)
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            stopAnimation()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val strokePx = dp(strokeWidthDp)
        val glowPad = dp(1.4f)
        val inset = glowPad + strokePx / 2f

        ringShader?.let { shader ->
            ringMatrix.setRotate(angleDeg, w / 2f, h / 2f)
            shader.setLocalMatrix(ringMatrix)
        }

        val pulse = 0.5f + 0.5f * sin(pulsePhase)
        glowPaint.alpha = (38 + 34 * pulse).toInt()

        boundsRect.set(inset, inset, w - inset, h - inset)
        val radius = if (isCircle) min(boundsRect.width(), boundsRect.height()) / 2f else dp(cornerRadiusDp)

        if (isCircle) {
            val cx = w / 2f
            val cy = h / 2f
            canvas.drawCircle(cx, cy, radius, glowPaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)
            if (showWhiteInnerRim) {
                canvas.drawCircle(cx, cy, (radius - strokePx * 0.55f).coerceAtLeast(1f), whiteRimPaint)
            }
        } else {
            canvas.drawRoundRect(boundsRect, radius, radius, glowPaint)
            canvas.drawRoundRect(boundsRect, radius, radius, ringPaint)
            if (showWhiteInnerRim) {
                val rimInset = inset + strokePx * 0.52f
                innerRect.set(rimInset, rimInset, w - rimInset, h - rimInset)
                val rimRadius = (radius - strokePx * 0.45f).coerceAtLeast(2f)
                canvas.drawRoundRect(innerRect, rimRadius, rimRadius, whiteRimPaint)
            }
        }
    }
}
