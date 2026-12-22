package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.Context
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.card.MaterialCardView
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GroupManager

/**
 * Tela nativa "Todos os Softwares & Grupos" fiel ao design Nintendo Switch 2:
 * - Cabeçalho centralizado com chips L / R e abas "Jogos (N)" | "Grupos (M)" com sublinhado azul
 * - Aba Jogos: grade 6 colunas com capas arredondadas e slots limpos
 * - Aba Grupos: card "+ Criar Grupo" com ícone circular azul suave + collage 1 grande + 2 pequenas
 * - Seletor de jogos: grade 5 colunas à esquerda + sidebar direita fixa (Buscar Y, X / 200, + Avançar)
 */
object Switch2GroupsOverlay {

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

    fun show(context: Context, allGames: List<AppItem>, onLaunchGame: (AppItem) -> Unit) {
        showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
    }

    private fun showTabbedHome(
        context: Context,
        allGames: List<AppItem>,
        initialTab: Int,
        onLaunchGame: (AppItem) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val p = Switch2UiKit.palette(context)

        val groups = GroupManager.getGroups(context)
        var activeTab = initialTab.coerceIn(0, 1) // 0 = Jogos, 1 = Grupos
        var focusIdx = 0

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(px(22f), px(12f), px(22f), px(8f))
            clipChildren = true
            clipToPadding = true
        }

        // Cabeçalho Switch 2: [L]    Jogos (N)   Grupos (M)    [R]
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(2f), 0, px(6f))
        }

        fun makeShoulderChip(glyph: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = glyph
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.muted)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(p.surface2)
                cornerRadius = px(5f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(24f), px(22f))
            setOnClickListener { onClick() }
        }

        fun makeTabView(label: String): Pair<LinearLayout, Pair<TextView, View>> {
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(16f), px(4f), px(16f), 0)
            }
            val tv = TextView(context).apply {
                text = label
                textSize = 16.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, px(6f))
            }
            val line = View(context).apply {
                background = GradientDrawable().apply {
                    setColor(p.accent)
                    cornerRadius = px(2f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(3f))
            }
            wrap.addView(tv)
            wrap.addView(line)
            return wrap to (tv to line)
        }

        val (tabGamesWrap, tabGamesPair) = makeTabView("Jogos (${allGames.size})")
        val (tabGroupsWrap, tabGroupsPair) = makeTabView("Grupos (${groups.size})")

        val contentScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            clipChildren = true
            clipToPadding = true
        }
        val contentHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(2f), px(12f), px(2f), px(14f))
        }
        contentScroll.addView(contentHost)

        val rings = mutableListOf<Switch2FocusRingView>()
        val actions = mutableListOf<() -> Unit>()
        var currentColumns = 6

        fun refreshFocus() {
            val gamesActive = activeTab == 0
            tabGamesPair.first.setTextColor(if (gamesActive) p.accent else p.muted)
            tabGamesPair.second.visibility = if (gamesActive) View.VISIBLE else View.INVISIBLE
            tabGroupsPair.first.setTextColor(if (!gamesActive) p.accent else p.muted)
            tabGroupsPair.second.visibility = if (!gamesActive) View.VISIBLE else View.INVISIBLE

            rings.forEachIndexed { i, r ->
                r.visibility = if (i == focusIdx) View.VISIBLE else View.INVISIBLE
            }
        }

        fun renderTab() {
            contentHost.removeAllViews()
            rings.clear()
            actions.clear()
            focusIdx = 0

            if (activeTab == 0) {
                currentColumns = 6
                val grid = GridLayout(context).apply {
                    columnCount = 6
                    clipChildren = false
                    clipToPadding = false
                }
                allGames.forEachIndexed { idx, g ->
                    val wrap = FrameLayout(context).apply {
                        clipChildren = false
                        clipToPadding = false
                        layoutParams = GridLayout.LayoutParams().apply {
                            width = 0
                            height = px(108f)
                            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            setMargins(px(5f), px(5f), px(5f), px(5f))
                        }
                    }
                    val ring = Switch2FocusRingView(context).apply {
                        cornerRadiusDp = 13f
                        strokeWidthDp = 2.8f
                        visibility = View.INVISIBLE
                    }
                    val card = MaterialCardView(context).apply {
                        radius = px(11f).toFloat()
                        cardElevation = 0f
                        setCardBackgroundColor(p.surface)
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                            setMargins(px(4f), px(4f), px(4f), px(4f))
                        }
                        setOnClickListener {
                            focusIdx = idx
                            refreshFocus()
                            ConsoleSoundManager.playLaunch()
                            dialog.dismiss()
                            onLaunchGame(g)
                        }
                    }
                    val img = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(g.bitmapIcon)
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    }
                    card.addView(img)
                    wrap.addView(ring)
                    wrap.addView(card)
                    grid.addView(wrap)
                    rings += ring
                    actions += {
                        ConsoleSoundManager.playLaunch()
                        dialog.dismiss()
                        onLaunchGame(g)
                    }
                }
                // Fill remainder of row with clean Switch 2 empty slots
                val rem = (6 - (allGames.size % 6)) % 6
                val emptyToAdd = if (allGames.isEmpty()) 6 else rem
                repeat(emptyToAdd) {
                    val slot = View(context).apply {
                        background = GradientDrawable().apply {
                            setColor(p.slotEmpty)
                            cornerRadius = px(11f).toFloat()
                        }
                        layoutParams = GridLayout.LayoutParams().apply {
                            width = 0
                            height = px(100f)
                            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            setMargins(px(9f), px(9f), px(9f), px(9f))
                        }
                    }
                    grid.addView(slot)
                }
                contentHost.addView(grid)
            } else {
                currentColumns = 4
                val grid = GridLayout(context).apply {
                    columnCount = 4
                    clipChildren = false
                    clipToPadding = false
                }

                // Card 0: Criar Grupo com círculo azul suave e "+" limpo (idêntico ao screenshot!)
                val createWrap = FrameLayout(context).apply {
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = px(136f)
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(px(6f), px(6f), px(6f), px(6f))
                    }
                }
                val createRing = Switch2FocusRingView(context).apply {
                    cornerRadiusDp = 15f
                    strokeWidthDp = 2.8f
                }
                val openCreate = {
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    showGroupSelector(context, allGames, null, emptyList()) {
                        showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    }
                }
                val createCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(p.surface)
                        cornerRadius = px(13f).toFloat()
                    }
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                        setMargins(px(4f), px(4f), px(4f), px(4f))
                    }
                    setOnClickListener { openCreate() }
                }
                val plusBadge = TextView(context).apply {
                    text = "+"
                    textSize = 22f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(p.accent)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(if (p.isDark) 52 else 28, Color.red(p.accent), Color.green(p.accent), Color.blue(p.accent)))
                    }
                    layoutParams = LinearLayout.LayoutParams(px(42f), px(42f)).apply { bottomMargin = px(10f) }
                }
                createCard.addView(plusBadge)
                createCard.addView(TextView(context).apply {
                    text = "Criar Grupo"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(p.text)
                })
                createWrap.addView(createRing)
                createWrap.addView(createCard)
                grid.addView(createWrap)
                rings += createRing
                actions += openCreate

                // Cards de grupos com prévia collage de capas (1 grande + 2 pequenas)
                groups.forEachIndexed { idx, grp ->
                    val grpGames = allGames.filter { grp.gameKeys.contains(it.key()) }
                    val wrap = FrameLayout(context).apply {
                        clipChildren = false
                        clipToPadding = false
                        layoutParams = GridLayout.LayoutParams().apply {
                            width = 0
                            height = px(136f)
                            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            setMargins(px(6f), px(6f), px(6f), px(6f))
                        }
                    }
                    val ring = Switch2FocusRingView(context).apply {
                        cornerRadiusDp = 15f
                        strokeWidthDp = 2.8f
                        visibility = View.INVISIBLE
                    }
                    val openDetail = {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        showGroupDetail(context, grp, allGames, onLaunchGame)
                    }
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(10f), px(10f), px(10f), px(10f))
                        background = GradientDrawable().apply {
                            setColor(p.surface)
                            cornerRadius = px(13f).toFloat()
                        }
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                            setMargins(px(4f), px(4f), px(4f), px(4f))
                        }
                        setOnClickListener { openDetail() }
                    }
                    // Collage
                    val collage = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            bottomMargin = px(8f)
                        }
                    }
                    val big = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(p.slotEmpty)
                        grpGames.getOrNull(0)?.let { setImageBitmap(it.bitmapIcon) }
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f).apply {
                            rightMargin = px(4f)
                        }
                    }
                    val rightStack = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.7f)
                    }
                    val sm1 = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(p.slotEmpty)
                        grpGames.getOrNull(1)?.let { setImageBitmap(it.bitmapIcon) }
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            bottomMargin = px(4f)
                        }
                    }
                    val sm2 = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(p.slotEmpty)
                        grpGames.getOrNull(2)?.let { setImageBitmap(it.bitmapIcon) }
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                    }
                    rightStack.addView(sm1)
                    rightStack.addView(sm2)
                    collage.addView(big)
                    collage.addView(rightStack)
                    card.addView(collage)

                    card.addView(TextView(context).apply {
                        text = "${grp.name} (${grpGames.size})"
                        maxLines = 1
                        textSize = 12.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.text)
                    })
                    wrap.addView(ring)
                    wrap.addView(card)
                    grid.addView(wrap)
                    rings += ring
                    actions += openDetail
                }
                contentHost.addView(grid)
            }
            refreshFocus()
        }

        val switchTab: (Int) -> Unit = { target ->
            if (target != activeTab) {
                activeTab = target
                ConsoleSoundManager.playMove(if (target == 1) 0.25f else -0.25f)
                renderTab()
            }
        }
        tabGamesWrap.setOnClickListener { switchTab(0) }
        tabGroupsWrap.setOnClickListener { switchTab(1) }

        tabBar.addView(makeShoulderChip("L") { switchTab(0) })
        tabBar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        tabBar.addView(tabGamesWrap)
        tabBar.addView(tabGroupsWrap)
        tabBar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        tabBar.addView(makeShoulderChip("R") { switchTab(1) })
        root.addView(tabBar)

        root.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f))
        })
        root.addView(contentScroll)
        root.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f))
        })
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6f), 0, 0)
            addView(TextView(context).apply {
                text = "L / R: Abas • A: Abrir / Criar • X: Excluir"
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.muted)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch2UiKit.makeHintItem(context, "B", "Voltar") { ConsoleSoundManager.playBack(); dialog.dismiss() })
            addView(Switch2UiKit.makeHintItem(context, "A", "Iniciar") { actions.getOrNull(focusIdx)?.invoke() })
        })

        dialog.setContentView(root)
        Switch2UiKit.animateOverlayEnter(root)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val total = actions.size
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_L1 -> { switchTab(0); true }
                KeyEvent.KEYCODE_BUTTON_R1 -> { switchTab(1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (total > 0) { focusIdx = (focusIdx + 1) % total; ConsoleSoundManager.playMove(pan = 0.2f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (total > 0) { focusIdx = (focusIdx - 1 + total) % total; ConsoleSoundManager.playMove(pan = -0.2f); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (total > 0) { focusIdx = (focusIdx + currentColumns).coerceAtMost(total - 1); ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (total > 0) { focusIdx = (focusIdx - currentColumns).coerceAtLeast(0); ConsoleSoundManager.playMove(); refreshFocus() }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    if (activeTab == 1 && focusIdx > 0 && focusIdx - 1 < groups.size) {
                        GroupManager.deleteGroup(context, groups[focusIdx - 1].id)
                        ConsoleSoundManager.playBack()
                        dialog.dismiss()
                        showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    actions.getOrNull(focusIdx)?.invoke()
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
        renderTab()
        dialog.show()
    }

    /**
     * Tela dividida estilo Nintendo Switch 2: "Selecionar Softwares para Adicionar".
     * Cabeçalho fixo + grade 5 colunas à esquerda com checkmark + sidebar direita fixa.
     */
    fun showGroupSelector(
        context: Context,
        allGames: List<AppItem>,
        editingGroup: GroupManager.GameGroup?,
        initialKeys: List<String>,
        onDone: () -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val p = Switch2UiKit.palette(context)

        val selectedKeys = initialKeys.toMutableSet()
        var query = ""
        var pane = 0 // 0 = grid, 1 = sidebar
        var gridIdx = 0
        var sidebarIdx = 1 // 0 = Buscar, 1 = Avançar

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(px(20f), px(10f), px(20f), px(8f))
        }

        val subHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8f))
        }
        subHeader.addView(View(context).apply {
            background = GradientDrawable().apply { setColor(p.accent); cornerRadius = px(3f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(px(5f), px(18f)).apply { rightMargin = px(8f) }
        })
        subHeader.addView(TextView(context).apply {
            text = "Selecionar Softwares para Adicionar"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val focusedTitleChip = TextView(context).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            setPadding(px(12f), px(4f), px(12f), px(4f))
            background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(14f).toFloat() }
        }
        subHeader.addView(focusedTitleChip)
        root.addView(subHeader)

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        val grid = GridLayout(context).apply {
            columnCount = 5
            clipChildren = false
            clipToPadding = false
            setPadding(px(2f), px(4f), px(6f), px(8f))
        }
        scroll.addView(grid)
        split.addView(scroll)

        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(10f), px(10f), px(10f), px(10f))
            background = GradientDrawable().apply { setColor(p.surface); cornerRadius = px(14f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(px(176f), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                leftMargin = px(10f)
            }
        }
        val searchRing = Switch2FocusRingView(context).apply { cornerRadiusDp = 12f; strokeWidthDp = 2.6f; visibility = View.INVISIBLE }
        val searchWrap = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        val searchBtn = TextView(context).apply {
            text = "Buscar (Y)"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(8f), px(10f), px(8f))
            background = GradientDrawable().apply { setColor(p.surface2); cornerRadius = px(10f).toFloat() }
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(3f), px(3f), px(3f), px(3f))
            }
        }
        searchWrap.addView(searchRing)
        searchWrap.addView(searchBtn)
        sidebar.addView(searchWrap)

        val counterTv = TextView(context).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            gravity = Gravity.CENTER
            setPadding(px(8f), px(8f), px(8f), px(8f))
            background = GradientDrawable().apply { setColor(p.surface2); cornerRadius = px(10f).toFloat() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = px(8f)
            }
        }
        sidebar.addView(counterTv)

        sidebar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        val nextRing = Switch2FocusRingView(context).apply { cornerRadiusDp = 22f; strokeWidthDp = 2.6f; visibility = View.INVISIBLE }
        val nextWrap = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        val nextBtn = TextView(context).apply {
            text = "+ Avançar"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(px(12f), px(10f), px(12f), px(10f))
            background = GradientDrawable().apply { setColor(p.accent); cornerRadius = px(20f).toFloat() }
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(3f), px(3f), px(3f), px(3f))
            }
        }
        nextWrap.addView(nextRing)
        nextWrap.addView(nextBtn)
        sidebar.addView(nextWrap)
        split.addView(sidebar)
        root.addView(split)

        root.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(1f)).apply { topMargin = px(6f) }
        })
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6f), 0, 0)
            addView(TextView(context).apply {
                text = "D-Pad: Grade / Barra"
                textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.muted)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch2UiKit.makeHintItem(context, "Y", "Buscar"))
            addView(Switch2UiKit.makeHintItem(context, "+", "Avançar"))
            addView(Switch2UiKit.makeHintItem(context, "B", "Voltar") { ConsoleSoundManager.playBack(); dialog.dismiss(); onDone() })
            addView(Switch2UiKit.makeHintItem(context, "A", "Marcar"))
        })

        var filtered = allGames
        val tileRings = mutableListOf<Switch2FocusRingView>()
        val tileChecks = mutableListOf<TextView>()

        fun submitGroup() {
            if (selectedKeys.isEmpty()) {
                ConsoleSoundManager.playError()
                Toast.makeText(context, "Selecione ao menos 1 jogo", Toast.LENGTH_SHORT).show()
                return
            }
            ConsoleSoundManager.playSelect()
            ConsoleKeyboardDialog.show(context, editingGroup?.name ?: "", "Nome do Grupo") { grpName ->
                if (editingGroup != null) {
                    GroupManager.updateGroup(context, editingGroup.id, grpName, selectedKeys.toList())
                } else {
                    GroupManager.createGroup(context, grpName, selectedKeys.toList())
                }
                Toast.makeText(context, "Grupo salvo!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                onDone()
            }
        }

        fun refreshFocus() {
            counterTv.text = "Selecionados  ${selectedKeys.size} / 200"
            searchBtn.text = if (query.isNotBlank()) "Busca: $query" else "Buscar (Y)"
            searchRing.visibility = if (pane == 1 && sidebarIdx == 0) View.VISIBLE else View.INVISIBLE
            nextRing.visibility = if (pane == 1 && sidebarIdx == 1) View.VISIBLE else View.INVISIBLE
            nextBtn.alpha = if (selectedKeys.isEmpty()) 0.45f else 1f
            focusedTitleChip.text = filtered.getOrNull(gridIdx)?.title ?: ""

            tileRings.forEachIndexed { i, r ->
                r.visibility = if (pane == 0 && i == gridIdx) View.VISIBLE else View.INVISIBLE
            }
            tileChecks.forEachIndexed { i, ck ->
                val checked = filtered.getOrNull(i)?.let { selectedKeys.contains(it.key()) } == true
                ck.text = if (checked) "✓" else ""
                ck.background = GradientDrawable().apply {
                    setColor(if (checked) p.accent else Color.argb(120, 0, 0, 0))
                    cornerRadius = px(6f).toFloat()
                    setStroke(px(1.5f), Color.WHITE)
                }
            }
        }

        fun rebuildGrid() {
            grid.removeAllViews()
            tileRings.clear()
            tileChecks.clear()
            filtered = if (query.isBlank()) allGames else allGames.filter { it.title.contains(query, true) }
            gridIdx = gridIdx.coerceIn(0, (filtered.size - 1).coerceAtLeast(0))

            filtered.forEachIndexed { idx, game ->
                val wrap = FrameLayout(context).apply {
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = px(102f)
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(px(3f), px(3f), px(3f), px(3f))
                    }
                }
                val ring = Switch2FocusRingView(context).apply {
                    cornerRadiusDp = 12f
                    strokeWidthDp = 2.6f
                    visibility = View.INVISIBLE
                }
                val card = MaterialCardView(context).apply {
                    radius = px(10f).toFloat()
                    cardElevation = 0f
                    setCardBackgroundColor(p.surface)
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                        setMargins(px(3.5f), px(3.5f), px(3.5f), px(3.5f))
                    }
                    setOnClickListener {
                        pane = 0
                        gridIdx = idx
                        val key = game.key()
                        val willAdd = !selectedKeys.contains(key)
                        if (willAdd) selectedKeys.add(key) else selectedKeys.remove(key)
                        ConsoleSoundManager.playToggle(willAdd)
                        refreshFocus()
                    }
                }
                val img = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(game.bitmapIcon)
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                }
                val ck = TextView(context).apply {
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(px(21f), px(21f), Gravity.TOP or Gravity.END).apply {
                        setMargins(0, px(5f), px(5f), 0)
                    }
                }
                card.addView(img)
                card.addView(ck)
                wrap.addView(ring)
                wrap.addView(card)
                grid.addView(wrap)
                tileRings += ring
                tileChecks += ck
            }
            refreshFocus()
        }

        searchBtn.setOnClickListener {
            pane = 1; sidebarIdx = 0; ConsoleSoundManager.playSelect()
            ConsoleKeyboardDialog.show(context, query, "Buscar jogo para o grupo") { q ->
                query = q; pane = 0; gridIdx = 0; rebuildGrid()
            }
        }
        nextBtn.setOnClickListener { pane = 1; sidebarIdx = 1; submitGroup() }

        dialog.setContentView(root)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    ConsoleSoundManager.playSelect()
                    ConsoleKeyboardDialog.show(context, query, "Buscar jogo para o grupo") { q ->
                        query = q; pane = 0; gridIdx = 0; rebuildGrid()
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_START -> { submitGroup(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack()
                    dialog.dismiss()
                    onDone()
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (pane == 0) {
                        if ((gridIdx + 1) % 5 == 0 || gridIdx >= filtered.lastIndex) {
                            pane = 1
                        } else {
                            gridIdx = (gridIdx + 1).coerceAtMost(filtered.lastIndex)
                        }
                        ConsoleSoundManager.playMove(pan = 0.25f)
                        refreshFocus()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (pane == 1) {
                        pane = 0
                    } else if (gridIdx > 0) {
                        gridIdx -= 1
                    }
                    ConsoleSoundManager.playMove(pan = -0.25f)
                    refreshFocus()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (pane == 1) sidebarIdx = if (sidebarIdx == 0) 1 else 0
                    else if (filtered.isNotEmpty()) gridIdx = (gridIdx + 5).coerceAtMost(filtered.lastIndex)
                    ConsoleSoundManager.playMove(); refreshFocus(); true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (pane == 1) sidebarIdx = if (sidebarIdx == 0) 1 else 0
                    else if (filtered.isNotEmpty()) gridIdx = (gridIdx - 5).coerceAtLeast(0)
                    ConsoleSoundManager.playMove(); refreshFocus(); true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (pane == 1) {
                        if (sidebarIdx == 0) {
                            ConsoleSoundManager.playSelect()
                            ConsoleKeyboardDialog.show(context, query, "Buscar jogo para o grupo") { q ->
                                query = q; pane = 0; gridIdx = 0; rebuildGrid()
                            }
                        } else submitGroup()
                    } else {
                        filtered.getOrNull(gridIdx)?.let { g ->
                            val willAdd = !selectedKeys.contains(g.key())
                            if (willAdd) selectedKeys.add(g.key()) else selectedKeys.remove(g.key())
                            ConsoleSoundManager.playToggle(willAdd)
                            refreshFocus()
                        }
                    }
                    true
                }
                else -> false
            }
        }
        rebuildGrid()
        dialog.show()
    }

    private fun showGroupDetail(
        context: Context,
        group: GroupManager.GameGroup,
        allGames: List<AppItem>,
        onLaunchGame: (AppItem) -> Unit
    ) {
        val groupGames = allGames.filter { group.gameKeys.contains(it.key()) }
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val p = Switch2UiKit.palette(context)

        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(px(22f), px(12f), px(22f), px(8f))
        }
        root.addView(TextView(context).apply {
            text = "${group.name} (${groupGames.size})"
            textSize = 17.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            setPadding(0, 0, 0, px(8f))
        })

        val scroll = ScrollView(context).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        val grid = GridLayout(context).apply { columnCount = 5; clipChildren = false; clipToPadding = false }
        scroll.addView(grid)
        root.addView(scroll)
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6f), 0, 0)
            addView(TextView(context).apply {
                text = "D-Pad: Navegar"
                textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.muted)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch2UiKit.makeHintItem(context, "Y", "Editar"))
            addView(Switch2UiKit.makeHintItem(context, "R", "Renomear"))
            addView(Switch2UiKit.makeHintItem(context, "X", "Excluir"))
            addView(Switch2UiKit.makeHintItem(context, "B", "Voltar") {
                ConsoleSoundManager.playBack()
                dialog.dismiss()
                showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
            })
            addView(Switch2UiKit.makeHintItem(context, "A", "Iniciar"))
        })

        val rings = mutableListOf<Switch2FocusRingView>()
        var focusIdx = 0
        fun refresh() { rings.forEachIndexed { i, r -> r.visibility = if (i == focusIdx) View.VISIBLE else View.INVISIBLE } }

        groupGames.forEachIndexed { idx, g ->
            val wrap = FrameLayout(context).apply {
                clipChildren = false; clipToPadding = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = px(108f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(4f), px(4f), px(4f), px(4f))
                }
            }
            val ring = Switch2FocusRingView(context).apply { cornerRadiusDp = 12f; strokeWidthDp = 2.6f; visibility = View.INVISIBLE }
            val card = MaterialCardView(context).apply {
                radius = px(10f).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(p.surface)
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                    setMargins(px(4f), px(4f), px(4f), px(4f))
                }
                setOnClickListener { ConsoleSoundManager.playLaunch(); dialog.dismiss(); onLaunchGame(g) }
            }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(g.bitmapIcon)
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            }
            card.addView(img)
            wrap.addView(ring); wrap.addView(card); grid.addView(wrap); rings += ring
        }

        dialog.setContentView(root)
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (groupGames.isNotEmpty()) { focusIdx = (focusIdx + 1) % groupGames.size; ConsoleSoundManager.playMove(); refresh() }; true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (groupGames.isNotEmpty()) { focusIdx = (focusIdx - 1 + groupGames.size) % groupGames.size; ConsoleSoundManager.playMove(); refresh() }; true }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    ConsoleSoundManager.playSelect(); dialog.dismiss()
                    showGroupSelector(context, allGames, group, group.gameKeys) {
                        showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    ConsoleSoundManager.playSelect()
                    ConsoleKeyboardDialog.show(context, group.name, "Renomear Grupo") { n ->
                        GroupManager.updateGroup(context, group.id, n, group.gameKeys)
                        dialog.dismiss()
                        showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_X -> {
                    GroupManager.deleteGroup(context, group.id)
                    ConsoleSoundManager.playBack(); dialog.dismiss()
                    showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    groupGames.getOrNull(focusIdx)?.let { ConsoleSoundManager.playLaunch(); dialog.dismiss(); onLaunchGame(it) }
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    ConsoleSoundManager.playBack(); dialog.dismiss()
                    showTabbedHome(context, allGames, initialTab = 1, onLaunchGame = onLaunchGame)
                    true
                }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }
}
