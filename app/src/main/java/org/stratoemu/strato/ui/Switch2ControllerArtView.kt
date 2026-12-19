package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Ilustração vetorial nativa (Canvas) fiel aos SVGs do Switch 2:
 * - Mode.PRO_2: Pro Controle 2 (halos ciano/coral, GL/GR traseiros, C, Captura, HOME, D-Pad cruz)
 * - Mode.JOYCON_L: Joy-Con 2 (E) (trilho magnético ciano, SL/SR, L3, D-Pad, Captura, GL)
 * - Mode.JOYCON_R: Joy-Con 2 (D) (trilho magnético coral, SL/SR, ABXY, R3, HOME, C, GR)
 * - Mode.HANDHELD: Console Switch 2 portátil completo (para card de bateria)
 * - Mode.MINI_PRO / MINI_L / MINI_R: ícone compacto no canto inferior esquerdo da HOME
 */
class Switch2ControllerArtView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mode {
        PRO_2, JOYCON_L, JOYCON_R, HANDHELD, MINI_PRO, MINI_L, MINI_R
    }

    var mode: Mode = Mode.PRO_2
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var highlightedButton: String? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    private fun hi(vararg names: String): Int? =
        if (highlightedButton != null && names.contains(highlightedButton)) Color.parseColor("#28DBFF") else null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        when (mode) {
            Mode.PRO_2 -> drawScaled(canvas, w, h, 112f, 80f) { drawPro2(canvas) }
            Mode.JOYCON_L -> drawScaled(canvas, w, h, 56f, 88f) { drawJoyConL(canvas) }
            Mode.JOYCON_R -> drawScaled(canvas, w, h, 56f, 88f) { drawJoyConR(canvas) }
            Mode.HANDHELD -> drawScaled(canvas, w, h, 184f, 76f) { drawHandheld(canvas) }
            Mode.MINI_PRO -> drawScaled(canvas, w, h, 64f, 48f) { drawMiniPro(canvas) }
            Mode.MINI_L -> drawScaled(canvas, w, h, 28f, 54f) { drawMiniL(canvas) }
            Mode.MINI_R -> drawScaled(canvas, w, h, 28f, 54f) { drawMiniR(canvas) }
        }
    }

    private fun drawScaled(canvas: Canvas, w: Float, h: Float, vw: Float, vh: Float, block: () -> Unit) {
        val scale = minOf(w / vw, h / vh)
        canvas.save()
        canvas.translate((w - vw * scale) / 2f, (h - vh * scale) / 2f)
        canvas.scale(scale, scale)
        block()
        canvas.restore()
    }

    private fun rr(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int) {
        fill.color = color
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, rad, rad, fill)
    }

    private fun drawPro2(canvas: Canvas) {
        val bodyDark = Color.parseColor("#232732")
        val bodyBorder = Color.parseColor("#3B4252")
        val matteBar = Color.parseColor("#181B22")
        val stickWell = Color.parseColor("#14161D")
        val shoulderGray = Color.parseColor("#4B5563")
        val cyan = Color.parseColor("#1CC8FF")
        val coral = Color.parseColor("#FF5A5F")
        val softGray = Color.parseColor("#9CA3AF")
        val whiteBtn = Color.parseColor("#E5E7EB")

        // L / ZL e R / ZR
        fill.color = hi("ZL", "L") ?: shoulderGray
        path.reset()
        path.moveTo(18f, 12f); path.cubicTo(20f, 8f, 26f, 6f, 36f, 6f); path.lineTo(40f, 6f); path.lineTo(40f, 13f); path.lineTo(16f, 13f); path.close()
        canvas.drawPath(path, fill)

        fill.color = hi("ZR", "R") ?: shoulderGray
        path.reset()
        path.moveTo(94f, 12f); path.cubicTo(92f, 8f, 86f, 6f, 76f, 6f); path.lineTo(72f, 6f); path.lineTo(72f, 13f); path.lineTo(96f, 13f); path.close()
        canvas.drawPath(path, fill)

        // Corpo ergonômico Pro Controle 2
        path.reset()
        path.moveTo(22f, 13f); path.lineTo(90f, 13f)
        path.cubicTo(99f, 13f, 106f, 25f, 106f, 41f)
        path.cubicTo(106f, 55f, 100f, 64f, 92f, 64f)
        path.cubicTo(85f, 64f, 81f, 57f, 76f, 50f)
        path.lineTo(36f, 50f)
        path.cubicTo(31f, 57f, 27f, 64f, 20f, 64f)
        path.cubicTo(12f, 64f, 6f, 55f, 6f, 41f)
        path.cubicTo(6f, 25f, 13f, 13f, 22f, 13f); path.close()
        fill.color = bodyDark
        canvas.drawPath(path, fill)
        stroke.color = bodyBorder; stroke.strokeWidth = 1.5f
        canvas.drawPath(path, stroke)

        // Barra superior fosca + / -
        rr(canvas, 38f, 13f, 74f, 26f, 4f, matteBar)
        rr(canvas, 41f, 18f, 47f, 20.3f, 1.1f, hi("-") ?: softGray)
        stroke.color = hi("+") ?: Color.parseColor("#D1D5DB"); stroke.strokeWidth = 2f
        canvas.drawLine(68f, 16f, 68f, 21f, stroke)
        canvas.drawLine(65.5f, 18.5f, 70.5f, 18.5f, stroke)

        // Captura, HOME, C
        rr(canvas, 44f, 30f, 49.5f, 35.5f, 1.2f, hi("Captura") ?: softGray)
        fill.color = hi("HOME") ?: softGray
        canvas.drawCircle(56f, 32.8f, 3f, fill)
        rr(canvas, 63f, 30f, 69f, 35.5f, 1.5f, hi("C") ?: Color.parseColor("#38BDF8"))

        // Analógico E (halo ciano)
        fill.color = stickWell; canvas.drawCircle(28f, 27f, 7.4f, fill)
        stroke.color = hi("L3") ?: cyan; stroke.strokeWidth = if (hi("L3") != null) 2.6f else 1.8f
        canvas.drawCircle(28f, 27f, 7.4f, stroke)

        // D-Pad em cruz
        fill.color = hi("▲", "▼", "◀", "▶") ?: softGray
        rr(canvas, 39f, 36f, 43f, 50f, 1.1f, fill.color)
        rr(canvas, 34f, 41f, 48f, 45f, 1.1f, fill.color)

        // ABXY
        fill.color = hi("X") ?: whiteBtn; canvas.drawCircle(84f, 21f, 2.9f, fill)
        fill.color = hi("Y") ?: whiteBtn; canvas.drawCircle(77f, 27f, 2.9f, fill)
        fill.color = hi("A") ?: whiteBtn; canvas.drawCircle(91f, 27f, 2.9f, fill)
        fill.color = hi("B") ?: whiteBtn; canvas.drawCircle(84f, 33f, 2.9f, fill)

        // Analógico D (halo coral)
        fill.color = stickWell; canvas.drawCircle(69f, 42f, 7.4f, fill)
        stroke.color = hi("R3") ?: coral; stroke.strokeWidth = if (hi("R3") != null) 2.6f else 1.8f
        canvas.drawCircle(69f, 42f, 7.4f, stroke)

        // Paddles traseiros GL / GR
        rr(canvas, 20f, 55f, 29f, 59f, 2f, hi("GL") ?: Color.parseColor("#6B7280"))
        rr(canvas, 83f, 55f, 92f, 59f, 2f, hi("GR") ?: Color.parseColor("#6B7280"))
    }

    private fun drawJoyConL(canvas: Canvas) {
        rr(canvas, 13f, 3f, 40f, 12f, 4f, hi("ZL", "L") ?: Color.parseColor("#4B5563"))
        rr(canvas, 8f, 9f, 42f, 81f, 14f, Color.parseColor("#232732"))
        stroke.color = Color.parseColor("#3B4252"); stroke.strokeWidth = 1.4f
        rect.set(8f, 9f, 42f, 81f); canvas.drawRoundRect(rect, 14f, 14f, stroke)
        // Trilho magnético ciano + SL/SR
        rr(canvas, 39f, 16f, 43f, 74f, 2f, Color.parseColor("#1CC8FF"))
        rr(canvas, 42f, 24f, 45.5f, 37f, 1.5f, hi("SL (E)") ?: Color.parseColor("#6EE7FF"))
        rr(canvas, 42f, 48f, 45.5f, 61f, 1.5f, hi("SR (E)") ?: Color.parseColor("#6EE7FF"))
        // Botão -
        rr(canvas, 29f, 16f, 35.5f, 18.4f, 1.2f, hi("-") ?: Color.parseColor("#9CA3AF"))
        // Stick E
        fill.color = Color.parseColor("#14161D"); canvas.drawCircle(23f, 30f, 7.2f, fill)
        stroke.color = hi("L3") ?: Color.parseColor("#1CC8FF"); stroke.strokeWidth = 1.8f
        canvas.drawCircle(23f, 30f, 7.2f, stroke)
        // D-Pad
        val dCol = Color.parseColor("#D1D5DB")
        fill.color = hi("▲") ?: dCol; canvas.drawCircle(23f, 46.5f, 2.6f, fill)
        fill.color = hi("◀") ?: dCol; canvas.drawCircle(16.5f, 52.5f, 2.6f, fill)
        fill.color = hi("▶") ?: dCol; canvas.drawCircle(29.5f, 52.5f, 2.6f, fill)
        fill.color = hi("▼") ?: dCol; canvas.drawCircle(23f, 58.5f, 2.6f, fill)
        // Captura & GL
        rr(canvas, 26.5f, 65.5f, 33.5f, 72.5f, 1.5f, hi("Captura") ?: Color.parseColor("#9CA3AF"))
        rr(canvas, 5.5f, 42f, 8.5f, 56f, 1.5f, hi("GL") ?: Color.parseColor("#4B5563"))
    }

    private fun drawJoyConR(canvas: Canvas) {
        rr(canvas, 16f, 3f, 43f, 12f, 4f, hi("ZR", "R") ?: Color.parseColor("#4B5563"))
        rr(canvas, 14f, 9f, 48f, 81f, 14f, Color.parseColor("#232732"))
        stroke.color = Color.parseColor("#3B4252"); stroke.strokeWidth = 1.4f
        rect.set(14f, 9f, 48f, 81f); canvas.drawRoundRect(rect, 14f, 14f, stroke)
        // Trilho magnético coral + SL/SR
        rr(canvas, 13f, 16f, 17f, 74f, 2f, Color.parseColor("#FF5A5F"))
        rr(canvas, 10.5f, 24f, 14f, 37f, 1.5f, hi("SL (D)") ?: Color.parseColor("#FF9B9E"))
        rr(canvas, 10.5f, 48f, 14f, 61f, 1.5f, hi("SR (D)") ?: Color.parseColor("#FF9B9E"))
        // Botão +
        stroke.color = hi("+") ?: Color.parseColor("#D1D5DB"); stroke.strokeWidth = 2.2f
        canvas.drawLine(22.5f, 15f, 22.5f, 20f, stroke)
        canvas.drawLine(20f, 17.5f, 25f, 17.5f, stroke)
        // ABXY
        val whiteBtn = Color.parseColor("#E5E7EB")
        fill.color = hi("X") ?: whiteBtn; canvas.drawCircle(32f, 24f, 2.7f, fill)
        fill.color = hi("Y") ?: whiteBtn; canvas.drawCircle(25.5f, 30f, 2.7f, fill)
        fill.color = hi("A") ?: whiteBtn; canvas.drawCircle(38.5f, 30f, 2.7f, fill)
        fill.color = hi("B") ?: whiteBtn; canvas.drawCircle(32f, 36f, 2.7f, fill)
        // Stick D
        fill.color = Color.parseColor("#14161D"); canvas.drawCircle(32f, 52f, 7.2f, fill)
        stroke.color = hi("R3") ?: Color.parseColor("#FF5A5F"); stroke.strokeWidth = 1.8f
        canvas.drawCircle(32f, 52f, 7.2f, stroke)
        // HOME, C, GR
        fill.color = hi("HOME") ?: Color.parseColor("#9CA3AF"); canvas.drawCircle(25f, 66f, 3.4f, fill)
        rr(canvas, 22f, 72.5f, 28.5f, 77f, 1.5f, hi("C") ?: Color.parseColor("#38BDF8"))
        rr(canvas, 47.5f, 42f, 50.5f, 56f, 1.5f, hi("GR") ?: Color.parseColor("#4B5563"))
    }

    private fun drawHandheld(canvas: Canvas) {
        rr(canvas, 8f, 8f, 34f, 68f, 11f, Color.parseColor("#262933"))
        rr(canvas, 32.5f, 12f, 35.5f, 64f, 1.5f, Color.parseColor("#1CC8FF"))
        fill.color = Color.parseColor("#14161D"); canvas.drawCircle(20.5f, 24.5f, 5.5f, fill)
        stroke.color = Color.parseColor("#1CC8FF"); stroke.strokeWidth = 1.3f; canvas.drawCircle(20.5f, 24.5f, 4.2f, stroke)
        fill.color = Color.parseColor("#9CA3AF")
        canvas.drawCircle(20.5f, 40f, 1.9f, fill); canvas.drawCircle(15.8f, 44.2f, 1.9f, fill)
        canvas.drawCircle(25.2f, 44.2f, 1.9f, fill); canvas.drawCircle(20.5f, 48.5f, 1.9f, fill)

        rr(canvas, 37f, 7f, 147f, 69f, 5.5f, Color.parseColor("#171920"))
        rr(canvas, 42f, 11.5f, 142f, 64.5f, 3f, Color.parseColor("#292D38"))
        rr(canvas, 46f, 15f, 76f, 18.5f, 1.75f, Color.argb(140, 40, 219, 255))

        rr(canvas, 150f, 8f, 176f, 68f, 11f, Color.parseColor("#262933"))
        rr(canvas, 148.5f, 12f, 151.5f, 64f, 1.5f, Color.parseColor("#FF5A5F"))
        fill.color = Color.parseColor("#14161D"); canvas.drawCircle(163.5f, 43f, 5.5f, fill)
        stroke.color = Color.parseColor("#FF5A5F"); stroke.strokeWidth = 1.3f; canvas.drawCircle(163.5f, 43f, 4.2f, stroke)
        fill.color = Color.parseColor("#9CA3AF")
        canvas.drawCircle(163.5f, 20.5f, 1.9f, fill); canvas.drawCircle(158.8f, 24.8f, 1.9f, fill)
        canvas.drawCircle(168.2f, 24.8f, 1.9f, fill); canvas.drawCircle(163.5f, 29f, 1.9f, fill)
    }

    private fun drawMiniPro(canvas: Canvas) {
        path.reset()
        path.moveTo(14f, 10f); path.lineTo(50f, 10f)
        path.cubicTo(56f, 10f, 60f, 18f, 60f, 28f)
        path.cubicTo(60f, 36f, 56f, 40f, 51f, 40f)
        path.cubicTo(47f, 40f, 45f, 36f, 42f, 32f)
        path.lineTo(22f, 32f)
        path.cubicTo(19f, 36f, 17f, 40f, 13f, 40f)
        path.cubicTo(8f, 40f, 4f, 36f, 4f, 28f)
        path.cubicTo(4f, 18f, 8f, 10f, 14f, 10f); path.close()
        fill.color = Color.parseColor("#23252B"); canvas.drawPath(path, fill)
        fill.color = Color.parseColor("#141519")
        canvas.drawCircle(20f, 20f, 3.5f, fill); canvas.drawCircle(44f, 20f, 3.5f, fill)
        stroke.color = Color.parseColor("#1CC8FF"); stroke.strokeWidth = 1.6f; canvas.drawCircle(20f, 20f, 3.5f, stroke)
        stroke.color = Color.parseColor("#FF5A5F"); stroke.strokeWidth = 1.6f; canvas.drawCircle(44f, 20f, 3.5f, stroke)
    }

    private fun drawMiniL(canvas: Canvas) {
        rr(canvas, 3f, 3f, 25f, 51f, 9f, Color.parseColor("#23252B"))
        rr(canvas, 22f, 8f, 24.5f, 46f, 1.2f, Color.parseColor("#1CC8FF"))
        fill.color = Color.parseColor("#141519"); canvas.drawCircle(13.5f, 18f, 4.2f, fill)
        stroke.color = Color.parseColor("#1CC8FF"); stroke.strokeWidth = 1.6f; canvas.drawCircle(13.5f, 18f, 4.2f, stroke)
    }

    private fun drawMiniR(canvas: Canvas) {
        rr(canvas, 3f, 3f, 25f, 51f, 9f, Color.parseColor("#23252B"))
        rr(canvas, 3.5f, 8f, 6f, 46f, 1.2f, Color.parseColor("#FF5A5F"))
        fill.color = Color.parseColor("#141519"); canvas.drawCircle(14.5f, 34f, 4.2f, fill)
        stroke.color = Color.parseColor("#FF5A5F"); stroke.strokeWidth = 1.6f; canvas.drawCircle(14.5f, 34f, 4.2f, stroke)
    }
}
