package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.util.TypedValue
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
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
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
import org.stratoemu.strato.input.ControllerActivity
import org.stratoemu.strato.input.onscreen.OnScreenEditActivity
import org.stratoemu.strato.preference.GpuDriverActivity
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.GpuDriverInstallResult
import org.stratoemu.strato.utils.ProfileManager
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
                row.view.background = if (focused) {
                    GradientDrawable().apply {
                        setColor(Color.argb(35, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                        cornerRadius = 18f
                        setStroke(4, accentColor)
                    }
                } else null
            }
        }
        refresh()

        var lastRepeat = 0L
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val now = System.currentTimeMillis()
            if (event.repeatCount > 0 && now - lastRepeat < 110L) return@setOnKeyListener true
            lastRepeat = now

            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (idx > 0) {
                        idx--
                        ConsoleSoundManager.playMove()
                        refresh()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (idx < rows.lastIndex) {
                        idx++
                        ConsoleSoundManager.playMove()
                        refresh()
                    }
                    true
                }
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
    // 1. TELA DE PERFIL DO USUÁRIO (Estilo Switch 2)
    // =========================================================================
    fun showProfileScreen(context : Context, onPickGallery : () -> Unit, onProfileUpdated : () -> Unit) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val surfaceColor = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#25252B"))
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))

        val (dialog, body, _) = buildSwitchScaffold(context, "Perfil de Usuário") { onProfileUpdated() }

        // Painel Esquerdo: Prévia ao vivo do Avatar + Nome + Opções
        val leftPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.36f)
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), (8 * dp).toInt())
        }

        val previewCard = MaterialCardView(context).apply {
            val sz = (104 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            radius = sz / 2f
            strokeWidth = (3 * dp).toInt()
            strokeColor = accentColor
        }
        val previewAvatar = ImageView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        previewCard.addView(previewAvatar)
        leftPane.addView(previewCard)

        val nameDisplay = TextView(context).apply {
            text = ProfileManager.getUserName(context)
            textSize = 18f
            setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
        }
        leftPane.addView(nameDisplay)

        fun refreshPreview() {
            nameDisplay.text = ProfileManager.getUserName(context)
            ProfileManager.applyAvatar(context, previewAvatar, previewCard)
            onProfileUpdated()
        }
        refreshPreview()

        val editNameBtn = TextView(context).apply {
            text = "Editar Nome"
            textSize = 14f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            setBackgroundColor(surfaceColor)
            setPadding((18 * dp).toInt(), (10 * dp).toInt(), (18 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * dp).toInt()
            }
            setOnClickListener {
                ConsoleSoundManager.playSelect()
                ConsoleKeyboardDialog.show(context, ProfileManager.getUserName(context)) { newName ->
                    ProfileManager.setUserName(context, newName)
                    refreshPreview()
                }
            }
        }
        leftPane.addView(editNameBtn)

        val galleryBtn = TextView(context).apply {
            text = "Foto da Galeria"
            textSize = 14f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            setBackgroundColor(surfaceColor)
            setPadding((18 * dp).toInt(), (10 * dp).toInt(), (18 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * dp).toInt()
            }
            setOnClickListener {
                ConsoleSoundManager.playSelect()
                dialog.dismiss()
                onPickGallery()
            }
        }
        leftPane.addView(galleryBtn)

        body.addView(leftPane)

        // Painel Direito: Cor de Fundo + Grade de 172 Avatares com indicador nítido
        val rightPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.64f)
        }

        rightPane.addView(TextView(context).apply {
            text = "Cor de Fundo do Ícone"
            textSize = 13f
            setTextColor(textColor)
            alpha = 0.8f
            setPadding(0, 0, 0, (6 * dp).toInt())
        })

        val swatchRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val swatchViews = mutableListOf<View>()
        var selectedColor = ProfileManager.getAvatarBgColor(context)

        fun refreshSwatches() {
            ProfileManager.avatarBgColors.forEachIndexed { idx, col ->
                val active = (col == selectedColor)
                swatchViews[idx].background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(col)
                    setStroke(if (active) (3.5f * dp).toInt() else (1.5f * dp).toInt(), if (active) accentColor else Color.GRAY)
                }
                swatchViews[idx].scaleX = if (active) 1.15f else 1.0f
                swatchViews[idx].scaleY = if (active) 1.15f else 1.0f
            }
        }

        val swSize = (32 * dp).toInt()
        ProfileManager.avatarBgColors.forEach { color ->
            val v = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(swSize, swSize).apply { setMargins((5 * dp).toInt(), (4 * dp).toInt(), (5 * dp).toInt(), (4 * dp).toInt()) }
                setOnClickListener {
                    ConsoleSoundManager.playSelect()
                    selectedColor = color
                    ProfileManager.setAvatarBgColor(context, color)
                    refreshSwatches()
                    refreshPreview()
                }
            }
            swatchViews.add(v)
            swatchRow.addView(v)
        }
        refreshSwatches()
        rightPane.addView(HorizontalScrollView(context).apply { addView(swatchRow) })

        val avatars = ProfileManager.listAssetAvatars(context)
        rightPane.addView(TextView(context).apply {
            text = "Personagens (${avatars.size})"
            textSize = 13f
            setTextColor(textColor)
            alpha = 0.8f
            setPadding(0, (10 * dp).toInt(), 0, (6 * dp).toInt())
        })

        var selectedAvatarIdx = avatars.indexOf(
            context.getSharedPreferences("skyzu_console_prefs", Context.MODE_PRIVATE).getString("profile_avatar_asset", avatars.firstOrNull() ?: "")
        ).coerceAtLeast(0)

        val cellSz = (58 * dp).toInt()
        lateinit var gridAdapter : android.widget.BaseAdapter
        gridAdapter = object : android.widget.BaseAdapter() {
            override fun getCount() = avatars.size
            override fun getItem(position : Int) = avatars[position]
            override fun getItemId(position : Int) = position.toLong()
            override fun getView(position : Int, convertView : View?, parent : ViewGroup?) : View {
                val frame = (convertView as? FrameLayout) ?: FrameLayout(context).apply {
                    layoutParams = android.widget.AbsListView.LayoutParams(cellSz, cellSz)
                    val iv = ImageView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setPadding((5 * dp).toInt(), (5 * dp).toInt(), (5 * dp).toInt(), (5 * dp).toInt())
                    }
                    addView(iv)
                }
                val iv = frame.getChildAt(0) as ImageView
                iv.setBackgroundColor(selectedColor)
                iv.setImageBitmap(ProfileManager.loadAssetAvatar(context, avatars[position]))
                val isSel = (position == selectedAvatarIdx)
                frame.background = if (isSel) {
                    GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = 12f
                        setStroke((3 * dp).toInt(), accentColor)
                    }
                } else null
                return frame
            }
        }

        val gridView = GridView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            numColumns = 6
            verticalSpacing = (6 * dp).toInt()
            horizontalSpacing = (6 * dp).toInt()
            adapter = gridAdapter
            setSelection(selectedAvatarIdx)
            setOnItemClickListener { _, _, position, _ ->
                ConsoleSoundManager.playSelect()
                selectedAvatarIdx = position
                ProfileManager.setAssetAvatar(context, avatars[position])
                gridAdapter.notifyDataSetChanged()
                refreshPreview()
            }
        }
        rightPane.addView(gridView)
        body.addView(rightPane)

        // Navegação por controle dentro do Perfil (D-Pad navega na grade, X = Editar Nome, Y = Cor, B = Voltar)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (selectedAvatarIdx < avatars.lastIndex) {
                        selectedAvatarIdx++
                        ConsoleSoundManager.playMove()
                        gridView.smoothScrollToPosition(selectedAvatarIdx)
                        gridAdapter.notifyDataSetChanged()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (selectedAvatarIdx > 0) {
                        selectedAvatarIdx--
                        ConsoleSoundManager.playMove()
                        gridView.smoothScrollToPosition(selectedAvatarIdx)
                        gridAdapter.notifyDataSetChanged()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (selectedAvatarIdx + 6 <= avatars.lastIndex) {
                        selectedAvatarIdx += 6
                        ConsoleSoundManager.playMove()
                        gridView.smoothScrollToPosition(selectedAvatarIdx)
                        gridAdapter.notifyDataSetChanged()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (selectedAvatarIdx - 6 >= 0) {
                        selectedAvatarIdx -= 6
                        ConsoleSoundManager.playMove()
                        gridView.smoothScrollToPosition(selectedAvatarIdx)
                        gridAdapter.notifyDataSetChanged()
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> {
                    ConsoleSoundManager.playSelect()
                    ProfileManager.setAssetAvatar(context, avatars[selectedAvatarIdx])
                    refreshPreview()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    editNameBtn.performClick()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    val nextColIdx = (ProfileManager.avatarBgColors.indexOf(selectedColor) + 1) % ProfileManager.avatarBgColors.size
                    selectedColor = ProfileManager.avatarBgColors[nextColIdx]
                    ConsoleSoundManager.playSelect()
                    ProfileManager.setAvatarBgColor(context, selectedColor)
                    refreshSwatches()
                    gridAdapter.notifyDataSetChanged()
                    refreshPreview()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    onProfileUpdated()
                    dialog.dismiss()
                    true
                }
                else -> false
            }
        }

        dialog.show()
    }

    // =========================================================================
    // 2. TELA DE CONTROLES (Estilo Switch 2 Fullscreen)
    // =========================================================================
    fun showControllersScreen(context : Context) {
        val dp = context.resources.displayMetrics.density
        val textColor = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accentColor = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#00C2FF"))
        val appSettings = AppSettings(context)

        val (dialog, body, _) = buildSwitchScaffold(context, "Controles & Sensores") {}

        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val rows = mutableListOf<ConsoleRow>()

        fun addToggleRow(title : String, subtitle : String, initial : Boolean, onChange : (Boolean) -> Unit) {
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

        fun addActionRow(title : String, subtitle : String, onClick : () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            }
            row.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(accentColor); setTypeface(null, android.graphics.Typeface.BOLD) })
            row.addView(TextView(context).apply { text = subtitle; textSize = 12f; setTextColor(textColor); alpha = 0.75f })
            row.setOnClickListener { ConsoleSoundManager.playSelect(); onClick() }
            listCol.addView(row)
            rows.add(ConsoleRow(title, subtitle, row, onClick))
        }

        addToggleRow("Mapeamento Automático (Plug & Play)", "Reconhece controles Bluetooth/USB automaticamente", appSettings.autoMapControllers) {
            appSettings.autoMapControllers = it
        }
        addToggleRow("Controles na Tela", "Exibe botões virtuais sobre o jogo", appSettings.onScreenControl) {
            appSettings.onScreenControl = it
        }
        addToggleRow("Vibração nos Controles Virtuais", "Feedback háptico ao tocar nos botões", appSettings.onScreenControlFeedback) {
            appSettings.onScreenControlFeedback = it
        }
        addActionRow("Configurar Botões & Perfis (Jogador 1..8)", "Abrir mapeamento completo de botões e analógicos") {
            dialog.dismiss()
            context.startActivity(Intent(context, ControllerActivity::class.java))
        }
        addActionRow("Editar Layout na Tela", "Reposicionar botões virtuais na tela") {
            dialog.dismiss()
            context.startActivity(Intent(context, OnScreenEditActivity::class.java))
        }

        body.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            addView(listCol)
        })

        attachRowNavigation(dialog, rows, accentColor) {}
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
}
