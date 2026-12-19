package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.stratoemu.strato.utils.ConsoleSoundManager

/**
 * Teclado virtual nativo estilo Nintendo Switch 2:
 * - Fundo translúcido deixando o HOME visível atrás
 * - Teclas compactas/maiores e navegação 100% por controle (D-Pad, A, B, X, Y, L, R, Start)
 * - Caps Lock persistente (mantém maiúsculas até desativar)
 * - Cursor movível com L / R ou botões ◀ / ▶
 */
object ConsoleKeyboardDialog {

    private val lowerRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "-"),
        listOf("CAPS", "z", "x", "c", "v", "b", "n", "m", "◀", "▶"),
        listOf("Espaço", "Apagar", "OK")
    )

    private fun resolveColor(context: Context, attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
    }

    fun show(
        context: Context,
        initialText: String,
        prompt: String = "Digitar texto",
        onConfirm: (String) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()

        val bgSurface = resolveColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#20222A"))
        val bgKey = resolveColor(context, com.google.android.material.R.attr.colorSurfaceVariant, Color.parseColor("#2E313D"))
        val onBg = resolveColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accent = resolveColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#47C4FF"))
        val isLight = Color.luminance(bgSurface) > 0.55f

        var text = initialText
        var cursor = initialText.length
        var capsLock = false
        var curRow = 1
        var curCol = 0

        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.argb(if (isLight) 110 else 140, 0, 0, 0)))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(w, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                w.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            val ctrl = WindowInsetsControllerCompat(w, w.decorView)
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val outer = FrameLayout(context).apply {
            setOnClickListener {
                ConsoleSoundManager.playBack()
                dialog.dismiss()
            }
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(px(16f), px(12f), px(16f), px(12f))
            background = GradientDrawable().apply {
                setColor(Color.argb(if (isLight) 232 else 235, Color.red(bgSurface), Color.green(bgSurface), Color.blue(bgSurface)))
                cornerRadius = px(20f).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(
                px(620f).coerceAtMost((context.resources.displayMetrics.widthPixels * 0.88f).toInt()),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = px(12f)
            }
        }

        val titleView = TextView(context).apply {
            text = prompt
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            alpha = 0.82f
            setPadding(px(4f), 0, px(4f), px(6f))
        }
        panel.addView(titleView)

        val preview = TextView(context).apply {
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            setPadding(px(14f), px(9f), px(14f), px(9f))
            background = GradientDrawable().apply {
                setColor(Color.argb(if (isLight) 255 else 255, Color.red(bgKey), Color.green(bgKey), Color.blue(bgKey)))
                cornerRadius = px(12f).toFloat()
                setStroke(px(1.5f), Color.argb(90, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
        }
        panel.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = px(10f)
        })

        val keyViews = mutableListOf<List<TextView>>()
        val keyRings = mutableListOf<List<Switch2FocusRingView>>()

        fun displayLabel(raw: String): String = when (raw) {
            "CAPS" -> if (capsLock) "CAPS ●" else "CAPS"
            else -> if (raw.length == 1 && raw[0].isLetter() && capsLock) raw.uppercase() else raw
        }

        fun updateUi() {
            val safeCursor = cursor.coerceIn(0, text.length)
            cursor = safeCursor
            preview.text = text.substring(0, safeCursor) + "|" + text.substring(safeCursor)
            for (r in lowerRows.indices) {
                for (c in lowerRows[r].indices) {
                    val label = lowerRows[r][c]
                    val tv = keyViews[r][c]
                    val ring = keyRings[r][c]
                    val focused = (r == curRow && c == curCol)
                    tv.text = displayLabel(label)
                    ring.visibility = if (focused) View.VISIBLE else View.INVISIBLE

                    val bgColor = when {
                        label == "OK" -> accent
                        label == "CAPS" && capsLock -> accent
                        else -> bgKey
                    }
                    val fgColor = when {
                        label == "OK" || (label == "CAPS" && capsLock) -> Color.WHITE
                        else -> onBg
                    }
                    tv.setTextColor(fgColor)
                    tv.background = GradientDrawable().apply {
                        setColor(bgColor)
                        cornerRadius = px(10f).toFloat()
                    }
                }
            }
        }

        fun insertChar(ch: String) {
            val out = if (ch.length == 1 && ch[0].isLetter() && capsLock) ch.uppercase() else ch
            text = text.substring(0, cursor) + out + text.substring(cursor)
            cursor += out.length
            ConsoleSoundManager.playMove(pitchMul = 1.05f)
            updateUi()
        }

        fun backspace() {
            if (cursor > 0) {
                text = text.substring(0, cursor - 1) + text.substring(cursor)
                cursor -= 1
                ConsoleSoundManager.playBack()
                updateUi()
            }
        }

        fun pressKey(label: String) {
            when (label) {
                "CAPS" -> {
                    capsLock = !capsLock
                    ConsoleSoundManager.playToggle(capsLock)
                    updateUi()
                }
                "◀" -> {
                    cursor = (cursor - 1).coerceAtLeast(0)
                    ConsoleSoundManager.playMove(pan = -0.35f)
                    updateUi()
                }
                "▶" -> {
                    cursor = (cursor + 1).coerceAtMost(text.length)
                    ConsoleSoundManager.playMove(pan = 0.35f)
                    updateUi()
                }
                "Espaço" -> insertChar(" ")
                "Apagar" -> backspace()
                "OK" -> {
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onConfirm(text)
                }
                else -> insertChar(label)
            }
        }

        lowerRows.forEachIndexed { r, row ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                clipChildren = false
                clipToPadding = false
            }
            val tvRow = mutableListOf<TextView>()
            val ringRow = mutableListOf<Switch2FocusRingView>()
            row.forEachIndexed { c, label ->
                val weight = when (label) {
                    "Espaço" -> 3.0f
                    "Apagar" -> 1.6f
                    "OK" -> 1.8f
                    "CAPS" -> 1.45f
                    else -> 1.0f
                }
                val cell = FrameLayout(context).apply {
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = LinearLayout.LayoutParams(0, px(40f), weight).apply {
                        setMargins(px(2f), px(2f), px(2f), px(2f))
                    }
                }
                val ring = Switch2FocusRingView(context).apply {
                    cornerRadiusDp = 12f
                    strokeWidthDp = 2.6f
                    showWhiteInnerRim = false
                    visibility = View.INVISIBLE
                }
                val tv = TextView(context).apply {
                    text = displayLabel(label)
                    gravity = Gravity.CENTER
                    textSize = if (label.length == 1) 15.5f else 12.5f
                    setTypeface(null, Typeface.BOLD)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ).apply {
                        setMargins(px(3.5f), px(3.5f), px(3.5f), px(3.5f))
                    }
                    setOnClickListener {
                        curRow = r
                        curCol = c
                        pressKey(label)
                    }
                }
                cell.addView(ring)
                cell.addView(tv)
                rowLayout.addView(cell)
                tvRow.add(tv)
                ringRow.add(ring)
            }
            keyViews.add(tvRow)
            keyRings.add(ringRow)
            panel.addView(rowLayout)
        }

        outer.addView(panel)
        dialog.setContentView(outer)

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    curCol = (curCol + 1) % lowerRows[curRow].size
                    ConsoleSoundManager.playMove(pan = 0.2f)
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    curCol = (curCol - 1 + lowerRows[curRow].size) % lowerRows[curRow].size
                    ConsoleSoundManager.playMove(pan = -0.2f)
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    curRow = (curRow + 1) % lowerRows.size
                    curCol = curCol.coerceAtMost(lowerRows[curRow].lastIndex)
                    ConsoleSoundManager.playMove()
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    curRow = (curRow - 1 + lowerRows.size) % lowerRows.size
                    curCol = curCol.coerceAtMost(lowerRows[curRow].lastIndex)
                    ConsoleSoundManager.playMove()
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    cursor = (cursor - 1).coerceAtLeast(0)
                    ConsoleSoundManager.playMove(pan = -0.35f)
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    cursor = (cursor + 1).coerceAtMost(text.length)
                    ConsoleSoundManager.playMove(pan = 0.35f)
                    updateUi()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    backspace()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    insertChar(" ")
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    pressKey(lowerRows[curRow][curCol])
                    true
                }
                KeyEvent.KEYCODE_BUTTON_START -> {
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onConfirm(text)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    true
                }
                else -> false
            }
        }

        updateUi()
        dialog.show()
    }
}
