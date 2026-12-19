package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.stratoemu.strato.utils.ConsoleSoundManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Navegador nativo do GameBanana para o Skyzu Switch 2:
 * - Cards com imagens reais (thumbnails carregadas em background)
 * - Filtros por jogo via L/R (Zelda TotK, BotW, Mario Kart 8, Odyssey, Wonder, Pokémon, Smash)
 * - Pesquisa integrada ao teclado Switch 2 (botão Y)
 * - Tela de detalhes com galeria de fotos (◀/▶) e download direto no console (_aFiles)
 * - 100% operável pelo controle (D-Pad, L/R, Y, A, B)
 */
object Switch2GameBananaOverlay {

    private data class GamePreset(val id: Int, val label: String)
    private data class ModSummary(
        val id: Int,
        val name: String,
        val author: String,
        val gameName: String,
        val likes: Int,
        val thumbUrl: String?
    )
    private data class ModFile(val name: String, val sizeBytes: Long, val downloadUrl: String)

    private val presets = listOf(
        GamePreset(7617, "Zelda TotK"),
        GamePreset(6386, "Zelda BotW"),
        GamePreset(5679, "Mario Kart 8"),
        GamePreset(6376, "Odyssey"),
        GamePreset(18890, "Wonder"),
        GamePreset(16779, "Pokémon S/V"),
        GamePreset(6498, "Smash Ult.")
    )

    private fun resolveColor(context: Context, attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
    }

    private fun createFullscreenDialog(context: Context): Dialog =
        Dialog(context, android.R.style.Theme_NoTitleBar_Fullscreen).apply {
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

    private fun loadRemoteBitmap(url: String, target: ImageView) {
        CoroutineScope(Dispatchers.IO).launch {
            var bmp: Bitmap? = null
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 7000
                    readTimeout = 9000
                }
                conn.inputStream.use { bmp = BitmapFactory.decodeStream(it) }
            } catch (_: Exception) {}
            if (bmp != null) {
                withContext(Dispatchers.Main) { target.setImageBitmap(bmp) }
            }
        }
    }

    private fun guessPresetIndex(title: String?): Int {
        val t = title?.lowercase().orEmpty()
        return when {
            t.contains("tears") || t.contains("totk") || t.contains("kingdom") -> 0
            t.contains("breath") || t.contains("botw") -> 1
            t.contains("kart") -> 2
            t.contains("odyssey") -> 3
            t.contains("wonder") -> 4
            t.contains("pokemon") || t.contains("pokémon") || t.contains("scarlet") || t.contains("violet") -> 5
            t.contains("smash") -> 6
            else -> 0
        }
    }

    fun show(context: Context, initialGameTitle: String? = null) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val p = Switch2UiKit.palette(context)
        val bg = p.bg
        val surface = p.surface
        val surface2 = p.surface2
        val onBg = p.text
        val accent = p.accent
        val divider = p.divider

        var presetIdx = guessPresetIndex(initialGameTitle)
        var searchQuery = ""
        var mods = mutableListOf<ModSummary>()
        var focusedGridIdx = 0

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(px(22f), px(12f), px(22f), px(8f))
        }

        // Cabeçalho fixo
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8f))
        }
        header.addView(View(context).apply {
            background = GradientDrawable().apply { setColor(accent); cornerRadius = px(3f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(px(5f), px(20f)).apply { rightMargin = px(10f) }
        })
        header.addView(TextView(context).apply {
            text = "GameBanana — Mods & Cheats"
            textSize = 17.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val searchBtn = TextView(context).apply {
            text = "Buscar (Y)"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(px(14f), px(6f), px(14f), px(6f))
            background = GradientDrawable().apply { setColor(accent); cornerRadius = px(16f).toFloat() }
        }
        header.addView(searchBtn)
        root.addView(header)

        // Barra de filtros por jogo (fixa)
        val pillScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val pillRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(2f), 0, px(6f))
        }
        val pillViews = mutableListOf<TextView>()
        pillScroll.addView(pillRow)
        root.addView(pillScroll)
        root.addView(View(context).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f))
        })

        // Container rolável dos cards
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val grid = GridLayout(context).apply {
            columnCount = 3
            clipChildren = false
            clipToPadding = false
            setPadding(0, px(8f), 0, px(18f))
        }
        scroll.addView(grid)
        root.addView(scroll)

        // Rodapé fixo com cápsulas circulares pretas estilo Switch 2
        root.addView(View(context).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f))
        })
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6f), 0, 0)
            addView(TextView(context).apply {
                text = "D-Pad: Navegar"
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.muted)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch2UiKit.makeHintItem(context, "L/R", "Jogo", isShoulder = true))
            addView(Switch2UiKit.makeHintItem(context, "Y", "Buscar"))
            addView(Switch2UiKit.makeHintItem(context, "B", "Voltar") { ConsoleSoundManager.playBack(); dialog.dismiss() })
            addView(Switch2UiKit.makeHintItem(context, "A", "Abrir"))
        })

        val cardRings = mutableListOf<Switch2FocusRingView>()
        val cardWraps = mutableListOf<FrameLayout>()

        fun refreshFocus() {
            cardRings.forEachIndexed { i, r ->
                r.visibility = if (i == focusedGridIdx) View.VISIBLE else View.INVISIBLE
                if (i == focusedGridIdx) {
                    cardWraps[i].parent?.requestChildFocus(cardWraps[i], cardWraps[i])
                }
            }
        }

        fun refreshPills() {
            pillViews.forEachIndexed { i, tv ->
                val active = i == presetIdx
                tv.setTextColor(if (active) Color.WHITE else onBg)
                tv.background = GradientDrawable().apply {
                    setColor(if (active) accent else surface2)
                    cornerRadius = px(18f).toFloat()
                }
            }
        }

        fun openDetail(mod: ModSummary) {
            ConsoleSoundManager.playSelect()
            val detail = createFullscreenDialog(context)
            val dRoot = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(bg)
                setPadding(px(22f), px(12f), px(22f), px(10f))
            }
            val titleTv = TextView(context).apply {
                text = mod.name
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(onBg)
            }
            dRoot.addView(titleTv)
            dRoot.addView(TextView(context).apply {
                text = "${mod.gameName} • por ${mod.author} • ${mod.likes} curtidas"
                textSize = 12f
                setTextColor(onBg)
                alpha = 0.72f
                setPadding(0, px(2f), 0, px(8f))
            })

            val dScroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val dCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val heroImg = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.BLACK)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(170f))
            }
            mod.thumbUrl?.let { loadRemoteBitmap(it, heroImg) }
            dCol.addView(heroImg)

            val galleryHint = TextView(context).apply {
                text = "Carregando fotos e arquivos..."
                textSize = 12f
                setTextColor(accent)
                setPadding(0, px(6f), 0, px(8f))
            }
            dCol.addView(galleryHint)

            val filesCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            dCol.addView(filesCol)
            dScroll.addView(dCol)
            dRoot.addView(dScroll)
            dRoot.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(6f), 0, 0)
                addView(TextView(context).apply {
                    text = "◀/▶: Foto • ▲/▼: Arquivo"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(p.muted)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(Switch2UiKit.makeHintItem(context, "B", "Fechar") { ConsoleSoundManager.playBack(); detail.dismiss() })
                addView(Switch2UiKit.makeHintItem(context, "A", "Baixar"))
            })
            detail.setContentView(dRoot)

            val galleryUrls = mutableListOf<String>()
            val filesList = mutableListOf<ModFile>()
            val fileRings = mutableListOf<Switch2FocusRingView>()
            val fileBadges = mutableListOf<TextView>()
            var imgIdx = 0
            var fileFocus = 0

            fun refreshFileFocus() {
                fileRings.forEachIndexed { i, r ->
                    r.visibility = if (i == fileFocus) View.VISIBLE else View.INVISIBLE
                }
            }

            fun startDownload(fIdx: Int) {
                val f = filesList.getOrNull(fIdx) ?: return
                val badge = fileBadges.getOrNull(fIdx) ?: return
                badge.text = "Baixando..."
                ConsoleSoundManager.playSelect()
                CoroutineScope(Dispatchers.IO).launch {
                    var ok = false
                    try {
                        val dir = File(context.getExternalFilesDir(null), "skyzu_mods").apply { mkdirs() }
                        val out = File(dir, f.name.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
                        val conn = (URL(f.downloadUrl).openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = true
                            connectTimeout = 10000
                            readTimeout = 20000
                        }
                        conn.inputStream.use { inp -> FileOutputStream(out).use { o -> inp.copyTo(o) } }
                        ok = out.exists() && out.length() > 0
                    } catch (_: Exception) {}
                    withContext(Dispatchers.Main) {
                        badge.text = if (ok) "Salvo ✓" else "Erro"
                        if (ok) {
                            ConsoleSoundManager.playToggle(true)
                            Toast.makeText(context, "Salvo no console: ${f.name}", Toast.LENGTH_SHORT).show()
                        } else {
                            ConsoleSoundManager.playError()
                        }
                    }
                }
            }

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val json = JSONObject(URL("https://gamebanana.com/apiv11/Mod/${mod.id}/ProfilePage").readText())
                    val media = json.optJSONObject("_aPreviewMedia")?.optJSONArray("_aImages")
                    if (media != null) {
                        for (i in 0 until media.length()) {
                            val im = media.getJSONObject(i)
                            val base = im.optString("_sBaseUrl")
                            val file = im.optString("_sFile")
                            if (base.startsWith("https://") && file.isNotBlank()) galleryUrls += "$base/$file"
                        }
                    }
                    val arr = json.optJSONArray("_aFiles")
                    if (arr != null) {
                        for (i in 0 until arr.length().coerceAtMost(6)) {
                            val f = arr.getJSONObject(i)
                            val dl = f.optString("_sDownloadUrl")
                            val fn = f.optString("_sFile")
                            if (dl.startsWith("https://") && fn.isNotBlank()) {
                                filesList += ModFile(fn, f.optLong("_nFilesize", 0L), dl)
                            }
                        }
                    }
                } catch (_: Exception) {}
                withContext(Dispatchers.Main) {
                    if (!detail.isShowing) return@withContext
                    if (galleryUrls.isNotEmpty()) {
                        galleryHint.text = "Foto 1 / ${galleryUrls.size} • ${filesList.size} arquivo(s) para download direto"
                        loadRemoteBitmap(galleryUrls[0], heroImg)
                    } else {
                        galleryHint.text = "${filesList.size} arquivo(s) para download direto"
                    }
                    filesList.forEachIndexed { idx, mf ->
                        val mb = if (mf.sizeBytes > 0) String.format("%.1f MB", mf.sizeBytes / 1048576.0) else ""
                        val wrap = FrameLayout(context).apply {
                            clipChildren = false
                            clipToPadding = false
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = px(4f)
                            }
                        }
                        val ring = Switch2FocusRingView(context).apply {
                            cornerRadiusDp = 12f
                            strokeWidthDp = 2.6f
                            visibility = View.INVISIBLE
                        }
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(px(14f), px(10f), px(14f), px(10f))
                            background = GradientDrawable().apply { setColor(surface); cornerRadius = px(10f).toFloat() }
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                                setMargins(px(4f), px(4f), px(4f), px(4f))
                            }
                            setOnClickListener { fileFocus = idx; refreshFileFocus(); startDownload(idx) }
                        }
                        val nameTv = TextView(context).apply {
                            text = if (mb.isNotBlank()) "${mf.name} ($mb)" else mf.name
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(onBg)
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val badge = TextView(context).apply {
                            text = "Baixar"
                            textSize = 12.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(accent)
                        }
                        row.addView(nameTv)
                        row.addView(badge)
                        wrap.addView(ring)
                        wrap.addView(row)
                        filesCol.addView(wrap)
                        fileRings += ring
                        fileBadges += badge
                    }
                    refreshFileFocus()
                }
            }

            detail.setOnKeyListener { _, kc, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (kc) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (galleryUrls.size > 1) {
                            imgIdx = (imgIdx + 1) % galleryUrls.size
                            galleryHint.text = "Foto ${imgIdx + 1} / ${galleryUrls.size} • ${filesList.size} arquivo(s)"
                            loadRemoteBitmap(galleryUrls[imgIdx], heroImg)
                            ConsoleSoundManager.playMove(pan = 0.25f)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (galleryUrls.size > 1) {
                            imgIdx = (imgIdx - 1 + galleryUrls.size) % galleryUrls.size
                            galleryHint.text = "Foto ${imgIdx + 1} / ${galleryUrls.size} • ${filesList.size} arquivo(s)"
                            loadRemoteBitmap(galleryUrls[imgIdx], heroImg)
                            ConsoleSoundManager.playMove(pan = -0.25f)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (filesList.isNotEmpty()) { fileFocus = (fileFocus + 1) % filesList.size; ConsoleSoundManager.playMove(); refreshFileFocus() }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (filesList.isNotEmpty()) { fileFocus = (fileFocus - 1 + filesList.size) % filesList.size; ConsoleSoundManager.playMove(); refreshFileFocus() }
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        startDownload(fileFocus)
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                        ConsoleSoundManager.playBack()
                        detail.dismiss()
                        true
                    }
                    else -> false
                }
            }
            detail.show()
        }

        fun loadMods() {
            grid.removeAllViews()
            cardRings.clear()
            cardWraps.clear()
            grid.addView(ProgressBar(context))
            val gameId = presets[presetIdx].id
            val q = searchQuery.trim()
            searchBtn.text = if (q.isNotBlank()) "Busca: $q (Y)" else "Buscar (Y)"

            CoroutineScope(Dispatchers.IO).launch {
                val list = mutableListOf<ModSummary>()
                try {
                    val base = if (q.isNotBlank()) {
                        val enc = URLEncoder.encode(q, "UTF-8")
                        "https://gamebanana.com/apiv11/Util/Search/Results?_sModelName=Mod&_nPage=1&_nPerpage=15&_sSearchString=$enc"
                    } else {
                        "https://gamebanana.com/apiv11/Mod/Index?_nPage=1&_nPerpage=15&_aFilters%5BGeneric_Game%5D=$gameId&_sSort=Generic_MostDownloaded"
                    }
                    val json = JSONObject(URL(base).readText())
                    val arr = json.optJSONArray("_aRecords")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val m = arr.getJSONObject(i)
                            val id = m.optInt("_idRow", -1)
                            val name = m.optString("_sName")
                            val imgObj = m.optJSONObject("_aPreviewMedia")?.optJSONArray("_aImages")?.optJSONObject(0)
                            val thumb = if (imgObj != null) {
                                val bu = imgObj.optString("_sBaseUrl")
                                val tf = imgObj.optString("_sFile220", imgObj.optString("_sFile"))
                                if (bu.startsWith("https://") && tf.isNotBlank()) "$bu/$tf" else null
                            } else null
                            if (id > 0 && name.isNotBlank()) {
                                list += ModSummary(
                                    id = id,
                                    name = name,
                                    author = m.optJSONObject("_aSubmitter")?.optString("_sName") ?: "Autor",
                                    gameName = m.optJSONObject("_aGame")?.optString("_sName") ?: presets[presetIdx].label,
                                    likes = m.optInt("_nLikeCount", 0),
                                    thumbUrl = thumb
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
                withContext(Dispatchers.Main) {
                    if (!dialog.isShowing) return@withContext
                    grid.removeAllViews()
                    mods = list
                    focusedGridIdx = 0
                    if (list.isEmpty()) {
                        grid.addView(TextView(context).apply {
                            text = "Nenhum mod encontrado."
                            textSize = 14.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(onBg)
                            setPadding(px(12f), px(20f), px(12f), px(20f))
                        })
                        return@withContext
                    }
                    list.forEachIndexed { idx, mod ->
                        val wrap = FrameLayout(context).apply {
                            clipChildren = false
                            clipToPadding = false
                            layoutParams = GridLayout.LayoutParams().apply {
                                width = 0
                                height = px(158f)
                                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                                setMargins(px(5f), px(5f), px(5f), px(5f))
                            }
                        }
                        val ring = Switch2FocusRingView(context).apply {
                            cornerRadiusDp = 14f
                            strokeWidthDp = 2.8f
                            visibility = View.INVISIBLE
                        }
                        val card = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            background = GradientDrawable().apply {
                                setColor(surface)
                                cornerRadius = px(12f).toFloat()
                            }
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            ).apply { setMargins(px(4f), px(4f), px(4f), px(4f)) }
                            setOnClickListener {
                                focusedGridIdx = idx
                                refreshFocus()
                                openDetail(mod)
                            }
                        }
                        val thumbView = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setBackgroundColor(surface2)
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(80f))
                        }
                        mod.thumbUrl?.let { loadRemoteBitmap(it, thumbView) }
                        card.addView(thumbView)
                        card.addView(TextView(context).apply {
                            text = mod.name
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(onBg)
                            setPadding(px(8f), px(6f), px(8f), px(2f))
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                        })
                        card.addView(TextView(context).apply {
                            text = "${mod.author} • ${mod.likes} ♥"
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            textSize = 10f
                            setTextColor(p.muted)
                            setPadding(px(8f), 0, px(8f), px(7f))
                        })
                        wrap.addView(ring)
                        wrap.addView(card)
                        grid.addView(wrap)
                        cardRings += ring
                        cardWraps += wrap
                    }
                    refreshFocus()
                }
            }
        }

        presets.forEachIndexed { i, preset ->
            val tv = TextView(context).apply {
                text = preset.label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(12f), px(6f), px(12f), px(6f))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = px(6f)
                }
                setOnClickListener {
                    presetIdx = i
                    searchQuery = ""
                    ConsoleSoundManager.playMove()
                    refreshPills()
                    loadMods()
                }
            }
            pillRow.addView(tv)
            pillViews += tv
        }

        searchBtn.setOnClickListener {
            ConsoleSoundManager.playSelect()
            ConsoleKeyboardDialog.show(context, searchQuery, "Buscar mods e cheats no GameBanana") { q ->
                searchQuery = q
                loadMods()
            }
        }

        dialog.setContentView(root)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    presetIdx = (presetIdx + 1) % presets.size
                    searchQuery = ""
                    ConsoleSoundManager.playMove(pan = 0.35f)
                    refreshPills()
                    loadMods()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    presetIdx = (presetIdx - 1 + presets.size) % presets.size
                    searchQuery = ""
                    ConsoleSoundManager.playMove(pan = -0.35f)
                    refreshPills()
                    loadMods()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    ConsoleSoundManager.playSelect()
                    ConsoleKeyboardDialog.show(context, searchQuery, "Buscar mods e cheats no GameBanana") { q ->
                        searchQuery = q
                        loadMods()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (mods.isNotEmpty()) { focusedGridIdx = (focusedGridIdx + 1) % mods.size; ConsoleSoundManager.playMove(pan = 0.25f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (mods.isNotEmpty()) { focusedGridIdx = (focusedGridIdx - 1 + mods.size) % mods.size; ConsoleSoundManager.playMove(pan = -0.25f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (mods.isNotEmpty()) { focusedGridIdx = (focusedGridIdx + 3).coerceAtMost(mods.lastIndex); ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (mods.isNotEmpty()) { focusedGridIdx = (focusedGridIdx - 3).coerceAtLeast(0); ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    mods.getOrNull(focusedGridIdx)?.let { openDetail(it) }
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

        refreshPills()
        loadMods()
        dialog.show()
    }
}
