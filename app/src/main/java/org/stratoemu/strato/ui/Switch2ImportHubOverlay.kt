package org.stratoemu.strato.ui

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
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.stratoemu.strato.getPublicFilesDir
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.SaveManagementUtils
import java.io.File

/**
 * Tela nativa "Importar, Exportar e Compartilhar" fiel ao design Switch 2:
 * Abas L/R: Jogos | Keys | Firmware | Saves
 * 3 cards grandes com anel ciano animado: Importar, Exportar e Compartilhar.
 */
object Switch2ImportHubOverlay {

    interface Callbacks {
        fun onPickGamesFolder()
        fun onPickProdKeys()
        fun onPickTitleKeys()
        fun onImportSaveZip()
        fun onExportSavesZip()
    }

    fun show(context: Context, gameCount: Int, callbacks: Callbacks) {
        val tabs = listOf("Jogos", "Keys", "Firmware", "Saves")
        var tabIdx = 0
        var cardIdx = 0

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Importar, Exportar e Compartilhar",
            leftHint = "L / R: Categoria • D-Pad: Ação",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "Selecionar", null))
        ) {}

        val keysDir = File(context.filesDir, "keys")
        val hasProdKeys = File(keysDir, "prod.keys").exists()
        val hasTitleKeys = File(keysDir, "title.keys").exists()
        val fwDir = File(context.getPublicFilesDir(), "switch/nand/system/Contents/registered")
        val fwNcaCount = fwDir.listFiles()?.count { it.extension.equals("nca", true) } ?: 0
        val hasSaves = try { SaveManagementUtils.savesFolderRootExists() } catch (_: Exception) { false }

        // Barra de abas L/R
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Switch2UiKit.px(context, 12f)
            }
        }
        val tabViews = mutableListOf<TextView>()

        // Card de status
        val infoCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Switch2UiKit.px(context, 18f), Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 18f), Switch2UiKit.px(context, 14f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = Switch2UiKit.px(context, 14f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Switch2UiKit.px(context, 14f)
            }
        }
        val infoTitle = TextView(context).apply { textSize = 15.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text) }
        val infoDesc = TextView(context).apply { textSize = 12.5f; setTextColor(p.muted); setPadding(0, Switch2UiKit.px(context, 4f), 0, Switch2UiKit.px(context, 6f)) }
        val infoMeta = TextView(context).apply { textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent) }
        infoCard.addView(infoTitle); infoCard.addView(infoDesc); infoCard.addView(infoMeta)

        // Linha de 3 cards grandes
        val cardsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Switch2UiKit.px(context, 118f))
        }
        val cardRings = mutableListOf<Switch2FocusRingView>()
        val cardTitles = mutableListOf<TextView>()
        val cardSubs = mutableListOf<TextView>()
        val cardIcons = mutableListOf<TextView>()
        val cardActions = Array<() -> Unit>(3) { {} }

        fun shareFileIfExists(file: File, emptyMsg: String) {
            if (!file.exists()) {
                Toast.makeText(context, emptyMsg, Toast.LENGTH_SHORT).show()
                return
            }
            try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "*/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Compartilhar ${file.name}"))
            } catch (_: Exception) {
                Toast.makeText(context, "Arquivo em: ${file.absolutePath}", Toast.LENGTH_SHORT).show()
            }
        }

        fun refreshFocus() {
            tabViews.forEachIndexed { i, tv ->
                val act = i == tabIdx
                tv.setTextColor(if (act) Color.WHITE else p.text)
                tv.background = GradientDrawable().apply {
                    setColor(if (act) p.accent else p.surface)
                    cornerRadius = Switch2UiKit.px(context, 12f).toFloat()
                }
            }
            cardRings.forEachIndexed { i, r ->
                r.visibility = if (i == cardIdx) View.VISIBLE else View.INVISIBLE
            }
        }

        fun bindTabContent() {
            when (tabIdx) {
                0 -> { // Jogos
                    infoTitle.text = "Gerenciador de Jogos"
                    infoDesc.text = "Selecione a pasta com suas ROMs (.nsp, .xci, .nro, .nso) para o console listar."
                    infoMeta.text = "$gameCount jogo(s) instalado(s) na biblioteca"

                    cardIcons[0].text = "↑"; cardIcons[0].setTextColor(p.accent)
                    cardTitles[0].text = "Importar Jogos"
                    cardSubs[0].text = "Selecionar pasta do aparelho"
                    cardActions[0] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onPickGamesFolder() }

                    cardIcons[1].text = "↓"; cardIcons[1].setTextColor(Color.parseColor("#16A34A"))
                    cardTitles[1].text = "Atualizar Lista"
                    cardSubs[1].text = "Reescanear ROMs da pasta"
                    cardActions[1] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onPickGamesFolder() }

                    cardIcons[2].text = "↗"; cardIcons[2].setTextColor(Color.parseColor("#9333EA"))
                    cardTitles[2].text = "Configurações"
                    cardSubs[2].text = "Abrir pasta interna do Skyzu"
                    cardActions[2] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); context.startActivity(Intent(context, SettingsActivity::class.java)) }
                }
                1 -> { // Keys
                    infoTitle.text = "Chaves de Criptografia (Keys)"
                    infoDesc.text = "Importe prod.keys e title.keys reais diretamente para o armazenamento interno do Skyzu."
                    infoMeta.text = "prod.keys: ${if (hasProdKeys) "Instalada ✓" else "Ausente"}  •  title.keys: ${if (hasTitleKeys) "Instalada ✓" else "Ausente"}"

                    cardIcons[0].text = "↑"; cardIcons[0].setTextColor(p.accent)
                    cardTitles[0].text = "Importar prod.keys"
                    cardSubs[0].text = "Selecionar arquivo prod.keys"
                    cardActions[0] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onPickProdKeys() }

                    cardIcons[1].text = "↓"; cardIcons[1].setTextColor(Color.parseColor("#16A34A"))
                    cardTitles[1].text = "Importar title.keys"
                    cardSubs[1].text = "Selecionar arquivo title.keys"
                    cardActions[1] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onPickTitleKeys() }

                    cardIcons[2].text = "↗"; cardIcons[2].setTextColor(Color.parseColor("#9333EA"))
                    cardTitles[2].text = "Compartilhar prod.keys"
                    cardSubs[2].text = "Enviar backup por Apps"
                    cardActions[2] = { ConsoleSoundManager.playSelect(); shareFileIfExists(File(keysDir, "prod.keys"), "prod.keys ainda não importada") }
                }
                2 -> { // Firmware
                    infoTitle.text = "Firmware do Sistema"
                    infoDesc.text = "Importe o pacote ZIP do firmware Nintendo Switch usando o instalador nativo do Skyzu."
                    infoMeta.text = if (fwNcaCount > 0) "$fwNcaCount arquivos NCA instalados ✓" else "Nenhum firmware instalado ainda"

                    cardIcons[0].text = "↑"; cardIcons[0].setTextColor(p.accent)
                    cardTitles[0].text = "Importar Firmware (.zip)"
                    cardSubs[0].text = "Abre o instalador nativo JNI"
                    cardActions[0] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); context.startActivity(Intent(context, SettingsActivity::class.java)) }

                    cardIcons[1].text = "↓"; cardIcons[1].setTextColor(Color.parseColor("#16A34A"))
                    cardTitles[1].text = "Verificar Status"
                    cardSubs[1].text = "$fwNcaCount arquivos registrados"
                    cardActions[1] = { ConsoleSoundManager.playSelect(); Toast.makeText(context, "Firmware: $fwNcaCount arquivos NCA", Toast.LENGTH_SHORT).show() }

                    cardIcons[2].text = "↗"; cardIcons[2].setTextColor(Color.parseColor("#9333EA"))
                    cardTitles[2].text = "Gerenciar no Sistema"
                    cardSubs[2].text = "Ajustes avançados de NAND"
                    cardActions[2] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); context.startActivity(Intent(context, SettingsActivity::class.java)) }
                }
                3 -> { // Saves
                    infoTitle.text = "Dados Salvos (Saves)"
                    infoDesc.text = "Faça backup, restaure ou compartilhe todos os seus saves do Skyzu."
                    infoMeta.text = if (hasSaves) "Pasta de saves encontrada ✓" else "Nenhum save criado ainda"

                    cardIcons[0].text = "↑"; cardIcons[0].setTextColor(p.accent)
                    cardTitles[0].text = "Importar Save (.zip)"
                    cardSubs[0].text = "Restaurar backup do aparelho"
                    cardActions[0] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onImportSaveZip() }

                    cardIcons[1].text = "↓"; cardIcons[1].setTextColor(Color.parseColor("#16A34A"))
                    cardTitles[1].text = "Exportar Saves (.zip)"
                    cardSubs[1].text = "Salvar backup completo"
                    cardActions[1] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); callbacks.onExportSavesZip() }

                    cardIcons[2].text = "↗"; cardIcons[2].setTextColor(Color.parseColor("#9333EA"))
                    cardTitles[2].text = "Gerenciar no Álbum"
                    cardSubs[2].text = "Capturas e vídeos do console"
                    cardActions[2] = { ConsoleSoundManager.playSelect(); dialog.dismiss(); ConsoleMenuOverlay.showAlbumScreen(context) }
                }
            }
            refreshFocus()
        }

        tabs.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 10f), Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 10f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < tabs.lastIndex) rightMargin = Switch2UiKit.px(context, 8f)
                }
                setOnClickListener {
                    tabIdx = i
                    ConsoleSoundManager.playMove()
                    bindTabContent()
                }
            }
            tabRow.addView(tv)
            tabViews += tv
        }

        for (i in 0..2) {
            val wrap = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i < 2) rightMargin = Switch2UiKit.px(context, 10f)
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 16f
                strokeWidthDp = 2.9f
                visibility = View.INVISIBLE
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Switch2UiKit.px(context, 16f), Switch2UiKit.px(context, 14f), Switch2UiKit.px(context, 16f), Switch2UiKit.px(context, 14f))
                background = GradientDrawable().apply {
                    setColor(p.surface)
                    cornerRadius = Switch2UiKit.px(context, 14f).toFloat()
                }
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    setMargins(Switch2UiKit.px(context, 4f), Switch2UiKit.px(context, 4f), Switch2UiKit.px(context, 4f), Switch2UiKit.px(context, 4f))
                }
                setOnClickListener {
                    cardIdx = i
                    refreshFocus()
                    cardActions[i]()
                }
            }
            val iconTv = TextView(context).apply { textSize = 22f; setTypeface(null, Typeface.BOLD) }
            val titleTv = TextView(context).apply { textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text); setPadding(0, Switch2UiKit.px(context, 6f), 0, Switch2UiKit.px(context, 2f)) }
            val subTv = TextView(context).apply { textSize = 11.5f; setTextColor(p.muted) }
            card.addView(iconTv); card.addView(titleTv); card.addView(subTv)
            wrap.addView(ring); wrap.addView(card)
            cardsRow.addView(wrap)
            cardRings += ring; cardIcons += iconTv; cardTitles += titleTv; cardSubs += subTv
        }

        body.addView(tabRow)
        body.addView(infoCard)
        body.addView(cardsRow)

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_R1 -> { tabIdx = (tabIdx + 1) % tabs.size; ConsoleSoundManager.playMove(0.3f); bindTabContent(); true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { tabIdx = (tabIdx - 1 + tabs.size) % tabs.size; ConsoleSoundManager.playMove(-0.3f); bindTabContent(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { cardIdx = (cardIdx + 1) % 3; ConsoleSoundManager.playMove(0.25f); refreshFocus(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { cardIdx = (cardIdx - 1 + 3) % 3; ConsoleSoundManager.playMove(-0.25f); refreshFocus(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { cardActions[cardIdx](); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }

        bindTabContent()
        dialog.show()
    }
}
