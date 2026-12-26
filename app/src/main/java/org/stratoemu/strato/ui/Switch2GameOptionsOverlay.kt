package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.ContentInstaller
import org.stratoemu.strato.utils.SaveManagementUtils

/**
 * Tela nativa "Opções, Mods e Traduções" estilo Nintendo Switch 2.
 * Substitui o antigo bottom sheet AppDialog genérico mantendo 100% das funções reais do Skyzu:
 * - Iniciar Jogo (com transição Switch 2)
 * - GameBanana (fotos, filtros e download direto)
 * - Traduções PT-BR (CNX direto no console)
 * - Updates e DLCs reais via ContentInstaller (listar, instalar .nsp, ativar/desativar, remover)
 * - Mods e Cheats reais via ContentInstaller (listar, instalar .zip, ativar/desativar, remover)
 * - Gerenciar Saves reais via SaveManagementUtils (Importar / Exportar / Excluir)
 * - Configurações deste Jogo (SettingsActivity)
 */
object Switch2GameOptionsOverlay {

    interface Callbacks {
        fun onLaunchGame(game: AppItem)
        fun onPickUpdateNsp(game: AppItem)
        fun onPickModZip(game: AppItem)
        fun onImportSave(game: AppItem)
        fun onExportSave(game: AppItem)
        fun onOpenCnxTranslations(game: AppItem)
        fun onDataChanged()
    }

    fun show(context: Context, game: AppItem, callbacks: Callbacks) {
        val tid = game.titleId.orEmpty()
        val installedVersion = if (tid.isNotBlank()) {
            try { ContentInstaller.getInstalledVersion(context, tid) } catch (_: Exception) { "" }
        } else ""
        val rawGameVer = game.version.orEmpty().trim()
        val hasEmbeddedUpdateTag = rawGameVer.contains("embutido", ignoreCase = true)
        val embeddedDlcCount = Regex("""\(\+(\d+)\s*DLC\)""", RegexOption.IGNORE_CASE).find(rawGameVer)
            ?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val cleanRomVersion = rawGameVer
            .replace(Regex("""\s*\(embutido\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\+\d+\s*DLC\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        val displayVersion = installedVersion.ifBlank { cleanRomVersion.ifBlank { "1.0.0" } }

        val installedItems = if (tid.isNotBlank()) {
            try { ContentInstaller.listInstalled(context, tid) } catch (_: Exception) { emptyList() }
        } else emptyList()
        val hasSeparateUpdate = installedItems.any { it.isUpdate }
        val hasEmbeddedUpdate = hasEmbeddedUpdateTag ||
            (!hasSeparateUpdate && cleanRomVersion.isNotBlank() && cleanRomVersion != "1.0.0" && cleanRomVersion != "1.0")
        val activeUpdatesDlcs = installedItems.count { it.enabled } +
            (if (hasEmbeddedUpdate) 1 else 0) + embeddedDlcCount

        val modItems = if (tid.isNotBlank()) {
            try { ContentInstaller.listMods(context, tid) } catch (_: Exception) { emptyList() }
        } else emptyList()
        val activeMods = modItems.count { it.enabled }

        val hasSave = if (tid.isNotBlank()) {
            try { SaveManagementUtils.saveFolderGameExists(tid) } catch (_: Exception) { false }
        } else false

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Opções, Mods e Traduções",
            leftHint = "▲ / ▼: Navegar",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            clipChildren = false
            clipToPadding = false
        }

        // Coluna esquerda: Capa + Título + Versão + TitleID
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 18f), Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 12f))
            layoutParams = LinearLayout.LayoutParams(Switch2UiKit.px(context, 200f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = Switch2UiKit.px(context, 14f)
            }
        }
        val coverCard = MaterialCardView(context).apply {
            radius = Switch2UiKit.px(context, 14f).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(p.surface)
            layoutParams = LinearLayout.LayoutParams(Switch2UiKit.px(context, 136f), Switch2UiKit.px(context, 136f))
        }
        val coverImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(game.bitmapIcon)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        coverCard.addView(coverImg)
        leftCol.addView(coverCard)
        leftCol.addView(TextView(context).apply {
            text = game.title
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, Switch2UiKit.px(context, 12f), 0, Switch2UiKit.px(context, 4f))
        })
        leftCol.addView(TextView(context).apply {
            text = "v$displayVersion" + if (tid.isNotBlank()) "  •  $tid" else ""
            textSize = 11.5f
            setTextColor(p.muted)
            gravity = Gravity.CENTER
        })
        if (hasEmbeddedUpdate) {
            leftCol.addView(TextView(context).apply {
                text = "Update embutido • v$displayVersion"
                textSize = 10.8f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#22C55E"))
                gravity = Gravity.CENTER
                setPadding(Switch2UiKit.px(context, 8f), Switch2UiKit.px(context, 3f), Switch2UiKit.px(context, 8f), Switch2UiKit.px(context, 3f))
                background = GradientDrawable().apply {
                    setColor(Color.argb(30, 34, 197, 94))
                    cornerRadius = Switch2UiKit.px(context, 8f).toFloat()
                    setStroke(Switch2UiKit.px(context, 1f), Color.argb(90, 34, 197, 94))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Switch2UiKit.px(context, 7f) }
            })
        }
        split.addView(leftCol)

        // Coluna direita: Lista limpa estilo Switch 2
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            clipChildren = false
            clipToPadding = false
        }
        val rowsCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 2f), Switch2UiKit.px(context, 10f))
        }
        val rings = mutableListOf<Switch2FocusRingView>()
        val wraps = mutableListOf<View>()
        val actions = mutableListOf<() -> Unit>()

        fun addOption(title: String, rightText: String, rightColor: Int = p.accent, onClick: () -> Unit) {
            val badge = TextView(context).apply {
                text = rightText
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(rightColor)
            }
            val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, null, badge, onClick)
            rowsCol.addView(wrap)
            rings += ring
            wraps += wrap
            actions += onClick
        }

        addOption("Iniciar Jogo", "▶", p.accent) {
            ConsoleSoundManager.playLaunch()
            dialog.dismiss()
            callbacks.onLaunchGame(game)
        }
        addOption("GameBanana — Mods & Cheats", "Fotos e Vídeos ›", Color.parseColor("#F59E0B")) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            Switch2GameBananaOverlay.show(context, game.title)
        }
        addOption("Traduções PT-BR (CNX)", "Download direto ›", p.accent) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            callbacks.onOpenCnxTranslations(game)
        }
        val updatesLabel = when {
            hasEmbeddedUpdate && embeddedDlcCount > 0 -> "Embutido + $embeddedDlcCount DLC ›"
            hasEmbeddedUpdate -> "Update na ROM ($activeUpdatesDlcs) ›"
            else -> "$activeUpdatesDlcs ativo(s) ›"
        }
        addOption("Updates e DLCs", updatesLabel, if (hasEmbeddedUpdate) Color.parseColor("#22C55E") else p.accent) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            showUpdatesDlcsDialog(context, game, callbacks)
        }
        addOption("Mods e Cheats", "$activeMods ativo(s) ›", p.accent) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            showModsDialog(context, game, callbacks)
        }
        addOption("Gerenciar Saves", if (hasSave) "Save encontrado ›" else "Importar ›", if (hasSave) Color.parseColor("#22C55E") else p.muted) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            showSavesDialog(context, game, hasSave, callbacks)
        }
        addOption("Configurações deste Jogo", "Gráficos e GPU ›", p.muted) {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            context.startActivity(Intent(context, SettingsActivity::class.java).apply {
                putExtra(AppItemTag, game)
            })
        }

        scroll.addView(rowsCol)
        split.addView(scroll)
        body.addView(split)

        var idx = 0
        fun refresh() {
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) wraps[i].parent?.requestChildFocus(wraps[i], wraps[i])
            }
        }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + actions.size) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { actions[idx](); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    private fun showUpdatesDlcsDialog(context: Context, game: AppItem, callbacks: Callbacks) {
        val tid = game.titleId.orEmpty()
        val items = if (tid.isNotBlank()) {
            try { ContentInstaller.listInstalled(context, tid) } catch (_: Exception) { emptyList() }
        } else emptyList()

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Updates e DLCs • ${game.title}",
            leftHint = "▲/▼: Navegar • X: Remover",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "Ativar / Instalar", null))
        ) { show(context, game, callbacks) }

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rings = mutableListOf<Switch2FocusRingView>()
        val actions = mutableListOf<() -> Unit>()

        val (addWrap, addRing, _) = Switch2UiKit.makeRingRow(
            context,
            "+ Instalar Update ou DLC (.nsp)",
            "Seleciona arquivo NSP no armazenamento do aparelho",
            TextView(context).apply { text = "Abrir ›"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent) },
            onClick = {
                ConsoleSoundManager.playSelect()
                dialog.dismiss()
                callbacks.onPickUpdateNsp(game)
            }
        )
        col.addView(addWrap); rings += addRing
        actions += {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            callbacks.onPickUpdateNsp(game)
        }

        val rawGameVer = game.version.orEmpty().trim()
        val hasEmbeddedUpdateTag = rawGameVer.contains("embutido", ignoreCase = true)
        val dlcMatch = Regex("""\(\+(\d+)\s*DLC\)""", RegexOption.IGNORE_CASE).find(rawGameVer)
        val embeddedDlcCount = dlcMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val cleanRomVersion = rawGameVer
            .replace(Regex("""\s*\(embutido\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\+\d+\s*DLC\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        val hasSeparateUpdate = items.any { it.isUpdate }
        val hasEmbeddedUpdate = hasEmbeddedUpdateTag ||
            (!hasSeparateUpdate && cleanRomVersion.isNotBlank() && cleanRomVersion != "1.0.0" && cleanRomVersion != "1.0")
        var removableStartIdx = 1

        if (hasEmbeddedUpdate) {
            val embVer = cleanRomVersion.ifBlank { "embutido" }
            val embBadge = TextView(context).apply {
                text = "Ativo ✓"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#22C55E"))
            }
            val embAct = {
                Toast.makeText(context, "Este update já está dentro do arquivo da ROM e é aplicado automaticamente.", Toast.LENGTH_SHORT).show()
                Unit
            }
            val (embWrap, embRing, _) = Switch2UiKit.makeRingRow(
                context,
                "Update embutido na ROM • v$embVer",
                "Integrado no arquivo NSP/XCI • Carregado automaticamente",
                embBadge,
                embAct,
                strokeColor = Color.argb(95, 34, 197, 94)
            )
            col.addView(embWrap); rings += embRing; actions += embAct
            removableStartIdx++
        }
        if (embeddedDlcCount > 0) {
            val dlcBadge = TextView(context).apply {
                text = "Ativo ✓"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#22C55E"))
            }
            val dlcAct = {
                Toast.makeText(context, "$embeddedDlcCount DLC(s) incluída(s) dentro da ROM.", Toast.LENGTH_SHORT).show()
                Unit
            }
            val (dlcWrap, dlcRing, _) = Switch2UiKit.makeRingRow(
                context,
                "DLCs embutidas na ROM ($embeddedDlcCount)",
                "Integradas no arquivo NSP/XCI • Disponíveis no jogo",
                dlcBadge,
                dlcAct,
                strokeColor = Color.argb(95, 34, 197, 94)
            )
            col.addView(dlcWrap); rings += dlcRing; actions += dlcAct
            removableStartIdx++
        }

        items.forEach { it ->
            val tg = Switch2UiKit.Switch2ToggleView(context, it.enabled)
            val kindLabel = if (it.isUpdate) "Update" else "DLC"
            val act = {
                val next = !tg.isChecked
                tg.isChecked = next
                ConsoleSoundManager.playToggle(next)
                CoroutineScope(Dispatchers.IO).launch {
                    try { ContentInstaller.setInstalledEnabled(context, it.contentTitleId, next) } catch (_: Exception) {}
                    withContext(Dispatchers.Main) { callbacks.onDataChanged() }
                }
                Unit
            }
            val (wrap, ring, _) = Switch2UiKit.makeRingRow(
                context,
                "$kindLabel • v${it.version}",
                "ID: ${it.contentTitleId.toString(16).uppercase()}",
                tg,
                act
            )
            col.addView(wrap); rings += ring; actions += act
        }

        scroll.addView(col)
        body.addView(scroll)

        var idx = 0
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + actions.size) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    if (idx >= removableStartIdx) {
                        val target = items[idx - removableStartIdx]
                        CoroutineScope(Dispatchers.IO).launch {
                            try { ContentInstaller.removeInstalled(context, target.contentTitleId) } catch (_: Exception) {}
                            withContext(Dispatchers.Main) {
                                ConsoleSoundManager.playBack()
                                callbacks.onDataChanged()
                                dialog.dismiss()
                                showUpdatesDlcsDialog(context, game, callbacks)
                            }
                        }
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { actions[idx](); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); show(context, game, callbacks); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    private fun showModsDialog(context: Context, game: AppItem, callbacks: Callbacks) {
        val tid = game.titleId.orEmpty()
        val mods = if (tid.isNotBlank()) {
            try { ContentInstaller.listMods(context, tid) } catch (_: Exception) { emptyList() }
        } else emptyList()

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Mods e Cheats • ${game.title}",
            leftHint = "▲/▼: Navegar • X: Remover",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "Ativar / Instalar", null))
        ) { show(context, game, callbacks) }

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rings = mutableListOf<Switch2FocusRingView>()
        val actions = mutableListOf<() -> Unit>()

        val addAct = {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            callbacks.onPickModZip(game)
        }
        val (addWrap, addRing, _) = Switch2UiKit.makeRingRow(
            context,
            "+ Instalar Mod ou Cheat (.zip)",
            "Extrai direto na pasta Atmosphere/contents do jogo",
            TextView(context).apply { text = "Abrir ›"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent) },
            addAct
        )
        col.addView(addWrap); rings += addRing; actions += addAct

        val gbAct = {
            ConsoleSoundManager.playSelect()
            dialog.dismiss()
            Switch2GameBananaOverlay.show(context, game.title)
        }
        val (gbWrap, gbRing, _) = Switch2UiKit.makeRingRow(
            context,
            "Baixar Mods no GameBanana",
            "Galeria com fotos e download direto para o console",
            TextView(context).apply { text = "Abrir ›"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#F59E0B")) },
            gbAct
        )
        col.addView(gbWrap); rings += gbRing; actions += gbAct

        mods.forEach { m ->
            val tg = Switch2UiKit.Switch2ToggleView(context, m.enabled)
            val act = {
                val next = !tg.isChecked
                tg.isChecked = next
                ConsoleSoundManager.playToggle(next)
                try { ContentInstaller.setModEnabled(context, tid, m.name, next) } catch (_: Exception) {}
                callbacks.onDataChanged()
                Unit
            }
            val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, m.name, if (m.enabled) "Ativo" else "Desativado", tg, act)
            col.addView(wrap); rings += ring; actions += act
        }

        scroll.addView(col)
        body.addView(scroll)

        var idx = 0
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + actions.size) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    if (idx >= 2) {
                        val m = mods[idx - 2]
                        try { ContentInstaller.removeMod(context, tid, m.name) } catch (_: Exception) {}
                        ConsoleSoundManager.playBack()
                        callbacks.onDataChanged()
                        dialog.dismiss()
                        showModsDialog(context, game, callbacks)
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { actions[idx](); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); show(context, game, callbacks); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    private fun showSavesDialog(context: Context, game: AppItem, hasSave: Boolean, callbacks: Callbacks) {
        val tid = game.titleId.orEmpty()
        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Saves • ${game.title}",
            leftHint = "▲/▼: Navegar",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "Confirmar", null))
        ) { show(context, game, callbacks) }

        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val rings = mutableListOf<Switch2FocusRingView>()
        val actions = mutableListOf<() -> Unit>()

        val impAct = {
            ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onImportSave(game)
        }
        val (w1, r1, _) = Switch2UiKit.makeRingRow(context, "Importar Save (.zip)", "Restaura um backup para ${game.title}", TextView(context).apply { text = "Abrir ›"; setTextColor(p.accent); setTypeface(null, Typeface.BOLD) }, impAct)
        col.addView(w1); rings += r1; actions += impAct

        if (hasSave) {
            val expAct = {
                ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onExportSave(game)
            }
            val (w2, r2, _) = Switch2UiKit.makeRingRow(context, "Exportar Save (.zip)", "Salva backup do progresso atual", TextView(context).apply { text = "Exportar ›"; setTextColor(Color.parseColor("#22C55E")); setTypeface(null, Typeface.BOLD) }, expAct)
            col.addView(w2); rings += r2; actions += expAct

            val delAct = {
                val ok = try { SaveManagementUtils.deleteSaveFile(tid) } catch (_: Exception) { false }
                Toast.makeText(context, if (ok) "Save removido" else "Nenhum save removido", Toast.LENGTH_SHORT).show()
                ConsoleSoundManager.playBack(); dialog.dismiss(); show(context, game, callbacks)
            }
            val (w3, r3, _) = Switch2UiKit.makeRingRow(context, "Excluir Save", "Remove os dados salvos deste jogo", TextView(context).apply { text = "Excluir"; setTextColor(Color.parseColor("#EF4444")); setTypeface(null, Typeface.BOLD) }, delAct)
            col.addView(w3); rings += r3; actions += delAct
        }

        body.addView(col)
        var idx = 0
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + actions.size) % actions.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { actions[idx](); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); show(context, game, callbacks); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }
}
