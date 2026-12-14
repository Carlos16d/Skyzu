package org.stratoemu.strato.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.preference.GpuDriverActivity
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.GpuDriverInstallResult
import org.stratoemu.strato.utils.ProfileManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ConsoleDialogs {

    // =========================================================================
    // 0. PERFIL DO USUÁRIO (Foto + Nome + Avatares Switch)
    // =========================================================================
    fun showProfileDialog(context : Context, onPickGallery : () -> Unit, onProfileUpdated : () -> Unit) {
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        val nameRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val nameInput = EditText(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            hint = "Nome do usuário"
            setText(ProfileManager.getUserName(context))
            setSingleLine(true)
        }
        val kbdBtn = com.google.android.material.button.MaterialButton(context).apply {
            text = "Teclado Controle"
            setOnClickListener {
                ConsoleSoundManager.playSelect()
                ConsoleKeyboardDialog.show(context, nameInput.text.toString()) { newName ->
                    nameInput.setText(newName)
                    ProfileManager.setUserName(context, newName)
                    onProfileUpdated()
                }
            }
        }
        nameRow.addView(nameInput)
        nameRow.addView(kbdBtn)
        container.addView(nameRow)

        val bgTitle = TextView(context).apply {
            text = "Cor de fundo do avatar:"
            setPadding(0, 12, 0, 6)
        }
        container.addView(bgTitle)

        val bgRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val swatchSize = (32 * context.resources.displayMetrics.density).toInt()
        ProfileManager.avatarBgColors.forEach { color ->
            val swatch = android.view.View(context).apply {
                layoutParams = LinearLayout.LayoutParams(swatchSize, swatchSize).apply { setMargins(6, 0, 6, 0) }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(color)
                    setStroke(3, android.graphics.Color.GRAY)
                }
                setOnClickListener {
                    ConsoleSoundManager.playSelect()
                    ProfileManager.setAvatarBgColor(context, color)
                    onProfileUpdated()
                }
            }
            bgRow.addView(swatch)
        }
        container.addView(android.widget.HorizontalScrollView(context).apply { addView(bgRow) })

        val avatars = ProfileManager.listAssetAvatars(context)
        val avatarTitle = TextView(context).apply {
            text = "Escolha um avatar (${avatars.size} disponíveis):"
            setPadding(0, 14, 0, 8)
        }
        container.addView(avatarTitle)

        var dialogRef : androidx.appcompat.app.AlertDialog? = null
        val cellSize = (54 * context.resources.displayMetrics.density).toInt()
        val gridHeight = (180 * context.resources.displayMetrics.density).toInt()
        val currentBg = ProfileManager.getAvatarBgColor(context)

        val gridView = android.widget.GridView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, gridHeight)
            numColumns = 6
            verticalSpacing = (6 * context.resources.displayMetrics.density).toInt()
            horizontalSpacing = (6 * context.resources.displayMetrics.density).toInt()
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount() = avatars.size
                override fun getItem(position : Int) = avatars[position]
                override fun getItemId(position : Int) = position.toLong()
                override fun getView(position : Int, convertView : android.view.View?, parent : android.view.ViewGroup?) : android.view.View {
                    val iv = (convertView as? ImageView) ?: ImageView(context).apply {
                        layoutParams = android.widget.AbsListView.LayoutParams(cellSize, cellSize)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setPadding(4, 4, 4, 4)
                    }
                    iv.setBackgroundColor(currentBg)
                    iv.setImageBitmap(ProfileManager.loadAssetAvatar(context, avatars[position]))
                    return iv
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                ConsoleSoundManager.playSelect()
                ProfileManager.setUserName(context, nameInput.text.toString())
                ProfileManager.setAssetAvatar(context, avatars[position])
                onProfileUpdated()
                dialogRef?.dismiss()
            }
        }
        container.addView(gridView)

        dialogRef = MaterialAlertDialogBuilder(context)
            .setTitle("Perfil do Usuário")
            .setView(container)
            .setNeutralButton("Foto da Galeria") { _, _ ->
                ConsoleSoundManager.playSelect()
                ProfileManager.setUserName(context, nameInput.text.toString())
                onPickGallery()
            }
            .setPositiveButton("Salvar") { _, _ ->
                ConsoleSoundManager.playSelect()
                ProfileManager.setUserName(context, nameInput.text.toString())
                onProfileUpdated()
            }
            .setNegativeButton("Cancelar") { _, _ -> ConsoleSoundManager.playBack() }
            .show()
    }

    // =========================================================================
    // 1. TELA & GRÁFICOS + ROTAÇÃO AUTOMÁTICA
    // =========================================================================
    fun showDisplayGraphicsDialog(context : Context, onOrientationChanged : (Boolean) -> Unit) {
        val settings = EmulationSettings.global
        val pad = (20 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        fun addSwitch(title : String, subtitle : String, initial : Boolean, onChange : (Boolean) -> Unit) {
            val row = MaterialSwitch(context).apply {
                text = "$title\n$subtitle"
                isChecked = initial
                setPadding(16, 12, 16, 12)
                setBackgroundResource(org.stratoemu.strato.R.drawable.bg_console_focus_item)
                setOnCheckedChangeListener { _, checked ->
                    ConsoleSoundManager.playSelect()
                    onChange(checked)
                }
            }
            container.addView(row)
        }

        addSwitch(
            "Rotação Automática (Vertical/Paisagem)",
            "Permite girar a interface para modo vertical além de paisagem",
            ProfileManager.isAutoRotateEnabled(context)
        ) { enabled ->
            ProfileManager.setAutoRotateEnabled(context, enabled)
            onOrientationChanged(enabled)
        }

        addSwitch("Modo Dock (1080p)", "Aumenta a resolução interna para modo TV/Dock", settings.isDocked) {
            settings.isDocked = it
        }
        addSwitch("Taxa Máxima de Atualização", "Desbloqueia 120Hz/90Hz quando suportado pela tela", settings.maxRefreshRate) {
            settings.maxRefreshRate = it
        }
        addSwitch("Triple Buffering Forçado", "Melhora estabilidade de quadros", settings.forceTripleBuffering) {
            settings.forceTripleBuffering = it
        }
        addSwitch("Desativar Limite de FPS", "Remove trava de framerate (pode acelerar jogos)", settings.disableFrameThrottling) {
            settings.disableFrameThrottling = it
        }
        addSwitch("Clocks Máximos da GPU", "Força desempenho máximo em drivers Adreno", settings.forceMaxGpuClocks) {
            settings.forceMaxGpuClocks = it
        }
        addSwitch("Exibir Estatísticas (FPS/RAM)", "Mostra overlay de performance durante o jogo", settings.perfStats) {
            settings.perfStats = it
        }

        val aspectOptions = arrayOf("16:9 (Padrão Switch)", "21:9 (Ultrawide)", "Tela Cheia (Esticar)")
        val aspectTitle = TextView(context).apply {
            text = "Proporção de Tela: ${aspectOptions.getOrElse(settings.aspectRatio) { aspectOptions[0] }}"
            setPadding(0, 20, 0, 8)
            setOnClickListener {
                MaterialAlertDialogBuilder(context)
                    .setTitle("Proporção de Tela")
                    .setSingleChoiceItems(aspectOptions, settings.aspectRatio) { d, which ->
                        settings.aspectRatio = which
                        text = "Proporção de Tela: ${aspectOptions[which]}"
                        d.dismiss()
                    }
                    .show()
            }
        }
        container.addView(aspectTitle)

        MaterialAlertDialogBuilder(context)
            .setTitle("Tela & Gráficos")
            .setView(ScrollView(context).apply { addView(container) })
            .setPositiveButton("Fechar") { _, _ -> ConsoleSoundManager.playBack() }
            .show()
    }

    // =========================================================================
    // 2. DRIVERS GPU (Selecionar + Baixar lista estilo Xenolith)
    // =========================================================================
    private data class RemoteDriver(val repo : String, val name : String, val url : String)

    private val driverRepos = listOf(
        "K11MCH1/AdrenoToolsDrivers" to "Adreno Turnip (K11MCH1)",
        "MrPurple666/purple-turnip" to "Purple Turnip (Adreno 6xx/7xx)",
        "StevenMXZ/Adreno-Tools-Drivers" to "Adreno Tools (StevenMXZ)",
        "whitebelyash/AdrenoToolsDrivers" to "Adreno 8xx (whitebelyash)",
        "zenithblue-oss/panvk-kbase-android" to "Mali PanVK (zenithblue)"
    )

    fun showDriversMenuDialog(context : Context) {
        val options = arrayOf(
            "Selecionar driver já instalado",
            "Baixar novos drivers (Turnip / PanVK)"
        )
        MaterialAlertDialogBuilder(context)
            .setTitle("Drivers de GPU")
            .setItems(options) { _, which ->
                ConsoleSoundManager.playSelect()
                if (which == 0) {
                    context.startActivity(Intent(context, GpuDriverActivity::class.java))
                } else {
                    showDriverRepoPicker(context)
                }
            }
            .setNegativeButton("Cancelar") { _, _ -> ConsoleSoundManager.playBack() }
            .show()
    }

    private fun showDriverRepoPicker(context : Context) {
        val labels = driverRepos.map { it.second }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle("Escolha a fonte de drivers")
            .setItems(labels) { _, idx ->
                ConsoleSoundManager.playSelect()
                fetchAndShowDrivers(context, driverRepos[idx].first, driverRepos[idx].second)
            }
            .setNegativeButton("Voltar", null)
            .show()
    }

    private fun fetchAndShowDrivers(context : Context, repo : String, title : String) {
        val progress = ProgressBar(context).apply { setPadding(40, 40, 40, 40) }
        val loadingDialog = MaterialAlertDialogBuilder(context)
            .setTitle("Buscando $title...")
            .setView(progress)
            .setCancelable(true)
            .show()

        CoroutineScope(Dispatchers.IO).launch {
            val drivers = mutableListOf<RemoteDriver>()
            try {
                val conn = (URL("https://api.github.com/repos/$repo/releases?per_page=15").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Skyzu-Android")
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
                val releases = JSONArray(jsonText)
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
            } catch (_ : Exception) {
            }

            withContext(Dispatchers.Main) {
                if (!loadingDialog.isShowing) return@withContext
                loadingDialog.dismiss()

                if (drivers.isEmpty()) {
                    Toast.makeText(context, "Não foi possível carregar drivers de $repo", Toast.LENGTH_LONG).show()
                    return@withContext
                }

                val names = drivers.map { it.name }.toTypedArray()
                MaterialAlertDialogBuilder(context)
                    .setTitle(title)
                    .setItems(names) { _, which ->
                        downloadAndInstallDriver(context, drivers[which])
                    }
                    .setNegativeButton("Fechar", null)
                    .show()
            }
        }
    }

    private fun downloadAndInstallDriver(context : Context, driver : RemoteDriver) {
        val progress = ProgressBar(context).apply { setPadding(40, 40, 40, 40) }
        val dlg = MaterialAlertDialogBuilder(context)
            .setTitle("Baixando e instalando...")
            .setMessage(driver.name)
            .setView(progress)
            .setCancelable(false)
            .show()

        CoroutineScope(Dispatchers.IO).launch {
            var message = "Erro ao instalar driver"
            try {
                val conn = (URL(driver.url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "Skyzu-Android")
                    connectTimeout = 15000
                    readTimeout = 30000
                }
                conn.inputStream.use { stream ->
                    val res = GpuDriverHelper.installDriver(context, stream)
                    message = when (res) {
                        GpuDriverInstallResult.Success -> "Driver instalado com sucesso! Selecione-o na lista."
                        GpuDriverInstallResult.AlreadyInstalled -> "Este driver já está instalado."
                        GpuDriverInstallResult.InvalidArchive -> "Arquivo ZIP inválido."
                        GpuDriverInstallResult.MissingMetadata -> "Metadados ausentes no driver."
                        GpuDriverInstallResult.InvalidMetadata -> "Metadados inválidos no driver."
                        GpuDriverInstallResult.UnsupportedAndroidVersion -> "Versão do Android incompatível."
                    }
                }
            } catch (e : Exception) {
                message = "Falha no download: ${e.localizedMessage}"
            }

            withContext(Dispatchers.Main) {
                dlg.dismiss()
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                if (message.contains("sucesso", ignoreCase = true) || message.contains("já está", ignoreCase = true)) {
                    context.startActivity(Intent(context, GpuDriverActivity::class.java))
                }
            }
        }
    }

    // =========================================================================
    // 3. MODS & CHEATS (GameBanana + nx-cheats-db + CNX)
    // =========================================================================
    private data class RemoteEntry(val label : String, val url : String)

    fun showModsCheatsDialog(context : Context, selectedGame : AppItem?) {
        if (selectedGame == null) {
            Toast.makeText(context, "Selecione um jogo primeiro", Toast.LENGTH_SHORT).show()
            return
        }

        val options = arrayOf(
            "Buscar Mods no GameBanana (${selectedGame.title})",
            "Buscar Cheats (nx-cheats-db)",
            "Buscar Traduções / Mods (CNX Index)"
        )

        MaterialAlertDialogBuilder(context)
            .setTitle("Mods & Cheats • ${selectedGame.title}")
            .setItems(options) { _, which ->
                ConsoleSoundManager.playSelect()
                when (which) {
                    0 -> searchGameBananaMods(context, selectedGame.title)
                    1 -> fetchNxCheats(context, selectedGame)
                    2 -> fetchCnxMods(context, selectedGame)
                }
            }
            .setNegativeButton("Fechar") { _, _ -> ConsoleSoundManager.playBack() }
            .show()
    }

    private fun searchGameBananaMods(context : Context, gameTitle : String) {
        val progress = ProgressBar(context).apply { setPadding(40, 40, 40, 40) }
        val loading = MaterialAlertDialogBuilder(context)
            .setTitle("Buscando no GameBanana...")
            .setView(progress)
            .show()

        CoroutineScope(Dispatchers.IO).launch {
            val mods = mutableListOf<RemoteEntry>()
            try {
                val q = URLEncoder.encode(gameTitle, "UTF-8")
                val searchUrl = "https://gamebanana.com/apiv11/Util/Search/Results?_sModelName=Game&_nPage=1&_sSearchString=$q"
                val gameJson = JSONObject(URL(searchUrl).readText())
                val records = gameJson.optJSONArray("_aRecords")
                val gameId = if (records != null && records.length() > 0) records.getJSONObject(0).optInt("_idRow", -1) else -1

                if (gameId > 0) {
                    val modListUrl = "https://gamebanana.com/apiv11/Mod/Index?_nPage=1&_nPerpage=15&_aFilters%5BGeneric_Game%5D=$gameId&_sSort=Generic_MostDownloaded"
                    val modJson = JSONObject(URL(modListUrl).readText())
                    val modRecords = modJson.optJSONArray("_aRecords")
                    if (modRecords != null) {
                        for (i in 0 until modRecords.length()) {
                            val m = modRecords.getJSONObject(i)
                            val name = m.optString("_sName")
                            val profileUrl = m.optString("_sProfileUrl")
                            if (name.isNotBlank() && profileUrl.startsWith("https://")) {
                                mods.add(RemoteEntry(name, profileUrl))
                            }
                        }
                    }
                }
            } catch (_ : Exception) {
            }

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (mods.isEmpty()) {
                    Toast.makeText(context, "Nenhum mod encontrado no GameBanana para $gameTitle", Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle("GameBanana • $gameTitle")
                    .setItems(mods.map { it.label }.toTypedArray()) { _, idx ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mods[idx].url)))
                    }
                    .setNegativeButton("Fechar", null)
                    .show()
            }
        }
    }

    private fun fetchNxCheats(context : Context, game : AppItem) {
        val titleId = game.titleId?.uppercase()
        if (titleId.isNullOrBlank()) {
            Toast.makeText(context, "Title ID indisponível para este jogo", Toast.LENGTH_SHORT).show()
            return
        }

        val loading = MaterialAlertDialogBuilder(context)
            .setTitle("Buscando Cheats ($titleId)...")
            .setView(ProgressBar(context).apply { setPadding(40, 40, 40, 40) })
            .show()

        CoroutineScope(Dispatchers.IO).launch {
            var summary = ""
            try {
                val url = "https://raw.githubusercontent.com/sthetix/nx-cheats-db/main/cheats/$titleId.json"
                val json = JSONObject(URL(url).readText())
                val sb = StringBuilder()
                val keys = json.keys()
                while (keys.hasNext()) {
                    val buildId = keys.next()
                    sb.append("Build: $buildId\n")
                    val section = json.optJSONObject(buildId) ?: continue
                    val cheatKeys = section.keys()
                    while (cheatKeys.hasNext()) {
                        sb.append(" • ${cheatKeys.next()}\n")
                    }
                    sb.append("\n")
                }
                summary = sb.toString()
            } catch (_ : Exception) {
            }

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (summary.isBlank()) {
                    Toast.makeText(context, "Nenhum cheat encontrado para $titleId", Toast.LENGTH_SHORT).show()
                } else {
                    MaterialAlertDialogBuilder(context)
                        .setTitle("Cheats • ${game.title}")
                        .setMessage(summary)
                        .setPositiveButton("Fechar", null)
                        .show()
                }
            }
        }
    }

    private fun fetchCnxMods(context : Context, game : AppItem) {
        val titleId = game.titleId?.uppercase()
        if (titleId.isNullOrBlank()) {
            Toast.makeText(context, "Title ID indisponível para este jogo", Toast.LENGTH_SHORT).show()
            return
        }

        val loading = MaterialAlertDialogBuilder(context)
            .setTitle("Buscando no CNX Index...")
            .setView(ProgressBar(context).apply { setPadding(40, 40, 40, 40) })
            .show()

        CoroutineScope(Dispatchers.IO).launch {
            val entries = mutableListOf<RemoteEntry>()
            try {
                val json = JSONObject(URL("https://raw.githubusercontent.com/gamemoddesignbr/nx-links/master/nx-links-v204.json").readText())
                for (sectionName in listOf("translations", "modifications")) {
                    val arr = json.optJSONArray(sectionName) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        if (!obj.optBoolean("enabled", true)) continue
                        val raw = obj.toString()
                        if (raw.contains(titleId, ignoreCase = true)) {
                            val name = obj.optString("name", obj.optString("title", "Mod/Tradução"))
                            val url = obj.optString("url", "")
                            if (url.startsWith("https://")) entries.add(RemoteEntry(name, url))
                        }
                    }
                }
            } catch (_ : Exception) {
            }

            withContext(Dispatchers.Main) {
                if (!loading.isShowing) return@withContext
                loading.dismiss()
                if (entries.isEmpty()) {
                    Toast.makeText(context, "Nenhuma tradução/mod CNX para $titleId", Toast.LENGTH_SHORT).show()
                } else {
                    MaterialAlertDialogBuilder(context)
                        .setTitle("CNX • ${game.title}")
                        .setItems(entries.map { it.label }.toTypedArray()) { _, idx ->
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entries[idx].url)))
                        }
                        .setNegativeButton("Fechar", null)
                        .show()
                }
            }
        }
    }
}
