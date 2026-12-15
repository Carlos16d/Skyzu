package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.animation.OvershootInterpolator
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.stratoemu.strato.R
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.loader.LoaderResult
import org.stratoemu.strato.input.ControllerActivity
import org.stratoemu.strato.input.onscreen.OnScreenEditActivity
import org.stratoemu.strato.preference.GpuDriverActivity
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.ContentInstaller
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.GpuDriverInstallResult
import org.stratoemu.strato.utils.ProfileManager
import org.stratoemu.strato.utils.SaveManagementUtils
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Interface Fullscreen estilo Nintendo Switch 2 para menus internos,
 * com navegação 100% por controle (D-Pad, Analógico, A, B) e toque.
 */
object ConsoleMenuOverlay {

    private fun resolveAttrColor(context : Context, attr : Int, fallback : Int) : Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
    }

    private fun hasGamepadConnected() : Boolean {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if ((dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
                return true
            }
        }
        return false
    }

    private fun createFullscreenDialog(context : Context) : Dialog {
        return Dialog(context, android.R.style.Theme_NoTitleBar_Fullscreen).apply {
            window?.let { w ->
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(w, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    w.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                val ctrl = WindowInsetsControllerCompat(w, w.decorView)
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    private data class ConsoleRow(
        val title : String,
        val subtitle : String? = null,
        val view : View,
        val onActivate : () -> Unit
    )

    private fun buildSwitchScaffold(
        context : Context,
        titleText : String,
        onClose : () -> Unit
    ) : Triple<Dialog, LinearLayout, LinearLayout> {
        val dp = context.resources.displayMetrics.density
        val bgColor = resolveAttrColor(context, android.R.attr.colorBackground, Color.parseColor("#18181C"))
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val dialog = createFullscreenDialog(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding((28 * dp).toInt(), (18 * dp).toInt(), (28 * dp).toInt(), (16 * dp).toInt())
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * dp).toInt())
        }
        val barIndicator = View(context).apply {
            layoutParams = LinearLayout.LayoutParams((5 * dp).toInt(), (24 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() }
            setBackgroundColor(accentColor)
        }
        val titleTv = TextView(context).apply {
            text = titleText
            textSize = 21f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeHint = TextView(context).apply {
            text = "B Voltar"
            textSize = 13f
            setTextColor(textColor)
            alpha = 0.75f
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener {
                ConsoleSoundManager.playBack()
                onClose()
                dialog.dismiss()
            }
        }
        header.addView(barIndicator)
        header.addView(titleTv)
        header.addView(closeHint)
        root.addView(header)

        // Divider
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt())
            setBackgroundColor(textColor)
            alpha = 0.15f
        })

        // Body
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(0, (14 * dp).toInt(), 0, (10 * dp).toInt())
        }
        root.addView(body)

        // Footer
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        footer.addView(TextView(context).apply {
            text = "D-Pad / Analógico: Navegar   •   A: Selecionar   •   B: Voltar"
            textSize = 12f
            setTextColor(textColor)
            alpha = 0.7f
        })
        root.addView(footer)

        dialog.setContentView(root)
        return Triple(dialog, body, LinearLayout(context).apply { setBackgroundColor(surfaceColor) })
    }

    private fun attachRowNavigation(dialog : Dialog, rows : List<ConsoleRow>, accentColor : Int, onBack : () -> Unit) {
        var idx = 0
        fun refresh() {
            rows.forEachIndexed { i, row ->
                val focused = (i == idx)
                if (focused) {
                    val fill = Color.argb(26, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                    Switch2SelectionDrawable.attachTo(row.view, cornerRadiusDp = 12f, strokeWidthDp = 2.8f, isCircle = false, fillColor = fill)
                    row.view.animate().scaleX(1.012f).scaleY(1.012f).setDuration(120).start()
                    row.view.post {
                        val r = Rect(0, 0, row.view.width, row.view.height)
                        (row.view.parent as? ViewGroup)?.requestChildRectangleOnScreen(row.view, r, false)
                    }
                } else {
                    Switch2SelectionDrawable.clearFrom(row.view, null)
                    row.view.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                }
            }
        }
        refresh()

        fun moveUp() {
            if (idx > 0) {
                idx--
                ConsoleSoundManager.playMove()
                refresh()
            }
        }
        fun moveDown() {
            if (idx < rows.lastIndex) {
                idx++
                ConsoleSoundManager.playMove()
                refresh()
            }
        }

        var lastRepeat = 0L
        var lastAxisMove = 0L
        dialog.window?.decorView?.setOnGenericMotionListener { _, event ->
            if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
                event.action == MotionEvent.ACTION_MOVE) {
                val y = event.getAxisValue(MotionEvent.AXIS_Y)
                val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
                val dir = when {
                    y < -0.55f || hatY < -0.5f -> -1
                    y > 0.55f || hatY > 0.5f -> 1
                    else -> 0
                }
                if (dir != 0) {
                    val now = System.currentTimeMillis()
                    if (now - lastAxisMove > 140L) {
                        lastAxisMove = now
                        if (dir < 0) moveUp() else moveDown()
                    }
                    return@setOnGenericMotionListener true
                }
            }
            false
        }

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val now = System.currentTimeMillis()
            if (event.repeatCount > 0 && now - lastRepeat < 95L) return@setOnKeyListener true
            lastRepeat = now

            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { moveUp(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { moveDown(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ConsoleSoundManager.playSelect()
                    rows.getOrNull(idx)?.onActivate?.invoke()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    onBack()
                    dialog.dismiss()
                    true
                }
                else -> false
            }
        }
    }

    // =========================================================================
    // 1. TELA DE PERFIL DO USUÁRIO (1:1 com a Prévia Switch 2 aprovada)
    // =========================================================================
    fun showProfileScreen(context : Context, onPickGallery : () -> Unit, onProfileUpdated : () -> Unit) {
        val dp = context.resources.displayMetrics.density
        val bgColor = resolveAttrColor(context, android.R.attr.colorBackground, Color.parseColor("#18181C"))
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding((26 * dp).toInt(), (16 * dp).toInt(), (26 * dp).toInt(), (14 * dp).toInt())
        }

        // Header com mini avatar + título dinâmico + B Voltar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        val hdrOuterWhite = MaterialCardView(context).apply {
            val sz = (30 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = (10 * dp).toInt() }
            radius = 15 * dp
            strokeWidth = 0
            setCardBackgroundColor(Color.WHITE)
            setContentPadding((2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt())
        }
        val hdrCard = MaterialCardView(context).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            radius = 13 * dp
            strokeWidth = 0
            cardElevation = 0f
        }
        val hdrImg = ImageView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        hdrCard.addView(hdrImg)
        hdrOuterWhite.addView(hdrCard)

        val hdrTitle = TextView(context).apply {
            textSize = 20f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeHint = TextView(context).apply {
            text = "B Voltar"
            textSize = 13f
            setTextColor(textColor)
            alpha = 0.78f
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
        }
        header.addView(hdrOuterWhite)
        header.addView(hdrTitle)
        header.addView(closeHint)
        root.addView(header)

        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt())
            setBackgroundColor(textColor)
            alpha = 0.14f
        })

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(0, (12 * dp).toInt(), 0, (8 * dp).toInt())
        }
        root.addView(body)

        // Sidebar esquerda (visível apenas em profSub == "main")
        val sidebarScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.30f)
            isVerticalScrollBarEnabled = false
        }
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, (14 * dp).toInt(), (10 * dp).toInt())
        }
        sidebarScroll.addView(sidebar)

        val rightContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.70f)
        }
        body.addView(sidebarScroll)
        body.addView(rightContainer)

        // Footer com Y Exibir/Ocultar Sombra + B Voltar A OK
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        val footerLeft = TextView(context).apply {
            textSize = 12.5f
            setTextColor(accentColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val footerRight = TextView(context).apply {
            text = "B Voltar   •   A OK"
            textSize = 12f
            setTextColor(textColor)
            alpha = 0.75f
        }
        footer.addView(footerLeft)
        footer.addView(footerRight)
        root.addView(footer)

        dialog.setContentView(root)

        var profTab = "profile" // profile | invites | friends | add | settings
        var profSub = "main"    // main | icon | char | bg
        var shadowEnabled = ProfileManager.isIconShadowEnabled(context)
        val avatars = ProfileManager.listAssetAvatars(context)
        var selectedAvatarIdx = avatars.indexOf(
            context.getSharedPreferences("skyzu_console_prefs", Context.MODE_PRIVATE).getString("profile_avatar_asset", avatars.firstOrNull() ?: "")
        ).coerceAtLeast(0)
        var selectedColor = ProfileManager.getAvatarBgColor(context)

        val tabs = listOf(
            "profile" to "Perfil",
            "invites" to "Convites",
            "friends" to "Lista de Amigos",
            "add" to "Adicionar Amigo",
            "settings" to "Configurações de Usuário"
        )
        val tabRows = mutableListOf<Triple<LinearLayout, View, TextView>>()

        fun makeBigAvatarPreview(sizeDp : Float) : Triple<MaterialCardView, MaterialCardView, ImageView> {
            val outer = MaterialCardView(context).apply {
                val sz = (sizeDp * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                radius = (sizeDp / 2f) * dp
                strokeWidth = 0
                setCardBackgroundColor(Color.WHITE)
                setContentPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                cardElevation = if (shadowEnabled) 10 * dp else 0f
            }
            val inner = MaterialCardView(context).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                radius = ((sizeDp - 8f) / 2f) * dp
                strokeWidth = 0
                cardElevation = 0f
            }
            val img = ImageView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                translationY = if (shadowEnabled) -1.5f * dp else 0f
            }
            ProfileManager.applyAvatar(context, img, inner)
            inner.addView(img)
            outer.addView(inner)
            return Triple(outer, inner, img)
        }

        lateinit var renderAll : () -> Unit

        fun goBack() {
            ConsoleSoundManager.playBack()
            when (profSub) {
                "char", "bg" -> { profSub = "icon"; renderAll() }
                "icon" -> { profSub = "main"; renderAll() }
                else -> { onProfileUpdated(); dialog.dismiss() }
            }
        }
        closeHint.setOnClickListener { goBack() }

        footerLeft.setOnClickListener {
            if (profSub != "main") {
                ConsoleSoundManager.playSelect()
                shadowEnabled = !shadowEnabled
                ProfileManager.setIconShadowEnabled(context, shadowEnabled)
                renderAll()
                onProfileUpdated()
            }
        }

        tabs.forEach { (id, label) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (4 * dp).toInt()
                }
            }
            val bar = View(context).apply {
                layoutParams = LinearLayout.LayoutParams((4 * dp).toInt(), (18 * dp).toInt()).apply { marginEnd = (10 * dp).toInt() }
                setBackgroundColor(accentColor)
            }
            val tv = TextView(context).apply { text = label; textSize = 14f; setTextColor(textColor) }
            row.addView(bar); row.addView(tv)
            row.setOnClickListener {
                ConsoleSoundManager.playSelect()
                profTab = id
                profSub = "main"
                renderAll()
            }
            tabRows.add(Triple(row, bar, tv))
            sidebar.addView(row)
        }

        fun makeShadowPill() : TextView = TextView(context).apply {
            text = if (shadowEnabled) "Y Ocultar Sombra" else "Y Exibir Sombra"
            textSize = 12f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadius = 999 * dp
                setStroke((1 * dp).toInt(), Color.argb(55, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            }
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * dp).toInt()
            }
            setOnClickListener {
                ConsoleSoundManager.playSelect()
                shadowEnabled = !shadowEnabled
                ProfileManager.setIconShadowEnabled(context, shadowEnabled)
                renderAll()
                onProfileUpdated()
            }
        }

        fun makeDividerRow(title : String, rightWidget : View?, focused : Boolean, onClick : () -> Unit) : LinearLayout {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * dp).toInt(), (13 * dp).toInt(), (16 * dp).toInt(), (13 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }
            if (focused) {
                val fill = Color.argb(28, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                Switch2SelectionDrawable.attachTo(row, cornerRadiusDp = 12f, strokeWidthDp = 2.6f, isCircle = false, fillColor = fill)
            } else {
                row.background = GradientDrawable().apply { setColor(surfaceColor); cornerRadius = 12 * dp }
            }
            row.addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor(textColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (rightWidget != null) row.addView(rightWidget)
            row.setOnClickListener { ConsoleSoundManager.playSelect(); onClick() }
            return row
        }

        renderAll = {
            ProfileManager.applyAvatar(context, hdrImg, hdrCard)
            hdrOuterWhite.cardElevation = if (shadowEnabled) 4 * dp else 0f
            val playerName = ProfileManager.getUserName(context)
            hdrTitle.text = when (profSub) {
                "icon" -> "Editar Ícone"
                "char" -> "Editar Personagem"
                "bg" -> "Editar Fundo"
                else -> "Página de $playerName"
            }

            sidebarScroll.isVisible = (profSub == "main")
            tabs.forEachIndexed { idx, (id, _) ->
                val (row, bar, tv) = tabRows[idx]
                val active = (profTab == id)
                bar.visibility = if (active) View.VISIBLE else View.INVISIBLE
                if (active) {
                    val fill = Color.argb(28, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                    Switch2SelectionDrawable.attachTo(row, cornerRadiusDp = 10f, strokeWidthDp = 2.4f, isCircle = false, fillColor = fill)
                    tv.setTypeface(null, android.graphics.Typeface.BOLD)
                } else {
                    Switch2SelectionDrawable.clearFrom(row, GradientDrawable().apply { setColor(surfaceColor); cornerRadius = 10 * dp })
                    tv.setTypeface(null, android.graphics.Typeface.NORMAL)
                }
            }

            footerLeft.text = if (profSub != "main") {
                if (shadowEnabled) "Y Ocultar Sombra" else "Y Exibir Sombra"
            } else {
                "D-Pad / Analógico: Navegar"
            }

            rightContainer.removeAllViews()

            when {
                profSub == "main" && profTab == "profile" -> {
                    val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((10 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt())
                    }
                    val topRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, (4 * dp).toInt(), 0, (14 * dp).toInt())
                    }
                    val (outer, _, _) = makeBigAvatarPreview(68f)
                    topRow.addView(outer)
                    topRow.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((16 * dp).toInt(), 0, 0, 0)
                        addView(TextView(context).apply {
                            text = playerName
                            textSize = 21f
                            setTextColor(textColor)
                            setTypeface(null, android.graphics.Typeface.BOLD)
                        })
                        addView(TextView(context).apply {
                            text = "Skyzu OS • Offline • Código: SKZ-2026-0001"
                            textSize = 12f
                            setTextColor(textColor)
                            alpha = 0.65f
                        })
                    })
                    col.addView(topRow)
                    col.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt())
                        setBackgroundColor(textColor); alpha = 0.12f
                    })
                    col.addView(TextView(context).apply {
                        text = "Atividade de Jogo"
                        textSize = 13f
                        setTextColor(accentColor)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding(0, (14 * dp).toInt(), 0, (8 * dp).toInt())
                    })
                    col.addView(TextView(context).apply {
                        text = "Seus jogos iniciados recentemente aparecerão aqui."
                        textSize = 13f
                        setTextColor(textColor)
                        alpha = 0.68f
                    })
                    scroll.addView(col)
                    rightContainer.addView(scroll)
                }

                profSub == "main" && (profTab == "invites" || profTab == "friends" || profTab == "add") -> {
                    rightContainer.addView(TextView(context).apply {
                        text = "Nenhum registro no modo offline do emulador."
                        textSize = 14f
                        setTextColor(textColor)
                        alpha = 0.65f
                        setPadding((16 * dp).toInt(), (24 * dp).toInt(), 0, 0)
                    })
                }

                profSub == "main" && profTab == "settings" -> {
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((8 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (14 * dp).toInt())
                    }
                    col.addView(TextView(context).apply {
                        text = "Configurações de Perfil"
                        textSize = 13f
                        setTextColor(accentColor)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding((4 * dp).toInt(), 0, 0, (10 * dp).toInt())
                    })
                    val (miniOuter, _, _) = makeBigAvatarPreview(32f)
                    col.addView(makeDividerRow("Editar Ícone", miniOuter, true) {
                        profSub = "icon"
                        renderAll()
                    })
                    col.addView(makeDividerRow("Alterar Apelido", TextView(context).apply {
                        text = playerName; textSize = 13.5f; setTextColor(accentColor); setTypeface(null, android.graphics.Typeface.BOLD)
                    }, false) {
                        ConsoleKeyboardDialog.show(context, playerName) { newName ->
                            ProfileManager.setUserName(context, newName)
                            renderAll()
                            onProfileUpdated()
                        }
                    })
                    col.addView(makeDividerRow("Foto da Galeria", TextView(context).apply {
                        text = "Importar imagem"; textSize = 12f; setTextColor(textColor); alpha = 0.65f
                    }, false) {
                        dialog.dismiss()
                        onPickGallery()
                    })
                    rightContainer.addView(col)
                }

                // Sub-tela EDITAR ÍCONE (igual ao HTML!)
                profSub == "icon" -> {
                    val split = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    }
                    val leftPreview = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.38f)
                    }
                    val (bigOuter, _, _) = makeBigAvatarPreview(112f)
                    leftPreview.addView(bigOuter)
                    leftPreview.addView(makeShadowPill())

                    val rightBtns = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.62f)
                        setPadding((12 * dp).toInt(), 0, (8 * dp).toInt(), 0)
                    }
                    val (miniChar, _, _) = makeBigAvatarPreview(32f)
                    rightBtns.addView(makeDividerRow("Editar Personagem", miniChar, true) {
                        profSub = "char"
                        renderAll()
                    })
                    val bgSq = View(context).apply {
                        layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt())
                        background = GradientDrawable().apply {
                            setColor(selectedColor)
                            cornerRadius = 6 * dp
                            setStroke((1 * dp).toInt(), Color.argb(90, 255, 255, 255))
                        }
                    }
                    rightBtns.addView(makeDividerRow("Editar Fundo", bgSq, false) {
                        profSub = "bg"
                        renderAll()
                    })
                    val okBtn = TextView(context).apply {
                        text = "OK"
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply { setColor(accentColor); cornerRadius = 10 * dp }
                        setPadding(0, (11 * dp).toInt(), 0, (11 * dp).toInt())
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = (10 * dp).toInt()
                        }
                        setOnClickListener {
                            ConsoleSoundManager.playSelect()
                            profSub = "main"
                            renderAll()
                            onProfileUpdated()
                        }
                    }
                    rightBtns.addView(okBtn)
                    split.addView(leftPreview)
                    split.addView(rightBtns)
                    rightContainer.addView(split)
                }

                // Sub-tela EDITAR PERSONAGEM (Prévia à esquerda + SOMENTE grade 171 avatares à direita!)
                profSub == "char" -> {
                    val split = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    }
                    val leftPreview = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.34f)
                    }
                    val (bigOuter, bigInner, bigImg) = makeBigAvatarPreview(112f)
                    leftPreview.addView(bigOuter)
                    leftPreview.addView(makeShadowPill())

                    val cellSz = (64 * dp).toInt()
                    lateinit var gridAdapter : android.widget.BaseAdapter
                    gridAdapter = object : android.widget.BaseAdapter() {
                        override fun getCount() = avatars.size
                        override fun getItem(position : Int) = avatars[position]
                        override fun getItemId(position : Int) = position.toLong()
                        override fun getView(position : Int, convertView : View?, parent : ViewGroup?) : View {
                            val frame = (convertView as? FrameLayout) ?: FrameLayout(context).apply {
                                layoutParams = android.widget.AbsListView.LayoutParams(cellSz, cellSz)
                                setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                                val card = MaterialCardView(context).apply {
                                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                                    radius = cellSz / 2f
                                    strokeWidth = 0
                                    cardElevation = 2 * dp
                                    val iv = ImageView(context).apply {
                                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                        scaleType = ImageView.ScaleType.CENTER_CROP
                                    }
                                    addView(iv)
                                }
                                addView(card)
                            }
                            val card = frame.getChildAt(0) as MaterialCardView
                            val iv = card.getChildAt(0) as ImageView
                            card.setCardBackgroundColor(surfaceColor)
                            iv.setImageBitmap(ProfileManager.loadAssetAvatar(context, avatars[position]))
                            if (position == selectedAvatarIdx) {
                                Switch2SelectionDrawable.attachTo(frame, cornerRadiusDp = 32f, strokeWidthDp = 3f, isCircle = true)
                                frame.scaleX = 1.08f; frame.scaleY = 1.08f
                            } else {
                                Switch2SelectionDrawable.clearFrom(frame, null)
                                frame.scaleX = 1f; frame.scaleY = 1f
                            }
                            return frame
                        }
                    }

                    val gridView = GridView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.66f)
                        numColumns = 6
                        verticalSpacing = (6 * dp).toInt()
                        horizontalSpacing = (6 * dp).toInt()
                        clipToPadding = false
                        setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (18 * dp).toInt())
                        adapter = gridAdapter
                        setSelection(selectedAvatarIdx)
                        setOnItemClickListener { _, _, position, _ ->
                            ConsoleSoundManager.playSelect()
                            selectedAvatarIdx = position
                            ProfileManager.setAssetAvatar(context, avatars[position])
                            ProfileManager.applyAvatar(context, bigImg, bigInner)
                            ProfileManager.applyAvatar(context, hdrImg, hdrCard)
                            gridAdapter.notifyDataSetChanged()
                            onProfileUpdated()
                        }
                    }
                    split.addView(leftPreview)
                    split.addView(gridView)
                    rightContainer.addView(split)
                }

                // Sub-tela EDITAR FUNDO (Prévia à esquerda + SOMENTE grade 60 cores à direita!)
                profSub == "bg" -> {
                    val split = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    }
                    val leftPreview = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.34f)
                    }
                    val (bigOuter, bigInner, bigImg) = makeBigAvatarPreview(112f)
                    leftPreview.addView(bigOuter)
                    leftPreview.addView(makeShadowPill())

                    val swSize = (46 * dp).toInt()
                    lateinit var swAdapter : android.widget.BaseAdapter
                    swAdapter = object : android.widget.BaseAdapter() {
                        override fun getCount() = ProfileManager.avatarBgColors.size
                        override fun getItem(position : Int) = ProfileManager.avatarBgColors[position]
                        override fun getItemId(position : Int) = position.toLong()
                        override fun getView(position : Int, convertView : View?, parent : ViewGroup?) : View {
                            val col = ProfileManager.avatarBgColors[position]
                            val frame = (convertView as? FrameLayout) ?: FrameLayout(context).apply {
                                layoutParams = android.widget.AbsListView.LayoutParams(swSize, swSize)
                                setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                                addView(View(context).apply {
                                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                                })
                            }
                            val sq = frame.getChildAt(0)
                            sq.background = GradientDrawable().apply {
                                setColor(col)
                                cornerRadius = 8 * dp
                                setStroke((1 * dp).toInt(), Color.argb(70, 255, 255, 255))
                            }
                            if (col == selectedColor) {
                                Switch2SelectionDrawable.attachTo(frame, cornerRadiusDp = 11f, strokeWidthDp = 3f, isCircle = false)
                                frame.scaleX = 1.08f; frame.scaleY = 1.08f
                            } else {
                                Switch2SelectionDrawable.clearFrom(frame, null)
                                frame.scaleX = 1f; frame.scaleY = 1f
                            }
                            return frame
                        }
                    }

                    val swGrid = GridView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.66f)
                        numColumns = 6
                        verticalSpacing = (6 * dp).toInt()
                        horizontalSpacing = (6 * dp).toInt()
                        clipToPadding = false
                        setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (18 * dp).toInt())
                        adapter = swAdapter
                        setOnItemClickListener { _, _, position, _ ->
                            ConsoleSoundManager.playSelect()
                            selectedColor = ProfileManager.avatarBgColors[position]
                            ProfileManager.setAvatarBgColor(context, selectedColor)
                            ProfileManager.applyAvatar(context, bigImg, bigInner)
                            ProfileManager.applyAvatar(context, hdrImg, hdrCard)
                            swAdapter.notifyDataSetChanged()
                            onProfileUpdated()
                        }
                    }
                    split.addView(leftPreview)
                    split.addView(swGrid)
                    rightContainer.addView(split)
                }
            }
        }

        renderAll()

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (profSub == "main") {
                        val cur = tabs.indexOfFirst { it.first == profTab }.coerceAtLeast(0)
                        if (cur > 0) { profTab = tabs[cur - 1].first; ConsoleSoundManager.playMove(); renderAll() }
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (profSub == "main") {
                        val cur = tabs.indexOfFirst { it.first == profTab }.coerceAtLeast(0)
                        if (cur < tabs.lastIndex) { profTab = tabs[cur + 1].first; ConsoleSoundManager.playMove(); renderAll() }
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    ConsoleSoundManager.playSelect()
                    shadowEnabled = !shadowEnabled
                    ProfileManager.setIconShadowEnabled(context, shadowEnabled)
                    renderAll()
                    onProfileUpdated()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    goBack()
                    true
                }
                else -> false
            }
        }

        dialog.show()
    }

    // =========================================================================
    // 2. TELA DE CONTROLES (1:1 com a Prévia Switch 2 + Dead Zone Analógico E/D)
    // =========================================================================
    fun showControllersScreen(context : Context, onModeChanged : (() -> Unit)? = null) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
        val appSettings = AppSettings(context)

        val (dialog, body, _) = buildSwitchScaffold(context, "Controles") {
            onModeChanged?.invoke()
        }

        // Esquerda (0.35f): Cartões Switch 2 (Sistema + Controles Conectados com 4 LEDs)
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.35f)
            setPadding(0, 0, (16 * dp).toInt(), 0)
            gravity = Gravity.CENTER_VERTICAL
        }

        val modeIcons = intArrayOf(R.drawable.ic_controller_pro, R.drawable.ic_controller_joycon_l, R.drawable.ic_controller_joycon_r)
        val modeNames = arrayOf("Pro Controle 2", "Joy-Con 2 (E)", "Joy-Con 2 (D)")
        var curMode = ProfileManager.getControllerModeIndex(context)

        val sysCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadius = 14 * dp
                setStroke((1 * dp).toInt(), Color.argb(40, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            }
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (10 * dp).toInt()
            }
        }
        sysCard.addView(TextView(context).apply { text = "Sistema"; textSize = 12f; setTextColor(textColor); alpha = 0.7f; setPadding(0, 0, 0, (6 * dp).toInt()) })
        sysCard.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_controller_handheld)
            layoutParams = LinearLayout.LayoutParams((72 * dp).toInt(), (34 * dp).toInt())
        })
        leftCol.addView(sysCard)

        val ctrlCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadius = 14 * dp
                setStroke((1.5f * dp).toInt(), accentColor)
            }
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }
        ctrlCard.addView(TextView(context).apply { text = "Controles Conectados"; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
        val leds = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * dp).toInt(), 0, (6 * dp).toInt())
        }
        repeat(4) { i ->
            leds.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams((6 * dp).toInt(), (6 * dp).toInt()).apply { marginEnd = (3 * dp).toInt() }
                setBackgroundColor(if (i == 0) Color.parseColor("#22C55E") else Color.parseColor("#6B7280"))
            })
        }
        ctrlCard.addView(leds)
        val ctrlCardIcon = ImageView(context).apply {
            setImageResource(modeIcons[curMode])
            layoutParams = LinearLayout.LayoutParams((64 * dp).toInt(), (48 * dp).toInt())
        }
        val ctrlCardTitle = TextView(context).apply {
            text = modeNames[curMode]
            textSize = 13.5f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, (4 * dp).toInt(), 0, 0)
        }
        ctrlCard.addView(ctrlCardIcon)
        ctrlCard.addView(ctrlCardTitle)
        ctrlCard.setOnClickListener {
            ConsoleSoundManager.playSelect()
            curMode = (curMode + 1) % 3
            ProfileManager.setControllerModeIndex(context, curMode)
            ctrlCardIcon.setImageResource(modeIcons[curMode])
            ctrlCardTitle.text = modeNames[curMode]
            onModeChanged?.invoke()
        }
        leftCol.addView(ctrlCard)
        body.addView(leftCol)

        // Direita (0.65f): Lista com ScrollView e padding inferior para não cortar nada
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, 0, (4 * dp).toInt(), (24 * dp).toInt())
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addDeadZoneRow(title : String, initialPct : Int, onChange : (Int) -> Unit) {
            var cur = initialPct
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (4 * dp).toInt()
                }
            }
            val topLine = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            topLine.addView(TextView(context).apply {
                text = title; textSize = 14f; setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val valTv = TextView(context).apply {
                text = "$cur%"; textSize = 13.5f; setTextColor(accentColor); setTypeface(null, android.graphics.Typeface.BOLD)
            }
            topLine.addView(valTv)
            val seek = SeekBar(context).apply {
                max = 40; progress = cur
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb : SeekBar?, p : Int, fromUser : Boolean) {
                        cur = p; valTv.text = "$cur%"; onChange(cur)
                    }
                    override fun onStartTrackingTouch(sb : SeekBar?) {}
                    override fun onStopTrackingTouch(sb : SeekBar?) {}
                })
            }
            row.addView(topLine); row.addView(seek)
            val action = {
                cur = if (cur >= 40) 0 else cur + 4
                seek.progress = cur; valTv.text = "$cur%"; onChange(cur)
            }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); action() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, "$cur%", row, action))
        }

        fun addToggleRow(title : String, subtitle : String, initial : Boolean, onChange : (Boolean) -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (4 * dp).toInt()
                }
            }
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(context).apply { text = title; textSize = 14.5f; setTextColor(textColor) })
            textCol.addView(TextView(context).apply { text = subtitle; textSize = 11.5f; setTextColor(textColor); alpha = 0.7f })
            val sw = MaterialSwitch(context).apply { isChecked = initial; isClickable = false }
            row.addView(textCol); row.addView(sw)
            val action = { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); action() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, action))
        }

        fun addActionRow(title : String, subtitle : String, onClick : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((14 * dp).toInt(), (9 * dp).toInt(), (14 * dp).toInt(), (9 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (4 * dp).toInt()
                }
            }
            row.addView(TextView(context).apply { text = title; textSize = 14.5f; setTextColor(accentColor); setTypeface(null, android.graphics.Typeface.BOLD) })
            row.addView(TextView(context).apply { text = subtitle; textSize = 11.5f; setTextColor(textColor); alpha = 0.75f })
            row.setOnClickListener { ConsoleSoundManager.playSelect(); onClick() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, onClick))
        }

        addDeadZoneRow("Dead Zone Analógico Esquerdo", ProfileManager.getLeftDeadZone(context)) {
            ProfileManager.setLeftDeadZone(context, it)
        }
        addDeadZoneRow("Dead Zone Analógico Direito", ProfileManager.getRightDeadZone(context)) {
            ProfileManager.setRightDeadZone(context, it)
        }
        addActionRow("Mapeamento de Botões (Jogador 1..8)", "Abrir mapeamento completo de botões e analógicos") {
            dialog.dismiss()
            context.startActivity(Intent(context, ControllerActivity::class.java))
        }
        addActionRow("Editar Layout na Tela", "Reposicionar botões virtuais na tela") {
            dialog.dismiss()
            context.startActivity(Intent(context, OnScreenEditActivity::class.java))
        }
        addToggleRow("Mapeamento Automático (Plug & Play)", "Reconhece controles Bluetooth/USB automaticamente", appSettings.autoMapControllers) {
            appSettings.autoMapControllers = it
        }
        addToggleRow("Controles Virtuais na Tela", "Oculta automaticamente quando há controle físico conectado", appSettings.onScreenControl) {
            appSettings.onScreenControl = it
        }
        addToggleRow("Vibração nos Controles Virtuais", "Feedback háptico ao tocar nos botões", appSettings.onScreenControlFeedback) {
            appSettings.onScreenControlFeedback = it
        }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.65f)
            clipToPadding = false
            addView(listCol)
        })

        attachRowNavigation(dialog, rows, accentColor) { onModeChanged?.invoke() }
        dialog.show()
    }

    // =========================================================================
    // 3. TELA & GRÁFICOS (Fullscreen Switch 2)
    // =========================================================================
    fun showDisplayGraphicsScreen(context : Context, onOrientationChanged : (Boolean) -> Unit) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
        val settings = EmulationSettings.global

        val (dialog, body, _) = buildSwitchScaffold(context, "Tela & Gráficos") {}
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addToggle(title : String, subtitle : String, initial : Boolean, onChange : (Boolean) -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            }
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(textColor) })
            textCol.addView(TextView(context).apply { text = subtitle; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
            val sw = MaterialSwitch(context).apply { isChecked = initial; isClickable = false }
            row.addView(textCol)
            row.addView(sw)
            val action = {
                sw.isChecked = !sw.isChecked
                onChange(sw.isChecked)
            }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); action() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, action))
        }

        addToggle("Rotação Automática (Vertical/Paisagem)", "Permite girar para modo vertical quando o aparelho estiver em pé", ProfileManager.isAutoRotateEnabled(context)) {
            ProfileManager.setAutoRotateEnabled(context, it)
            onOrientationChanged(it)
        }
        addToggle("Modo Dock (1080p)", "Aumenta a resolução interna para modo TV/Dock", settings.isDocked) { settings.isDocked = it }
        addToggle("Taxa Máxima (90Hz / 120Hz)", "Desbloqueia taxas maiores quando suportadas", settings.maxRefreshRate) { settings.maxRefreshRate = it }
        addToggle("Triple Buffering Forçado", "Melhora estabilidade dos quadros", settings.forceTripleBuffering) { settings.forceTripleBuffering = it }
        addToggle("Desativar Limite de FPS", "Remove trava de framerate", settings.disableFrameThrottling) { settings.disableFrameThrottling = it }
        addToggle("Clocks Máximos da GPU", "Força desempenho máximo em drivers Adreno", settings.forceMaxGpuClocks) { settings.forceMaxGpuClocks = it }
        addToggle("Mostrar FPS / RAM na Tela", "Overlay de estatísticas em tempo real", settings.perfStats) { settings.perfStats = it }

        val aspectOptions = arrayOf("16:9 (Padrão Switch)", "21:9 (Ultrawide)", "Tela Cheia (Esticar)")
        val aspectRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
        }
        val aspectLabel = TextView(context).apply {
            text = "Proporção de Tela"
            textSize = 15f
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val aspectVal = TextView(context).apply {
            text = aspectOptions.getOrElse(settings.aspectRatio) { aspectOptions[0] }
            textSize = 14f
            setTextColor(accentColor)
        }
        aspectRow.addView(aspectLabel)
        aspectRow.addView(aspectVal)
        val cycleAspect = {
            settings.aspectRatio = (settings.aspectRatio + 1) % aspectOptions.size
            aspectVal.text = aspectOptions[settings.aspectRatio]
        }
        aspectRow.setOnClickListener { ConsoleSoundManager.playSelect(); cycleAspect() }
        listCol.addView(aspectRow)
        rows.add(ConsoleRow("Proporção de Tela", null, aspectRow, cycleAspect))

        fun addCycleOption(title : String, subtitle : String, options : Array<String>, initialIdx : Int, onChange : (Int) -> Unit) {
            var currentIdx = initialIdx.coerceIn(0, options.lastIndex)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            }
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(textColor) })
            textCol.addView(TextView(context).apply { text = subtitle; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
            val valView = TextView(context).apply {
                text = options[currentIdx]
                textSize = 14f
                setTextColor(accentColor)
            }
            row.addView(textCol)
            row.addView(valView)
            val cycleAction = {
                currentIdx = (currentIdx + 1) % options.size
                valView.text = options[currentIdx]
                onChange(currentIdx)
            }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); cycleAction() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, cycleAction))
        }

        addCycleOption(
            "Upscaler (Pós-processamento)",
            "Melhora nitidez da imagem com Bilinear ou AMD FSR 1.0",
            arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"),
            settings.upscalerMode
        ) { settings.upscalerMode = it }

        addCycleOption(
            "Predefinição do Upscaler (FSR)",
            "Equilíbrio entre suavidade e nitidez nas bordas",
            arrayOf("Desempenho", "Qualidade", "Nitidez Máxima"),
            settings.upscalerPreset
        ) { settings.upscalerPreset = it }

        addCycleOption(
            "Anti-aliasing (Suavização)",
            "Reduz serrilhados usando filtro FXAA",
            arrayOf("Desligado", "FXAA"),
            settings.antiAliasingMode
        ) { settings.antiAliasingMode = it }

        addCycleOption(
            "Resolução de Saída",
            "Escala final do quadro apresentado em relação ao jogo",
            arrayOf("1.0x (Nativa)", "1.25x", "1.5x", "1.75x", "2.0x", "2.5x", "3.0x", "3.5x", "4.0x"),
            settings.outputScaleIndex
        ) { settings.outputScaleIndex = it }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })

        attachRowNavigation(dialog, rows, accentColor) {}
        dialog.show()
    }

    // =========================================================================
    // 4. DRIVERS GPU & 5. MODS/CHEATS (Fullscreen Switch 2)
    // =========================================================================
    private data class RemoteDriver(val repo : String, val name : String, val url : String)
    private data class RemoteEntry(val label : String, val url : String)

    private val driverRepos = listOf(
        "K11MCH1/AdrenoToolsDrivers" to "Adreno Turnip (K11MCH1)",
        "MrPurple666/purple-turnip" to "Purple Turnip (Adreno 6xx/7xx)",
        "StevenMXZ/Adreno-Tools-Drivers" to "Adreno Tools (StevenMXZ)",
        "whitebelyash/AdrenoToolsDrivers" to "Adreno 8xx (whitebelyash)",
        "zenithblue-oss/panvk-kbase-android" to "Mali PanVK (zenithblue)"
    )

    fun showDriversScreen(context : Context) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Drivers de GPU") {}
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addItem(title : String, sub : String, onClick : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            }
            row.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(textColor) })
            row.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
            row.setOnClickListener { ConsoleSoundManager.playSelect(); onClick() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, sub, row, onClick))
        }

        addItem("Drivers Instalados no Aparelho", "Selecionar ou remover drivers já baixados") {
            dialog.dismiss()
            context.startActivity(Intent(context, GpuDriverActivity::class.java))
        }
        driverRepos.forEach { (repo, label) ->
            addItem("Baixar: $label", "Repositório GitHub: $repo") {
                dialog.dismiss()
                fetchAndShowDrivers(context, repo, label)
            }
        }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })
        attachRowNavigation(dialog, rows, accentColor) {}
        dialog.show()
    }

    private fun fetchAndShowDrivers(context : Context, repo : String, title : String) {
        val (loadingDlg, body, _) = buildSwitchScaffold(context, "Buscando $title...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loadingDlg.show()

        CoroutineScope(Dispatchers.IO).launch {
            val drivers = mutableListOf<RemoteDriver>()
            try {
                val conn = (URL("https://api.github.com/repos/$repo/releases?per_page=15").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Skyzu-Android")
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val releases = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                for (i in 0 until releases.length()) {
                    val rel = releases.getJSONObject(i)
                    if (rel.optBoolean("draft", false)) continue
                    val assets = rel.optJSONArray("assets") ?: continue
                    for (j in 0 until assets.length()) {
                        val asset = assets.getJSONObject(j)
                        val name = asset.optString("name")
                        val url = asset.optString("browser_download_url")
                        if (name.endsWith(".zip", ignoreCase = true) && url.startsWith("https://")) {
                            drivers.add(RemoteDriver(repo, name, url))
                        }
                    }
                }
            } catch (_ : Exception) {}

            withContext(Dispatchers.Main) {
                if (!loadingDlg.isShowing) return@withContext
                loadingDlg.dismiss()
                if (drivers.isEmpty()) {
                    Toast.makeText(context, "Não foi possível carregar drivers de $repo", Toast.LENGTH_LONG).show()
                    return@withContext
                }
                val dp = context.resources.displayMetrics.density
                val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
                val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
                val (listDlg, listBody, _) = buildSwitchScaffold(context, title) {}
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                val rows = mutableListOf<ConsoleRow>()
                drivers.forEach { drv ->
                    val tv = TextView(context).apply {
                        text = drv.name
                        textSize = 14f
                        setTextColor(textColor)
                        setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                        setOnClickListener {
                            ConsoleSoundManager.playSelect()
                            listDlg.dismiss()
                            downloadAndInstallDriver(context, drv)
                        }
                    }
                    col.addView(tv)
                    rows.add(ConsoleRow(drv.name, null, tv) {
                        listDlg.dismiss()
                        downloadAndInstallDriver(context, drv)
                    })
                }
                listBody.addView(ScrollView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
                    addView(col)
                })
                attachRowNavigation(listDlg, rows, accentColor) {}
                listDlg.show()
            }
        }
    }

    private fun downloadAndInstallDriver(context : Context, driver : RemoteDriver) {
        val (dlg, body, _) = buildSwitchScaffold(context, "Instalando ${driver.name}...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        dlg.setCancelable(false)
        dlg.show()

        CoroutineScope(Dispatchers.IO).launch {
            var message = "Erro ao instalar driver"
            try {
                val conn = (URL(driver.url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "Skyzu-Android")
                    connectTimeout = 15000
                    readTimeout = 30000
                }
                conn.inputStream.use { stream ->
                    message = when (GpuDriverHelper.installDriver(context, stream)) {
                        GpuDriverInstallResult.Success -> "Driver instalado com sucesso!"
                        GpuDriverInstallResult.AlreadyInstalled -> "Este driver já está instalado."
                        GpuDriverInstallResult.InvalidArchive -> "Arquivo ZIP inválido."
                        GpuDriverInstallResult.MissingMetadata -> "Metadados ausentes."
                        GpuDriverInstallResult.InvalidMetadata -> "Metadados inválidos."
                        GpuDriverInstallResult.UnsupportedAndroidVersion -> "Android incompatível."
                    }
                }
            } catch (e : Exception) {
                message = "Falha no download: ${e.localizedMessage}"
            }
            withContext(Dispatchers.Main) {
                dlg.dismiss()
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                if (message.contains("sucesso", true) || message.contains("já está", true)) {
                    context.startActivity(Intent(context, GpuDriverActivity::class.java))
                }
            }
        }
    }

    fun showModsCheatsScreen(context : Context, selectedGame : AppItem?) {
        if (selectedGame == null) {
            Toast.makeText(context, "Selecione um jogo primeiro", Toast.LENGTH_SHORT).show()
            return
        }
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Mods & Cheats • ${selectedGame.title}") {}
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val rows = mutableListOf<ConsoleRow>()

        fun addOpt(title : String, sub : String, action : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt())
            }
            row.addView(TextView(context).apply { text = title; textSize = 16f; setTextColor(textColor) })
            row.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
            row.setOnClickListener { ConsoleSoundManager.playSelect(); dialog.dismiss(); action() }
            col.addView(row)
            rows.add(ConsoleRow(title, sub, row) { dialog.dismiss(); action() })
        }

        addOpt("GameBanana • Mods", "Buscar mods populares para ${selectedGame.title}") { searchGameBananaMods(context, selectedGame.title) }
        addOpt("Banco de Cheats (nx-cheats-db)", "Buscar cheats por Title ID (${selectedGame.titleId ?: "N/A"})") { fetchNxCheats(context, selectedGame) }
        addOpt("Índice CNX • Traduções & Mods", "Buscar traduções e pacotes para ${selectedGame.title}") { fetchCnxMods(context, selectedGame) }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(col)
        })
        attachRowNavigation(dialog, rows, accentColor) {}
        dialog.show()
    }

    private fun searchGameBananaMods(context : Context, gameTitle : String) {
        val (loading, body, _) = buildSwitchScaffold(context, "Buscando no GameBanana...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loading.show()

        CoroutineScope(Dispatchers.IO).launch {
            val mods = mutableListOf<RemoteEntry>()
            try {
                val q = URLEncoder.encode(gameTitle, "UTF-8")
                val gameJson = JSONObject(URL("https://gamebanana.com/apiv11/Util/Search/Results?_sModelName=Game&_nPage=1&_sSearchString=$q").readText())
                val records = gameJson.optJSONArray("_aRecords")
                val gameId = if (records != null && records.length() > 0) records.getJSONObject(0).optInt("_idRow", -1) else -1
                if (gameId > 0) {
                    val modJson = JSONObject(URL("https://gamebanana.com/apiv11/Mod/Index?_nPage=1&_nPerpage=15&_aFilters%5BGeneric_Game%5D=$gameId&_sSort=Generic_MostDownloaded").readText())
                    val modRecords = modJson.optJSONArray("_aRecords")
                    if (modRecords != null) {
                        for (i in 0 until modRecords.length()) {
                            val m = modRecords.getJSONObject(i)
                            val name = m.optString("_sName")
                            val url = m.optString("_sProfileUrl")
                            if (name.isNotBlank() && url.startsWith("https://")) mods.add(RemoteEntry(name, url))
                        }
                    }
                }
            } catch (_ : Exception) {}

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (mods.isEmpty()) {
                    Toast.makeText(context, "Nenhum mod encontrado para $gameTitle", Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                showLinkListScreen(context, "GameBanana • $gameTitle", mods)
            }
        }
    }

    private fun fetchNxCheats(context : Context, game : AppItem) {
        val titleId = game.titleId?.uppercase()
        if (titleId.isNullOrBlank()) {
            Toast.makeText(context, "Title ID indisponível", Toast.LENGTH_SHORT).show()
            return
        }
        val (loading, body, _) = buildSwitchScaffold(context, "Buscando Cheats ($titleId)...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loading.show()

        CoroutineScope(Dispatchers.IO).launch {
            var summary = ""
            try {
                val json = JSONObject(URL("https://raw.githubusercontent.com/sthetix/nx-cheats-db/main/cheats/$titleId.json").readText())
                val sb = StringBuilder()
                val keys = json.keys()
                while (keys.hasNext()) {
                    val buildId = keys.next()
                    sb.append("Build: $buildId\n")
                    val section = json.optJSONObject(buildId) ?: continue
                    val cKeys = section.keys()
                    while (cKeys.hasNext()) sb.append(" • ${cKeys.next()}\n")
                    sb.append("\n")
                }
                summary = sb.toString()
            } catch (_ : Exception) {}

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (summary.isBlank()) {
                    Toast.makeText(context, "Nenhum cheat encontrado para $titleId", Toast.LENGTH_SHORT).show()
                } else {
                    val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
                    val (dlg, b, _) = buildSwitchScaffold(context, "Cheats • ${game.title}") {}
                    b.addView(ScrollView(context).apply {
                        addView(TextView(context).apply { text = summary; textSize = 14f; setTextColor(textColor) })
                    })
                    dlg.show()
                }
            }
        }
    }

    private fun fetchCnxMods(context : Context, game : AppItem) {
        val titleId = game.titleId?.uppercase()
        if (titleId.isNullOrBlank()) {
            Toast.makeText(context, "Title ID indisponível", Toast.LENGTH_SHORT).show()
            return
        }
        val (loading, body, _) = buildSwitchScaffold(context, "Buscando no CNX Index...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loading.show()

        CoroutineScope(Dispatchers.IO).launch {
            val entries = mutableListOf<RemoteEntry>()
            try {
                val json = JSONObject(URL("https://raw.githubusercontent.com/gamemoddesignbr/nx-links/master/nx-links-v204.json").readText())
                for (sectionName in listOf("translations", "modifications")) {
                    val arr = json.optJSONArray(sectionName) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        if (!obj.optBoolean("enabled", true)) continue
                        if (obj.toString().contains(titleId, true)) {
                            val name = obj.optString("name", obj.optString("title", "Mod/Tradução"))
                            val url = obj.optString("url", "")
                            if (url.startsWith("https://")) entries.add(RemoteEntry(name, url))
                        }
                    }
                }
            } catch (_ : Exception) {}

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (entries.isEmpty()) {
                    Toast.makeText(context, "Nenhum mod/tradução CNX para $titleId", Toast.LENGTH_SHORT).show()
                } else {
                    showLinkListScreen(context, "CNX • ${game.title}", entries)
                }
            }
        }
    }

    private fun showLinkListScreen(context : Context, title : String, items : List<RemoteEntry>) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
        val (dlg, body, _) = buildSwitchScaffold(context, title) {}
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val rows = mutableListOf<ConsoleRow>()
        items.forEach { entry ->
            val tv = TextView(context).apply {
                text = entry.label
                textSize = 15f
                setTextColor(textColor)
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                setOnClickListener { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.url))) }
            }
            col.addView(tv)
            rows.add(ConsoleRow(entry.label, null, tv) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.url)))
            })
        }
        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(col)
        })
        attachRowNavigation(dlg, rows, accentColor) {}
        dlg.show()
    }

    // =========================================================================
    // 6. OPÇÕES DO JOGO (+ Opções - Fullscreen Switch 2)
    // =========================================================================
    interface GameOptionsCallbacks {
        fun onLaunchGame(item : AppItem)
        fun onOpenGameSettings(item : AppItem)
        fun onPickDlcUpdate(item : AppItem, onDone : () -> Unit)
        fun onPickMod(item : AppItem, onDone : () -> Unit)
        fun onImportSave(item : AppItem, onDone : () -> Unit)
        fun onExportSave(item : AppItem)
        fun onPinShortcut(item : AppItem)
    }

    fun showGameOptionsScreen(context : Context, item : AppItem, callbacks : GameOptionsCallbacks) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Opções do Software") {}

        // Painel Esquerdo: Capa + Metadados do Jogo
        val leftCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.34f)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), (8 * dp).toInt())
        }
        val coverCard = MaterialCardView(context).apply {
            val sz = (128 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            radius = 18 * dp
            cardElevation = 6 * dp
        }
        coverCard.addView(ImageView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(item.bitmapIcon)
        })
        leftCard.addView(coverCard)

        leftCard.addView(TextView(context).apply {
            text = item.title
            textSize = 16f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, (10 * dp).toInt(), 0, (4 * dp).toInt())
        })

        val tid = item.titleId
        val installedVer = if (!tid.isNullOrBlank()) {
            ContentInstaller.getInstalledVersion(context, tid)?.takeIf { it.isNotBlank() } ?: item.version
        } else item.version
        leftCard.addView(TextView(context).apply {
            text = listOfNotNull(tid, installedVer?.let { "v$it" }, item.author).joinToString(" • ")
            textSize = 11.5f
            setTextColor(textColor)
            alpha = 0.72f
            gravity = Gravity.CENTER
        })
        body.addView(leftCard)

        // Painel Direito: Ações do Jogo (100% controle)
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addOptRow(title : String, subtitle : String, enabled : Boolean = true, action : () -> Unit) : TextView {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (enabled) 1f else 0.45f
                setPadding((16 * dp).toInt(), (11 * dp).toInt(), (16 * dp).toInt(), (11 * dp).toInt())
            }
            val tCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            tCol.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(textColor); setTypeface(null, android.graphics.Typeface.BOLD) })
            val subTv = TextView(context).apply { text = subtitle; textSize = 12f; setTextColor(textColor); alpha = 0.72f }
            tCol.addView(subTv)
            row.addView(tCol)
            row.addView(TextView(context).apply { text = "›"; textSize = 20f; setTextColor(accentColor) })

            val safeAction = { if (enabled) action() else Toast.makeText(context, "Indisponível para este arquivo", Toast.LENGTH_SHORT).show() }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); safeAction() }
            rightCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, safeAction))
            return subTv
        }

        addOptRow("Iniciar Software", "Abrir jogo imediatamente", item.loaderResult == LoaderResult.Success) {
            dialog.dismiss()
            callbacks.onLaunchGame(item)
        }

        val updatesSub = addOptRow("Updates e DLCs", "Carregando...") {
            showGameUpdatesDlcScreen(context, item, callbacks) {
                dialog.dismiss()
                showGameOptionsScreen(context, item, callbacks)
            }
        }

        val modsSub = addOptRow("Mods e Cheats", "Carregando...") {
            showGameModsCheatsScreen(context, item, callbacks) {
                dialog.dismiss()
                showGameOptionsScreen(context, item, callbacks)
            }
        }

        addOptRow("Configurações do Jogo", "Ajustes gráficos e sistema específicos deste título", item.loaderResult == LoaderResult.Success) {
            dialog.dismiss()
            callbacks.onOpenGameSettings(item)
        }

        val savesSub = addOptRow("Gerenciar Dados Salvos (Saves)", "Importar, exportar ou excluir save") {
            showGameSavesScreen(context, item, callbacks)
        }

        addOptRow("Fixar Atalho na Tela Inicial", "Adicionar ícone direto na tela inicial do Android") {
            callbacks.onPinShortcut(item)
        }

        fun refreshCounts() {
            if (tid.isNullOrBlank()) {
                updatesSub.text = "Title ID indisponível"
                modsSub.text = "Title ID indisponível"
                return
            }
            val installed = ContentInstaller.listInstalled(context, tid)
            val activeInst = installed.count { it.enabled }
            updatesSub.text = if (installed.isEmpty()) "Nenhum update/DLC instalado (Adicionar .nsp/.xci)" else "${installed.size} instalado(s) • $activeInst ativo(s)"

            val mods = ContentInstaller.listMods(context, tid)
            val activeMods = mods.count { it.enabled }
            modsSub.text = if (mods.isEmpty()) "Nenhum mod local • Baixar online ou instalar .zip" else "${mods.size} mod(s) • $activeMods ativo(s)"

            val hasSave = SaveManagementUtils.saveFolderGameExists(tid)
            savesSub.text = if (hasSave) "Save encontrado • Importar, exportar ou excluir" else "Nenhum save encontrado • Importar arquivo de save"
        }
        refreshCounts()

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.66f)
            addView(rightCol)
        }
        body.addView(scroll)
        attachRowNavigation(dialog, rows, accentColor) {}
        dialog.show()
    }

    private fun showGameUpdatesDlcScreen(
        context : Context,
        item : AppItem,
        callbacks : GameOptionsCallbacks,
        onRefreshParent : () -> Unit
    ) {
        val tid = item.titleId
        if (tid.isNullOrBlank()) {
            Toast.makeText(context, R.string.title_id_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Updates e DLCs • ${item.title}") { onRefreshParent() }
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, 0, 0, (20 * dp).toInt())
        }
        val rows = mutableListOf<ConsoleRow>()

        // Botão Adicionar Update/DLC
        val addRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
        }
        val addCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        addCol.addView(TextView(context).apply { text = "+ Adicionar Update / DLC"; textSize = 15f; setTextColor(accentColor); setTypeface(null, android.graphics.Typeface.BOLD) })
        addCol.addView(TextView(context).apply { text = "Selecionar arquivo .nsp ou .xci do armazenamento"; textSize = 12f; setTextColor(textColor); alpha = 0.72f })
        addRow.addView(addCol)
        val addAction = {
            callbacks.onPickDlcUpdate(item) {
                dialog.dismiss()
                showGameUpdatesDlcScreen(context, item, callbacks, onRefreshParent)
            }
        }
        addRow.setOnClickListener { ConsoleSoundManager.playSelect(); addAction() }
        listCol.addView(addRow)
        rows.add(ConsoleRow("+ Adicionar Update / DLC", null, addRow, addAction))

        val installed = ContentInstaller.listInstalled(context, tid)
        if (installed.isEmpty()) {
            listCol.addView(TextView(context).apply {
                text = "Nenhum update ou DLC instalado ainda."
                textSize = 14f
                setTextColor(textColor)
                alpha = 0.65f
                setPadding((16 * dp).toInt(), (18 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            })
        } else {
            installed.forEach { entry ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
                }
                val kind = if (entry.isUpdate) "Update" else "DLC"
                val tCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                tCol.addView(TextView(context).apply {
                    text = "[$kind] ${entry.name}"
                    textSize = 14.5f
                    setTextColor(textColor)
                })
                tCol.addView(TextView(context).apply {
                    text = "v${entry.version} • ${entry.sizeMb} MB"
                    textSize = 12f
                    setTextColor(textColor)
                    alpha = 0.7f
                })
                val sw = MaterialSwitch(context).apply { isChecked = entry.enabled; isClickable = false }
                val delBtn = TextView(context).apply {
                    text = "Excluir"
                    textSize = 12.5f
                    setTextColor(Color.parseColor("#FF5E8A"))
                    setPadding((14 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                    setOnClickListener {
                        ConsoleSoundManager.playSelect()
                        ContentInstaller.removeInstalled(context, entry.contentTitleId)
                        Toast.makeText(context, R.string.package_deleted, Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        showGameUpdatesDlcScreen(context, item, callbacks, onRefreshParent)
                    }
                }
                row.addView(tCol)
                row.addView(sw)
                row.addView(delBtn)

                val toggleAction = {
                    sw.isChecked = !sw.isChecked
                    ContentInstaller.setInstalledEnabled(context, entry.contentTitleId, sw.isChecked)
                }
                row.setOnClickListener { ConsoleSoundManager.playSelect(); toggleAction() }
                listCol.addView(row)
                rows.add(ConsoleRow(entry.name, null, row, toggleAction))
            }
        }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })
        attachRowNavigation(dialog, rows, accentColor) { onRefreshParent() }
        dialog.show()
    }

    private fun showGameModsCheatsScreen(
        context : Context,
        item : AppItem,
        callbacks : GameOptionsCallbacks,
        onRefreshParent : () -> Unit
    ) {
        val tid = item.titleId
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Mods & Cheats • ${item.title}") { onRefreshParent() }
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, 0, 0, (20 * dp).toInt())
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addAction(title : String, sub : String, highlight : Boolean = false, action : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            }
            val tCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            tCol.addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor(if (highlight) accentColor else textColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            tCol.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.72f })
            row.addView(tCol)
            row.setOnClickListener { ConsoleSoundManager.playSelect(); action() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, sub, row, action))
        }

        if (!tid.isNullOrBlank()) {
            addAction("+ Instalar Mod / Cheat (.zip)", "Adicionar pacote local do armazenamento", highlight = true) {
                callbacks.onPickMod(item) {
                    dialog.dismiss()
                    showGameModsCheatsScreen(context, item, callbacks, onRefreshParent)
                }
            }

            val mods = ContentInstaller.listMods(context, tid)
            mods.forEach { mod ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
                }
                val tCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                tCol.addView(TextView(context).apply { text = mod.name; textSize = 14.5f; setTextColor(textColor) })
                tCol.addView(TextView(context).apply { text = "${mod.files} arquivo(s)"; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
                val sw = MaterialSwitch(context).apply { isChecked = mod.enabled; isClickable = false }
                val delBtn = TextView(context).apply {
                    text = "Excluir"
                    textSize = 12.5f
                    setTextColor(Color.parseColor("#FF5E8A"))
                    setPadding((14 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                    setOnClickListener {
                        ConsoleSoundManager.playSelect()
                        ContentInstaller.removeMod(context, tid, mod.name)
                        Toast.makeText(context, R.string.package_deleted, Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        showGameModsCheatsScreen(context, item, callbacks, onRefreshParent)
                    }
                }
                row.addView(tCol)
                row.addView(sw)
                row.addView(delBtn)
                val toggleMod = {
                    sw.isChecked = !sw.isChecked
                    ContentInstaller.setModEnabled(context, tid, mod.name, sw.isChecked)
                }
                row.setOnClickListener { ConsoleSoundManager.playSelect(); toggleMod() }
                listCol.addView(row)
                rows.add(ConsoleRow(mod.name, null, row, toggleMod))
            }
        }

        addAction("Buscar Mods no GameBanana", "Pesquisar mods da comunidade online") { searchGameBananaMods(context, item.title) }
        addAction("Buscar Cheats (nx-cheats-db)", "Baixar códigos de trapaça para ${item.title}") { fetchNxCheats(context, item) }
        addAction("Buscar no CNX Index", "Baixar pacotes de tradução e extras") { fetchCnxMods(context, item) }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })
        attachRowNavigation(dialog, rows, accentColor) { onRefreshParent() }
        dialog.show()
    }

    private fun showGameSavesScreen(context : Context, item : AppItem, callbacks : GameOptionsCallbacks) {
        val tid = item.titleId
        if (tid.isNullOrBlank()) {
            Toast.makeText(context, R.string.title_id_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Dados Salvos • ${item.title}") {}
        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, 0, 0, (20 * dp).toInt())
        }
        val rows = mutableListOf<ConsoleRow>()
        val hasSave = SaveManagementUtils.saveFolderGameExists(tid)

        fun addSaveRow(title : String, sub : String, enabled : Boolean = true, danger : Boolean = false, action : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (enabled) 1f else 0.45f
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            }
            val tCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            tCol.addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor(if (danger) Color.parseColor("#FF5E8A") else textColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            tCol.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.72f })
            row.addView(tCol)
            val safe = { if (enabled) action() else Toast.makeText(context, R.string.save_data_not_found, Toast.LENGTH_SHORT).show() }
            row.setOnClickListener { ConsoleSoundManager.playSelect(); safe() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, sub, row, safe))
        }

        addSaveRow("Importar Save", "Restaurar arquivo de save (.zip) para este jogo") {
            callbacks.onImportSave(item) {
                dialog.dismiss()
                showGameSavesScreen(context, item, callbacks)
            }
        }
        addSaveRow("Exportar Save", "Fazer backup do progresso atual", enabled = hasSave) {
            callbacks.onExportSave(item)
        }
        addSaveRow("Excluir Save", "Apagar permanentemente os dados salvos deste jogo", enabled = hasSave, danger = true) {
            SaveManagementUtils.deleteSaveFile(tid)
            Toast.makeText(context, "Save excluído", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })
        attachRowNavigation(dialog, rows, accentColor) {}
        dialog.show()
    }


    // =========================================================================
    // 7. CONFIGURAÇÕES DO CONSOLE (Two-Pane Estilo Nintendo Switch 2)
    // =========================================================================
    fun showSettingsHubScreen(
        context : Context,
        onThemeChanged : () -> Unit,
        onOrientationChanged : (Boolean) -> Unit,
        onPickRomFolder : () -> Unit,
        onOpenAdvanced : () -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
        val appSettings = AppSettings(context)
        val emuSettings = EmulationSettings.global

        val (dialog, body, _) = buildSwitchScaffold(context, "Configurações do Console") {}

        val leftPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.34f)
            setPadding(0, 0, (16 * dp).toInt(), 0)
        }
        val rightContainer = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.66f)
        }
        val rightPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        rightContainer.addView(rightPane)
        body.addView(leftScroll)
        body.addView(rightContainer)

        val categories = listOf(
            "Temas do Console",
            "Tela & Desempenho",
            "Controles & Dead Zone",
            "Drivers & Shaders Fase 2",
            "Biblioteca & Sistema"
        )
        var selectedCat = 0
        val catRows = mutableListOf<Triple<LinearLayout, View, TextView>>()

        fun addRightSectionTitle(title : String) {
            rightPane.addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor(accentColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding((4 * dp).toInt(), (4 * dp).toInt(), 0, (10 * dp).toInt())
            })
        }

        fun addRightToggle(title : String, sub : String, init : Boolean, onChange : (Boolean) -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { setColor(surfaceColor); cornerRadius = 12 * dp }
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }
            val tc = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            tc.addView(TextView(context).apply { text = title; textSize = 14.5f; setTextColor(textColor); setTypeface(null, android.graphics.Typeface.BOLD) })
            tc.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.7f })
            val sw = MaterialSwitch(context).apply { isChecked = init; isClickable = false }
            row.addView(tc)
            row.addView(sw)
            row.setOnClickListener {
                ConsoleSoundManager.playSelect()
                sw.isChecked = !sw.isChecked
                onChange(sw.isChecked)
            }
            rightPane.addView(row)
        }

        fun addRightAction(title : String, sub : String, active : Boolean = false, onClick : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(surfaceColor)
                    cornerRadius = 12 * dp
                    if (active) setStroke((2 * dp).toInt(), accentColor)
                }
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }
            row.addView(TextView(context).apply {
                text = if (active) "$title  ✓" else title
                textSize = 14.5f
                setTextColor(if (active) accentColor else textColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            row.addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(textColor); alpha = 0.72f })
            row.setOnClickListener { ConsoleSoundManager.playSelect(); onClick() }
            rightPane.addView(row)
        }

        fun renderRightPane() {
            rightPane.removeAllViews()
            when (selectedCat) {
                0 -> {
                    addRightSectionTitle("Tema da Interface Switch 2")
                    val cur = appSettings.appTheme
                    listOf(
                        0 to ("Branco Básico" to "Visual clássico claro estilo Nintendo Switch 2"),
                        1 to ("Cinza Escuro" to "Tema fosco equilibrado para conforto visual"),
                        2 to ("Preto OLED" to "Preto puro 000000 ideal para telas AMOLED")
                    ).forEach { (idx, pair) ->
                        addRightAction(pair.first, pair.second, active = (cur == idx)) {
                            appSettings.appTheme = idx
                            dialog.dismiss()
                            onThemeChanged()
                        }
                    }
                    addRightToggle("Efeitos Sonoros de Navegação", "Sons táteis ao mover nos menus", true) {}
                }
                1 -> {
                    addRightSectionTitle("Tela, Resolução & Gráficos")
                    addRightToggle("Modo Dock (1080p)", "Renderização em alta resolução de console conectado", emuSettings.isDocked) { emuSettings.isDocked = it }
                    addRightToggle("Rotação Automática", "Permite girar entre paisagem e vertical", ProfileManager.isAutoRotateEnabled(context)) {
                        ProfileManager.setAutoRotateEnabled(context, it)
                        onOrientationChanged(it)
                    }
                    addRightToggle("Taxa Máxima (90Hz / 120Hz)", "Desbloqueia refresh rate alto", emuSettings.maxRefreshRate) { emuSettings.maxRefreshRate = it }
                    addRightToggle("Triple Buffering Forçado", "Suaviza entrega de quadros", emuSettings.forceTripleBuffering) { emuSettings.forceTripleBuffering = it }
                    addRightAction("Abrir Tela & Gráficos Completa", "Proporção, shaders e opções extras de vídeo") {
                        dialog.dismiss()
                        showDisplayGraphicsScreen(context, onOrientationChanged)
                    }
                }
                2 -> {
                    addRightSectionTitle("Controles & Zona Morta")
                    addRightAction("Controles & Dead Zone (${ProfileManager.getLeftDeadZone(context)}% / ${ProfileManager.getRightDeadZone(context)}%)", "Ajustar Dead Zone E/D, Pro Controle 2 e Joy-Con 2") {
                        dialog.dismiss()
                        showControllersScreen(context)
                    }
                    addRightAction("Mapear Botões (Jogadores 1..8)", "Configuração detalhada de teclas e analógicos") {
                        dialog.dismiss()
                        context.startActivity(Intent(context, ControllerActivity::class.java))
                    }
                    addRightAction("Editar Controles na Tela", "Ajustar posição dos botões virtuais") {
                        dialog.dismiss()
                        context.startActivity(Intent(context, OnScreenEditActivity::class.java))
                    }
                }
                3 -> {
                    addRightSectionTitle("Drivers GPU & Compilador Fase 2")
                    addRightAction("Gerenciar Drivers Turnip / Adreno", "Instalar ou alternar drivers personalizados") {
                        dialog.dismiss()
                        showDriversScreen(context)
                    }
                    addRightToggle("Clocks Máximos da GPU", "Prioriza FPS estável em jogos pesados", emuSettings.forceMaxGpuClocks) { emuSettings.forceMaxGpuClocks = it }
                }
                4 -> {
                    addRightSectionTitle("Sistema, ROMs & Preferências Avançadas")
                    addRightAction("Alterar Pasta de Jogos (ROMs)", "Selecionar diretório NSP / XCI / NCA") {
                        dialog.dismiss()
                        onPickRomFolder()
                    }
                    addRightAction("Configurações Avançadas do Skyzu", "Abrir todas as configurações internas (Áudio, CPU, Rede, Logs)") {
                        dialog.dismiss()
                        onOpenAdvanced()
                    }
                }
            }
        }

        fun refreshCategories() {
            catRows.forEachIndexed { idx, (row, bar, tv) ->
                val focused = (idx == selectedCat)
                bar.visibility = if (focused) View.VISIBLE else View.INVISIBLE
                if (focused) {
                    val fill = Color.argb(30, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                    Switch2SelectionDrawable.attachTo(row, cornerRadiusDp = 12f, strokeWidthDp = 2.6f, isCircle = false, fillColor = fill)
                    tv.setTypeface(null, android.graphics.Typeface.BOLD)
                } else {
                    Switch2SelectionDrawable.clearFrom(row, GradientDrawable().apply { setColor(surfaceColor); cornerRadius = 12 * dp })
                    tv.setTypeface(null, android.graphics.Typeface.NORMAL)
                }
            }
            renderRightPane()
        }

        categories.forEachIndexed { idx, title ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (6 * dp).toInt()
                }
            }
            val bar = View(context).apply {
                layoutParams = LinearLayout.LayoutParams((4 * dp).toInt(), (18 * dp).toInt()).apply { marginEnd = (10 * dp).toInt() }
                setBackgroundColor(accentColor)
            }
            val tv = TextView(context).apply { text = title; textSize = 14f; setTextColor(textColor) }
            row.addView(bar); row.addView(tv)
            row.setOnClickListener {
                ConsoleSoundManager.playSelect()
                selectedCat = idx
                refreshCategories()
            }
            catRows.add(Triple(row, bar, tv))
            leftPane.addView(row)
        }

        refreshCategories()

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (selectedCat > 0) { selectedCat--; ConsoleSoundManager.playMove(); refreshCategories() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (selectedCat < categories.lastIndex) { selectedCat++; ConsoleSoundManager.playMove(); refreshCategories() }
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
