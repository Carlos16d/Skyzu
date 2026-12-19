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
 * Anel luminoso oficial do Nintendo Switch 2 (ciano elétrico -> azul celeste -> branco interno),
 * renderizado por hardware em Canvas com SweepGradient rotativo e pulso suave.
 * Suporta tanto cartões/botões arredondados quanto círculos (dock e avatar).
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

    var cornerRadiusDp: Float = 16f
        set(value) {
            field = value
            invalidate()
        }

    var strokeWidthDp: Float = 3.2f
        set(value) {
            field = value
            ringPaint.strokeWidth = dp(value)
            glowPaint.strokeWidth = dp(value + 3.4f)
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
        Color.parseColor("#45E4FF"),
        Color.parseColor("#0099FF"),
        Color.parseColor("#006BFF"),
        Color.parseColor("#2CD9FF"),
        Color.parseColor("#B4F5FF"),
        Color.parseColor("#45E4FF")
    )

    private val ringMatrix = Matrix()
    private var ringShader: SweepGradient? = null

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(6.6f)
        color = Color.parseColor("#5500C2FF")
    }

    private val whiteRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        color = Color.parseColor("#F5FFFFFF")
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.2f)
    }

    private val boundsRect = RectF()
    private val innerRect = RectF()

    private var angleDeg: Float = 0f
    private var pulsePhase: Float = 0f
    private var animator: ValueAnimator? = null

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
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
                    duration = 2500L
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
        val glowPad = dp(3.5f)
        val inset = glowPad + strokePx / 2f

        ringShader?.let { shader ->
            ringMatrix.setRotate(angleDeg, w / 2f, h / 2f)
            shader.setLocalMatrix(ringMatrix)
        }

        val pulse = 0.5f + 0.5f * sin(pulsePhase)
        glowPaint.alpha = (78 + 75 * pulse).toInt()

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
