package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.stratoemu.strato.utils.ConsoleSoundManager

/**
 * Teclado translúcido nativo estilo Nintendo Switch 2 (idêntico ao SwitchKeyboardModal.tsx):
 * - Mostra o HOME desfocado/escurecido por trás
 * - Grade 4x12 exata com ⌫, ◀, ▶, ⇧ (Caps Lock persistente), Espaço e OK
 * - Cursor móvel (◀ / ▶ ou L / R), X apaga, Y espaço, Start confirma, B cancela
 */
object ConsoleKeyboardDialog {

    private val KEY_ROWS = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "-", "⌫"),
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p", "/", "Enter"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", ":", "◀", "▶"),
        listOf("⇧", "z", "x", "c", "v", "b", "n", "m", ",", ".", "Espaço", "OK")
    )

    fun show(
        context: Context,
        initialValue: String,
        prompt: String = "Digitar texto",
        maxLength: Int = 36,
        allowEmpty: Boolean = false,
        onConfirm: (String) -> Unit
    ) {
        val p = Switch2UiKit.palette(context)
        val dialog = Switch2UiKit.createFullscreenDialog(context, translucent = true)
        val textBuf = StringBuilder(initialValue.take(maxLength))
        var cursor = textBuf.length
        var caps = false
        var row = 3
        var col = 11 // Foco inicial no OK

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(if (p.isDark) Color.argb(185, 10, 12, 18) else Color.argb(135, 22, 26, 36))
            setPadding(
                Switch2UiKit.px(context, 18f),
                Switch2UiKit.px(context, 14f),
                Switch2UiKit.px(context, 18f),
                Switch2UiKit.px(context, 12f)
            )
        }

        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                Switch2UiKit.px(context, 16f),
                Switch2UiKit.px(context, 12f),
                Switch2UiKit.px(context, 16f),
                Switch2UiKit.px(context, 10f)
            )
            background = GradientDrawable().apply {
                setColor(if (p.isDark) Color.argb(238, 30, 33, 40) else Color.argb(242, 241, 242, 246))
                cornerRadius = Switch2UiKit.px(context, 18f).toFloat()
                setStroke(Switch2UiKit.px(context, 1f), p.divider)
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        sheet.addView(TextView(context).apply {
            text = prompt
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            setPadding(Switch2UiKit.px(context, 4f), 0, 0, Switch2UiKit.px(context, 6f))
        })

        val display = TextView(context).apply {
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            setPadding(
                Switch2UiKit.px(context, 14f),
                Switch2UiKit.px(context, 10f),
                Switch2UiKit.px(context, 14f),
                Switch2UiKit.px(context, 10f)
            )
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = Switch2UiKit.px(context, 12f).toFloat()
                setStroke(Switch2UiKit.px(context, 2f), p.accent)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Switch2UiKit.px(context, 10f) }
        }
        sheet.addView(display)

        val grid = GridLayout(context).apply {
            columnCount = 12
            rowCount = 4
            clipChildren = false
            clipToPadding = false
        }

        val keyViews = Array(4) { ArrayNull -> ArrayOfNullsHelper.create(12) }
        val keyRings = Array(4) { ArrayOfNullsHelper.createRings(12) }

        fun renderDisplay() {
            val before = textBuf.substring(0, cursor)
            val after = textBuf.substring(cursor)
            display.text = "$before│$after"
        }

        fun submit() {
            val value = textBuf.toString().trim()
            val out = if (allowEmpty) value else value.ifBlank { initialValue.ifBlank { "Jogador 1" } }
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            onConfirm(out)
        }

        fun refreshKeys() {
            for (r in 0..3) {
                for (c in 0..11) {
                    val tv = keyViews[r][c] ?: continue
                    val raw = KEY_ROWS[r][c]
                    tv.text = if (caps && raw.length == 1 && raw[0].isLowerCase()) raw.uppercase() else raw
                    val isOk = raw == "OK"
                    val isShiftOn = raw == "⇧" && caps
                    tv.setTextColor(if (isOk || isShiftOn) Color.WHITE else p.text)
                    tv.background = GradientDrawable().apply {
                        setColor(
                            when {
                                isOk -> p.accent
                                isShiftOn -> p.accent
                                raw in listOf("⌫", "Enter", "◀", "▶", "Espaço") -> p.surface2
                                else -> p.surface
                            }
                        )
                        cornerRadius = Switch2UiKit.px(context, 8f).toFloat()
                    }
                    keyRings[r][c]?.visibility = if (r == row && c == col) View.VISIBLE else View.INVISIBLE
                }
            }
            renderDisplay()
        }

        fun pressKey(raw: String) {
            when (raw) {
                "⌫" -> {
                    if (cursor > 0) {
                        textBuf.deleteCharAt(cursor - 1)
                        cursor--
                        ConsoleSoundManager.playBack()
                    }
                }
                "◀" -> {
                    cursor = (cursor - 1).coerceAtLeast(0)
                    ConsoleSoundManager.playMove(pan = -0.2f)
                }
                "▶" -> {
                    cursor = (cursor + 1).coerceAtMost(textBuf.length)
                    ConsoleSoundManager.playMove(pan = 0.2f)
                }
                "⇧" -> {
                    caps = !caps
                    ConsoleSoundManager.playToggle(caps)
                }
                "Espaço" -> {
                    if (textBuf.length < maxLength) {
                        textBuf.insert(cursor, ' ')
                        cursor++
                        ConsoleSoundManager.playMove()
                    }
                }
                "OK", "Enter" -> {
                    submit()
                    return
                }
                else -> {
                    if (textBuf.length < maxLength) {
                        val ch = if (caps && raw.length == 1 && raw[0].isLowerCase()) raw.uppercase() else raw
                        textBuf.insert(cursor, ch)
                        cursor += ch.length
                        ConsoleSoundManager.playMove(pitchMul = 1.08f)
                    }
                }
            }
            refreshKeys()
        }

        for (r in 0..3) {
            for (c in 0..11) {
                val raw = KEY_ROWS[r][c]
                val wrap = FrameLayout(context).apply {
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = Switch2UiKit.px(context, 38f)
                        columnSpec = GridLayout.spec(c, 1f)
                        rowSpec = GridLayout.spec(r)
                        setMargins(
                            Switch2UiKit.px(context, 2f),
                            Switch2UiKit.px(context, 2f),
                            Switch2UiKit.px(context, 2f),
                            Switch2UiKit.px(context, 2f)
                        )
                    }
                }
                val ring = Switch2FocusRingView(context).apply {
                    cornerRadiusDp = 10f
                    strokeWidthDp = 2.4f
                    visibility = View.INVISIBLE
                }
                val tv = TextView(context).apply {
                    text = raw
                    textSize = if (raw.length > 2) 10.5f else 13f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ).apply { setMargins(Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 2f)) }
                    setOnClickListener {
                        row = r; col = c
                        pressKey(raw)
                    }
                }
                wrap.addView(ring)
                wrap.addView(tv)
                grid.addView(wrap)
                keyViews[r][c] = tv
                keyRings[r][c] = ring
            }
        }
        sheet.addView(grid)

        // Rodapé com badges circulares
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 8f), Switch2UiKit.px(context, 2f), 0)
        }
        footer.addView(Switch2UiKit.makeHintItem(context, "L/R", "Cursor", isShoulder = true))
        footer.addView(Switch2UiKit.makeHintItem(context, "X", "Apagar") { pressKey("⌫") })
        footer.addView(Switch2UiKit.makeHintItem(context, "Y", "Espaço") { pressKey("Espaço") })
        footer.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        footer.addView(Switch2UiKit.makeHintItem(context, "B", "Cancelar") { ConsoleSoundManager.playBack(); dialog.dismiss() })
        footer.addView(Switch2UiKit.makeHintItem(context, "A", "OK") { pressKey(KEY_ROWS[row][col]) })
        sheet.addView(footer)

        backdrop.addView(sheet)
        dialog.setContentView(backdrop)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { col = (col + 1) % 12; ConsoleSoundManager.playMove(0.15f); refreshKeys(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { col = (col - 1 + 12) % 12; ConsoleSoundManager.playMove(-0.15f); refreshKeys(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { row = (row + 1) % 4; ConsoleSoundManager.playMove(); refreshKeys(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { row = (row - 1 + 4) % 4; ConsoleSoundManager.playMove(); refreshKeys(); true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { pressKey("◀"); true }
                KeyEvent.KEYCODE_BUTTON_R1 -> { pressKey("▶"); true }
                KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_DEL -> { pressKey("⌫"); true }
                KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_SPACE -> { pressKey("Espaço"); true }
                KeyEvent.KEYCODE_BUTTON_START -> { submit(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { pressKey(KEY_ROWS[row][col]); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refreshKeys()
        Switch2UiKit.animateOverlayEnter(sheet)
        dialog.show()
    }

    private object ArrayOfNullsHelper {
        fun create(size: Int): Array<TextView?> = arrayOfNulls(size)
        fun createRings(size: Int): Array<Switch2FocusRingView?> = arrayOfNulls(size)
    }
}
