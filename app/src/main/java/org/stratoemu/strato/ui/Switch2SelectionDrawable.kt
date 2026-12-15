/*
 * SPDX-License-Identifier: MPL-2.0
 */

package org.stratoemu.strato.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Animated Nintendo Switch 2 soft iridescent selection border drawable.
 */
class Switch2SelectionDrawable(
    private val cornerRadiusPx : Float,
    private val strokeWidthPx : Float,
    private val isCircle : Boolean = false,
    private val fillColor : Int = Color.TRANSPARENT,
    private val animated : Boolean = true
) : Drawable() {

    private val switch2Colors = intArrayOf(
        Color.parseColor("#34D2FF"), // Soft Cyan
        Color.parseColor("#7CA8FF"), // Periwinkle Blue
        Color.parseColor("#E6A4FF"), // Soft Lavender
        Color.parseColor("#FFB3DF"), // Pastel Pink
        Color.parseColor("#55D8FF"), // Sky Cyan
        Color.parseColor("#34D2FF")
    )

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }

    private val rectF = RectF()
    private val shaderMatrix = Matrix()
    private var shader : SweepGradient? = null
    private var angle = 0f

    private var animator : ValueAnimator? = null

    init {
        if (animated) startAnimation()
    }

    fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                angle = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun setVisible(visible : Boolean, restart : Boolean) : Boolean {
        val changed = super.setVisible(visible, restart)
        if (visible && animated) startAnimation() else stopAnimation()
        return changed
    }

    override fun onBoundsChange(bounds : Rect) {
        super.onBoundsChange(bounds)
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        shader = SweepGradient(cx, cy, switch2Colors, null)
        strokePaint.shader = shader
    }

    override fun draw(canvas : Canvas) {
        val b = bounds
        if (b.isEmpty) return

        val halfStroke = strokeWidthPx / 2f
        rectF.set(
            b.left + halfStroke,
            b.top + halfStroke,
            b.right - halfStroke,
            b.bottom - halfStroke
        )

        shader?.let { s ->
            shaderMatrix.setRotate(angle, b.exactCenterX(), b.exactCenterY())
            s.setLocalMatrix(shaderMatrix)
        }

        if (isCircle) {
            val radius = (minOf(rectF.width(), rectF.height()) / 2f).coerceAtLeast(1f)
            if (fillColor != Color.TRANSPARENT) {
                canvas.drawCircle(rectF.centerX(), rectF.centerY(), radius, fillPaint)
            }
            canvas.drawCircle(rectF.centerX(), rectF.centerY(), radius, strokePaint)
        } else {
            if (fillColor != Color.TRANSPARENT) {
                canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, fillPaint)
            }
            canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, strokePaint)
        }
    }

    override fun setAlpha(alpha : Int) {
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter : ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() : Int = PixelFormat.TRANSLUCENT

    companion object {
        fun applyToView(
            view : View,
            focused : Boolean,
            cornerRadiusDp : Float = 14f,
            strokeWidthDp : Float = 3f,
            isCircle : Boolean = false,
            fillColor : Int = Color.TRANSPARENT
        ) {
            val prev = view.background
            if (prev is Switch2SelectionDrawable) prev.stopAnimation()
            if (focused) {
                val density = view.resources.displayMetrics.density
                view.background = Switch2SelectionDrawable(
                    cornerRadiusPx = cornerRadiusDp * density,
                    strokeWidthPx = strokeWidthDp * density,
                    isCircle = isCircle,
                    fillColor = fillColor,
                    animated = true
                )
            } else {
                view.background = null
            }
        }
        fun attachTo(
            view : View,
            cornerRadiusDp : Float = 14f,
            strokeWidthDp : Float = 3f,
            isCircle : Boolean = false,
            fillColor : Int = Color.TRANSPARENT
        ) {
            applyToView(view, true, cornerRadiusDp, strokeWidthDp, isCircle, fillColor)
        }

        fun clearFrom(view : View, fallback : Drawable? = null) {
            val prev = view.background
            if (prev is Switch2SelectionDrawable) prev.stopAnimation()
            view.background = fallback
        }
    }
}
