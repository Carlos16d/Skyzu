package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import org.stratoemu.strato.utils.ProfileManager

/**
 * In-game performance HUD overlay supporting:
 * - Simples (FPS)
 * - Básico (FPS, GPU%, CPU%, RAM)
 * - Completo (Básico + Temp Bateria, GPU ms, CPU ms, Resolução, Gráfico de Estabilidade)
 * - Personalizado (Individual toggles)
 */
class InGameHudView @JvmOverloads constructor(
    context : Context,
    attrs : AttributeSet? = null
) : View(context, attrs) {

    var fps : Int = 0
    var gpuPct : Int = 0
    var cpuPct : Int = 0
    var ramMb : Long = 0
    var batteryTempC : Float = 0f
    var gpuMs : Float = 0f
    var cpuMs : Float = 0f
    var resolutionLabel : String = "720p"

    private val fpsHistory = ArrayDeque<Float>(48)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(188, 14, 16, 22)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 77, 195, 255)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.1f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = resources.displayMetrics.scaledDensity * 11.5f
        isFakeBoldText = true
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B8C0CC")
        textSize = resources.displayMetrics.scaledDensity * 10.5f
    }
    private val graphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.8f
    }
    private val graphPath = Path()
    private val bgRect = RectF()

    fun pushFpsSample(newFps : Int) {
        fps = newFps
        if (fpsHistory.size >= 40) fpsHistory.removeFirst()
        fpsHistory.addLast(newFps.toFloat().coerceIn(0f, 120f))
        invalidate()
    }

    private fun buildActiveFlags() : HudFlags {
        val preset = ProfileManager.getHudPreset(context)
        return when (preset) {
            ProfileManager.HUD_OFF -> HudFlags()
            ProfileManager.HUD_SIMPLE -> HudFlags(showFps = true)
            ProfileManager.HUD_BASIC -> HudFlags(showFps = true, showGpuPct = true, showCpuPct = true, showRam = true)
            ProfileManager.HUD_COMPLETE -> HudFlags(
                showFps = true, showGpuPct = true, showCpuPct = true, showRam = true,
                showBatTemp = true, showGpuMs = true, showCpuMs = true, showRes = true, showGraph = true
            )
            else -> HudFlags(
                showFps = ProfileManager.getHudMetricEnabled(context, "fps", true),
                showGpuPct = ProfileManager.getHudMetricEnabled(context, "gpu_pct", true),
                showCpuPct = ProfileManager.getHudMetricEnabled(context, "cpu_pct", true),
                showRam = ProfileManager.getHudMetricEnabled(context, "ram", true),
                showBatTemp = ProfileManager.getHudMetricEnabled(context, "bat_temp", false),
                showGpuMs = ProfileManager.getHudMetricEnabled(context, "gpu_ms", false),
                showCpuMs = ProfileManager.getHudMetricEnabled(context, "cpu_ms", false),
                showRes = ProfileManager.getHudMetricEnabled(context, "res", false),
                showGraph = ProfileManager.getHudMetricEnabled(context, "graph", false)
            )
        }
    }

    private data class HudFlags(
        val showFps : Boolean = false,
        val showGpuPct : Boolean = false,
        val showCpuPct : Boolean = false,
        val showRam : Boolean = false,
        val showBatTemp : Boolean = false,
        val showGpuMs : Boolean = false,
        val showCpuMs : Boolean = false,
        val showRes : Boolean = false,
        val showGraph : Boolean = false
    ) {
        val any : Boolean
            get() = showFps || showGpuPct || showCpuPct || showRam || showBatTemp || showGpuMs || showCpuMs || showRes || showGraph
    }

    override fun onMeasure(widthMeasureSpec : Int, heightMeasureSpec : Int) {
        val d = resources.displayMetrics.density
        val flags = buildActiveFlags()
        if (!flags.any) {
            setMeasuredDimension(0, 0)
            return
        }
        val lines = mutableListOf<String>()
        buildLines(flags, lines)
        val w = (if (flags.showGraph) 225f else 190f) * d
        val h = (14f + lines.size * 16f + (if (flags.showGraph) 36f else 0f)) * d
        setMeasuredDimension(w.toInt(), h.toInt())
    }

    private fun buildLines(f : HudFlags, out : MutableList<String>) {
        val row1 = mutableListOf<String>()
        if (f.showFps) row1.add("$fps FPS")
        if (f.showRes) row1.add(resolutionLabel)
        if (row1.isNotEmpty()) out.add(row1.joinToString("  •  "))

        val row2 = mutableListOf<String>()
        if (f.showGpuPct) row2.add("GPU $gpuPct%")
        if (f.showCpuPct) row2.add("CPU $cpuPct%")
        if (f.showRam) row2.add("RAM ${ramMb}MB")
        if (row2.isNotEmpty()) out.add(row2.joinToString("  "))

        val row3 = mutableListOf<String>()
        if (f.showGpuMs) row3.add(String.format("GPU %.1fms", gpuMs))
        if (f.showCpuMs) row3.add(String.format("CPU %.1fms", cpuMs))
        if (f.showBatTemp) row3.add(String.format("Bat %.1f°C", batteryTempC))
        if (row3.isNotEmpty()) out.add(row3.joinToString("  "))
    }

    override fun onDraw(canvas : Canvas) {
        super.onDraw(canvas)
        val flags = buildActiveFlags()
        if (!flags.any) return

        val d = resources.displayMetrics.density
        val lines = mutableListOf<String>()
        buildLines(flags, lines)

        bgRect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(bgRect, 10f * d, 10f * d, bgPaint)
        canvas.drawRoundRect(bgRect, 10f * d, 10f * d, borderPaint)

        var y = 17f * d
        lines.forEachIndexed { idx, line ->
            val p = if (idx == 0) textPaint else subTextPaint
            canvas.drawText(line, 10f * d, y, p)
            y += 16f * d
        }

        if (flags.showGraph && fpsHistory.size >= 2) {
            val gLeft = 10f * d
            val gRight = width - 10f * d
            val gTop = y - 2f * d
            val gBottom = height - 8f * d
            val gHeight = (gBottom - gTop).coerceAtLeast(10f * d)
            val maxFps = 65f

            graphPath.reset()
            fpsHistory.forEachIndexed { i, sample ->
                val x = gLeft + (gRight - gLeft) * (i.toFloat() / (fpsHistory.size - 1).coerceAtLeast(1))
                val norm = (sample / maxFps).coerceIn(0f, 1f)
                val py = gBottom - norm * gHeight
                if (i == 0) graphPath.moveTo(x, py) else graphPath.lineTo(x, py)
            }
            graphPaint.color = if (fps >= 50) Color.parseColor("#22C55E") else if (fps >= 28) Color.parseColor("#FACC15") else Color.parseColor("#EF4444")
            canvas.drawPath(graphPath, graphPaint)
        }
    }
}
