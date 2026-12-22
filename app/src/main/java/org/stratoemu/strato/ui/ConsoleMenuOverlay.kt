package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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
import com.google.android.material.card.MaterialCardView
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
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.ProfileManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Overlays fullscreen 100% nativos (Kotlin + Canvas + Views) estilo Nintendo Switch 2 para o Skyzu.
 * Zero WebView, zero Compose. 100% operável por controle (D-Pad, L/R, A, B, X, Y).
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

    private fun px(context: Context, dp: Float): Int = Switch2UiKit.px(context, dp)

    private fun makeValueCycleRow(
        context: Context,
        title: String,
        subtitle: String?,
        options: Array<String>,
        initialIndex: Int,
        onChanged: (Int) -> Unit
    ): Triple<FocusRow, () -> Unit, () -> Unit> {
        val p = Switch2UiKit.palette(context)
        var idx = initialIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        val valueTv = TextView(context).apply {
            text = "<  ${options.getOrElse(idx) { "" }}  >"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            gravity = Gravity.CENTER
            setPadding(px(context, 10f), px(context, 5f), px(context, 10f), px(context, 5f))
            background = GradientDrawable().apply {
                setColor(p.surface2)
                cornerRadius = px(context, 9f).toFloat()
            }
        }
        fun step(delta: Int) {
            if (options.isEmpty()) return
            idx = (idx + delta + options.size) % options.size
            valueTv.text = "<  ${options[idx]}  >"
            ConsoleSoundManager.playMove(if (delta > 0) 0.25f else -0.25f)
            onChanged(idx)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, valueTv) { step(1) }
        val row = FocusRow(ring, wrap, { step(1) }, { step(-1) }, { step(1) })
        return Triple(row, { step(-1) }, { step(1) })
    }

    private fun makeToggleRow(
        context: Context,
        title: String,
        subtitle: String?,
        initial: Boolean,
        onChanged: (Boolean) -> Unit
    ): FocusRow {
        val tg = Switch2UiKit.Switch2ToggleView(context, initial)
        val act = {
            val next = !tg.isChecked
            tg.isChecked = next
            ConsoleSoundManager.playToggle(next)
            onChanged(next)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, tg, act)
        return FocusRow(ring, wrap, act, { if (tg.isChecked) act() }, { if (!tg.isChecked) act() })
    }

    private fun makeActionRow(
        context: Context,
        title: String,
        subtitle: String?,
        rightLabel: String = "Abrir ›",
        rightColor: Int? = null,
        onClick: () -> Unit
    ): FocusRow {
        val p = Switch2UiKit.palette(context)
        val badge = TextView(context).apply {
            text = rightLabel
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(rightColor ?: p.accent)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, badge, onClick)
        return FocusRow(ring, wrap, onClick)
    }

    private fun makeSliderRow(
        context: Context,
        title: String,
        subtitle: String?,
        initialPct: Int,
        minPct: Int = 0,
        maxPct: Int = 50,
        step: Int = 5,
        suffix: String = "%",
        onChanged: (Int) -> Unit
    ): FocusRow {
        val p = Switch2UiKit.palette(context)
        var current = initialPct.coerceIn(minPct, maxPct)
        val rightBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val seek = SeekBar(context).apply {
            max = (maxPct - minPct).coerceAtLeast(1)
            progress = current - minPct
            layoutParams = LinearLayout.LayoutParams(px(context, 118f), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val valTv = TextView(context).apply {
            text = "$current$suffix"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(px(context, 44f), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                current = minPct + prog
                valTv.text = "$current$suffix"
                if (fromUser) onChanged(current)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        rightBox.addView(seek)
        rightBox.addView(valTv)

        fun adjust(delta: Int) {
            current = (current + delta).coerceIn(minPct, maxPct)
            seek.progress = current - minPct
            valTv.text = "$current$suffix"
            ConsoleSoundManager.playMove(if (delta > 0) 0.2f else -0.2f)
            onChanged(current)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, rightBox) { adjust(step) }
        return FocusRow(ring, wrap, { adjust(step) }, { adjust(-step) }, { adjust(step) })
    }

    private fun attachRowListKeys(
        dialog: Dialog,
        rows: List<FocusRow>,
        onBack: () -> Unit = {}
    ) {
        if (rows.isEmpty()) return
        var idx = 0
        fun refresh() {
            rows.forEachIndexed { i, r ->
                r.ring.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + rows.size) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { rows[idx].onLeft?.invoke(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { rows[idx].onRight?.invoke(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { rows[idx].action(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); onBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
    }

    // ==================== 1. PERFIL DE <NOME> (Sidebar + Painel Direito Switch 2) ====================
    fun showProfileScreen(context: Context, onPickGallery: () -> Unit, onProfileUpdated: () -> Unit) {
        val activeAcc = ProfileManager.getActiveAccount(context)
        val sections = listOf("Perfil", "Convites", "Amigos", "Editar Perfil")
        var secIdx = 0
        var pane = 0 // 0 = sidebar, 1 = content
        var contentIdx = 0

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Perfil de ${activeAcc.name.uppercase()}",
            leftHint = "▲/▼: Navegar • ◀/▶: Painel • L/R: Conta",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Sidebar esquerda
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, px(context, 4f), px(context, 12f), 0)
            layoutParams = LinearLayout.LayoutParams(px(context, 196f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val sideRings = mutableListOf<Switch2FocusRingView>()
        val sideBgs = mutableListOf<TextView>()

        // Painel direito rolável
        val rightScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            clipChildren = false
            clipToPadding = false
        }
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(px(context, 6f), px(context, 4f), px(context, 6f), px(context, 12f))
        }
        rightScroll.addView(rightCol)

        split.addView(sidebar)
        split.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(px(context, 1f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 12f)
            }
        })
        split.addView(rightScroll)
        body.addView(split)

        val contentRows = mutableListOf<FocusRow>()

        fun refreshFocus() {
            sideRings.forEachIndexed { i, r ->
                val isSelected = i == secIdx
                r.visibility = if (pane == 0 && isSelected) View.VISIBLE else View.INVISIBLE
                sideBgs[i].setTextColor(if (isSelected) p.accent else p.text)
                sideBgs[i].background = GradientDrawable().apply {
                    setColor(if (isSelected) p.surface else Color.TRANSPARENT)
                    cornerRadius = px(context, 11f).toFloat()
                }
            }
            contentRows.forEachIndexed { i, r ->
                r.ring.visibility = if (pane == 1 && i == contentIdx) View.VISIBLE else View.INVISIBLE
                if (pane == 1 && i == contentIdx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }

        fun renderSection() {
            rightCol.removeAllViews()
            contentRows.clear()
            contentIdx = 0
            val acc = ProfileManager.getActiveAccount(context)
            val accounts = ProfileManager.getAccounts(context)
            val friendCode = ProfileManager.getFriendCode(context)

            when (secIdx) {
                0 -> { // Perfil
                    val hero = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(px(context, 18f), px(context, 18f), px(context, 18f), px(context, 18f))
                        background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(context, 16f).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = px(context, 12f)
                        }
                    }
                    val avCard = MaterialCardView(context).apply {
                        radius = px(context, 38f).toFloat()
                        cardElevation = 0f
                        strokeWidth = px(context, 2.5f)
                        strokeColor = Color.WHITE
                        layoutParams = LinearLayout.LayoutParams(px(context, 76f), px(context, 76f)).apply { rightMargin = px(context, 16f) }
                    }
                    val avImg = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                    ProfileManager.applyAccountAvatar(context, acc, avImg, avCard)
                    avCard.addView(avImg)
                    hero.addView(avCard)

                    val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    info.addView(TextView(context).apply { text = acc.name; textSize = 20f; setTypeface(null, Typeface.BOLD); setTextColor(p.text) })
                    info.addView(TextView(context).apply { text = "Código de Amigo: $friendCode"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent); setPadding(0, px(context, 4f), 0, 0) })
                    info.addView(TextView(context).apply { text = "${accounts.size} conta(s) no console • L/R para alternar"; textSize = 11.5f; setTextColor(p.muted); setPadding(0, px(context, 2f), 0, 0) })
                    hero.addView(info)
                    rightCol.addView(hero)

                    val switchRow = makeActionRow(context, "Trocar Conta Ativa", "Atualmente: ${acc.name} (${accounts.indexOfFirst { it.id == acc.id } + 1}/${accounts.size})", "Trocar ›") {
                        if (accounts.size > 1) {
                            val next = accounts[(accounts.indexOfFirst { it.id == acc.id } + 1) % accounts.size]
                            ProfileManager.setActiveAccount(context, next.id)
                            ConsoleSoundManager.playMove(0.25f)
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        } else {
                            Toast.makeText(context, "Crie uma nova conta abaixo para alternar", Toast.LENGTH_SHORT).show()
                        }
                    }
                    contentRows += switchRow; rightCol.addView(switchRow.view)

                    val addRow = makeActionRow(context, "+ Criar Nova Conta", "Adiciona um novo perfil de jogador no Skyzu", "Criar ›") {
                        ConsoleSoundManager.playSelect()
                        ConsoleKeyboardDialog.show(context, "", "Nome da Nova Conta") { newName ->
                            ProfileManager.createAccount(context, newName)
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                    }
                    contentRows += addRow; rightCol.addView(addRow.view)

                    val editShortcut = makeActionRow(context, "Editar Perfil e Avatar", "Nome, 171 ícones, 12 cores e foto da galeria", "Editar ›") {
                        secIdx = 3; pane = 1; ConsoleSoundManager.playSelect(); renderSection()
                    }
                    contentRows += editShortcut; rightCol.addView(editShortcut.view)
                }
                1 -> { // Convites
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(context, 22f), px(context, 24f), px(context, 22f), px(context, 24f))
                        background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(context, 16f).toFloat() }
                    }
                    card.addView(TextView(context).apply { text = "Convites do Sistema"; textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text) })
                    card.addView(TextView(context).apply { text = "Nenhum convite online pendente no momento.\nSeu código de amigo local: $friendCode"; textSize = 13f; setTextColor(p.muted); setPadding(0, px(context, 8f), 0, 0) })
                    rightCol.addView(card)
                }
                2 -> { // Amigos
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(context, 22f), px(context, 24f), px(context, 22f), px(context, 24f))
                        background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(context, 16f).toFloat() }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(context, 10f) }
                    }
                    card.addView(TextView(context).apply { text = "Perfis Locais do Console"; textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text) })
                    card.addView(TextView(context).apply { text = "Cada conta salva nome, cor e avatar próprios no Skyzu."; textSize = 12.5f; setTextColor(p.muted); setPadding(0, px(context, 4f), 0, 0) })
                    rightCol.addView(card)

                    accounts.forEach { a ->
                        val isCur = a.id == acc.id
                        val r = makeActionRow(context, a.name, if (isCur) "Conta ativa" else "Toque ou aperte A para entrar", if (isCur) "Ativa ✓" else "Usar ›", if (isCur) Color.parseColor("#22C55E") else p.accent) {
                            ProfileManager.setActiveAccount(context, a.id)
                            ConsoleSoundManager.playSelect()
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                        contentRows += r; rightCol.addView(r.view)
                    }
                }
                3 -> { // Editar Perfil
                    val renameRow = makeActionRow(context, "Renomear Conta", "Nome atual: ${acc.name} (teclado Switch 2)", "Editar ›") {
                        ConsoleSoundManager.playSelect()
                        ConsoleKeyboardDialog.show(context, acc.name, "Nome do Perfil") { newName ->
                            ProfileManager.setUserName(context, newName)
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                    }
                    contentRows += renameRow; rightCol.addView(renameRow.view)

                    val avRow = makeActionRow(context, "Galeria de Avatares (171)", "Escolha um ícone em assets/avatars/", "Abrir ›") {
                        ConsoleSoundManager.playSelect()
                        showAvatarPickerDialog(context) {
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                    }
                    contentRows += avRow; rightCol.addView(avRow.view)

                    val colorRow = makeActionRow(context, "Cor de Fundo do Avatar (12)", "Paleta oficial Switch 2", "Escolher ›") {
                        ConsoleSoundManager.playSelect()
                        showAvatarColorDialog(context) {
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                    }
                    contentRows += colorRow; rightCol.addView(colorRow.view)

                    val galRow = makeActionRow(context, "Escolher Foto da Galeria", "Importar imagem do aparelho", "Abrir ›") {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        onPickGallery()
                    }
                    contentRows += galRow; rightCol.addView(galRow.view)

                    if (accounts.size > 1) {
                        val delRow = makeActionRow(context, "Excluir Esta Conta", "Remove '${acc.name}' da lista local", "Excluir", Color.parseColor("#EF4444")) {
                            ProfileManager.deleteAccount(context, acc.id)
                            ConsoleSoundManager.playBack()
                            onProfileUpdated()
                            dialog.dismiss()
                            showProfileScreen(context, onPickGallery, onProfileUpdated)
                        }
                        contentRows += delRow; rightCol.addView(delRow.view)
                    }
                }
            }
            refreshFocus()
        }

        sections.forEachIndexed { i, label ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(context, 4f)
                }
            }
            val ring = Switch2FocusRingView(context).apply { cornerRadiusDp = 13f; strokeWidthDp = 2.7f; visibility = View.INVISIBLE }
            val tv = TextView(context).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(context, 14f), px(context, 11f), px(context, 14f), px(context, 11f))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
                setOnClickListener {
                    secIdx = i; pane = 0; ConsoleSoundManager.playMove(); renderSection()
                }
            }
            wrap.addView(ring); wrap.addView(tv); sidebar.addView(wrap)
            sideRings += ring; sideBgs += tv
        }

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> {
                    val accs = ProfileManager.getAccounts(context)
                    if (accs.size > 1) {
                        val cur = accs.indexOfFirst { it.id == ProfileManager.getActiveAccount(context).id }.coerceAtLeast(0)
                        val step = if (kc == KeyEvent.KEYCODE_BUTTON_R1) 1 else -1
                        ProfileManager.setActiveAccount(context, accs[(cur + step + accs.size) % accs.size].id)
                        ConsoleSoundManager.playMove(if (step > 0) 0.3f else -0.3f)
                        onProfileUpdated()
                        dialog.dismiss()
                        showProfileScreen(context, onPickGallery, onProfileUpdated)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (pane == 0) { secIdx = (secIdx + 1) % sections.size; ConsoleSoundManager.playMove(); renderSection() }
                    else if (contentRows.isNotEmpty()) { contentIdx = (contentIdx + 1) % contentRows.size; ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (pane == 0) { secIdx = (secIdx - 1 + sections.size) % sections.size; ConsoleSoundManager.playMove(); renderSection() }
                    else if (contentRows.isNotEmpty()) { contentIdx = (contentIdx - 1 + contentRows.size) % contentRows.size; ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (pane == 0 && contentRows.isNotEmpty()) { pane = 1; ConsoleSoundManager.playMove(0.25f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (pane == 1) { pane = 0; ConsoleSoundManager.playMove(-0.25f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (pane == 0 && contentRows.isNotEmpty()) { pane = 1; ConsoleSoundManager.playSelect(); refreshFocus() }
                    else contentRows.getOrNull(contentIdx)?.action?.invoke()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (pane == 1) { pane = 0; ConsoleSoundManager.playBack(); refreshFocus() }
                    else { ConsoleSoundManager.playBack(); dialog.dismiss() }
                    true
                }
                else -> false
            }
        }

        renderSection()
        dialog.show()
    }

    private fun showAvatarPickerDialog(context: Context, onDone: () -> Unit) {
        val avatars = ProfileManager.listAssetAvatars(context)
        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context, "Galeria de Avatares (${avatars.size})", "D-Pad: Navegar",
            listOf(Triple("B", "Voltar", null), Triple("A", "Escolher", null))
        ) {}
        if (avatars.isEmpty()) {
            body.addView(TextView(context).apply {
                text = "Copie os PNGs para app/src/main/assets/avatars/ para exibir a galeria."
                textSize = 14f; setTextColor(p.muted); setPadding(px(context, 12f), px(context, 24f), px(context, 12f), px(context, 24f))
            })
            dialog.setOnKeyListener { _, kc, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN && (kc == KeyEvent.KEYCODE_BUTTON_B || kc == KeyEvent.KEYCODE_BACK)) {
                    ConsoleSoundManager.playBack(); dialog.dismiss(); true
                } else false
            }
            dialog.show()
            return
        }
        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val grid = GridLayout(context).apply { columnCount = 7; clipChildren = false; clipToPadding = false; setPadding(px(context, 4f), px(context, 6f), px(context, 4f), px(context, 12f)) }
        val rings = mutableListOf<Switch2FocusRingView>()
        val wraps = mutableListOf<FrameLayout>()
        var idx = 0
        fun refresh() {
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) wraps[i].parent?.requestChildFocus(wraps[i], wraps[i])
            }
        }
        avatars.forEachIndexed { i, file ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = px(context, 68f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 3f), px(context, 3f), px(context, 3f), px(context, 3f))
                }
            }
            val ring = Switch2FocusRingView(context).apply { cornerRadiusDp = 34f; isCircle = true; strokeWidthDp = 2.6f; visibility = View.INVISIBLE }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(ProfileManager.loadAssetAvatar(context, file))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ProfileManager.getAvatarBgColor(context)) }
                layoutParams = FrameLayout.LayoutParams(px(context, 56f), px(context, 56f), Gravity.CENTER)
                setOnClickListener {
                    ProfileManager.setAssetAvatar(context, file)
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                }
            }
            wrap.addView(ring); wrap.addView(img); grid.addView(wrap)
            rings += ring; wraps += wrap
        }
        scroll.addView(grid); body.addView(scroll)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % avatars.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + avatars.size) % avatars.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 7).coerceAtMost(avatars.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 7).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAssetAvatar(context, avatars[idx]); ConsoleSoundManager.playSelect(); dialog.dismiss(); onDone(); true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    private fun showAvatarColorDialog(context: Context, onDone: () -> Unit) {
        val colors = ProfileManager.avatarBgColors
        val (dialog, body, _) = Switch2UiKit.buildScaffold(
            context, "Cor de Fundo do Avatar (12)", "D-Pad: Escolher",
            listOf(Triple("B", "Voltar", null), Triple("A", "Aplicar", null))
        ) {}
        val grid = GridLayout(context).apply {
            columnCount = 6; clipChildren = false; clipToPadding = false
            setPadding(px(context, 12f), px(context, 24f), px(context, 12f), px(context, 16f))
        }
        val rings = mutableListOf<Switch2FocusRingView>()
        var idx = colors.indexOf(ProfileManager.getAvatarBgColor(context)).coerceAtLeast(0)
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }
        colors.forEachIndexed { i, col ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = px(context, 78f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 6f), px(context, 6f), px(context, 6f), px(context, 6f))
                }
            }
            val ring = Switch2FocusRingView(context).apply { isCircle = true; strokeWidthDp = 3f; visibility = View.INVISIBLE }
            val dot = View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col); setStroke(px(context, 2f), Color.WHITE) }
                layoutParams = FrameLayout.LayoutParams(px(context, 60f), px(context, 60f), Gravity.CENTER)
                setOnClickListener { ProfileManager.setAvatarBgColor(context, col); ConsoleSoundManager.playSelect(); dialog.dismiss(); onDone() }
            }
            wrap.addView(ring); wrap.addView(dot); grid.addView(wrap); rings += ring
        }
        body.addView(grid)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % colors.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + colors.size) % colors.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 6).coerceAtMost(colors.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 6).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAvatarBgColor(context, colors[idx]); ConsoleSoundManager.playSelect(); dialog.dismiss(); onDone(); true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    // ==================== 2. CONTROLES SWITCH 2 (Arte Canvas Pro 2 / Joy-Con E / Joy-Con D + Zonas Mortas) ====================
    fun showControllersScreen(context: Context) {
        val appSettings = AppSettings(context)
        val modes = listOf("Pro 2", "Joy-Con E", "Joy-Con D")
        val artModes = listOf(
            Switch2ControllerArtView.Mode.PRO_2,
            Switch2ControllerArtView.Mode.JOYCON_L,
            Switch2ControllerArtView.Mode.JOYCON_R
        )
        var modeIdx = ProfileManager.getControllerMode(context).coerceIn(0, 2)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Controles",
            leftHint = "L / R: Trocar Controle • ▲/▼: Opção • ◀/▶: Ajustar",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Lado esquerdo: Abas L/R + Arte Canvas fiel do controle + Card modo portátil
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(context, 12f), px(context, 12f), px(context, 12f), px(context, 12f))
            background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(context, 16f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(px(context, 250f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 14f)
            }
        }
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(context, 8f)
            }
        }
        val tabViews = mutableListOf<TextView>()
        val mainArt = Switch2ControllerArtView(context).apply {
            mode = artModes[modeIdx]
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val modeDesc = TextView(context).apply {
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent); gravity = Gravity.CENTER
            setPadding(0, px(context, 4f), 0, px(context, 6f))
        }
        val handheldBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 10f), px(context, 6f), px(context, 10f), px(context, 6f))
            background = GradientDrawable().apply { setColor(p.surface2); cornerRadius = px(context, 10f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        handheldBar.addView(Switch2ControllerArtView(context).apply {
            mode = Switch2ControllerArtView.Mode.HANDHELD
            layoutParams = LinearLayout.LayoutParams(px(context, 52f), px(context, 24f)).apply { rightMargin = px(context, 8f) }
        })
        handheldBar.addView(TextView(context).apply {
            text = "Modo Portátil • Conectado"
            textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
        })

        fun updateModeTabs() {
            mainArt.mode = artModes[modeIdx]
            ProfileManager.setControllerMode(context, modeIdx)
            modeDesc.text = when (modeIdx) {
                0 -> "Pro Controle 2 • GL / GR + Captura"
                1 -> "Joy-Con 2 (E) • SL / SR + Captura"
                else -> "Joy-Con 2 (D) • SL / SR + HOME"
            }
            tabViews.forEachIndexed { i, tv ->
                val act = i == modeIdx
                tv.setTextColor(if (act) Color.WHITE else p.text)
                tv.background = GradientDrawable().apply {
                    setColor(if (act) p.accent else p.surface2)
                    cornerRadius = px(context, 10f).toFloat()
                }
            }
        }

        modes.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label; textSize = 11f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setPadding(px(context, 6f), px(context, 6f), px(context, 6f), px(context, 6f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < 2) rightMargin = px(context, 4f)
                }
                setOnClickListener { modeIdx = i; ConsoleSoundManager.playMove(); updateModeTabs() }
            }
            tabRow.addView(tv); tabViews += tv
        }
        leftCol.addView(tabRow); leftCol.addView(mainArt); leftCol.addView(modeDesc); leftCol.addView(handheldBar)
        split.addView(leftCol)

        // Lado direito: Configurações limpas com Switch2ToggleView e Zonas Mortas
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            clipChildren = false; clipToPadding = false
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(px(context, 2f), px(context, 2f), px(context, 2f), px(context, 12f))
        }
        val rows = mutableListOf<FocusRow>()

        rows += makeToggleRow(context, "Mapeamento Automático", "Plug & Play para Pro 2, Xbox e Joy-Con", appSettings.autoMapControllers) {
            appSettings.autoMapControllers = it
        }
        val faceCycle = makeValueCycleRow(
            context, "Layout dos Botões A/B/X/Y", "Xbox (Direto) ou Nintendo (Invertido)",
            arrayOf("Direto (A=A)", "Switch (A↔B)"), appSettings.controllerFaceLayout.coerceIn(0, 1)
        ) { appSettings.controllerFaceLayout = it }
        rows += faceCycle.first

        rows += makeSliderRow(context, "Zona Morta — Analógico E", "Evita drift no stick esquerdo", ProfileManager.getStickDeadZoneLeft(context), 0, 50, 5) {
            ProfileManager.setStickDeadZoneLeft(context, it)
        }
        rows += makeSliderRow(context, "Zona Morta — Analógico D", "Evita drift no stick direito", ProfileManager.getStickDeadZoneRight(context), 0, 50, 5) {
            ProfileManager.setStickDeadZoneRight(context, it)
        }
        rows += makeSliderRow(context, "Zona Morta — Gatilhos", "Sensibilidade de ZL / ZR", ProfileManager.getTriggerDeadZone(context), 0, 50, 5) {
            ProfileManager.setTriggerDeadZone(context, it)
        }
        rows += makeToggleRow(context, "Controles Virtuais na Tela", "Mostrar botões táteis no jogo", appSettings.onScreenControl) {
            appSettings.onScreenControl = it
        }
        rows += makeToggleRow(context, "Vibração Háptica", "Resposta tátil nos botões virtuais", appSettings.onScreenControlFeedback) {
            appSettings.onScreenControlFeedback = it
        }
        rows += makeActionRow(context, "Mapear Botões Físicos", "Abre o mapeador avançado do Skyzu", "Abrir ›") {
            ConsoleSoundManager.playSelect()
            context.startActivity(Intent(context, ControllerActivity::class.java).apply { putExtra("index", 0) })
        }
        rows += makeActionRow(context, "Editar Botões na Tela", "Posicionar e redimensionar controles virtuais", "Editar ›") {
            ConsoleSoundManager.playSelect()
            context.startActivity(Intent(context, OnScreenEditActivity::class.java))
        }

        rows.forEach { col.addView(it.view) }
        scroll.addView(col); split.addView(scroll); body.addView(split)

        var idx = 0
        fun refresh() {
            rows.forEachIndexed { i, r ->
                r.ring.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_R1 -> { modeIdx = (modeIdx + 1) % 3; ConsoleSoundManager.playMove(0.3f); updateModeTabs(); true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { modeIdx = (modeIdx + 2) % 3; ConsoleSoundManager.playMove(-0.3f); updateModeTabs(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + rows.size) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { rows[idx].onLeft?.invoke(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { rows[idx].onRight?.invoke(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { rows[idx].action(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        updateModeTabs()
        refresh()
        dialog.show()
    }

    // ==================== 3. TELA E GRÁFICOS (Fiel ao Switch 2 — < valor >) ====================
    fun showDisplayGraphicsScreen(context: Context, onOrientationChanged: (Boolean) -> Unit) {
        val settings = EmulationSettings.global
        val (dialog, body, _) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Tela e Gráficos",
            leftHint = "▲/▼: Opção • ◀/▶: Alterar valor",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}
        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rows = mutableListOf<FocusRow>()

        val modeCycle = makeValueCycleRow(
            context, "Modo de Operação", "Resolução interna de renderização",
            arrayOf("Portátil (720p)", "Dock (1080p)"), if (settings.isDocked) 1 else 0
        ) { settings.isDocked = (it == 1) }
        rows += modeCycle.first

        rows += makeToggleRow(context, "Rotação Automática", "Permite girar a interface entre retrato e paisagem", ProfileManager.isAutoRotateEnabled(context)) {
            ProfileManager.setAutoRotateEnabled(context, it); onOrientationChanged(it)
        }
        rows += makeToggleRow(context, "Taxa Máxima (90Hz / 120Hz)", "Desbloqueia atualização mais fluida na tela", settings.maxRefreshRate) {
            settings.maxRefreshRate = it
        }
        rows += makeToggleRow(context, "Clocks Máximos da GPU", "Força desempenho máximo em drivers Adreno", settings.forceMaxGpuClocks) {
            settings.forceMaxGpuClocks = it
        }
        rows += makeToggleRow(context, "Mostrar FPS / RAM", "Medidor de performance durante o jogo", settings.perfStats) {
            settings.perfStats = it
        }
        rows += makeValueCycleRow(
            context, "Upscaler", "Filtro de nitidez e escala",
            arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"), settings.upscalerMode.coerceIn(0, 2)
        ) { settings.upscalerMode = it }.first

        rows += makeValueCycleRow(
            context, "Predefinição FSR", "Equilíbrio entre desempenho e qualidade",
            arrayOf("Desempenho", "Qualidade", "Nitidez Máxima"), settings.upscalerPreset.coerceIn(0, 2)
        ) { settings.upscalerPreset = it }.first

        rows += makeValueCycleRow(
            context, "Anti-aliasing", "Suavização de bordas",
            arrayOf("Desligado", "FXAA"), settings.antiAliasingMode.coerceIn(0, 1)
        ) { settings.antiAliasingMode = it }.first

        val scaleLabels = EmulationSettings.OUTPUT_SCALES_PERCENT.map { "${it / 100f}x" }.toTypedArray()
        rows += makeValueCycleRow(
            context, "Escala de Saída", "Resolução final apresentada",
            scaleLabels, settings.outputScaleIndex.coerceIn(0, scaleLabels.lastIndex)
        ) { settings.outputScaleIndex = it }.first

        rows += makeValueCycleRow(
            context, "Proporção de Tela", "Ajuste da janela do jogo",
            arrayOf("Padrão (16:9)", "Esticar"), settings.aspectRatio.coerceIn(0, 1)
        ) { settings.aspectRatio = it }.first

        rows.forEach { col.addView(it.view) }
        scroll.addView(col); body.addView(scroll)
        attachRowListKeys(dialog, rows)
        dialog.show()
    }

    // ==================== 4. CONFIGURAÇÕES DO CONSOLE (Sidebar 2 níveis — igual Switch 2) ====================
    fun showConsoleSettingsScreen(
        context: Context,
        onThemeChanged: () -> Unit,
        onWallpaperChanged: () -> Unit,
        onPickWallpaperGallery: () -> Unit,
        onOrientationChanged: (Boolean) -> Unit,
        onOpenImportHub: () -> Unit
    ) {
        val appSettings = AppSettings(context)
        val emuSettings = EmulationSettings.global
        val sections = listOf("Temas", "Tela e Gráficos", "Áudio", "Console")
        var secIdx = 0
        var pane = 0
        var rowIdx = 0

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Configurações do Console",
            leftHint = "▲/▼: Navegar • ◀/▶: Painel ou Valor",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(0, px(context, 4f), px(context, 12f), 0)
            layoutParams = LinearLayout.LayoutParams(px(context, 200f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val sideRings = mutableListOf<Switch2FocusRingView>()
        val sideTexts = mutableListOf<TextView>()

        val rightScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            clipChildren = false; clipToPadding = false
        }
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(px(context, 6f), px(context, 4f), px(context, 6f), px(context, 12f))
        }
        rightScroll.addView(rightCol)
        split.addView(sidebar)
        split.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(px(context, 1f), ViewGroup.LayoutParams.MATCH_PARENT).apply { rightMargin = px(context, 12f) }
        })
        split.addView(rightScroll)
        body.addView(split)

        val currentRows = mutableListOf<FocusRow>()

        val sideBars = mutableListOf<View>()
        val sideCards = mutableListOf<LinearLayout>()

        fun refreshFocus() {
            sideRings.forEachIndexed { i, r ->
                val sel = i == secIdx
                r.visibility = if (pane == 0 && sel) View.VISIBLE else View.INVISIBLE
                sideTexts[i].setTextColor(if (sel) p.accent else p.text)
                sideBars[i].visibility = if (sel) View.VISIBLE else View.INVISIBLE
                sideCards[i].background = GradientDrawable().apply {
                    setColor(if (sel) p.surface else Color.TRANSPARENT)
                    cornerRadius = px(context, 12f).toFloat()
                }
            }
            currentRows.forEachIndexed { i, r ->
                r.ring.visibility = if (pane == 1 && i == rowIdx) View.VISIBLE else View.INVISIBLE
                if (pane == 1 && i == rowIdx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }

        fun renderSection() {
            rightCol.removeAllViews(); currentRows.clear(); rowIdx = 0
            when (secIdx) {
                0 -> { // Temas e Fundo (3 cards visuais BRANCO / CINZA / PRETO + chips de Plano de Fundo + Da Galeria)
                    val themeRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        clipChildren = false; clipToPadding = false
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = px(context, 10f)
                        }
                    }
                    val themeDefs = listOf(
                        Triple(0, "BRANCO", Color.parseColor("#ECECEF")),
                        Triple(1, "CINZA", Color.parseColor("#2B2D33")),
                        Triple(2, "PRETO", Color.parseColor("#000000"))
                    )
                    val curTheme = appSettings.appTheme.coerceIn(0, 2)
                    themeDefs.forEachIndexed { i, (tId, label, swatchColor) ->
                        val active = curTheme == tId
                        val card = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            setPadding(px(context, 10f), px(context, 10f), px(context, 10f), px(context, 10f))
                            background = GradientDrawable().apply {
                                setColor(p.surface)
                                cornerRadius = px(context, 13f).toFloat()
                                if (active) setStroke(px(context, 2.2f), p.accent)
                            }
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (i < themeDefs.lastIndex) rightMargin = px(context, 8f)
                            }
                            setOnClickListener {
                                if (appSettings.appTheme != tId) {
                                    ConsoleSoundManager.playSelect()
                                    appSettings.appTheme = tId
                                    dialog.dismiss()
                                    onThemeChanged()
                                }
                            }
                        }
                        val swatch = FrameLayout(context).apply {
                            background = GradientDrawable().apply {
                                setColor(swatchColor)
                                cornerRadius = px(context, 7f).toFloat()
                                setStroke(px(context, 1f), Color.argb(38, 128, 128, 128))
                            }
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 34f)).apply {
                                bottomMargin = px(context, 7f)
                            }
                        }
                        if (active) {
                            swatch.addView(TextView(context).apply {
                                text = "✓"
                                textSize = 11f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(Color.WHITE)
                                gravity = Gravity.CENTER
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    setColor(p.accent)
                                }
                                layoutParams = FrameLayout.LayoutParams(px(context, 20f), px(context, 20f), Gravity.CENTER)
                            })
                        }
                        card.addView(swatch)
                        card.addView(TextView(context).apply {
                            text = label
                            textSize = 12.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(p.text)
                        })
                        themeRow.addView(card)
                    }
                    rightCol.addView(themeRow)

                    // Card Plano de Fundo com 5 chips + Da Galeria
                    val wpCard = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(context, 14f), px(context, 12f), px(context, 14f), px(context, 12f))
                        background = GradientDrawable().apply {
                            setColor(p.surface)
                            cornerRadius = px(context, 13f).toFloat()
                        }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = px(context, 8f)
                            setMargins(px(context, 4f), 0, px(context, 4f), px(context, 8f))
                        }
                    }
                    val wpHeader = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = px(context, 10f)
                        }
                    }
                    wpHeader.addView(TextView(context).apply {
                        text = "Plano de Fundo"
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.text)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    wpHeader.addView(TextView(context).apply {
                        text = "Da Galeria"
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.accent)
                        setPadding(px(context, 12f), px(context, 6f), px(context, 12f), px(context, 6f))
                        background = GradientDrawable().apply {
                            setColor(p.surface2)
                            cornerRadius = px(context, 10f).toFloat()
                        }
                        setOnClickListener {
                            ConsoleSoundManager.playSelect()
                            dialog.dismiss()
                            onPickWallpaperGallery()
                        }
                    })
                    wpCard.addView(wpHeader)

                    val presets = listOf(
                        "none" to "Padrão",
                        "waves" to "Ondas",
                        "aurora" to "Aurora",
                        "neon" to "Neon",
                        "grid" to "Grade"
                    )
                    val curPreset = ProfileManager.getWallpaperPreset(context)
                    val chipRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    presets.forEachIndexed { i, (key, label) ->
                        val active = curPreset == key
                        chipRow.addView(TextView(context).apply {
                            text = label
                            textSize = 12f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(if (active) Color.WHITE else p.text)
                            setPadding(px(context, 12f), px(context, 6f), px(context, 12f), px(context, 6f))
                            background = GradientDrawable().apply {
                                setColor(if (active) p.accent else p.surface2)
                                cornerRadius = px(context, 16f).toFloat()
                            }
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                if (i < presets.lastIndex) rightMargin = px(context, 7f)
                            }
                            setOnClickListener {
                                ConsoleSoundManager.playToggle(true)
                                ProfileManager.setWallpaperPreset(context, key)
                                onWallpaperChanged()
                                renderSection()
                            }
                        })
                    }
                    wpCard.addView(chipRow)
                    rightCol.addView(wpCard)

                    currentRows += makeToggleRow(context, "Fundo Dinâmico", "Animação suave contínua no plano de fundo", ProfileManager.isDynamicWallpaper(context)) {
                        ProfileManager.setDynamicWallpaper(context, it); onWallpaperChanged()
                    }
                    if (ProfileManager.hasCustomWallpaper(context)) {
                        currentRows += makeActionRow(context, "Remover Imagem da Galeria", "Voltar para o tema sólido", "Remover", Color.parseColor("#EF4444")) {
                            ProfileManager.clearCustomWallpaper(context); onWallpaperChanged(); ConsoleSoundManager.playBack(); renderSection()
                        }
                    }
                }
                1 -> { // Tela e Gráficos
                    currentRows += makeValueCycleRow(context, "Modo de Operação", "Portátil 720p ou Dock 1080p", arrayOf("Portátil (720p)", "Dock (1080p)"), if (emuSettings.isDocked) 1 else 0) {
                        emuSettings.isDocked = (it == 1)
                    }.first
                    currentRows += makeToggleRow(context, "Rotação Automática", "Gira entre paisagem e retrato", ProfileManager.isAutoRotateEnabled(context)) {
                        ProfileManager.setAutoRotateEnabled(context, it); onOrientationChanged(it)
                    }
                    currentRows += makeToggleRow(context, "Taxa 90Hz / 120Hz", "Maior fluidez na tela", emuSettings.maxRefreshRate) {
                        emuSettings.maxRefreshRate = it
                    }
                    currentRows += makeToggleRow(context, "Clocks Máximos da GPU", "Desempenho máximo em Adreno", emuSettings.forceMaxGpuClocks) {
                        emuSettings.forceMaxGpuClocks = it
                    }
                    currentRows += makeToggleRow(context, "Mostrar FPS / RAM", "Medidor durante o jogo", emuSettings.perfStats) {
                        emuSettings.perfStats = it
                    }
                    currentRows += makeValueCycleRow(context, "Upscaler", "Filtro de imagem", arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"), emuSettings.upscalerMode.coerceIn(0, 2)) {
                        emuSettings.upscalerMode = it
                    }.first
                }
                2 -> { // Áudio
                    currentRows += makeToggleRow(context, "Sons de Navegação", "Cliques, confirmação e transição", ConsoleSoundManager.enabled) {
                        ConsoleSoundManager.setEnabled(context, it)
                    }
                    currentRows += makeSliderRow(context, "Volume dos Sons", "Ajuste de volume dos efeitos", (ConsoleSoundManager.volume * 100).toInt(), 0, 100, 10) {
                        ConsoleSoundManager.setVolume(context, it / 100f)
                    }
                    currentRows += makeActionRow(context, "Testar Som", "Toca o efeito de confirmação do console", "Reproduzir ›") {
                        ConsoleSoundManager.playSelect()
                    }
                    currentRows += makeToggleRow(context, "Silenciar Jogos", "Desativa saída de áudio do emulador", emuSettings.isAudioOutputDisabled) {
                        emuSettings.isAudioOutputDisabled = it
                    }
                }
                3 -> { // Console
                    val langs = arrayOf("Japonês", "Inglês (US)", "Francês", "Alemão", "Italiano", "Espanhol", "Chinês", "Coreano", "Holandês", "Português (PT)", "Russo", "Chinês Trad.", "Inglês (UK)", "Francês (CA)", "Espanhol (LA)", "Português (BR)")
                    currentRows += makeValueCycleRow(context, "Idioma do Sistema", "Idioma enviado aos jogos", langs, emuSettings.systemLanguage.coerceIn(0, langs.lastIndex)) {
                        emuSettings.systemLanguage = it
                    }.first
                    currentRows += makeActionRow(context, "Importar, Keys, Firmware e Saves", "Central nativa de backup e arquivos", "Abrir ›") {
                        ConsoleSoundManager.playSelect(); dialog.dismiss(); onOpenImportHub()
                    }
                    currentRows += makeActionRow(context, "Configurações Avançadas do Skyzu", "Acesso completo à NAND e preferências técnicas", "Abrir ›") {
                        ConsoleSoundManager.playSelect(); dialog.dismiss(); context.startActivity(Intent(context, SettingsActivity::class.java))
                    }
                }
            }
            currentRows.forEach { rightCol.addView(it.view) }
            refreshFocus()
        }

        sections.forEachIndexed { i, label ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(context, 4f) }
            }
            val ring = Switch2FocusRingView(context).apply { cornerRadiusDp = 13f; strokeWidthDp = 2.7f; visibility = View.INVISIBLE }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(context, 12f), px(context, 11f), px(context, 14f), px(context, 11f))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
                setOnClickListener { secIdx = i; pane = 0; ConsoleSoundManager.playMove(); renderSection() }
            }
            val bar = View(context).apply {
                background = GradientDrawable().apply { setColor(p.accent); cornerRadius = px(context, 2f).toFloat() }
                layoutParams = LinearLayout.LayoutParams(px(context, 3.5f), px(context, 17f)).apply { rightMargin = px(context, 9f) }
            }
            val tv = TextView(context).apply {
                text = label; textSize = 14f; setTypeface(null, Typeface.BOLD)
            }
            card.addView(bar); card.addView(tv)
            wrap.addView(ring); wrap.addView(card); sidebar.addView(wrap)
            sideRings += ring; sideTexts += tv; sideBars += bar; sideCards += card
        }

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (pane == 0) { secIdx = (secIdx + 1) % sections.size; ConsoleSoundManager.playMove(); renderSection() }
                    else if (currentRows.isNotEmpty()) { rowIdx = (rowIdx + 1) % currentRows.size; ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (pane == 0) { secIdx = (secIdx - 1 + sections.size) % sections.size; ConsoleSoundManager.playMove(); renderSection() }
                    else if (currentRows.isNotEmpty()) { rowIdx = (rowIdx - 1 + currentRows.size) % currentRows.size; ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (pane == 0 && currentRows.isNotEmpty()) { pane = 1; ConsoleSoundManager.playMove(0.25f); refreshFocus() }
                    else currentRows.getOrNull(rowIdx)?.onRight?.invoke()
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (pane == 1) {
                        val handled = currentRows.getOrNull(rowIdx)?.onLeft
                        if (handled != null) handled() else { pane = 0; ConsoleSoundManager.playMove(-0.25f); refreshFocus() }
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (pane == 0 && currentRows.isNotEmpty()) { pane = 1; ConsoleSoundManager.playSelect(); refreshFocus() }
                    else currentRows.getOrNull(rowIdx)?.action?.invoke()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (pane == 1) { pane = 0; ConsoleSoundManager.playBack(); refreshFocus() }
                    else { ConsoleSoundManager.playBack(); dialog.dismiss() }
                    true
                }
                else -> false
            }
        }
        renderSection()
        dialog.show()
    }

    // ==================== 5. DRIVERS GPU ====================
    fun showDriversScreen(context: Context) {
        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context, "Drivers GPU (Turnip / Adreno)", "▲/▼: Navegar",
            listOf(Triple("B", "Voltar", null), Triple("A", "Abrir", null))
        ) {}
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rows = listOf(
            makeActionRow(context, "Gerenciador de Drivers Instalados", "Selecionar, importar .zip ou remover drivers Adreno", "Abrir ›") {
                ConsoleSoundManager.playSelect(); dialog.dismiss()
                context.startActivity(Intent(context, GpuDriverActivity::class.java))
            },
            makeActionRow(context, "Baixar Turnip Mesa (GitHub)", "Busca os pacotes mais recentes direto no console", "Buscar ›") {
                ConsoleSoundManager.playSelect(); fetchTurnipReleases(context)
            },
            makeActionRow(context, "Clocks Máximos da GPU", if (EmulationSettings.global.forceMaxGpuClocks) "Ativado" else "Desativado", "Alternar", p.accent) {
                val next = !EmulationSettings.global.forceMaxGpuClocks
                EmulationSettings.global.forceMaxGpuClocks = next
                ConsoleSoundManager.playToggle(next)
                Toast.makeText(context, if (next) "Clocks Máximos ATIVADOS" else "Clocks Máximos DESATIVADOS", Toast.LENGTH_SHORT).show()
                dialog.dismiss(); showDriversScreen(context)
            }
        )
        rows.forEach { col.addView(it.view) }
        body.addView(col)
        attachRowListKeys(dialog, rows)
        dialog.show()
    }

    private fun fetchTurnipReleases(context: Context) {
        Toast.makeText(context, "Buscando drivers Turnip...", Toast.LENGTH_SHORT).show()
        CoroutineScope(Dispatchers.IO).launch {
            val list = mutableListOf<RemotePackage>()
            try {
                val conn = (URL("https://api.github.com/repos/K11MCH1/AdrenoToolsDrivers/releases?per_page=8").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Skyzu-Switch2")
                    connectTimeout = 8000; readTimeout = 10000
                }
                val text = conn.inputStream.bufferedReader().readText()
                val arr = org.json.JSONArray(text)
                for (i in 0 until arr.length()) {
                    val rel = arr.getJSONObject(i)
                    val assets = rel.optJSONArray("assets") ?: continue
                    for (j in 0 until assets.length()) {
                        val a = assets.getJSONObject(j)
                        val name = a.optString("name")
                        val dl = a.optString("browser_download_url")
                        if (name.endsWith(".zip", true) && dl.startsWith("https://")) {
                            list += RemotePackage(name, rel.optString("name"), dl)
                        }
                    }
                }
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                if (list.isEmpty()) {
                    ConsoleSoundManager.playError()
                    Toast.makeText(context, "Sem resposta do GitHub. Verifique a internet.", Toast.LENGTH_SHORT).show()
                } else {
                    showDownloadList(context, "Drivers Turnip (Download Direto)", list.take(16), "skyzu_drivers")
                }
            }
        }
    }

    // ==================== 6. TRADUÇÕES PT-BR (CNX) & GAMEBANANA ====================
    fun showModsCheatsScreen(context: Context, selectedGame: AppItem?) {
        val gameName = selectedGame?.title ?: "Selecione um jogo"
        val (dialog, body, _) = Switch2UiKit.buildScaffold(
            context, "Traduções e Mods • $gameName", "▲/▼: Navegar",
            listOf(Triple("B", "Voltar", null), Triple("A", "Abrir", null))
        ) {}
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rows = listOf(
            makeActionRow(context, "GameBanana — Mods & Cheats", "Galeria visual com fotos, filtros L/R e download direto", "Abrir ›", Color.parseColor("#F59E0B")) {
                ConsoleSoundManager.playSelect(); dialog.dismiss()
                Switch2GameBananaOverlay.show(context, selectedGame?.title)
            },
            makeActionRow(context, "Traduções PT-BR (CNX Updater)", "Baixa traduções em português direto para o console", "Buscar ›") {
                ConsoleSoundManager.playSelect(); dialog.dismiss()
                showCnxTranslationsForGame(context, selectedGame)
            },
            makeActionRow(context, "Pesquisar Tradução Manual", "Abre o teclado Switch 2 para digitar o jogo", "Teclado ›") {
                ConsoleSoundManager.playSelect()
                ConsoleKeyboardDialog.show(context, selectedGame?.title ?: "", "Nome do jogo (Tradução PT-BR)") { q ->
                    dialog.dismiss()
                    fetchCnxTranslations(context, selectedGame, q)
                }
            }
        )
        rows.forEach { col.addView(it.view) }
        body.addView(col)
        attachRowListKeys(dialog, rows)
        dialog.show()
    }

    fun showCnxTranslationsForGame(context: Context, game: AppItem?) {
        fetchCnxTranslations(context, game, game?.title.orEmpty())
    }

    private fun fetchCnxTranslations(context: Context, game: AppItem?, searchQuery: String) {
        Toast.makeText(context, "Buscando traduções PT-BR...", Toast.LENGTH_SHORT).show()
        CoroutineScope(Dispatchers.IO).launch {
            val found = mutableListOf<RemotePackage>()
            val query = searchQuery.lowercase().trim()
            val tid = game?.titleId?.uppercase().orEmpty()
            try {
                val urls = listOf(
                    "https://api.github.com/repos/CostelaBR/CNX-Updater/contents/Traducoes",
                    "https://api.github.com/repos/zortos293/Switch-Traducoes/contents/"
                )
                for (u in urls) {
                    try {
                        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("User-Agent", "Skyzu-Switch2")
                            connectTimeout = 7000; readTimeout = 9000
                        }
                        if (conn.responseCode != 200) continue
                        val arr = org.json.JSONArray(conn.inputStream.bufferedReader().readText())
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val name = obj.optString("name")
                            val dl = obj.optString("download_url")
                            if (dl.startsWith("https://") && (query.isBlank() || name.lowercase().contains(query.take(8)) || (tid.isNotBlank() && name.uppercase().contains(tid)))) {
                                found += RemotePackage(name, "Download direto PT-BR", dl)
                            }
                        }
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                if (found.isEmpty()) {
                    Toast.makeText(context, "Nenhuma tradução direta encontrada para '${searchQuery.ifBlank { "este jogo" }}'", Toast.LENGTH_SHORT).show()
                } else {
                    showDownloadList(context, "Traduções PT-BR (CNX)", found, "skyzu_traducoes")
                }
            }
        }
    }

    private fun showDownloadList(context: Context, title: String, items: List<RemotePackage>, folderName: String) {
        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context, title, "▲/▼: Escolher • A: Baixar direto no console",
            listOf(Triple("B", "Voltar", null), Triple("A", "Baixar", null))
        ) {}
        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rows = mutableListOf<FocusRow>()

        items.forEach { pkg ->
            val badge = TextView(context).apply {
                text = "Baixar"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent)
            }
            val act = {
                badge.text = "Baixando..."
                ConsoleSoundManager.playSelect()
                CoroutineScope(Dispatchers.IO).launch {
                    var ok = false
                    try {
                        val dir = File(context.getExternalFilesDir(null), folderName).apply { mkdirs() }
                        val out = File(dir, pkg.title.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
                        val conn = (URL(pkg.url).openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true; connectTimeout = 10000; readTimeout = 20000
                        }
                        conn.inputStream.use { inp -> FileOutputStream(out).use { o -> inp.copyTo(o) } }
                        ok = out.exists() && out.length() > 0
                    } catch (_: Exception) {}
                    withContext(Dispatchers.Main) {
                        badge.text = if (ok) "Salvo ✓" else "Erro"
                        if (ok) {
                            ConsoleSoundManager.playToggle(true)
                            Toast.makeText(context, "Salvo em $folderName/${pkg.title}", Toast.LENGTH_SHORT).show()
                        } else {
                            ConsoleSoundManager.playError()
                        }
                    }
                }
                Unit
            }
            val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, pkg.title, pkg.subtitle, badge, act)
            col.addView(wrap)
            rows += FocusRow(ring, wrap, act)
        }
        scroll.addView(col); body.addView(scroll)
        attachRowListKeys(dialog, rows)
        dialog.show()
    }

    // ==================== 7. TODOS OS SOFTWARES & GRUPOS ====================
    fun showAllSoftwareScreen(context: Context, allGames: List<AppItem>, onLaunchGame: (AppItem) -> Unit) {
        Switch2GroupsOverlay.show(context, allGames, onLaunchGame)
    }

    // ==================== 8. ÁLBUM (Abertura radial autêntica Switch 2 + Visualizador) ====================
    fun showAlbumScreen(context: Context) {
        val dir = File(context.getExternalFilesDir(null), "skyzu_album").apply { mkdirs() }
        val files = dir.listFiles()?.filter { it.isFile && (it.extension.equals("png", true) || it.extension.equals("jpg", true) || it.extension.equals("mp4", true)) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Álbum (${files.size})",
            leftHint = "D-Pad: Navegar • Y: Compartilhar • X: Excluir",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "Visualizar", null)),
            radialReveal = true
        ) {}

        if (files.isEmpty()) {
            val emptyBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            // Ícone vetorial limpo de câmera desenhado em Canvas (igual screenshot Álbum Switch 2)
            emptyBox.addView(object : View(context) {
                private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 3f * resources.displayMetrics.density
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                    color = p.muted
                }
                override fun onDraw(canvas: android.graphics.Canvas) {
                    val w = width.toFloat(); val h = height.toFloat()
                    val pad = 5f * resources.displayMetrics.density
                    val body = android.graphics.RectF(pad, h * 0.24f, w - pad, h - pad)
                    val rad = 7f * resources.displayMetrics.density
                    canvas.drawRoundRect(body, rad, rad, paint)
                    val top = android.graphics.Path().apply {
                        moveTo(w * 0.34f, h * 0.24f)
                        lineTo(w * 0.40f, h * 0.12f)
                        lineTo(w * 0.60f, h * 0.12f)
                        lineTo(w * 0.66f, h * 0.24f)
                    }
                    canvas.drawPath(top, paint)
                    canvas.drawCircle(w / 2f, body.centerY() + 1f * resources.displayMetrics.density, h * 0.19f, paint)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(px(context, 48f), px(context, 42f)).apply { bottomMargin = px(context, 12f) }
            })
            emptyBox.addView(TextView(context).apply {
                text = "Nenhuma captura ainda"
                textSize = 16.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.text)
                gravity = Gravity.CENTER
            })
            emptyBox.addView(TextView(context).apply {
                text = "Pressione Captura no controle para foto ou segure por 5s para vídeo de 1 min"
                textSize = 12.5f
                setTextColor(p.muted)
                gravity = Gravity.CENTER
                setPadding(px(context, 24f), px(context, 6f), px(context, 24f), 0)
            })
            body.addView(emptyBox)
            dialog.setOnKeyListener { _, kc, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN && (kc == KeyEvent.KEYCODE_BUTTON_B || kc == KeyEvent.KEYCODE_BACK)) {
                    ConsoleSoundManager.playBack(); dialog.dismiss(); true
                } else false
            }
            dialog.show()
            return
        }

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val grid = GridLayout(context).apply { columnCount = 4; clipChildren = false; clipToPadding = false; setPadding(px(context, 2f), px(context, 6f), px(context, 2f), px(context, 12f)) }
        val rings = mutableListOf<Switch2FocusRingView>()
        var idx = 0

        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }

        fun shareFile(file: File) {
            try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val mime = if (file.extension.equals("mp4", true)) "video/mp4" else "image/png"
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Compartilhar captura"))
            } catch (_: Exception) {
                Toast.makeText(context, "Salvo em: ${file.absolutePath}", Toast.LENGTH_SHORT).show()
            }
        }

        fun openViewer(startIdx: Int) {
            var cur = startIdx
            val viewer = Switch2UiKit.createFullscreenDialog(context)
            val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val caption = TextView(context).apply {
                textSize = 12f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                setPadding(px(context, 16f), px(context, 8f), px(context, 16f), px(context, 8f))
                background = GradientDrawable().apply { setColor(Color.argb(165, 0, 0, 0)); cornerRadius = px(context, 12f).toFloat() }
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = px(context, 14f)
                }
            }
            fun showCur() {
                val f = files[cur]
                if (!f.extension.equals("mp4", true)) img.setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                caption.text = "${cur + 1}/${files.size} • ${f.name}  |  ◀/▶: Trocar • Y: Compartilhar • B: Fechar"
            }
            root.addView(img); root.addView(caption)
            viewer.setContentView(root)
            viewer.setOnKeyListener { _, kc, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (kc) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { cur = (cur + 1) % files.size; ConsoleSoundManager.playMove(0.25f); showCur(); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { cur = (cur - 1 + files.size) % files.size; ConsoleSoundManager.playMove(-0.25f); showCur(); true }
                    KeyEvent.KEYCODE_BUTTON_Y -> { ConsoleSoundManager.playSelect(); shareFile(files[cur]); true }
                    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); viewer.dismiss(); true }
                    else -> false
                }
            }
            showCur(); viewer.show()
        }

        files.forEachIndexed { i, f ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = px(context, 96f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
            }
            val ring = Switch2FocusRingView(context).apply { cornerRadiusDp = 12f; strokeWidthDp = 2.8f; visibility = View.INVISIBLE }
            val thumb = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(p.surface)
                if (!f.extension.equals("mp4", true)) setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
                setOnClickListener { idx = i; refresh(); ConsoleSoundManager.playSelect(); openViewer(i) }
            }
            wrap.addView(ring); wrap.addView(thumb); grid.addView(wrap); rings += ring
        }
        scroll.addView(grid); body.addView(scroll)

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % files.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + files.size) % files.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 4).coerceAtMost(files.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 4).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_Y -> { ConsoleSoundManager.playSelect(); shareFile(files[idx]); true }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    files[idx].delete()
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    showAlbumScreen(context)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { ConsoleSoundManager.playSelect(); openViewer(idx); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }
}
