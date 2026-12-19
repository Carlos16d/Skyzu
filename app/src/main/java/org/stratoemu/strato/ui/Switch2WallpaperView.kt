package org.stratoemu.strato.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import org.stratoemu.strato.utils.ProfileManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * Papel de parede nativo do Skyzu Switch 2 com suporte a presets (Padrão, Ondas, Aurora, Neon, Grade),
 * imagem da galeria e animação dinâmica suave.
 */
class Switch2WallpaperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var preset: String = "none"
    private var dynamicEnabled: Boolean = false
    private var customBitmap: Bitmap? = null
    private var phase: Float = 0f
    private var animator: ValueAnimator? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.resources.displayMetrics.density * 1.1f
    }
    private val wavePath = Path()
    private val dstRect = RectF()

    fun refreshFromPrefs() {
        preset = ProfileManager.getWallpaperPreset(context)
        dynamicEnabled = ProfileManager.isDynamicWallpaper(context)
        customBitmap = if (preset == "custom") ProfileManager.loadCustomWallpaper(context) else null
        syncAnimator()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshFromPrefs()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun syncAnimator() {
        val shouldAnimate = isAttachedToWindow && dynamicEnabled && preset != "none" && preset != "custom"
        if (shouldAnimate) {
            if (animator == null) {
                animator = ValueAnimator.ofFloat(0f, (PI * 2.0).toFloat()).apply {
                    duration = 9000L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        phase = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            animator?.cancel()
            animator = null
            phase = 0f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || preset == "none") return

        if (preset == "custom") {
            customBitmap?.let { bmp ->
                val bmpRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                val viewRatio = w / h
                if (bmpRatio > viewRatio) {
                    val scaledW = h * bmpRatio
                    dstRect.set((w - scaledW) / 2f, 0f, (w + scaledW) / 2f, h)
                } else {
                    val scaledH = w / bmpRatio
                    dstRect.set(0f, (h - scaledH) / 2f, w, (h + scaledH) / 2f)
                }
                canvas.drawBitmap(bmp, null, dstRect, paint)
                paint.shader = null
                paint.color = Color.argb(55, 0, 0, 0)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            return
        }

        val shift = sin(phase)
        when (preset) {
            "waves" -> {
                for (layer in 0..2) {
                    wavePath.reset()
                    val baseY = h * (0.58f + layer * 0.14f)
                    wavePath.moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 24f) {
                        val y = baseY + sin((x / w) * 5.2f + phase + layer * 1.1f).toFloat() * (18f + layer * 6f)
                        wavePath.lineTo(x, y)
                        x += 24f
                    }
                    wavePath.lineTo(w, h)
                    wavePath.close()
                    paint.shader = LinearGradient(
                        0f, baseY - 24f, w, h,
                        Color.argb(38 + layer * 14, 0, 174, 255),
                        Color.argb(12, 10, 102, 224),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawPath(wavePath, paint)
                }
                paint.shader = null
            }
            "aurora" -> {
                val c1x = w * (0.28f + 0.12f * shift)
                val c1y = h * (0.24f - 0.06f * shift)
                paint.shader = RadialGradient(c1x, c1y, w * 0.48f, Color.argb(72, 69, 228, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)

                val c2x = w * (0.76f - 0.10f * shift)
                val c2y = h * (0.72f + 0.06f * shift)
                paint.shader = RadialGradient(c2x, c2y, w * 0.44f, Color.argb(66, 0, 118, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            "neon" -> {
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        Color.argb(38, 69, 228, 255),
                        Color.argb(26, 0, 107, 255),
                        Color.argb(34, 180, 74, 255)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            "grid" -> {
                val step = (34f * resources.displayMetrics.density)
                val offset = (phase / (PI.toFloat() * 2f)) * step
                linePaint.color = Color.argb(26, 71, 196, 255)
                var x = -step + offset
                while (x <= w) {
                    canvas.drawLine(x, 0f, x, h, linePaint)
                    x += step
                }
                var y = -step + offset
                while (y <= h) {
                    canvas.drawLine(0f, y, w, y, linePaint)
                    y += step
                }
            }
        }
    }
}
