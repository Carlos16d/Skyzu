package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.stratoemu.strato.utils.ConsoleSoundManager

/**
 * Teclado virtual estilo Nintendo Switch 2 com fundo translúcido, blur saturado e borda arco-íris suave.
 */
object ConsoleKeyboardDialog {
    private val rows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
        listOf("A", "S", "D", "F", "G", "H", "J", "K", "L", "-"),
        listOf("Z", "X", "C", "V", "B", "N", "M", "Espaço", "Apagar", "OK")
    )

    fun show(context : Context, initialText : String, onConfirm : (String) -> Unit) {
        var current = initialText
        var curRow = 1
        var curCol = 0
        val dp = context.resources.displayMetrics.density

        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen).apply {
            window?.let { w ->
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(w, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    w.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    w.attributes = w.attributes.apply {
                        blurBehindRadius = (38 * dp).toInt()
                    }
                    w.setBackgroundBlurRadius((28 * dp).toInt())
                }
                val ctrl = WindowInsetsControllerCompat(w, w.decorView)
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        // Fundo translúcido com toque de saturação escura estilo Switch 2
        val backdrop = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(214, 16, 22, 36),
                    Color.argb(218, 22, 24, 38),
                    Color.argb(222, 28, 20, 42)
                )
            )
            setPadding((32 * dp).toInt(), (20 * dp).toInt(), (32 * dp).toInt(), (18 * dp).toInt())
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Cabeçalho estilo Switch 2
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * dp).toInt())
        }
        header.addView(TextView(context).apply {
            text = "Editar Apelido"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(context).apply {
            text = "${current.length}/20"
            textSize = 13f
            setTextColor(Color.parseColor("#9CC8FF"))
        })
        val countView = header.getChildAt(1) as TextView
        root.addView(header)

        // Campo de texto superior translúcido com borda Switch 2
        val previewBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(145, 255, 255, 255))
                cornerRadius = 14 * dp
                setStroke((1.5f * dp).toInt(), Color.argb(110, 120, 210, 255))
            }
            setPadding((18 * dp).toInt(), (12 * dp).toInt(), (18 * dp).toInt(), (12 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * dp).toInt() }
        }
        val preview = TextView(context).apply {
            text = current.ifEmpty { "Digite seu nome..." }
            textSize = 22f
            setTextColor(Color.parseColor("#111318"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        previewBox.addView(preview)
        root.addView(previewBox)

        // Painel do teclado com vidro translúcido
        val kbCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            background = GradientDrawable().apply {
                setColor(Color.argb(168, 30, 34, 46))
                cornerRadius = 18 * dp
                setStroke((1.2f * dp).toInt(), Color.argb(65, 255, 255, 255))
            }
            setPadding((12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
            gravity = Gravity.CENTER
        }

        val keyViews = mutableListOf<List<TextView>>()

        fun refreshKeys() {
            preview.text = if (current.isEmpty()) " " else current
            countView.text = "${current.length}/20"
            for (r in rows.indices) {
                for (c in rows[r].indices) {
                    val tv = keyViews[r][c]
                    val label = rows[r][c]
                    val focused = (r == curRow && c == curCol)
                    val isOk = (label == "OK")
                    if (focused) {
                        val fill = if (isOk) Color.parseColor("#00A8FF") else Color.argb(215, 58, 66, 86)
                        Switch2SelectionDrawable.attachTo(tv, cornerRadiusDp = 10f, strokeWidthDp = 2.6f, isCircle = false, fillColor = fill)
                        tv.animate().scaleX(1.09f).scaleY(1.09f).setDuration(110).setInterpolator(OvershootInterpolator(1.8f)).start()
                    } else {
                        val baseBg = GradientDrawable().apply {
                            cornerRadius = 10 * dp
                            setColor(
                                when (label) {
                                    "OK" -> Color.argb(210, 0, 140, 235)
                                    "Apagar", "Espaço" -> Color.argb(165, 52, 58, 74)
                                    else -> Color.argb(155, 42, 46, 58)
                                }
                            )
                        }
                        Switch2SelectionDrawable.clearFrom(tv, baseBg)
                        tv.animate().scaleX(1.0f).scaleY(1.0f).setDuration(90).start()
                    }
                }
            }
        }

        fun pressKey(label : String) {
            when (label) {
                "Espaço" -> {
                    ConsoleSoundManager.playSelect()
                    if (current.length < 20) current += " "
                }
                "Apagar" -> {
                    ConsoleSoundManager.playBack()
                    if (current.isNotEmpty()) current = current.dropLast(1)
                }
                "OK" -> {
                    ConsoleSoundManager.playSelect()
                    onConfirm(current.trim())
                    dialog.dismiss()
                    return
                }
                else -> {
                    ConsoleSoundManager.playSelect()
                    if (current.length < 20) current += label
                }
            }
            refreshKeys()
        }

        val keyHeight = (44 * dp).toInt()
        rows.forEachIndexed { rIdx, rowList ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, (3 * dp).toInt(), 0, (3 * dp).toInt()) }
            }
            val rowViews = mutableListOf<TextView>()
            rowList.forEachIndexed { cIdx, label ->
                val tv = TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    textSize = if (label.length > 2) 12f else 15f
                    layoutParams = LinearLayout.LayoutParams(0, keyHeight, if (label.length > 2) 1.55f else 1f).apply {
                        setMargins((3 * dp).toInt(), (2 * dp).toInt(), (3 * dp).toInt(), (2 * dp).toInt())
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
            kbCard.addView(rowLayout)
        }
        root.addView(kbCard)

        // Dicas inferiores
        root.addView(TextView(context).apply {
            text = "A: Digitar   •   X: Espaço   •   Y: Apagar   •   +: Confirmar OK   •   B: Cancelar"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.END
            setPadding(0, (10 * dp).toInt(), 0, 0)
        })

        backdrop.addView(root)
        dialog.setContentView(backdrop)
        refreshKeys()

        dialog.setOnKeyListener { _, keyCode, event ->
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
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    true
                }
                else -> false
            }
        }

        dialog.show()
    }
}
