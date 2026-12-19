package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.input.ControllerActivity
import org.stratoemu.strato.input.onscreen.OnScreenEditActivity
import org.stratoemu.strato.preference.GpuDriverActivity
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.ProfileManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Overlays fullscreen nativos estilo Nintendo Switch 2 para o Skyzu (org.stratoemu.strato).
 * Compatível 100% com as assinaturas originais chamadas pelo MainActivity.kt:
 * - showProfileScreen(context, onPickGallery, onProfileUpdated)
 * - showControllersScreen(context)
 * - showDisplayGraphicsScreen(context, onOrientationChanged)
 * - showDriversScreen(context)
 * - showModsCheatsScreen(context, selectedGame)
 * E adiciona:
 * - showConsoleSettingsScreen(...) — Configurações 2 níveis (Sidebar ↔ Conteúdo: Temas BRANCO/CINZA/PRETO, Papel de Parede, Tela e Gráficos, Áudio, Console)
 * - showAllSoftwareScreen(...) — Atalho direto para Switch2GroupsOverlay
 * - showAlbumScreen(context) — Álbum com visualizador fullscreen + compartilhamento seguro
 */
object ConsoleMenuOverlay {

    private data class FocusRow(
        val ring: Switch2FocusRingView,
        val view: View,
        val action: () -> Unit,
        val onLeft: (() -> Unit)? = null,
        val onRight: (() -> Unit)? = null
    )

    private data class RemotePackage(
        val title: String,
        val subtitle: String,
        val url: String,
        val thumbUrl: String? = null
    )

    private fun resolveAttrColor(context: Context, attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
    }

    private fun createFullscreenDialog(context: Context): Dialog {
        return Dialog(context, android.R.style.Theme_NoTitleBar_Fullscreen).apply {
            window?.let { w ->
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(w, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    w.attributes.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                val ctrl = WindowInsetsControllerCompat(w, w.decorView)
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
                ctrl.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    private fun buildScaffold(
        context: Context,
        title: String,
        hintText: String,
        onClose: () -> Unit
    ): Triple<Dialog, LinearLayout, Int> {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val bg = resolveAttrColor(context, android.R.attr.colorBackground, Color.parseColor("#2B2D33"))
        val onBg = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)
        val accent = resolveAttrColor(context, com.google.android.material.R.attr.colorPrimary, Color.parseColor("#47C4FF"))
        val divider = Color.argb(38, Color.red(onBg), Color.green(onBg), Color.blue(onBg))

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(px(22f), px(12f), px(22f), px(8f))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2f), 0, px(2f), px(8f))
        }
        header.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = px(3f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(5f), px(21f)).apply { rightMargin = px(10f) }
        })
        header.addView(TextView(context).apply {
            text = title
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        root.addView(header)
        root.addView(View(context).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f)).apply {
                bottomMargin = px(6f)
            }
        })

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(body)

        root.addView(View(context).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f)).apply {
                topMargin = px(6f)
            }
        })
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2f), px(6f), px(2f), 0)
        }
        footer.addView(TextView(context).apply {
            text = hintText
            textSize = 11.5f
            setTextColor(onBg)
            alpha = 0.72f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        footer.addView(TextView(context).apply {
            text = "B Voltar    A OK"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            setOnClickListener {
                ConsoleSoundManager.playBack()
                onClose()
                dialog.dismiss()
            }
        })
        root.addView(footer)

        dialog.setContentView(root)
        return Triple(dialog, body, accent)
    }

    private fun makeRingRow(
        context: Context,
        title: String,
        subtitle: String?,
        rightView: View?,
        onLeft: (() -> Unit)? = null,
        onRight: (() -> Unit)? = null,
        onClick: () -> Unit
    ): FocusRow {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val surface = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#3A3D47"))
        val onBg = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)

        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = px(4f)
            }
        }
        val ring = Switch2FocusRingView(context).apply {
            cornerRadiusDp = 14f
            strokeWidthDp = 2.8f
            visibility = View.INVISIBLE
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14f), px(10f), px(14f), px(10f))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = px(12f).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(px(4f), px(4f), px(4f), px(4f))
            }
            setOnClickListener { onClick() }
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(context).apply {
            text = title
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
        })
        if (!subtitle.isNullOrBlank()) {
            col.addView(TextView(context).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(onBg)
                alpha = 0.72f
            })
        }
        card.addView(col)
        if (rightView != null) card.addView(rightView)

        wrapper.addView(ring)
        wrapper.addView(card)
        return FocusRow(ring, wrapper, onClick, onLeft, onRight)
    }

    private fun attachListNav(
        dialog: Dialog,
        rows: List<FocusRow>,
        extraKey: ((Int, KeyEvent) -> Boolean)? = null,
        onBack: () -> Unit
    ) {
        var idx = 0
        fun refresh() {
            rows.forEachIndexed { i, r ->
                r.ring.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }
        refresh()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (extraKey != null && extraKey(keyCode, event)) return@setOnKeyListener true
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (rows.isNotEmpty()) {
                        idx = (idx + 1) % rows.size
                        ConsoleSoundManager.playMove()
                        refresh()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (rows.isNotEmpty()) {
                        idx = (idx - 1 + rows.size) % rows.size
                        ConsoleSoundManager.playMove()
                        refresh()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val cb = rows.getOrNull(idx)?.onLeft
                    if (cb != null) {
                        cb()
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val cb = rows.getOrNull(idx)?.onRight
                    if (cb != null) {
                        cb()
                        true
                    } else false
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    rows.getOrNull(idx)?.action?.invoke()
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
    // 1. PERFIL MULTI-CONTA (171 avatares em assets/avatars/ + 12 cores + Galeria)
    // =========================================================================
    fun showProfileScreen(context: Context, onPickGallery: () -> Unit, onProfileUpdated: () -> Unit) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val surface = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#3A3D47"))
        val surface2 = resolveAttrColor(context, com.google.android.material.R.attr.colorSurfaceVariant, Color.parseColor("#4D515E"))
        val onBg = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)

        val (dialog, body, accent) = buildScaffold(
            context,
            "Perfil do Jogador",
            "▲/▼: Opção • L/R: Trocar conta • A: Confirmar • Y: Avatares • X: Cor"
        ) { onProfileUpdated() }

        val active = ProfileManager.getActiveAccount(context)
        val accounts = ProfileManager.getAccounts(context)

        // Barra horizontal de Contas (criar / trocar / excluir)
        val accScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, px(8f))
        }
        val accRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        accounts.forEach { acc ->
            val isAct = acc.id == active.id
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(8f), px(5f), px(12f), px(5f))
                background = GradientDrawable().apply {
                    setColor(if (isAct) accent else surface)
                    cornerRadius = px(20f).toFloat()
                    if (isAct) setStroke(px(2f), Color.WHITE)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = px(8f) }
                setOnClickListener {
                    if (!isAct) {
                        ProfileManager.setActiveAccount(context, acc.id)
                        ConsoleSoundManager.playSelect()
                        onProfileUpdated()
                        dialog.dismiss()
                        showProfileScreen(context, onPickGallery, onProfileUpdated)
                    }
                }
            }
            val card = MaterialCardView(context).apply {
                radius = px(14f).toFloat()
                cardElevation = 0f
                layoutParams = LinearLayout.LayoutParams(px(26f), px(26f)).apply { rightMargin = px(7f) }
            }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            ProfileManager.applyAccountAvatar(context, acc, img, card)
            card.addView(img)
            pill.addView(card)
            pill.addView(TextView(context).apply {
                text = acc.name
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (isAct) Color.WHITE else onBg)
            })
            accRow.addView(pill)
        }
        val addBtn = TextView(context).apply {
            text = "+ Nova Conta"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            setPadding(px(12f), px(7f), px(12f), px(7f))
            background = GradientDrawable().apply {
                setColor(surface2)
                cornerRadius = px(18f).toFloat()
            }
            setOnClickListener {
                ConsoleSoundManager.playSelect()
                ConsoleKeyboardDialog.show(context, "", "Nome da Nova Conta") { newName ->
                    ProfileManager.createAccount(context, newName)
                    onProfileUpdated()
                    dialog.dismiss()
                    showProfileScreen(context, onPickGallery, onProfileUpdated)
                }
            }
        }
        accRow.addView(addBtn)
        accScroll.addView(accRow)
        body.addView(accScroll)

        // Split: preview à esquerda + ações à direita (zero scroll cortado!)
        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Preview grande do avatar ativo
        val previewBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = px(16f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(172f), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(12f)
            }
        }
        val bigCard = MaterialCardView(context).apply {
            radius = px(44f).toFloat()
            cardElevation = 0f
            strokeColor = accent
            strokeWidth = px(3f)
            layoutParams = LinearLayout.LayoutParams(px(88f), px(88f))
        }
        val bigImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ProfileManager.applyAccountAvatar(context, active, bigImg, bigCard)
        bigCard.addView(bigImg)
        previewBox.addView(bigCard)
        previewBox.addView(TextView(context).apply {
            text = active.name
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            gravity = Gravity.CENTER
            setPadding(0, px(10f), 0, px(2f))
        })
        previewBox.addView(TextView(context).apply {
            text = "${accounts.size} conta(s)"
            textSize = 11.5f
            setTextColor(accent)
            setTypeface(null, Typeface.BOLD)
        })
        split.addView(previewBox)

        // Lista de ações à direita
        val rows = mutableListOf<FocusRow>()
        val listCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        rows += makeRingRow(context, "Renomear Conta", "Editar nome via teclado Switch 2", null) {
            ConsoleSoundManager.playSelect()
            ConsoleKeyboardDialog.show(context, active.name, "Nome do Perfil") { newName ->
                ProfileManager.setUserName(context, newName)
                onProfileUpdated()
                dialog.dismiss()
                showProfileScreen(context, onPickGallery, onProfileUpdated)
            }
        }
        rows += makeRingRow(context, "Galeria de Avatares (171)", "Escolher ícone oficial em assets/avatars/", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            showAvatarPickerDialog(context) {
                onProfileUpdated()
                showProfileScreen(context, onPickGallery, onProfileUpdated)
            }
        }
        rows += makeRingRow(context, "Cor de Fundo do Avatar (12)", "Paleta oficial Switch 2", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            showAvatarColorDialog(context) {
                onProfileUpdated()
                showProfileScreen(context, onPickGallery, onProfileUpdated)
            }
        }
        rows += makeRingRow(context, "Escolher Foto da Galeria", "Importar imagem do armazenamento", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            onPickGallery()
        }
        if (accounts.size > 1) {
            rows += makeRingRow(context, "Excluir Conta Atual", "Remove '${active.name}' do console", null) {
                if (ProfileManager.deleteAccount(context, active.id)) {
                    ConsoleSoundManager.playBack()
                    onProfileUpdated()
                    dialog.dismiss()
                    showProfileScreen(context, onPickGallery, onProfileUpdated)
                } else {
                    ConsoleSoundManager.playError()
                }
            }
        }

        rows.forEach { listCol.addView(it.view) }
        split.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            addView(listCol)
        })
        body.addView(split)

        attachListNav(
            dialog = dialog,
            rows = rows,
            extraKey = { kc, _ ->
                when (kc) {
                    KeyEvent.KEYCODE_BUTTON_R1 -> {
                        val curIdx = accounts.indexOfFirst { it.id == active.id }.coerceAtLeast(0)
                        val next = accounts[(curIdx + 1) % accounts.size]
                        ProfileManager.setActiveAccount(context, next.id)
                        ConsoleSoundManager.playMove(pan = 0.3f)
                        onProfileUpdated()
                        dialog.dismiss()
                        showProfileScreen(context, onPickGallery, onProfileUpdated)
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_L1 -> {
                        val curIdx = accounts.indexOfFirst { it.id == active.id }.coerceAtLeast(0)
                        val prev = accounts[(curIdx - 1 + accounts.size) % accounts.size]
                        ProfileManager.setActiveAccount(context, prev.id)
                        ConsoleSoundManager.playMove(pan = -0.3f)
                        onProfileUpdated()
                        dialog.dismiss()
                        showProfileScreen(context, onPickGallery, onProfileUpdated)
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_Y -> {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        showAvatarPickerDialog(context) {
                            onProfileUpdated()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_X -> {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        showAvatarColorDialog(context) {
                            onProfileUpdated()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                        true
                    }
                    else -> false
                }
            },
            onBack = { onProfileUpdated() }
        )
        dialog.show()
    }

    private fun showAvatarPickerDialog(context: Context, onDone: () -> Unit) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val avatars = ProfileManager.listAssetAvatars(context)
        val bgColor = ProfileManager.getAvatarBgColor(context)
        val (dialog, body, _) = buildScaffold(
            context,
            "Avatares (${avatars.size})",
            "◀/▶/▲/▼: Navegar • A: Selecionar • B: Voltar"
        ) { onDone() }

        if (avatars.isEmpty()) {
            body.gravity = Gravity.CENTER
            body.addView(TextView(context).apply {
                text = "Nenhum arquivo em assets/avatars/"
                setTextColor(resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE))
                textSize = 14f
            })
            attachListNav(dialog, emptyList()) { onDone() }
            dialog.show()
            return
        }

        val cols = 7
        val grid = GridLayout(context).apply {
            columnCount = cols
            clipChildren = false
            clipToPadding = false
            setPadding(px(2f), px(6f), px(2f), px(10f))
        }
        val rings = mutableListOf<Switch2FocusRingView>()
        val wraps = mutableListOf<FrameLayout>()
        var idx = avatars.indexOf(ProfileManager.getActiveAccount(context).avatarAsset).coerceAtLeast(0)

        fun refresh() {
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) wraps[i].parent?.requestChildFocus(wraps[i], wraps[i])
            }
        }

        avatars.forEachIndexed { i, file ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = px(68f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(3f), px(3f), px(3f), px(3f))
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                isCircle = true
                strokeWidthDp = 2.6f
                showWhiteInnerRim = false
                visibility = View.INVISIBLE
            }
            val card = MaterialCardView(context).apply {
                radius = px(28f).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(bgColor)
                layoutParams = FrameLayout.LayoutParams(px(56f), px(56f), Gravity.CENTER)
                setOnClickListener {
                    ProfileManager.setAssetAvatar(context, file)
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                }
            }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            CoroutineScope(Dispatchers.IO).launch {
                val bmp = ProfileManager.loadAssetAvatar(context, file)
                if (bmp != null) withContext(Dispatchers.Main) { img.setImageBitmap(bmp) }
            }
            card.addView(img)
            wrap.addView(ring)
            wrap.addView(card)
            grid.addView(wrap)
            rings += ring
            wraps += wrap
        }

        body.addView(ScrollView(context).apply { addView(grid) })
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % avatars.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + avatars.size) % avatars.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + cols).coerceAtMost(avatars.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - cols).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAssetAvatar(context, avatars[idx])
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    onDone()
                    true
                }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    private fun showAvatarColorDialog(context: Context, onDone: () -> Unit) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val colors = ProfileManager.avatarBgColors
        val (dialog, body, _) = buildScaffold(
            context,
            "Cor de Fundo do Avatar",
            "◀/▶/▲/▼: Escolher cor • A: Aplicar • B: Voltar"
        ) { onDone() }

        val cols = 6
        val grid = GridLayout(context).apply {
            columnCount = cols
            clipChildren = false
            clipToPadding = false
            setPadding(px(12f), px(22f), px(12f), px(12f))
        }
        val rings = mutableListOf<Switch2FocusRingView>()
        var idx = colors.indexOf(ProfileManager.getAvatarBgColor(context)).coerceAtLeast(0)
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }

        colors.forEachIndexed { i, color ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = px(82f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(6f), px(6f), px(6f), px(6f))
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                isCircle = true
                strokeWidthDp = 3f
                showWhiteInnerRim = false
                visibility = View.INVISIBLE
            }
            val swatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(px(2f), Color.argb(70, 0, 0, 0))
                }
                layoutParams = FrameLayout.LayoutParams(px(58f), px(58f), Gravity.CENTER)
                setOnClickListener {
                    ProfileManager.setAvatarBgColor(context, color)
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                }
            }
            wrap.addView(ring)
            wrap.addView(swatch)
            grid.addView(wrap)
            rings += ring
        }
        body.gravity = Gravity.CENTER
        body.addView(grid)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % colors.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + colors.size) % colors.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + cols).coerceAtMost(colors.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - cols).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAvatarBgColor(context, colors[idx])
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    onDone()
                    true
                }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    // =========================================================================
    // 2. CONFIGURAÇÕES 2 NÍVEIS (Sidebar ↔ Conteúdo estilo Nintendo Switch 2)
    // =========================================================================
    fun showConsoleSettingsScreen(
        context: Context,
        onThemeChanged: (Int) -> Unit,
        onWallpaperChanged: () -> Unit,
        onPickWallpaper: () -> Unit,
        onOrientationChanged: (Boolean) -> Unit
    ) {
        val appSettings = AppSettings(context)
        val emuSettings = EmulationSettings.global
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val surface = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#3A3D47"))
        val onBg = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)

        val (dialog, body, accent) = buildScaffold(
            context,
            "Configurações do Sistema",
            "▲/▼: Navegar • A / ▶: Entrar • ◀ / B: Voltar"
        ) {}

        val categories = listOf("Temas e Fundo", "Tela e Gráficos", "Áudio", "Console")
        var catIdx = 0
        var pane = 0 // 0 = sidebar, 1 = content
        var contentIdx = 0
        val currentRows = mutableListOf<FocusRow>()
        val catRings = mutableListOf<Switch2FocusRingView>()
        val catLabels = mutableListOf<TextView>()

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8f), px(8f), px(8f), px(8f))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = px(14f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(178f), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(14f)
            }
        }
        val contentScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        val contentCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        contentScroll.addView(contentCol)

        fun refreshFocus() {
            catRings.forEachIndexed { i, r ->
                r.visibility = if (pane == 0 && i == catIdx) View.VISIBLE else View.INVISIBLE
                catLabels[i].setTextColor(if (i == catIdx) accent else onBg)
            }
            currentRows.forEachIndexed { i, r ->
                r.ring.visibility = if (pane == 1 && i == contentIdx) View.VISIBLE else View.INVISIBLE
                if (pane == 1 && i == contentIdx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }

        fun addToggleRow(title: String, sub: String, initial: Boolean, onChange: (Boolean) -> Unit) {
            val sw = MaterialSwitch(context).apply { isChecked = initial; isClickable = false }
            currentRows += makeRingRow(
                context, title, sub, sw,
                onLeft = {
                    sw.isChecked = false
                    ConsoleSoundManager.playToggle(false)
                    onChange(false)
                },
                onRight = {
                    sw.isChecked = true
                    ConsoleSoundManager.playToggle(true)
                    onChange(true)
                }
            ) {
                sw.isChecked = !sw.isChecked
                ConsoleSoundManager.playToggle(sw.isChecked)
                onChange(sw.isChecked)
            }
        }

        fun addCycleRow(title: String, sub: String, options: Array<String>, startIdx: Int, onChange: (Int) -> Unit) {
            var cur = startIdx.coerceIn(0, options.lastIndex)
            val tv = TextView(context).apply {
                text = "◀  ${options[cur]}  ▶"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
            }
            fun step(delta: Int) {
                cur = (cur + delta + options.size) % options.size
                tv.text = "◀  ${options[cur]}  ▶"
                ConsoleSoundManager.playMove(pan = delta * 0.2f)
                onChange(cur)
            }
            currentRows += makeRingRow(
                context, title, sub, tv,
                onLeft = { step(-1) },
                onRight = { step(1) },
                onClick = { step(1) }
            )
        }

        fun rebuildContent() {
            contentCol.removeAllViews()
            currentRows.clear()
            contentIdx = 0

            when (catIdx) {
                0 -> { // TEMAS & PLANO DE FUNDO
                    val themeNames = arrayOf("BRANCO", "CINZA", "PRETO")
                    addCycleRow("Tema do Console", "Altera a paleta nativa do Skyzu (appTheme)", themeNames, appSettings.appTheme) { idx ->
                        appSettings.appTheme = idx
                        dialog.dismiss()
                        onThemeChanged(idx)
                    }
                    val presets = arrayOf("none", "waves", "aurora", "neon", "grid")
                    val presetLabels = arrayOf("Padrão", "Ondas", "Aurora", "Neon", "Grade")
                    val curPresetIdx = presets.indexOf(ProfileManager.getWallpaperPreset(context)).coerceAtLeast(0)
                    addCycleRow("Plano de Fundo", "Estilo visual da tela HOME", presetLabels, curPresetIdx) { idx ->
                        ProfileManager.setWallpaperPreset(context, presets[idx])
                        onWallpaperChanged()
                    }
                    addToggleRow("Fundo Dinâmico", "Ativa animação suave no papel de parede", ProfileManager.isDynamicWallpaper(context)) {
                        ProfileManager.setDynamicWallpaper(context, it)
                        onWallpaperChanged()
                    }
                    currentRows += makeRingRow(context, "Escolher Papel de Parede da Galeria", "Usa imagem salva localmente no aparelho", null) {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        onPickWallpaper()
                    }
                    if (ProfileManager.hasCustomWallpaper(context)) {
                        currentRows += makeRingRow(context, "Limpar Papel de Parede", "Volta ao tema sólido padrão", null) {
                            ProfileManager.clearCustomWallpaper(context)
                            ConsoleSoundManager.playBack()
                            onWallpaperChanged()
                            rebuildContent()
                        }
                    }
                }
                1 -> { // TELA E GRÁFICOS
                    addToggleRow("Rotação Automática", "Permitir retrato e paisagem", ProfileManager.isAutoRotateEnabled(context)) {
                        ProfileManager.setAutoRotateEnabled(context, it)
                        onOrientationChanged(it)
                    }
                    addToggleRow("Modo Dock (1080p)", "Resolução interna de TV", emuSettings.isDocked) { emuSettings.isDocked = it }
                    addToggleRow("Taxa 90Hz / 120Hz", "Desbloqueia taxas mais altas", emuSettings.maxRefreshRate) { emuSettings.maxRefreshRate = it }
                    addToggleRow("Clocks Máximos GPU", "Desempenho máximo em Adreno", emuSettings.forceMaxGpuClocks) { emuSettings.forceMaxGpuClocks = it }
                    addToggleRow("Mostrar FPS / RAM", "Medidor durante o jogo", emuSettings.perfStats) { emuSettings.perfStats = it }
                    addCycleRow("Upscaler", "Filtro de imagem", arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"), emuSettings.upscalerMode) { emuSettings.upscalerMode = it }
                    addCycleRow("Predefinição FSR", "Nitidez e desempenho", arrayOf("Desempenho", "Qualidade", "Nitidez Máxima"), emuSettings.upscalerPreset) { emuSettings.upscalerPreset = it }
                    addCycleRow("Anti-aliasing", "Suavização de bordas", arrayOf("Desligado", "FXAA"), emuSettings.antiAliasingMode) { emuSettings.antiAliasingMode = it }
                    val scaleLabels = EmulationSettings.OUTPUT_SCALES_PERCENT.map { "${it / 100f}x" }.toTypedArray()
                    addCycleRow("Escala de Saída", "Resolução final apresentada", scaleLabels, emuSettings.outputScaleIndex) { emuSettings.outputScaleIndex = it }
                }
                2 -> { // ÁUDIO
                    addToggleRow("Efeitos Sonoros de Navegação", "Sons estéreo estilo Switch 2", ConsoleSoundManager.enabled) {
                        ConsoleSoundManager.setEnabled(context, it)
                    }
                    val volPct = (ConsoleSoundManager.volume * 100).toInt()
                    val volText = TextView(context).apply {
                        text = "$volPct%"
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(accent)
                        setPadding(px(8f), 0, 0, 0)
                    }
                    val seek = SeekBar(context).apply {
                        max = 100
                        progress = volPct
                        layoutParams = LinearLayout.LayoutParams(px(145f), ViewGroup.LayoutParams.WRAP_CONTENT)
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                                volText.text = "$p%"
                                ConsoleSoundManager.setVolume(context, p / 100f)
                            }
                            override fun onStartTrackingTouch(sb: SeekBar?) {}
                            override fun onStopTrackingTouch(sb: SeekBar?) { ConsoleSoundManager.playSelect() }
                        })
                    }
                    val volWrap = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(seek)
                        addView(volText)
                    }
                    currentRows += makeRingRow(
                        context,
                        "Volume dos Sons",
                        "◀/▶ ajusta 10% • A alterna entre 0%, 50% e 100%",
                        volWrap,
                        onLeft = {
                            val next = (ConsoleSoundManager.volume - 0.1f).coerceAtLeast(0f)
                            ConsoleSoundManager.setVolume(context, next)
                            seek.progress = (next * 100).toInt()
                            ConsoleSoundManager.playMove(pan = -0.25f)
                        },
                        onRight = {
                            val next = (ConsoleSoundManager.volume + 0.1f).coerceAtMost(1f)
                            ConsoleSoundManager.setVolume(context, next)
                            seek.progress = (next * 100).toInt()
                            ConsoleSoundManager.playMove(pan = 0.25f)
                        }
                    ) {
                        val next = when {
                            ConsoleSoundManager.volume < 0.25f -> 0.5f
                            ConsoleSoundManager.volume < 0.75f -> 1f
                            else -> 0f
                        }
                        ConsoleSoundManager.setVolume(context, next)
                        seek.progress = (next * 100).toInt()
                        ConsoleSoundManager.playSelect()
                    }
                    addToggleRow("Desativar Áudio dos Jogos", "Silencia saída do emulador", emuSettings.isAudioOutputDisabled) {
                        emuSettings.isAudioOutputDisabled = it
                    }
                }
                3 -> { // CONSOLE
                    val langs = arrayOf("Japonês", "Inglês (US)", "Francês", "Alemão", "Italiano", "Espanhol", "Português")
                    addCycleRow("Idioma do Sistema", "Idioma enviado aos jogos", langs, emuSettings.systemLanguage.coerceIn(0, langs.lastIndex)) {
                        emuSettings.systemLanguage = it
                    }
                    currentRows += makeRingRow(context, "Interface Nativa", "Skyzu Switch 2 • Kotlin + XML", null) {
                        ConsoleSoundManager.playSelect()
                        Toast.makeText(context, "Skyzu Switch 2 Native UI ativa", Toast.LENGTH_SHORT).show()
                    }
                    currentRows += makeRingRow(context, "Pasta de Jogos Atual", appSettings.searchLocation.ifBlank { "Não configurada" }, null) {
                        ConsoleSoundManager.playSelect()
                    }
                }
            }
            currentRows.forEach { contentCol.addView(it.view) }
            refreshFocus()
        }

        categories.forEachIndexed { i, name ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = px(4f) }
            }
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 12f
                strokeWidthDp = 2.6f
                visibility = View.INVISIBLE
            }
            val label = TextView(context).apply {
                text = name
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(14f), px(11f), px(14f), px(11f))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(px(3f), px(3f), px(3f), px(3f)) }
                setOnClickListener {
                    catIdx = i
                    pane = 1
                    ConsoleSoundManager.playSelect()
                    rebuildContent()
                }
            }
            wrap.addView(ring)
            wrap.addView(label)
            sidebar.addView(wrap)
            catRings += ring
            catLabels += label
        }

        split.addView(sidebar)
        split.addView(contentScroll)
        body.addView(split)

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (pane == 0) {
                        catIdx = (catIdx + 1) % categories.size
                        ConsoleSoundManager.playMove()
                        rebuildContent()
                    } else if (currentRows.isNotEmpty()) {
                        contentIdx = (contentIdx + 1) % currentRows.size
                        ConsoleSoundManager.playMove()
                        refreshFocus()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (pane == 0) {
                        catIdx = (catIdx - 1 + categories.size) % categories.size
                        ConsoleSoundManager.playMove()
                        rebuildContent()
                    } else if (currentRows.isNotEmpty()) {
                        contentIdx = (contentIdx - 1 + currentRows.size) % currentRows.size
                        ConsoleSoundManager.playMove()
                        refreshFocus()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (pane == 0) {
                        pane = 1
                        ConsoleSoundManager.playSelect()
                        refreshFocus()
                    } else {
                        currentRows.getOrNull(contentIdx)?.onRight?.invoke()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (pane == 1) {
                        val cb = currentRows.getOrNull(contentIdx)?.onLeft
                        if (cb != null) {
                            cb()
                        } else {
                            pane = 0
                            ConsoleSoundManager.playBack()
                            refreshFocus()
                        }
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (pane == 0) {
                        pane = 1
                        ConsoleSoundManager.playSelect()
                        refreshFocus()
                    } else {
                        currentRows.getOrNull(contentIdx)?.action?.invoke()
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (pane == 1) {
                        pane = 0
                        ConsoleSoundManager.playBack()
                        refreshFocus()
                    } else {
                        ConsoleSoundManager.playBack()
                        dialog.dismiss()
                    }
                    true
                }
                else -> false
            }
        }

        rebuildContent()
        dialog.show()
    }

    // =========================================================================
    // 3. CONTROLES (Perfis separados: Pro Controle, Joy-Con (E), Joy-Con (D))
    // =========================================================================
    fun showControllersScreen(context: Context) {
        val appSettings = AppSettings(context)
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val surface = resolveAttrColor(context, com.google.android.material.R.attr.colorSurface, Color.parseColor("#3A3D47"))
        val onBg = resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE)

        val (dialog, body, accent) = buildScaffold(
            context,
            "Controles e Sensores",
            "▲/▼: Navegar • L/R: Trocar perfil • A: Alternar / Abrir"
        ) {}

        val profiles = listOf(
            "Pro Controle" to "L/R, ZL/ZR, A/B/X/Y, Analógicos, +, −, Captura",
            "Joy-Con (E)" to "SL/SR, L/ZL, Analógico E, Direcional, −, Captura",
            "Joy-Con (D)" to "SL/SR, R/ZR, Analógico D, A/B/X/Y, +, HOME"
        )
        var profileIdx = 0
        val chipViews = mutableListOf<TextView>()
        val descTv = TextView(context).apply {
            textSize = 12f
            setTextColor(accent)
            setTypeface(null, Typeface.BOLD)
            setPadding(px(4f), px(2f), px(4f), px(8f))
        }

        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(2f), 0, px(4f))
        }
        fun refreshProfiles() {
            chipViews.forEachIndexed { i, tv ->
                val act = i == profileIdx
                tv.setTextColor(if (act) Color.WHITE else onBg)
                tv.background = GradientDrawable().apply {
                    setColor(if (act) accent else surface)
                    cornerRadius = px(18f).toFloat()
                }
            }
            descTv.text = "Botões do ${profiles[profileIdx].first}: ${profiles[profileIdx].second}"
        }
        profiles.forEachIndexed { i, (label, _) ->
            val tv = TextView(context).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(14f), px(7f), px(14f), px(7f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = px(8f) }
                setOnClickListener {
                    profileIdx = i
                    ConsoleSoundManager.playMove()
                    refreshProfiles()
                }
            }
            chipRow.addView(tv)
            chipViews += tv
        }
        body.addView(chipRow)
        body.addView(descTv)

        val rows = mutableListOf<FocusRow>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun addToggle(title: String, sub: String, initial: Boolean, onChange: (Boolean) -> Unit) {
            val sw = MaterialSwitch(context).apply { isChecked = initial; isClickable = false }
            rows += makeRingRow(context, title, sub, sw) {
                sw.isChecked = !sw.isChecked
                ConsoleSoundManager.playToggle(sw.isChecked)
                onChange(sw.isChecked)
            }
        }

        addToggle("Mapeamento Automático", "Reconhece Bluetooth / USB (Pro Controle, Xbox, Joy-Con)", appSettings.autoMapControllers) {
            appSettings.autoMapControllers = it
        }
        addToggle("Controles Virtuais na Tela", "Mostrar botões táteis dentro do jogo", appSettings.onScreenControl) {
            appSettings.onScreenControl = it
        }
        addToggle("Vibração Háptica", "Resposta tátil nos botões virtuais", appSettings.onScreenControlFeedback) {
            appSettings.onScreenControlFeedback = it
        }
        rows += makeRingRow(context, "Mapear Botões e Dead Zone", "Abrir configurador nativo de ${profiles[profileIdx].first}", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            context.startActivity(Intent(context, ControllerActivity::class.java))
        }
        rows += makeRingRow(context, "Editar Layout na Tela", "Reposicionar controles virtuais", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            context.startActivity(Intent(context, OnScreenEditActivity::class.java))
        }

        rows.forEach { col.addView(it.view) }
        body.addView(ScrollView(context).apply { addView(col) })
        refreshProfiles()
        attachListNav(
            dialog = dialog,
            rows = rows,
            extraKey = { kc, _ ->
                when (kc) {
                    KeyEvent.KEYCODE_BUTTON_R1 -> {
                        profileIdx = (profileIdx + 1) % profiles.size
                        ConsoleSoundManager.playMove(pan = 0.25f)
                        refreshProfiles()
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_L1 -> {
                        profileIdx = (profileIdx - 1 + profiles.size) % profiles.size
                        ConsoleSoundManager.playMove(pan = -0.25f)
                        refreshProfiles()
                        true
                    }
                    else -> false
                }
            },
            onBack = {}
        )
        dialog.show()
    }

    // =========================================================================
    // 4. TELA E GRÁFICOS (Compatível com assinatura original + ◀/▶ bidirecional)
    // =========================================================================
    fun showDisplayGraphicsScreen(context: Context, onOrientationChanged: (Boolean) -> Unit) {
        val settings = EmulationSettings.global
        val (dialog, body, accent) = buildScaffold(
            context,
            "Tela e Gráficos",
            "▲/▼: Navegar • ◀/▶ ou A: Avançar / Voltar opção"
        ) {}
        val rows = mutableListOf<FocusRow>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun addToggle(title: String, sub: String, initial: Boolean, onChange: (Boolean) -> Unit) {
            val sw = MaterialSwitch(context).apply { isChecked = initial; isClickable = false }
            rows += makeRingRow(
                context, title, sub, sw,
                onLeft = { sw.isChecked = false; ConsoleSoundManager.playToggle(false); onChange(false) },
                onRight = { sw.isChecked = true; ConsoleSoundManager.playToggle(true); onChange(true) }
            ) {
                sw.isChecked = !sw.isChecked
                ConsoleSoundManager.playToggle(sw.isChecked)
                onChange(sw.isChecked)
            }
        }

        fun addCycle(title: String, sub: String, options: Array<String>, startIdx: Int, onChange: (Int) -> Unit) {
            var cur = startIdx.coerceIn(0, options.lastIndex)
            val tv = TextView(context).apply {
                text = "◀  ${options[cur]}  ▶"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
            }
            fun step(delta: Int) {
                cur = (cur + delta + options.size) % options.size
                tv.text = "◀  ${options[cur]}  ▶"
                ConsoleSoundManager.playMove(pan = delta * 0.2f)
                onChange(cur)
            }
            rows += makeRingRow(context, title, sub, tv, onLeft = { step(-1) }, onRight = { step(1) }) { step(1) }
        }

        addToggle("Rotação Automática", "Permitir retrato e paisagem", ProfileManager.isAutoRotateEnabled(context)) {
            ProfileManager.setAutoRotateEnabled(context, it)
            onOrientationChanged(it)
        }
        addToggle("Modo Dock (1080p)", "Resolução interna de TV", settings.isDocked) { settings.isDocked = it }
        addToggle("Taxa 90Hz / 120Hz", "Desbloqueia taxas mais altas", settings.maxRefreshRate) { settings.maxRefreshRate = it }
        addToggle("Clocks Máximos GPU", "Desempenho máximo em Adreno", settings.forceMaxGpuClocks) { settings.forceMaxGpuClocks = it }
        addToggle("Mostrar FPS / RAM", "Medidor durante o jogo", settings.perfStats) { settings.perfStats = it }
        addCycle("Upscaler", "Filtro de imagem", arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"), settings.upscalerMode) { settings.upscalerMode = it }
        addCycle("Predefinição FSR", "Equilíbrio entre nitidez e suavidade", arrayOf("Desempenho", "Qualidade", "Nitidez Máxima"), settings.upscalerPreset) { settings.upscalerPreset = it }
        addCycle("Anti-aliasing", "Suavização de bordas", arrayOf("Desligado", "FXAA"), settings.antiAliasingMode) { settings.antiAliasingMode = it }
        val scaleLabels = EmulationSettings.OUTPUT_SCALES_PERCENT.map { "${it / 100f}x" }.toTypedArray()
        addCycle("Escala de Saída", "Resolução final apresentada", scaleLabels, settings.outputScaleIndex) { settings.outputScaleIndex = it }

        rows.forEach { col.addView(it.view) }
        body.addView(ScrollView(context).apply { addView(col) })
        attachListNav(dialog, rows) {}
        dialog.show()
    }

    // =========================================================================
    // 5. DRIVERS DE GPU
    // =========================================================================
    fun showDriversScreen(context: Context) {
        val (dialog, body, _) = buildScaffold(context, "Drivers de GPU", "▲/▼: Navegar • A: Baixar / Abrir") {}
        val rows = mutableListOf<FocusRow>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        rows += makeRingRow(context, "Drivers Instalados", "Selecionar ou remover drivers Vulkan locais", null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            context.startActivity(Intent(context, GpuDriverActivity::class.java))
        }
        val repos = listOf(
            "K11MCH1/AdrenoToolsDrivers" to "Turnip (Adreno 6xx / 7xx)",
            "MrPurple666/purple-turnip" to "Purple Turnip",
            "whitebelyash/AdrenoToolsDrivers" to "Adreno 8xx",
            "zenithblue-oss/panvk-kbase-android" to "PanVK (Mali)"
        )
        repos.forEach { (repo, label) ->
            rows += makeRingRow(context, label, "Download direto: $repo", null) {
                ConsoleSoundManager.playSelect()
                dialog.dismiss()
                downloadLatestGithubDriver(context, repo, label)
            }
        }

        rows.forEach { col.addView(it.view) }
        body.addView(ScrollView(context).apply { addView(col) })
        attachListNav(dialog, rows) {}
        dialog.show()
    }

    private fun downloadLatestGithubDriver(context: Context, repo: String, label: String) {
        val (loading, body, _) = buildScaffold(context, "Buscando $label...", "Aguarde") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loading.show()
        CoroutineScope(Dispatchers.IO).launch {
            val found = mutableListOf<RemotePackage>()
            try {
                val json = JSONObject(URL("https://api.github.com/repos/$repo/releases/latest").readText())
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name")
                        val dl = a.optString("browser_download_url")
                        if (name.endsWith(".zip", true) && dl.startsWith("https://")) {
                            found += RemotePackage(name, label, dl)
                        }
                    }
                }
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (found.isEmpty()) {
                    Toast.makeText(context, "Nenhum pacote encontrado em $repo", Toast.LENGTH_SHORT).show()
                } else {
                    showDownloadList(context, label, found, "drivers")
                }
            }
        }
    }

    // =========================================================================
    // 6. MODS, CHEATS & TRADUÇÕES (Roteia para Switch2GameBananaOverlay + CNX direto)
    // =========================================================================
    fun showModsCheatsScreen(context: Context, selectedGame: AppItem?) {
        val title = selectedGame?.title ?: "Mods e Traduções"
        val (dialog, body, _) = buildScaffold(
            context,
            "GameBanana & Traduções • $title",
            "▲/▼: Navegar • A: Abrir (download direto no console)"
        ) {}
        val rows = mutableListOf<FocusRow>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        rows += makeRingRow(
            context,
            "GameBanana (Fotos, Filtros e Downloads)",
            "Cards com thumbnails reais, busca (Y) e download direto _aFiles",
            null
        ) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            Switch2GameBananaOverlay.show(context, selectedGame?.title)
        }

        val cnxSubtitle = if (selectedGame != null) {
            "Download direto para ${selectedGame.titleId ?: selectedGame.title}"
        } else {
            "Listar e pesquisar traduções PT-BR direto no console"
        }
        rows += makeRingRow(context, "Traduções PT-BR (CNX)", cnxSubtitle, null) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            fetchCnxTranslations(context, selectedGame, "")
        }

        rows += makeRingRow(context, "Buscar Tradução CNX (Teclado Switch 2)", "Pesquisar por nome do jogo ou TitleID", null) {
            ConsoleSoundManager.playSelect()
            ConsoleKeyboardDialog.show(context, selectedGame?.title ?: "", "Buscar Tradução CNX") { query ->
                dialog.dismiss()
                fetchCnxTranslations(context, selectedGame, query)
            }
        }

        rows.forEach { col.addView(it.view) }
        body.addView(ScrollView(context).apply { addView(col) })
        attachListNav(dialog, rows) {}
        dialog.show()
    }

    private fun fetchCnxTranslations(context: Context, game: AppItem?, searchQuery: String) {
        val tid = game?.titleId?.uppercase().orEmpty()
        val q = searchQuery.trim().lowercase()
        val (loading, body, _) = buildScaffold(context, "Traduções PT-BR (CNX)", "Buscando...") {}
        body.gravity = Gravity.CENTER
        body.addView(ProgressBar(context))
        loading.show()
        CoroutineScope(Dispatchers.IO).launch {
            val found = mutableListOf<RemotePackage>()
            try {
                val json = JSONObject(
                    URL("https://raw.githubusercontent.com/gamemoddesignbr/nx-links/master/nx-links-v204.json").readText()
                )
                for (sec in listOf("translations", "modifications")) {
                    val arr = json.optJSONArray(sec) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        if (!obj.optBoolean("enabled", true)) continue
                        val blob = obj.toString().lowercase()
                        val matchesTid = tid.isBlank() || blob.contains(tid.lowercase())
                        val matchesQuery = q.isBlank() || blob.contains(q)
                        if (matchesTid && matchesQuery) {
                            val name = obj.optString("name", obj.optString("title", "Pacote CNX"))
                            val url = obj.optString("url", "")
                            if (url.startsWith("https://")) found += RemotePackage(name, "CNX • $sec", url)
                        }
                    }
                }
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (found.isEmpty()) {
                    Toast.makeText(context, "Nenhuma tradução encontrada", Toast.LENGTH_SHORT).show()
                } else {
                    val label = if (game != null) "CNX • ${game.title}" else "CNX • Traduções PT-BR"
                    showDownloadList(context, label, found, "translations")
                }
            }
        }
    }

    private fun showDownloadList(context: Context, title: String, items: List<RemotePackage>, folderName: String) {
        val (dialog, body, accent) = buildScaffold(context, title, "▲/▼: Navegar • A: Baixar no Console") {}
        val rows = mutableListOf<FocusRow>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        items.forEach { item ->
            val badge = TextView(context).apply {
                text = "Baixar"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
            }
            rows += makeRingRow(context, item.title, item.subtitle, badge) {
                downloadDirectToConsole(context, item, folderName, badge)
            }
        }
        rows.forEach { col.addView(it.view) }
        body.addView(ScrollView(context).apply { addView(col) })
        attachListNav(dialog, rows) {}
        dialog.show()
    }

    private fun downloadDirectToConsole(context: Context, pkg: RemotePackage, folderName: String, badge: TextView) {
        badge.text = "Baixando..."
        ConsoleSoundManager.playSelect()
        CoroutineScope(Dispatchers.IO).launch {
            var ok = false
            try {
                var finalUrl = pkg.url
                var fileName = pkg.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48) + ".zip"
                if (finalUrl.startsWith("gb://mod/")) {
                    val modId = finalUrl.removePrefix("gb://mod/")
                    val detailJson = JSONObject(URL("https://gamebanana.com/apiv11/Mod/$modId/ProfilePage").readText())
                    val files = detailJson.optJSONArray("_aFiles")
                    val first = if (files != null && files.length() > 0) files.getJSONObject(0) else null
                    val dlUrl = first?.optString("_sDownloadUrl", "").orEmpty()
                    if (dlUrl.startsWith("https://")) {
                        finalUrl = dlUrl
                        val remoteName = first?.optString("_sFile", "").orEmpty()
                        if (remoteName.isNotBlank()) fileName = remoteName
                    } else {
                        throw IllegalStateException("No downloadable file")
                    }
                }
                val targetDir = File(context.getExternalFilesDir(null), "skyzu_$folderName").apply { mkdirs() }
                val outFile = File(targetDir, fileName)
                val conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 20000
                }
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                ok = outFile.exists() && outFile.length() > 0
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                if (ok) {
                    badge.text = "Salvo ✓"
                    ConsoleSoundManager.playToggle(true)
                    Toast.makeText(context, "Salvo no console: ${pkg.title}", Toast.LENGTH_SHORT).show()
                } else {
                    badge.text = "Falhou"
                    ConsoleSoundManager.playError()
                    Toast.makeText(context, "Link indisponível para download direto", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // =========================================================================
    // 7. TODOS OS SOFTWARES & GRUPOS (Atalho direto para Switch2GroupsOverlay)
    // =========================================================================
    fun showAllSoftwareScreen(context: Context, allGames: List<AppItem>, onLaunchGame: (AppItem) -> Unit) {
        Switch2GroupsOverlay.show(context, allGames, onLaunchGame)
    }

    // =========================================================================
    // 8. ÁLBUM NATIVO COM VISUALIZADOR FULLSCREEN (Compartilhamento FileProvider seguro)
    // =========================================================================
    fun showAlbumScreen(context: Context) {
        val dir = File(context.getExternalFilesDir(null), "skyzu_album").apply { mkdirs() }
        val files = dir.listFiles()?.filter { it.extension.lowercase() in listOf("png", "jpg", "jpeg", "mp4") }
            ?.sortedByDescending { it.lastModified() }?.toMutableList() ?: mutableListOf()

        val (dialog, body, _) = buildScaffold(
            context,
            "Álbum (${files.size})",
            "A: Visualizar • Y: Compartilhar • X: Excluir"
        ) {}
        if (files.isEmpty()) {
            body.gravity = Gravity.CENTER
            body.addView(TextView(context).apply {
                text = "Nenhuma captura ainda.\nUse o botão físico Captura/Share do controle."
                gravity = Gravity.CENTER
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(resolveAttrColor(context, com.google.android.material.R.attr.colorOnBackground, Color.WHITE))
                alpha = 0.72f
            })
            attachListNav(dialog, emptyList()) {}
            dialog.show()
            return
        }

        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val cols = 3
        val grid = GridLayout(context).apply {
            columnCount = cols
            clipChildren = false
            clipToPadding = false
            setPadding(0, px(6f), 0, px(10f))
        }
        val rings = mutableListOf<Switch2FocusRingView>()
        val cells = mutableListOf<FrameLayout>()
        var focusIdx = 0

        fun refreshFocus() {
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == focusIdx) View.VISIBLE else View.INVISIBLE
                if (i == focusIdx) cells[i].parent?.requestChildFocus(cells[i], cells[i])
            }
        }

        fun shareFile(file: File) {
            try {
                val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = if (file.extension.lowercase() == "mp4") "video/mp4" else "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Compartilhar captura"))
            } catch (_: Exception) {
                Toast.makeText(context, "Salvo em: ${file.absolutePath}", Toast.LENGTH_SHORT).show()
            }
        }

        fun openViewer(startIdx: Int) {
            var vIdx = startIdx
            val viewer = createFullscreenDialog(context)
            val wrap = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            val caption = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(16f), px(10f), px(16f), px(10f))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
                setBackgroundColor(Color.argb(150, 0, 0, 0))
            }
            fun showCurrent() {
                if (files.isEmpty()) {
                    viewer.dismiss()
                    dialog.dismiss()
                    showAlbumScreen(context)
                    return
                }
                val f = files[vIdx]
                img.setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                caption.text = "${vIdx + 1}/${files.size}  •  ${f.nameWithoutExtension}    ◀/▶ Trocar • Y Compartilhar • X Excluir • B Fechar"
            }
            showCurrent()
            wrap.addView(img)
            wrap.addView(caption)
            viewer.setContentView(wrap)
            viewer.setOnKeyListener { _, kc, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (kc) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        vIdx = (vIdx + 1) % files.size
                        ConsoleSoundManager.playMove(pan = 0.2f)
                        showCurrent()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        vIdx = (vIdx - 1 + files.size) % files.size
                        ConsoleSoundManager.playMove(pan = -0.2f)
                        showCurrent()
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_Y -> {
                        shareFile(files[vIdx])
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_X -> {
                        files[vIdx].delete()
                        files.removeAt(vIdx)
                        vIdx = vIdx.coerceAtMost((files.size - 1).coerceAtLeast(0))
                        ConsoleSoundManager.playBack()
                        showCurrent()
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                        ConsoleSoundManager.playBack()
                        viewer.dismiss()
                        true
                    }
                    else -> false
                }
            }
            viewer.show()
        }

        files.forEachIndexed { i, f ->
            val cell = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = px(118f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(5f), px(5f), px(5f), px(5f))
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 12f
                strokeWidthDp = 2.8f
                visibility = View.INVISIBLE
            }
            val thumb = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ).apply { setMargins(px(4f), px(4f), px(4f), px(4f)) }
                setOnClickListener {
                    focusIdx = i
                    refreshFocus()
                    ConsoleSoundManager.playSelect()
                    openViewer(i)
                }
            }
            cell.addView(ring)
            cell.addView(thumb)
            grid.addView(cell)
            rings += ring
            cells += cell
        }
        body.addView(ScrollView(context).apply { addView(grid) })

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { focusIdx = (focusIdx + 1) % files.size; ConsoleSoundManager.playMove(0.2f); refreshFocus(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { focusIdx = (focusIdx - 1 + files.size) % files.size; ConsoleSoundManager.playMove(-0.2f); refreshFocus(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { focusIdx = (focusIdx + cols).coerceAtMost(files.lastIndex); ConsoleSoundManager.playMove(); refreshFocus(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { focusIdx = (focusIdx - cols).coerceAtLeast(0); ConsoleSoundManager.playMove(); refreshFocus(); true }
                KeyEvent.KEYCODE_BUTTON_Y -> { files.getOrNull(focusIdx)?.let { shareFile(it) }; true }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    files.getOrNull(focusIdx)?.let {
                        it.delete()
                        ConsoleSoundManager.playBack()
                        dialog.dismiss()
                        showAlbumScreen(context)
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ConsoleSoundManager.playSelect()
                    openViewer(focusIdx)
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
        refreshFocus()
        dialog.show()
    }
}
