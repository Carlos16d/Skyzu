package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.stratoemu.strato.R
import org.stratoemu.strato.utils.ConsoleSoundManager

object ConsoleKeyboardDialog {
    private val rows = listOf(
        listOf("1","2","3","4","5","6","7","8","9","0"),
        listOf("Q","W","E","R","T","Y","U","I","O","P"),
        listOf("A","S","D","F","G","H","J","K","L","-"),
        listOf("Z","X","C","V","B","N","M","Espaço","Apagar","OK")
    )

    fun show(context : Context, initialText : String, onConfirm : (String) -> Unit) {
        var current = initialText
        var curRow = 1
        var curCol = 0

        val pad = (14 * context.resources.displayMetrics.density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val preview = TextView(context).apply {
            text = current.ifEmpty { " " }
            textSize = 20f
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.parseColor("#22888888"))
        }
        root.addView(preview)

        val hints = TextView(context).apply {
            text = "A: Digitar  •  X: Espaço  •  Y: Apagar  •  Start: OK  •  B: Cancelar"
            textSize = 11f
            alpha = 0.75f
            setPadding(4, 8, 4, 10)
        }
        root.addView(hints)

        val keyViews = mutableListOf<List<TextView>>()
        var dialogRef : androidx.appcompat.app.AlertDialog? = null

        fun refreshKeys() {
            preview.text = current.ifEmpty { " " }
            for (r in rows.indices) {
                for (c in rows[r].indices) {
                    val tv = keyViews[r][c]
                    val focused = (r == curRow && c == curCol)
                    tv.setBackgroundResource(if (focused) R.drawable.bg_console_focus_item else 0)
                    tv.scaleX = if (focused) 1.12f else 1.0f
                    tv.scaleY = if (focused) 1.12f else 1.0f
                }
            }
        }

        fun pressKey(label : String) {
            when (label) {
                "Espaço" -> {
                    ConsoleSoundManager.playSelect()
                    current += " "
                }
                "Apagar" -> {
                    ConsoleSoundManager.playBack()
                    if (current.isNotEmpty()) current = current.dropLast(1)
                }
                "OK" -> {
                    ConsoleSoundManager.playSelect()
                    onConfirm(current.trim())
                    dialogRef?.dismiss()
                    return
                }
                else -> {
                    ConsoleSoundManager.playSelect()
                    if (current.length < 20) current += label
                }
            }
            refreshKeys()
        }

        val keyHeight = (38 * context.resources.displayMetrics.density).toInt()
        rows.forEachIndexed { rIdx, rowList ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val rowViews = mutableListOf<TextView>()
            rowList.forEachIndexed { cIdx, label ->
                val tv = TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = if (label.length > 2) 11f else 14f
                    layoutParams = LinearLayout.LayoutParams(0, keyHeight, if (label.length > 2) 1.6f else 1f).apply {
                        setMargins(3, 3, 3, 3)
                    }
                    setOnClickListener {
                        curRow = rIdx
                        curCol = cIdx
                        pressKey(label)
                    }
                }
                rowViews.add(tv)
                rowLayout.addView(tv)
            }
            keyViews.add(rowViews)
            root.addView(rowLayout)
        }

        refreshKeys()

        dialogRef = MaterialAlertDialogBuilder(context)
            .setTitle("Teclado do Console")
            .setView(root)
            .setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        curRow = (curRow - 1).coerceAtLeast(0)
                        ConsoleSoundManager.playMove()
                        refreshKeys()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        curRow = (curRow + 1).coerceAtMost(rows.lastIndex)
                        ConsoleSoundManager.playMove()
                        refreshKeys()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        curCol = (curCol - 1).coerceAtLeast(0)
                        ConsoleSoundManager.playMove()
                        refreshKeys()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        curCol = (curCol + 1).coerceAtMost(rows[curRow].lastIndex)
                        ConsoleSoundManager.playMove()
                        refreshKeys()
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        pressKey(rows[curRow][curCol])
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_X -> {
                        pressKey("Espaço")
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_DEL -> {
                        pressKey("Apagar")
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_START -> {
                        pressKey("OK")
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_B -> {
                        ConsoleSoundManager.playBack()
                        dialogRef?.dismiss()
                        true
                    }
                    else -> false
                }
            }
            .show()
    }
}
