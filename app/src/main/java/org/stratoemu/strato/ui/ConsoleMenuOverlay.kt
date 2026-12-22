package org.stratoemu.strato.ui

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/**
 * Overlays fullscreen 100% nativos (Kotlin + Canvas + Views) estilo Nintendo Switch 2 para o Skyzu.
 * Zero WebView, zero Compose. 100% operável por toque e controle (D-Pad, L/R, A, B, X, Y).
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
        val url: String
    )

    private fun px(context: Context, dp: Float): Int = Switch2UiKit.px(context, dp)

    private fun readBatteryPercent(context: Context): Int = try {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else 100
    } catch (_: Exception) {
        100
    }

    @Suppress("DEPRECATION")
    private fun triggerTestVibration(context: Context) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0, 45, 55, 75), intArrayOf(0, 160, 0, 230), -1)
                    )
                } else {
                    vibrator.vibrate(longArrayOf(0, 45, 55, 75), -1)
                }
            }
        } catch (_: Exception) {}
    }

    private fun makeValueCycleRow(
        context: Context,
        title: String,
        subtitle: String?,
        options: Array<String>,
        initialIndex: Int,
        compactText: Boolean = false,
        onChanged: (Int) -> Unit
    ): Triple<FocusRow, () -> Unit, () -> Unit> {
        val p = Switch2UiKit.palette(context)
        var idx = initialIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        val valueTv = TextView(context).apply {
            text = if (compactText) options.getOrElse(idx) { "" } else "<  ${options.getOrElse(idx) { "" }}  >"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            gravity = Gravity.CENTER
            if (!compactText) {
                setPadding(px(context, 10f), px(context, 5f), px(context, 10f), px(context, 5f))
                background = GradientDrawable().apply {
                    setColor(p.surface2)
                    cornerRadius = px(context, 9f).toFloat()
                }
            }
        }
        fun step(delta: Int) {
            if (options.isEmpty()) return
            idx = (idx + delta + options.size) % options.size
            valueTv.text = if (compactText) options[idx] else "<  ${options[idx]}  >"
            ConsoleSoundManager.playMove(if (delta > 0) 0.25f else -0.25f)
            onChanged(idx)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, valueTv, onClick = { step(1) })
        val row = FocusRow(ring, wrap, { step(1) }, { step(-1) }, { step(1) })
        return Triple(row, { step(-1) }, { step(1) })
    }

    private fun makeToggleRow(
        context: Context,
        title: String,
        subtitle: String?,
        initial: Boolean,
        showStateLabel: Boolean = false,
        onChanged: (Boolean) -> Unit
    ): FocusRow {
        val p = Switch2UiKit.palette(context)
        val tg = Switch2UiKit.Switch2ToggleView(context, initial)
        val rightContainer: View
        var stateTv: TextView? = null
        if (showStateLabel) {
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            stateTv = TextView(context).apply {
                text = if (initial) "Ligado" else "Desligado"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (initial) p.accent else p.muted)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = px(context, 10f) }
            }
            box.addView(stateTv)
            box.addView(tg)
            rightContainer = box
        } else {
            rightContainer = tg
        }
        val act = {
            val next = !tg.isChecked
            tg.isChecked = next
            stateTv?.text = if (next) "Ligado" else "Desligado"
            stateTv?.setTextColor(if (next) p.accent else p.muted)
            ConsoleSoundManager.playToggle(next)
            onChanged(next)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, rightContainer, onClick = act)
        return FocusRow(ring, wrap, act, { if (tg.isChecked) act() }, { if (!tg.isChecked) act() })
    }

    private fun makeActionRow(
        context: Context,
        title: String,
        subtitle: String? = null,
        rightLabel: String = "Abrir ›",
        rightColor: Int? = null,
        rightViewOverride: View? = null,
        leftView: View? = null,
        titleColor: Int? = null,
        strokeColor: Int? = null,
        onClick: () -> Unit
    ): FocusRow {
        val p = Switch2UiKit.palette(context)
        val right = rightViewOverride ?: TextView(context).apply {
            text = rightLabel
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(rightColor ?: p.accent)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(
            context = context,
            title = title,
            subtitle = subtitle,
            rightView = right,
            leftView = leftView,
            titleColor = titleColor,
            strokeColor = strokeColor,
            onClick = onClick
        )
        return FocusRow(ring, wrap, onClick)
    }

    private fun makePrimaryButtonRow(
        context: Context,
        label: String,
        onClick: () -> Unit
    ): FocusRow {
        val p = Switch2UiKit.palette(context)
        val ring = Switch2FocusRingView(context).apply {
            cornerRadiusDp = 15f
            strokeWidthDp = 2.8f
            visibility = View.INVISIBLE
        }
        val btn = TextView(context).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(px(context, 16f), px(context, 13f), px(context, 16f), px(context, 13f))
            background = GradientDrawable().apply {
                setColor(p.accent)
                cornerRadius = px(context, 13f).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px(context, 4f), px(context, 3f), px(context, 4f), px(context, 3f)) }
            setOnClickListener { onClick() }
        }
        val wrap = Switch2UiKit.RingFrameLayout(context, ring, btn).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(context, 4f); bottomMargin = px(context, 4f) }
        }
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
        val valTv = TextView(context).apply {
            text = "$current$suffix"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(px(context, 44f), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val slider = Switch2UiKit.Switch2SliderView(context, minPct, maxPct, current) { v ->
            current = v
            valTv.text = "$current$suffix"
            onChanged(current)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(px(context, 136f), px(context, 28f)).apply {
                rightMargin = px(context, 6f)
            }
        }
        rightBox.addView(slider)
        rightBox.addView(valTv)

        fun adjust(delta: Int) {
            current = (current + delta).coerceIn(minPct, maxPct)
            slider.value = current
            valTv.text = "$current$suffix"
            ConsoleSoundManager.playMove(if (delta > 0) 0.2f else -0.2f)
            onChanged(current)
        }
        val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, title, subtitle, rightBox, onClick = { adjust(step) })
        return FocusRow(ring, wrap, { adjust(step) }, { adjust(-step) }, { adjust(step) })
    }

    private fun makeSidebarTab(
        context: Context,
        label: String,
        p: Switch2UiKit.Palette,
        onClick: () -> Unit
    ): Triple<Switch2UiKit.RingFrameLayout, LinearLayout, Pair<View, TextView>> {
        val ring = Switch2FocusRingView(context).apply {
            cornerRadiusDp = 14f
            strokeWidthDp = 2.7f
            visibility = View.INVISIBLE
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 12f), px(context, 11f), px(context, 14f), px(context, 11f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px(context, 4f), px(context, 3f), px(context, 4f), px(context, 3f)) }
            setOnClickListener { onClick() }
        }
        val bar = View(context).apply {
            background = GradientDrawable().apply {
                setColor(p.accent)
                cornerRadius = px(context, 2f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(context, 3.5f), px(context, 17f)).apply {
                rightMargin = px(context, 9f)
            }
        }
        val tv = TextView(context).apply {
            text = label
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
        }
        card.addView(bar)
        card.addView(tv)
        val wrap = Switch2UiKit.RingFrameLayout(context, ring, card).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = px(context, 3f) }
        }
        return Triple(wrap, card, bar to tv)
    }

    private fun makeShadowPill(
        context: Context,
        p: Switch2UiKit.Palette,
        initial: Boolean,
        onToggle: (Boolean) -> Unit
    ): Pair<LinearLayout, (Boolean) -> Unit> {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 12f), px(context, 7f), px(context, 14f), px(context, 7f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = px(context, 20f).toFloat()
                setStroke(px(context, 1f), if (p.isDark) Color.argb(30, 255, 255, 255) else Color.argb(20, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(context, 14f) }
        }
        pill.addView(Switch2UiKit.makeButtonCap(context, "Y", 19f, false))
        val tv = TextView(context).apply {
            text = if (initial) "Sombra: ON" else "Sombra: OFF"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = px(context, 8f) }
        }
        pill.addView(tv)
        var state = initial
        val refreshLabel: (Boolean) -> Unit = { v ->
            state = v
            tv.text = if (v) "Sombra: ON" else "Sombra: OFF"
        }
        pill.setOnClickListener {
            val next = !state
            refreshLabel(next)
            ConsoleSoundManager.playToggle(next)
            onToggle(next)
        }
        return pill to refreshLabel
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

    // ==================== 1. PERFIL DE <NOME> (Fiel ao Switch 2) ====================
    fun showProfileScreen(
        context: Context,
        onPickGallery: () -> Unit,
        onProfileUpdated: () -> Unit,
        recentGames: List<AppItem> = emptyList(),
        initialSection: Int = 0
    ) {
        val activeAcc = ProfileManager.getActiveAccount(context)
        val sections = listOf("Perfil", "Convites", "Amigos", "Adicionar", "Editar Perfil")
        var secIdx = initialSection.coerceIn(0, sections.lastIndex)
        var pane = 0 // 0 = sidebar, 1 = content
        var contentIdx = 0

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Perfil de ${activeAcc.name.uppercase()}",
            leftHint = "▲/▼: Abas • ▶/A: Entrar • L/R: Conta",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null)),
            headerAvatar = ProfileManager.getAvatarBitmap(context, activeAcc) to activeAcc.bgColor
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(0, px(context, 4f), px(context, 12f), px(context, 4f))
            layoutParams = LinearLayout.LayoutParams(px(context, 188f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val sideWraps = mutableListOf<Switch2UiKit.RingFrameLayout>()
        val sideCards = mutableListOf<LinearLayout>()
        val sideBars = mutableListOf<View>()
        val sideTexts = mutableListOf<TextView>()

        val rightScroll = Switch2UiKit.makeScrollPane(context, weight = 1f)
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 8f), px(context, 6f), px(context, 6f), px(context, 14f))
        }
        rightScroll.addView(rightCol)

        split.addView(sidebar)
        split.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(px(context, 1f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 8f)
            }
        })
        split.addView(rightScroll)
        body.addView(split)

        val contentRows = mutableListOf<FocusRow>()

        fun reopen(section: Int = secIdx) {
            onProfileUpdated()
            dialog.dismiss()
            showProfileScreen(context, onPickGallery, onProfileUpdated, recentGames, section)
        }

        fun refreshFocus() {
            sideWraps.forEachIndexed { i, w ->
                val isSelected = i == secIdx
                w.ring.visibility = if (pane == 0 && isSelected) View.VISIBLE else View.INVISIBLE
                sideBars[i].visibility = if (isSelected) View.VISIBLE else View.INVISIBLE
                sideTexts[i].setTextColor(if (isSelected) p.accent else p.text)
                sideCards[i].background = GradientDrawable().apply {
                    setColor(if (isSelected) p.surface else Color.TRANSPARENT)
                    cornerRadius = px(context, 12f).toFloat()
                    if (isSelected) {
                        setStroke(px(context, 1f), if (p.isDark) Color.argb(26, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                    }
                }
            }
            contentRows.forEachIndexed { i, r ->
                r.ring.visibility = if (pane == 1 && i == contentIdx) View.VISIBLE else View.INVISIBLE
                if (pane == 1 && i == contentIdx) r.view.parent?.requestChildFocus(r.view, r.view)
            }
        }

        fun makeAccountAvatarCircle(acc: ProfileManager.ProfileAccount, sizeDp: Float): MaterialCardView {
            val card = MaterialCardView(context).apply {
                radius = px(context, sizeDp / 2f).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(acc.bgColor)
                strokeWidth = px(context, 1.5f)
                strokeColor = if (p.isDark) Color.argb(40, 255, 255, 255) else Color.argb(22, 0, 0, 0)
            }
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            ProfileManager.applyAccountAvatar(context, acc, img, card)
            card.addView(img)
            return card
        }

        fun renderSection() {
            rightCol.removeAllViews()
            contentRows.clear()
            contentIdx = 0
            val acc = ProfileManager.getActiveAccount(context)
            val accounts = ProfileManager.getAccounts(context)
            val friendCode = ProfileManager.getFriendCode(context)

            when (secIdx) {
                0 -> { // Perfil (fiel ao screenshot 22-36-26!)
                    val hero = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(px(context, 6f), px(context, 4f), px(context, 6f), px(context, 12f))
                    }
                    val avCard = makeAccountAvatarCircle(acc, 78f).apply {
                        layoutParams = LinearLayout.LayoutParams(px(context, 78f), px(context, 78f)).apply {
                            rightMargin = px(context, 18f)
                        }
                    }
                    hero.addView(avCard)

                    val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    info.addView(TextView(context).apply {
                        text = acc.name
                        textSize = 23f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.text)
                    })
                    info.addView(TextView(context).apply {
                        text = friendCode
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.muted)
                        setPadding(0, px(context, 2f), 0, 0)
                    })
                    hero.addView(info)
                    rightCol.addView(hero)

                    // Pílulas de troca rápida de conta + "+ Criar Conta" tracejado
                    val pillScroll = HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = px(context, 14f) }
                    }
                    val pillRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(px(context, 2f), px(context, 2f), px(context, 4f), px(context, 2f))
                    }
                    accounts.forEach { a ->
                        val isCur = a.id == acc.id
                        val pill = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(px(context, 6f), px(context, 5f), px(context, 14f), px(context, 5f))
                            background = GradientDrawable().apply {
                                setColor(p.surface)
                                cornerRadius = px(context, 22f).toFloat()
                                setStroke(
                                    px(context, if (isCur) 1.8f else 1f),
                                    if (isCur) p.accent else if (p.isDark) Color.argb(30, 255, 255, 255) else Color.argb(24, 0, 0, 0)
                                )
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { rightMargin = px(context, 10f) }
                            setOnClickListener {
                                if (!isCur) {
                                    ProfileManager.setActiveAccount(context, a.id)
                                    ConsoleSoundManager.playSelect()
                                    reopen(0)
                                }
                            }
                        }
                        pill.addView(makeAccountAvatarCircle(a, 28f).apply {
                            layoutParams = LinearLayout.LayoutParams(px(context, 28f), px(context, 28f)).apply {
                                rightMargin = px(context, 8f)
                            }
                        })
                        pill.addView(TextView(context).apply {
                            text = a.name
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(if (isCur) p.accent else p.text)
                        })
                        pillRow.addView(pill)
                    }
                    // Botão tracejado "+ Criar Conta"
                    val createPill = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(px(context, 14f), px(context, 9f), px(context, 16f), px(context, 9f))
                        background = GradientDrawable().apply {
                            setColor(Color.TRANSPARENT)
                            cornerRadius = px(context, 22f).toFloat()
                            setStroke(
                                px(context, 1.3f),
                                p.accent,
                                px(context, 4f).toFloat(),
                                px(context, 3f).toFloat()
                            )
                        }
                        setOnClickListener {
                            ConsoleSoundManager.playSelect()
                            ConsoleKeyboardDialog.show(context, "", "Nome da Nova Conta") { newName ->
                                ProfileManager.createAccount(context, newName)
                                reopen(0)
                            }
                        }
                    }
                    createPill.addView(TextView(context).apply {
                        text = "+  Criar Conta"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.accent)
                    })
                    pillRow.addView(createPill)
                    pillScroll.addView(pillRow)
                    rightCol.addView(pillScroll)

                    // Divisória sutil + Jogos Recentes
                    rightCol.addView(View(context).apply {
                        setBackgroundColor(p.divider)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 1f)).apply {
                            bottomMargin = px(context, 12f)
                        }
                    })
                    rightCol.addView(TextView(context).apply {
                        text = "Jogos Recentes"
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.muted)
                        setPadding(px(context, 4f), 0, 0, px(context, 10f))
                    })

                    if (recentGames.isEmpty()) {
                        val emptyCard = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(px(context, 16f), px(context, 16f), px(context, 16f), px(context, 16f))
                            background = GradientDrawable().apply {
                                setColor(p.surface)
                                cornerRadius = px(context, 13f).toFloat()
                                setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                            }
                        }
                        emptyCard.addView(TextView(context).apply {
                            text = "Nenhum jogo aberto ainda"
                            textSize = 13.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(p.text)
                        })
                        emptyCard.addView(TextView(context).apply {
                            text = "Seus jogos adicionados aparecerão aqui automaticamente."
                            textSize = 12f
                            setTextColor(p.muted)
                            setPadding(0, px(context, 3f), 0, 0)
                        })
                        rightCol.addView(emptyCard)
                    } else {
                        recentGames.take(6).forEach { g ->
                            val itemRow = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(px(context, 4f), px(context, 7f), px(context, 4f), px(context, 7f))
                            }
                            val coverCard = MaterialCardView(context).apply {
                                radius = px(context, 10f).toFloat()
                                cardElevation = 0f
                                setCardBackgroundColor(p.surface)
                                layoutParams = LinearLayout.LayoutParams(px(context, 48f), px(context, 48f)).apply {
                                    rightMargin = px(context, 14f)
                                }
                            }
                            coverCard.addView(ImageView(context).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                setImageBitmap(g.bitmapIcon)
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            })
                            itemRow.addView(coverCard)
                            val colText = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                            colText.addView(TextView(context).apply {
                                text = g.title
                                textSize = 14f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(p.text)
                                maxLines = 1
                            })
                            colText.addView(TextView(context).apply {
                                text = g.version.ifBlank { "Instalado no console" }
                                textSize = 12f
                                setTextColor(p.muted)
                            })
                            itemRow.addView(colText)
                            rightCol.addView(itemRow)
                            rightCol.addView(View(context).apply {
                                setBackgroundColor(p.divider)
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 1f))
                            })
                        }
                    }

                    // Ações rápidas navegáveis por D-Pad logo abaixo
                    val editRow = makeActionRow(context, "Editar Perfil", "Avatar, cor de fundo e apelido", "Editar ›") {
                        secIdx = 4; pane = 1; ConsoleSoundManager.playSelect(); renderSection()
                    }
                    editRow.view.layoutParams = (editRow.view.layoutParams as LinearLayout.LayoutParams).apply {
                        topMargin = px(context, 10f)
                    }
                    contentRows += editRow; rightCol.addView(editRow.view)
                }
                1 -> { // Convites
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(context, 20f), px(context, 22f), px(context, 20f), px(context, 22f))
                        background = GradientDrawable().apply {
                            setColor(p.surface)
                            cornerRadius = px(context, 14f).toFloat()
                            setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                        }
                    }
                    card.addView(TextView(context).apply {
                        text = "Convites"
                        textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
                    })
                    card.addView(TextView(context).apply {
                        text = "Nenhum convite pendente no momento."
                        textSize = 13f; setTextColor(p.muted); setPadding(0, px(context, 6f), 0, 0)
                    })
                    rightCol.addView(card)
                }
                2 -> { // Amigos / Contas Locais
                    accounts.forEach { a ->
                        val isCur = a.id == acc.id
                        val miniAv = makeAccountAvatarCircle(a, 34f).apply {
                            layoutParams = LinearLayout.LayoutParams(px(context, 34f), px(context, 34f)).apply {
                                rightMargin = px(context, 12f)
                            }
                        }
                        val r = makeActionRow(
                            context = context,
                            title = a.name,
                            subtitle = if (isCur) "Conta ativa" else "Alternar para esta conta",
                            rightLabel = if (isCur) "Ativa ✓" else "Usar ›",
                            rightColor = if (isCur) Color.parseColor("#16A34A") else p.accent,
                            leftView = miniAv
                        ) {
                            if (!isCur) {
                                ProfileManager.setActiveAccount(context, a.id)
                                ConsoleSoundManager.playSelect()
                                reopen(2)
                            }
                        }
                        contentRows += r; rightCol.addView(r.view)
                    }
                }
                3 -> { // Adicionar
                    val codeRow = makeActionRow(context, "Seu Código de Amigo", friendCode, "Copiar ›") {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Código de Amigo", friendCode))
                        ConsoleSoundManager.playSelect()
                        Toast.makeText(context, "Código copiado: $friendCode", Toast.LENGTH_SHORT).show()
                    }
                    contentRows += codeRow; rightCol.addView(codeRow.view)

                    val addAccRow = makeActionRow(context, "Criar Nova Conta", "Adiciona outro perfil local ao console", "Criar ›") {
                        ConsoleSoundManager.playSelect()
                        ConsoleKeyboardDialog.show(context, "", "Nome da Nova Conta") { newName ->
                            ProfileManager.createAccount(context, newName)
                            reopen(0)
                        }
                    }
                    contentRows += addAccRow; rightCol.addView(addAccRow.view)
                }
                4 -> { // Editar Perfil (fiel ao screenshot 22-36-35!)
                    val miniAv = makeAccountAvatarCircle(acc, 34f).apply {
                        layoutParams = LinearLayout.LayoutParams(px(context, 34f), px(context, 34f))
                    }
                    val editIconRow = makeActionRow(
                        context = context,
                        title = "Editar Ícone",
                        rightViewOverride = miniAv
                    ) {
                        ConsoleSoundManager.playSelect()
                        showEditIconScreen(context) { reopen(4) }
                    }
                    contentRows += editIconRow; rightCol.addView(editIconRow.view)

                    val renameRow = makeActionRow(
                        context = context,
                        title = "Alterar Apelido",
                        rightLabel = acc.name,
                        rightColor = p.accent
                    ) {
                        ConsoleSoundManager.playSelect()
                        ConsoleKeyboardDialog.show(context, acc.name, "Alterar Apelido") { newName ->
                            ProfileManager.setUserName(context, newName)
                            reopen(4)
                        }
                    }
                    contentRows += renameRow; rightCol.addView(renameRow.view)

                    val galRow = makeActionRow(
                        context = context,
                        title = "Foto da Galeria",
                        rightLabel = "Escolher ›",
                        rightColor = p.accent
                    ) {
                        ConsoleSoundManager.playSelect()
                        dialog.dismiss()
                        onPickGallery()
                    }
                    contentRows += galRow; rightCol.addView(galRow.view)

                    val newAccRow = makeActionRow(
                        context = context,
                        title = "Criar Nova Conta",
                        rightLabel = "${accounts.size} conta(s)",
                        rightColor = p.muted
                    ) {
                        ConsoleSoundManager.playSelect()
                        ConsoleKeyboardDialog.show(context, "", "Nome da Nova Conta") { newName ->
                            ProfileManager.createAccount(context, newName)
                            reopen(4)
                        }
                    }
                    contentRows += newAccRow; rightCol.addView(newAccRow.view)

                    if (accounts.size > 1) {
                        val delRow = makeActionRow(
                            context = context,
                            title = "Excluir Conta Atual",
                            rightLabel = "Excluir ›",
                            rightColor = Color.parseColor("#E11D48"),
                            titleColor = Color.parseColor("#E11D48"),
                            strokeColor = Color.argb(95, 225, 29, 72)
                        ) {
                            ProfileManager.deleteAccount(context, acc.id)
                            ConsoleSoundManager.playBack()
                            reopen(0)
                        }
                        contentRows += delRow; rightCol.addView(delRow.view)
                    }
                }
            }
            refreshFocus()
        }

        sections.forEachIndexed { i, label ->
            val (wrap, card, pair) = makeSidebarTab(context, label, p) {
                secIdx = i; pane = 0; ConsoleSoundManager.playMove(); renderSection()
            }
            sidebar.addView(wrap)
            sideWraps += wrap; sideCards += card; sideBars += pair.first; sideTexts += pair.second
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
                        reopen(secIdx)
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

    // ==================== 1b. EDITAR ÍCONE (Prévia Grande + Personagem + Cor + Sombra + OK) ====================
    private fun showEditIconScreen(context: Context, onDone: () -> Unit) {
        val acc = ProfileManager.getActiveAccount(context)
        var shadowOn = ProfileManager.isAvatarShadowEnabled(context)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Editar Ícone",
            leftHint = "D-Pad: Escolher",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null)),
            headerAvatar = ProfileManager.getAvatarBitmap(context, acc) to acc.bgColor
        ) { onDone() }

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Lado esquerdo: grande círculo de prévia + pílula Y Sombra: ON/OFF
        val leftPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f)
        }
        val previewCard = MaterialCardView(context).apply {
            radius = px(context, 70f).toFloat()
            setCardBackgroundColor(acc.bgColor)
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(px(context, 140f), px(context, 140f))
        }
        val previewImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ProfileManager.applyAccountAvatar(context, acc, previewImg, previewCard)
        ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
        previewCard.addView(previewImg)
        leftPane.addView(previewCard)

        val (shadowPill, setShadowLabel) = makeShadowPill(context, p, shadowOn) { next ->
            shadowOn = next
            ProfileManager.setAvatarShadowEnabled(context, next)
            ProfileManager.applyAvatarShadow(context, previewCard, next)
        }
        leftPane.addView(shadowPill)

        // Lado direito: Personagem, Cor de Fundo, botão azul OK
        val rightPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 18f), 0, px(context, 6f), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f)
        }
        val miniAv = MaterialCardView(context).apply {
            radius = px(context, 18f).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(acc.bgColor)
            layoutParams = LinearLayout.LayoutParams(px(context, 36f), px(context, 36f))
        }
        miniAv.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            ProfileManager.getAvatarBitmap(context, acc)?.let { setImageBitmap(it) }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        })

        val swatchPreview = View(context).apply {
            background = GradientDrawable().apply {
                setColor(acc.bgColor)
                cornerRadius = px(context, 7f).toFloat()
                setStroke(px(context, 1f), Color.argb(38, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(px(context, 32f), px(context, 32f))
        }

        val rows = listOf(
            makeActionRow(context, "Personagem", rightViewOverride = miniAv) {
                ConsoleSoundManager.playSelect()
                showAvatarPickerDialog(context) {
                    dialog.dismiss()
                    showEditIconScreen(context, onDone)
                }
            },
            makeActionRow(context, "Cor de Fundo", rightViewOverride = swatchPreview) {
                ConsoleSoundManager.playSelect()
                showAvatarColorDialog(context) {
                    dialog.dismiss()
                    showEditIconScreen(context, onDone)
                }
            },
            makePrimaryButtonRow(context, "OK") {
                ConsoleSoundManager.playSelect()
                dialog.dismiss()
                onDone()
            }
        )
        rows.forEach { rightPane.addView(it.view) }

        split.addView(leftPane)
        split.addView(rightPane)
        body.addView(split)

        var idx = 0
        fun refresh() { rows.forEachIndexed { i, r -> r.ring.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE } }
        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + rows.size) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    shadowOn = !shadowOn
                    ProfileManager.setAvatarShadowEnabled(context, shadowOn)
                    setShadowLabel(shadowOn)
                    ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
                    ConsoleSoundManager.playToggle(shadowOn)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { rows[idx].action(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); onDone(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    // ==================== 1c. PERSONAGEM (Two-Pane com Prévia Ao Vivo — Fiel ao Switch 2) ====================
    private fun showAvatarPickerDialog(context: Context, onDone: () -> Unit) {
        val acc = ProfileManager.getActiveAccount(context)
        val avatars = ProfileManager.listAssetAvatars(context)
        var shadowOn = ProfileManager.isAvatarShadowEnabled(context)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Personagem",
            leftHint = "D-Pad: Escolher",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null)),
            headerAvatar = ProfileManager.getAvatarBitmap(context, acc) to acc.bgColor
        ) {}

        if (avatars.isEmpty()) {
            val emptyBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            emptyBox.addView(TextView(context).apply {
                text = "Nenhum personagem disponível neste pacote"
                textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
            })
            emptyBox.addView(TextView(context).apply {
                text = "Você ainda pode escolher uma foto da sua galeria."
                textSize = 12.5f; setTextColor(p.muted); setPadding(0, px(context, 6f), 0, 0)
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

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Prévia grande à esquerda
        val leftPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(px(context, 224f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 12f)
            }
        }
        val previewCard = MaterialCardView(context).apply {
            radius = px(context, 68f).toFloat()
            setCardBackgroundColor(acc.bgColor)
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(px(context, 136f), px(context, 136f))
        }
        val previewImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ProfileManager.applyAccountAvatar(context, acc, previewImg, previewCard)
        ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
        previewCard.addView(previewImg)
        leftPane.addView(previewCard)

        val (shadowPill, setShadowLabel) = makeShadowPill(context, p, shadowOn) { next ->
            shadowOn = next
            ProfileManager.setAvatarShadowEnabled(context, next)
            ProfileManager.applyAvatarShadow(context, previewCard, next)
        }
        leftPane.addView(shadowPill)

        // Grade 6 colunas recortada à direita
        val cols = 6
        val scroll = Switch2UiKit.makeScrollPane(context, weight = 1f)
        val grid = GridLayout(context).apply {
            columnCount = cols
            setPadding(px(context, 4f), px(context, 8f), px(context, 6f), px(context, 14f))
        }

        val bitmapCache = HashMap<String, Bitmap?>()
        val rings = mutableListOf<Switch2FocusRingView>()
        val wraps = mutableListOf<FrameLayout>()
        var idx = avatars.indexOf(acc.avatarAsset).coerceAtLeast(0)

        fun refresh() {
            val file = avatars[idx]
            val bmp = bitmapCache.getOrPut(file) { ProfileManager.loadAssetAvatar(context, file) }
            if (bmp != null) previewImg.setImageBitmap(bmp)
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) wraps[i].parent?.requestChildFocus(wraps[i], wraps[i])
            }
        }

        avatars.forEachIndexed { i, file ->
            val bmp = bitmapCache.getOrPut(file) { ProfileManager.loadAssetAvatar(context, file) }
            val wrap = FrameLayout(context).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = px(context, 72f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 2f), px(context, 3f), px(context, 2f), px(context, 3f))
                }
            }
            val tile = MaterialCardView(context).apply {
                radius = px(context, 11f).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(if (p.isDark) p.surface else Color.parseColor("#E3E5EA"))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { setMargins(px(context, 3.5f), px(context, 3.5f), px(context, 3.5f), px(context, 3.5f)) }
                setOnClickListener {
                    idx = i
                    refresh()
                    ProfileManager.setAssetAvatar(context, file)
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                }
            }
            tile.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                if (bmp != null) setImageBitmap(bmp)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            })
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 13f
                strokeWidthDp = 2.8f
                visibility = View.INVISIBLE
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            wrap.addView(tile)
            wrap.addView(ring)
            grid.addView(wrap)
            rings += ring
            wraps += wrap
        }

        scroll.addView(grid)
        split.addView(leftPane)
        split.addView(scroll)
        body.addView(split)

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % avatars.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + avatars.size) % avatars.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + cols).coerceAtMost(avatars.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - cols).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    shadowOn = !shadowOn
                    ProfileManager.setAvatarShadowEnabled(context, shadowOn)
                    setShadowLabel(shadowOn)
                    ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
                    ConsoleSoundManager.playToggle(shadowOn)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAssetAvatar(context, avatars[idx])
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    // ==================== 1d. COR DE FUNDO (Two-Pane + Grade 48 Cores Switch 2 — Fiel ao Screenshot 22-37-09!) ====================
    private fun showAvatarColorDialog(context: Context, onDone: () -> Unit) {
        val acc = ProfileManager.getActiveAccount(context)
        val colors = ProfileManager.avatarBgColors
        var shadowOn = ProfileManager.isAvatarShadowEnabled(context)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Cor de Fundo",
            leftHint = "D-Pad: Escolher",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null)),
            headerAvatar = ProfileManager.getAvatarBitmap(context, acc) to acc.bgColor
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Lado esquerdo: prévia circular grande + pílula Y Sombra: ON/OFF
        val leftPane = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(px(context, 224f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 12f)
            }
        }
        val previewCard = MaterialCardView(context).apply {
            radius = px(context, 68f).toFloat()
            setCardBackgroundColor(acc.bgColor)
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(px(context, 136f), px(context, 136f))
        }
        val previewImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ProfileManager.applyAccountAvatar(context, acc, previewImg, previewCard)
        ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
        previewCard.addView(previewImg)
        leftPane.addView(previewCard)

        val (shadowPill, setShadowLabel) = makeShadowPill(context, p, shadowOn) { next ->
            shadowOn = next
            ProfileManager.setAvatarShadowEnabled(context, next)
            ProfileManager.applyAvatarShadow(context, previewCard, next)
        }
        leftPane.addView(shadowPill)

        // Grade 6 colunas com 48 quadrados arredondados (igual screenshot!)
        val cols = 6
        val scroll = Switch2UiKit.makeScrollPane(context, weight = 1f)
        val grid = GridLayout(context).apply {
            columnCount = cols
            setPadding(px(context, 4f), px(context, 8f), px(context, 8f), px(context, 14f))
        }

        val rings = mutableListOf<Switch2FocusRingView>()
        val wraps = mutableListOf<FrameLayout>()
        var idx = colors.indexOf(acc.bgColor).coerceAtLeast(0)

        fun refresh() {
            previewCard.setCardBackgroundColor(colors[idx])
            rings.forEachIndexed { i, r ->
                r.visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
                if (i == idx) wraps[i].parent?.requestChildFocus(wraps[i], wraps[i])
            }
        }

        colors.forEachIndexed { i, col ->
            val wrap = FrameLayout(context).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = px(context, 70f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 2f), px(context, 2f), px(context, 2f), px(context, 2f))
                }
            }
            val swatch = View(context).apply {
                background = GradientDrawable().apply {
                    setColor(col)
                    cornerRadius = px(context, 8f).toFloat()
                    if (col == Color.WHITE || col == Color.parseColor("#18191F")) {
                        setStroke(px(context, 1f), if (p.isDark) Color.argb(65, 255, 255, 255) else Color.argb(35, 0, 0, 0))
                    }
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { setMargins(px(context, 3.5f), px(context, 3.5f), px(context, 3.5f), px(context, 3.5f)) }
                setOnClickListener {
                    idx = i
                    refresh()
                    ProfileManager.setAvatarBgColor(context, col)
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 10f
                strokeWidthDp = 2.9f
                visibility = View.INVISIBLE
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            wrap.addView(swatch)
            wrap.addView(ring)
            grid.addView(wrap)
            rings += ring
            wraps += wrap
        }

        scroll.addView(grid)
        split.addView(leftPane)
        split.addView(scroll)
        body.addView(split)

        dialog.setOnKeyListener { _, kc, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kc) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { idx = (idx + 1) % colors.size; ConsoleSoundManager.playMove(0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { idx = (idx - 1 + colors.size) % colors.size; ConsoleSoundManager.playMove(-0.2f); refresh(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + cols).coerceAtMost(colors.lastIndex); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - cols).coerceAtLeast(0); ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    shadowOn = !shadowOn
                    ProfileManager.setAvatarShadowEnabled(context, shadowOn)
                    setShadowLabel(shadowOn)
                    ProfileManager.applyAvatarShadow(context, previewCard, shadowOn)
                    ConsoleSoundManager.playToggle(shadowOn)
                    true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    ProfileManager.setAvatarBgColor(context, colors[idx])
                    ConsoleSoundManager.playSelect()
                    dialog.dismiss()
                    onDone()
                    true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
        refresh()
        dialog.show()
    }

    // ==================== 2. CONTROLES E JOY-CON 2 (Fiel ao Screenshot 22-30-25!) ====================
    fun showControllersScreen(context: Context) {
        val appSettings = AppSettings(context)
        val tabNames = listOf("Pro 2", "Joy-Con E", "Joy-Con D")
        val fullNames = arrayOf("Pro Controle 2", "Joy-Con 2 (E)", "Joy-Con 2 (D)")
        val subDescs = arrayOf(
            "Botões Pro + GL / GR + C + Captura",
            "Trilho Magnético + SL / SR + Captura",
            "Trilho Magnético + SL / SR + HOME + C"
        )
        val artModes = listOf(
            Switch2ControllerArtView.Mode.PRO_2,
            Switch2ControllerArtView.Mode.JOYCON_L,
            Switch2ControllerArtView.Mode.JOYCON_R
        )
        var modeIdx = ProfileManager.getControllerMode(context).coerceIn(0, 2)
        val batteryPct = readBatteryPercent(context)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Controles e Joy-Con 2",
            leftHint = "L / R: Trocar Controle • A: Configurar",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Lado esquerdo: 3 cards separados exatamente como no screenshot!
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f).apply {
                rightMargin = px(context, 14f)
            }
        }

        // Card 1: Abas Pro 2 | Joy-Con E | Joy-Con D
        val tabsCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(context, 5f), px(context, 5f), px(context, 5f), px(context, 5f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = px(context, 14f).toFloat()
                setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = px(context, 10f) }
        }
        val tabViews = mutableListOf<TextView>()

        // Card 2: Jogador 1 LEDs + Arte do Controle + Título + Subtítulo
        val previewCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(context, 14f), px(context, 12f), px(context, 14f), px(context, 14f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = px(context, 16f).toFloat()
                setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                bottomMargin = px(context, 10f)
            }
        }
        val playerBadge = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playerBadge.addView(TextView(context).apply {
            text = "Jogador 1"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.muted)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = px(context, 7f) }
        })
        repeat(4) { i ->
            playerBadge.addView(View(context).apply {
                background = GradientDrawable().apply {
                    setColor(if (i == 0) Color.parseColor("#22C55E") else if (p.isDark) Color.argb(65, 255, 255, 255) else Color.parseColor("#D1D5DB"))
                    cornerRadius = px(context, 2f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(px(context, 6f), px(context, 6f)).apply {
                    rightMargin = px(context, 3f)
                }
            })
        }
        previewCard.addView(playerBadge)

        val mainArt = Switch2ControllerArtView(context).apply {
            mode = artModes[modeIdx]
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = px(context, 4f)
                bottomMargin = px(context, 4f)
            }
        }
        previewCard.addView(mainArt)

        val ctrlTitle = TextView(context).apply {
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            gravity = Gravity.CENTER
        }
        val ctrlSub = TextView(context).apply {
            textSize = 11.5f
            setTextColor(p.muted)
            gravity = Gravity.CENTER
            setPadding(0, px(context, 2f), 0, 0)
        }
        previewCard.addView(ctrlTitle)
        previewCard.addView(ctrlSub)

        // Card 3: Mini console Switch 2 + Bateria REAL em verde
        val consoleCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 14f), px(context, 10f), px(context, 16f), px(context, 10f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = px(context, 14f).toFloat()
                setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        consoleCard.addView(Switch2ControllerArtView(context).apply {
            mode = Switch2ControllerArtView.Mode.HANDHELD
            layoutParams = LinearLayout.LayoutParams(px(context, 62f), px(context, 26f))
        })
        consoleCard.addView(TextView(context).apply {
            text = "Console Switch 2"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        consoleCard.addView(TextView(context).apply {
            text = "$batteryPct%"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (batteryPct <= 20) "#EF4444" else "#16A34A"))
        })

        // Lado direito: 6 linhas limpas dentro de ScrollView recortado
        val scroll = Switch2UiKit.makeScrollPane(context, weight = 0.58f)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 2f), px(context, 2f), px(context, 4f), px(context, 10f))
        }
        val rows = mutableListOf<FocusRow>()

        val modeValTv = TextView(context).apply {
            textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent)
        }
        var mapTitleTv: TextView? = null

        fun updateModeTabs() {
            mainArt.mode = artModes[modeIdx]
            ProfileManager.setControllerMode(context, modeIdx)
            ctrlTitle.text = fullNames[modeIdx]
            ctrlSub.text = subDescs[modeIdx]
            modeValTv.text = fullNames[modeIdx]
            mapTitleTv?.text = "Mapear Botões e Dead Zone (${fullNames[modeIdx]})"
            tabViews.forEachIndexed { i, tv ->
                val act = i == modeIdx
                tv.setTextColor(if (act) Color.WHITE else p.text)
                tv.background = GradientDrawable().apply {
                    setColor(if (act) p.accent else Color.TRANSPARENT)
                    cornerRadius = px(context, 10f).toFloat()
                }
            }
        }

        tabNames.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(px(context, 8f), px(context, 8f), px(context, 8f), px(context, 8f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { modeIdx = i; ConsoleSoundManager.playMove(); updateModeTabs() }
            }
            tabsCard.addView(tv)
            tabViews += tv
        }
        leftCol.addView(tabsCard)
        leftCol.addView(previewCard)
        leftCol.addView(consoleCard)

        // Linha 1: Modo de Controle
        val (modeWrap, modeRing, _) = Switch2UiKit.makeRingRow(context, "Modo de Controle", null, modeValTv, onClick = {
            modeIdx = (modeIdx + 1) % 3; ConsoleSoundManager.playMove(0.25f); updateModeTabs()
        })
        rows += FocusRow(
            ring = modeRing,
            view = modeWrap,
            action = { modeIdx = (modeIdx + 1) % 3; ConsoleSoundManager.playMove(0.25f); updateModeTabs() },
            onLeft = { modeIdx = (modeIdx + 2) % 3; ConsoleSoundManager.playMove(-0.25f); updateModeTabs() },
            onRight = { modeIdx = (modeIdx + 1) % 3; ConsoleSoundManager.playMove(0.25f); updateModeTabs() }
        )

        // Linha 2: Layout dos Botões
        rows += makeValueCycleRow(
            context, "Layout dos Botões", null,
            arrayOf("Xbox", "Nintendo"), ProfileManager.getControllerFaceLayout(context).coerceIn(0, 1),
            compactText = true
        ) { ProfileManager.setControllerFaceLayout(context, it) }.first

        // Linha 3: Mapear Botões e Dead Zone (<Modo>) -> Configurar ›
        val cfgRow = makeActionRow(context, "Mapear Botões e Dead Zone (${fullNames[modeIdx]})", null, "Configurar ›") {
            ConsoleSoundManager.playSelect()
            showConfigureControllerScreen(context, modeIdx) { newMode ->
                modeIdx = newMode
                updateModeTabs()
            }
        }
        // Referência direta ao TextView do título para atualizar dinamicamente ao trocar de aba
        val cfgCard = (cfgRow.view as? ViewGroup)?.getChildAt(0) as? LinearLayout
        val cfgTextCol = cfgCard?.getChildAt(0) as? LinearLayout
        mapTitleTv = cfgTextCol?.getChildAt(0) as? TextView
        rows += cfgRow

        // Linha 4: Detectar Controle Auto
        rows += makeToggleRow(context, "Detectar Controle Auto", null, ProfileManager.isAutoMapControllersEnabled(context), showStateLabel = true) {
            ProfileManager.setAutoMapControllersEnabled(context, it)
        }

        // Linha 5: Botões na Tela
        rows += makeToggleRow(context, "Botões na Tela", null, appSettings.onScreenControl, showStateLabel = true) {
            appSettings.onScreenControl = it
        }

        // Linha 6: Vibração HD Rumble 2
        rows += makeToggleRow(context, "Vibração HD Rumble 2", null, ProfileManager.isHdRumbleEnabled(context), showStateLabel = true) {
            ProfileManager.setHdRumbleEnabled(context, it)
            appSettings.onScreenControlFeedback = it
            if (it) triggerTestVibration(context)
        }

        rows.forEach { col.addView(it.view) }
        scroll.addView(col)
        split.addView(leftCol)
        split.addView(scroll)
        body.addView(split)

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

    // ==================== 2b. CONFIGURAR PRO CONTROLE 2 (Dead Zone + Vibração + Mapeador Skyzu) ====================
    private fun showConfigureControllerScreen(
        context: Context,
        initialMode: Int,
        onModeChanged: (Int) -> Unit
    ) {
        val fullNames = arrayOf("Pro Controle 2", "Joy-Con E", "Joy-Con D")
        val modeHints = arrayOf("Sem SL/SR • Inclui GL/GR", "Inclui SL/SR • Sem HOME", "Inclui SL/SR • Sem Captura")
        val artModes = listOf(
            Switch2ControllerArtView.Mode.PRO_2,
            Switch2ControllerArtView.Mode.JOYCON_L,
            Switch2ControllerArtView.Mode.JOYCON_R
        )
        var modeIdx = initialMode.coerceIn(0, 2)
        var dzL = ProfileManager.getStickDeadZoneLeft(context)
        var dzR = ProfileManager.getStickDeadZoneRight(context)
        var dzT = ProfileManager.getTriggerDeadZone(context)

        val (dialog, body, p) = Switch2UiKit.buildScaffold(
            context = context,
            title = "Configurar ${fullNames[modeIdx]}",
            leftHint = "L / R: Trocar Controle • ◀/▶: Ajustar Dead Zone",
            hints = listOf(Triple("B", "Voltar", null), Triple("A", "OK", null))
        ) {}

        val split = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Card grande esquerdo com abas, arte central e atalhos reais de mapeamento
        val leftCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(context, 14f), px(context, 12f), px(context, 14f), px(context, 12f))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadius = px(context, 16f).toFloat()
                setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.56f).apply {
                rightMargin = px(context, 12f)
            }
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(context, 8f)
            }
        }
        val tabBtns = mutableListOf<TextView>()
        val modeHintTv = TextView(context).apply {
            textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        fullNames.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label
                textSize = 11.2f
                setTypeface(null, Typeface.BOLD)
                setPadding(px(context, 10f), px(context, 6f), px(context, 10f), px(context, 6f))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = px(context, 5f) }
            }
            topRow.addView(tv)
            tabBtns += tv
        }
        topRow.addView(modeHintTv)
        leftCard.addView(topRow)

        leftCard.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 1f)).apply {
                bottomMargin = px(context, 8f)
            }
        })

        val art = Switch2ControllerArtView(context).apply {
            mode = artModes[modeIdx]
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        leftCard.addView(art)

        // Dois atalhos reais para o mapeador físico e editor virtual do Skyzu
        val shortcutRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(context, 8f) }
        }
        fun makeQuickBtn(label: String, isAccent: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isAccent) p.accent else p.text)
            gravity = Gravity.CENTER
            setPadding(px(context, 10f), px(context, 9f), px(context, 10f), px(context, 9f))
            background = GradientDrawable().apply {
                setColor(p.surface2)
                cornerRadius = px(context, 10f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
        shortcutRow.addView(makeQuickBtn("Mapear Botões Físicos", true) {
            ConsoleSoundManager.playSelect()
            context.startActivity(Intent(context, ControllerActivity::class.java).apply { putExtra("index", 0) })
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).rightMargin = px(context, 8f)
        })
        shortcutRow.addView(makeQuickBtn("Editar Botões na Tela", false) {
            ConsoleSoundManager.playSelect()
            context.startActivity(Intent(context, OnScreenEditActivity::class.java))
        })
        leftCard.addView(shortcutRow)

        fun refreshTabs() {
            art.mode = artModes[modeIdx]
            modeHintTv.text = modeHints[modeIdx]
            tabBtns.forEachIndexed { i, tv ->
                val active = i == modeIdx
                tv.setTextColor(if (active) Color.WHITE else p.text)
                tv.background = GradientDrawable().apply {
                    setColor(if (active) p.accent else p.surface2)
                    cornerRadius = px(context, 14f).toFloat()
                }
            }
        }
        refreshTabs()
        // Rebind tab click listeners to also refresh visual tabs
        tabBtns.forEachIndexed { i, tv ->
            tv.setOnClickListener {
                modeIdx = i
                ConsoleSoundManager.playMove()
                onModeChanged(modeIdx)
                refreshTabs()
            }
        }

        // Painel direito: 3 Dead Zone sliders com botões -/+ + Testar Vibração + Restaurar + Salvar
        val rightScroll = Switch2UiKit.makeScrollPane(context, weight = 0.44f)
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 2f), px(context, 2f), px(context, 4f), px(context, 10f))
        }

        fun makeDeadZoneCard(label: String, initial: Int, onVal: (Int) -> Unit): Pair<FocusRow, (Int) -> Unit> {
            var cur = initial.coerceIn(0, 45)
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(context, 13f), px(context, 10f), px(context, 13f), px(context, 10f))
                background = GradientDrawable().apply {
                    setColor(p.surface)
                    cornerRadius = px(context, 13f).toFloat()
                    setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(px(context, 4f), px(context, 3f), px(context, 4f), px(context, 3f)) }
            }
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(context, 4f)
                }
            }
            head.addView(TextView(context).apply {
                text = label; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val pctTv = TextView(context).apply {
                text = "$cur%"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent)
            }
            head.addView(pctTv)
            card.addView(head)

            val ctrlRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            var slider: Switch2UiKit.Switch2SliderView? = null
            fun applyVal(v: Int) {
                cur = v.coerceIn(0, 45)
                slider?.value = cur
                pctTv.text = "$cur%"
                onVal(cur)
            }
            fun stepBtn(glyph: String, delta: Int) = TextView(context).apply {
                text = glyph; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(p.surface2); cornerRadius = px(context, 7f).toFloat() }
                layoutParams = LinearLayout.LayoutParams(px(context, 28f), px(context, 26f))
                setOnClickListener { ConsoleSoundManager.playMove(if (delta > 0) 0.15f else -0.15f); applyVal(cur + delta) }
            }
            val sliderView = Switch2UiKit.Switch2SliderView(context, 0, 45, cur) { v ->
                cur = v; pctTv.text = "$cur%"; onVal(cur)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, px(context, 28f), 1f).apply {
                    leftMargin = px(context, 8f); rightMargin = px(context, 8f)
                }
            }
            slider = sliderView
            ctrlRow.addView(stepBtn("−", -5))
            ctrlRow.addView(sliderView)
            ctrlRow.addView(stepBtn("+", 5))
            card.addView(ctrlRow)

            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 15f; strokeWidthDp = 2.8f; visibility = View.INVISIBLE
            }
            val wrap = Switch2UiKit.RingFrameLayout(context, ring, card).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = px(context, 4f) }
            }
            val row = FocusRow(
                ring = ring,
                view = wrap,
                action = { applyVal(cur + 5); ConsoleSoundManager.playMove(0.2f) },
                onLeft = { applyVal(cur - 5); ConsoleSoundManager.playMove(-0.2f) },
                onRight = { applyVal(cur + 5); ConsoleSoundManager.playMove(0.2f) }
            )
            return row to { v: Int -> applyVal(v) }
        }

        val (dzLRow, setDzL) = makeDeadZoneCard("Dead Zone Analógico Esq.", dzL) { dzL = it }
        val (dzRRow, setDzR) = makeDeadZoneCard("Dead Zone Analógico Dir.", dzR) { dzR = it }
        val (dzTRow, setDzT) = makeDeadZoneCard("Dead Zone Gatilhos ZL/ZR", dzT) { dzT = it }

        val testRow = makeActionRow(context, "Testar Vibração HD", null, "Testar ›") {
            ConsoleSoundManager.playSelect()
            triggerTestVibration(context)
        }
        val resetRow = makeActionRow(context, "Restaurar Padrão", null, "Reset", p.muted) {
            setDzL(10); setDzR(10); setDzT(10)
            ConsoleSoundManager.playBack()
            Toast.makeText(context, "Dead Zones restauradas para 10%", Toast.LENGTH_SHORT).show()
        }
        val saveRow = makePrimaryButtonRow(context, "Salvar") {
            ProfileManager.setControllerMode(context, modeIdx)
            ProfileManager.setStickDeadZoneLeft(context, dzL)
            ProfileManager.setStickDeadZoneRight(context, dzR)
            ProfileManager.setTriggerDeadZone(context, dzT)
            onModeChanged(modeIdx)
            ConsoleSoundManager.playToggle(true)
            dialog.dismiss()
        }

        val rows = listOf(dzLRow, dzRRow, dzTRow, testRow, resetRow, saveRow)
        rows.forEach { rightCol.addView(it.view) }
        rightScroll.addView(rightCol)
        split.addView(leftCard)
        split.addView(rightScroll)
        body.addView(split)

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
                KeyEvent.KEYCODE_BUTTON_R1 -> { modeIdx = (modeIdx + 1) % 3; onModeChanged(modeIdx); refreshTabs(); ConsoleSoundManager.playMove(0.3f); true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { modeIdx = (modeIdx + 2) % 3; onModeChanged(modeIdx); refreshTabs(); ConsoleSoundManager.playMove(-0.3f); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { idx = (idx + 1) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_UP -> { idx = (idx - 1 + rows.size) % rows.size; ConsoleSoundManager.playMove(); refresh(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { rows[idx].onLeft?.invoke(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { rows[idx].onRight?.invoke(); true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { rows[idx].action(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { ConsoleSoundManager.playBack(); dialog.dismiss(); true }
                else -> false
            }
        }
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
        val scroll = Switch2UiKit.makeScrollPane(context, weight = 0f)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 12f))
        }
        val rows = mutableListOf<FocusRow>()

        rows += makeValueCycleRow(
            context, "Modo de Operação", "Resolução interna de renderização",
            arrayOf("Portátil (720p)", "Dock (1080p)"), if (settings.isDocked) 1 else 0
        ) { settings.isDocked = (it == 1) }.first

        rows += makeToggleRow(context, "Rotação Automática", "Permite girar a interface entre retrato e paisagem", ProfileManager.isAutoRotateEnabled(context), showStateLabel = true) {
            ProfileManager.setAutoRotateEnabled(context, it); onOrientationChanged(it)
        }
        rows += makeToggleRow(context, "Taxa Máxima (90Hz / 120Hz)", "Desbloqueia atualização mais fluida na tela", settings.maxRefreshRate, showStateLabel = true) {
            settings.maxRefreshRate = it
        }
        rows += makeToggleRow(context, "Clocks Máximos da GPU", "Força desempenho máximo em drivers Adreno", settings.forceMaxGpuClocks, showStateLabel = true) {
            settings.forceMaxGpuClocks = it
        }
        rows += makeToggleRow(context, "Mostrar FPS / RAM", "Medidor de performance durante o jogo", settings.perfStats, showStateLabel = true) {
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
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val sidebar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(0, px(context, 4f), px(context, 12f), px(context, 4f))
            layoutParams = LinearLayout.LayoutParams(px(context, 196f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val sideWraps = mutableListOf<Switch2UiKit.RingFrameLayout>()
        val sideCards = mutableListOf<LinearLayout>()
        val sideBars = mutableListOf<View>()
        val sideTexts = mutableListOf<TextView>()

        val rightScroll = Switch2UiKit.makeScrollPane(context, weight = 1f)
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 6f), px(context, 4f), px(context, 6f), px(context, 14f))
        }
        rightScroll.addView(rightCol)
        split.addView(sidebar)
        split.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(px(context, 1f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = px(context, 8f)
            }
        })
        split.addView(rightScroll)
        body.addView(split)

        val currentRows = mutableListOf<FocusRow>()

        fun refreshFocus() {
            sideWraps.forEachIndexed { i, w ->
                val sel = i == secIdx
                w.ring.visibility = if (pane == 0 && sel) View.VISIBLE else View.INVISIBLE
                sideTexts[i].setTextColor(if (sel) p.accent else p.text)
                sideBars[i].visibility = if (sel) View.VISIBLE else View.INVISIBLE
                sideCards[i].background = GradientDrawable().apply {
                    setColor(if (sel) p.surface else Color.TRANSPARENT)
                    cornerRadius = px(context, 12f).toFloat()
                    if (sel) {
                        setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                    }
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
                0 -> { // Temas e Fundo
                    val themeRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            leftMargin = px(context, 4f); rightMargin = px(context, 4f); bottomMargin = px(context, 10f)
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
                                setStroke(
                                    px(context, if (active) 2.2f else 1f),
                                    if (active) p.accent else if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0)
                                )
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
                            text = label; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
                        })
                        themeRow.addView(card)
                    }
                    rightCol.addView(themeRow)

                    val wpCard = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(px(context, 14f), px(context, 12f), px(context, 14f), px(context, 12f))
                        background = GradientDrawable().apply {
                            setColor(p.surface)
                            cornerRadius = px(context, 13f).toFloat()
                            setStroke(px(context, 1f), if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(18, 0, 0, 0))
                        }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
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
                        text = "Plano de Fundo"; textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    wpHeader.addView(TextView(context).apply {
                        text = "Da Galeria"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.accent)
                        setPadding(px(context, 12f), px(context, 6f), px(context, 12f), px(context, 6f))
                        background = GradientDrawable().apply { setColor(p.surface2); cornerRadius = px(context, 10f).toFloat() }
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
                    val chipScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
                    val chipRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    presets.forEachIndexed { i, (key, label) ->
                        val active = curPreset == key
                        chipRow.addView(TextView(context).apply {
                            text = label; textSize = 12f; setTypeface(null, Typeface.BOLD)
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
                    chipScroll.addView(chipRow)
                    wpCard.addView(chipScroll)
                    rightCol.addView(wpCard)

                    currentRows += makeToggleRow(context, "Fundo Dinâmico", "Animação suave contínua no plano de fundo", ProfileManager.isDynamicWallpaper(context), showStateLabel = true) {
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
                    currentRows += makeToggleRow(context, "Rotação Automática", "Gira entre paisagem e retrato", ProfileManager.isAutoRotateEnabled(context), showStateLabel = true) {
                        ProfileManager.setAutoRotateEnabled(context, it); onOrientationChanged(it)
                    }
                    currentRows += makeToggleRow(context, "Taxa 90Hz / 120Hz", "Maior fluidez na tela", emuSettings.maxRefreshRate, showStateLabel = true) {
                        emuSettings.maxRefreshRate = it
                    }
                    currentRows += makeToggleRow(context, "Clocks Máximos da GPU", "Desempenho máximo em Adreno", emuSettings.forceMaxGpuClocks, showStateLabel = true) {
                        emuSettings.forceMaxGpuClocks = it
                    }
                    currentRows += makeToggleRow(context, "Mostrar FPS / RAM", "Medidor durante o jogo", emuSettings.perfStats, showStateLabel = true) {
                        emuSettings.perfStats = it
                    }
                    currentRows += makeValueCycleRow(context, "Upscaler", "Filtro de imagem", arrayOf("Desligado", "Bilinear", "AMD FSR 1.0"), emuSettings.upscalerMode.coerceIn(0, 2)) {
                        emuSettings.upscalerMode = it
                    }.first
                }
                2 -> { // Áudio
                    currentRows += makeToggleRow(context, "Sons de Navegação", "Cliques, confirmação e transição", ConsoleSoundManager.enabled, showStateLabel = true) {
                        ConsoleSoundManager.setEnabled(context, it)
                    }
                    currentRows += makeSliderRow(context, "Volume dos Sons", "Ajuste de volume dos efeitos", (ConsoleSoundManager.volume * 100).toInt(), 0, 100, 10) {
                        ConsoleSoundManager.setVolume(context, it / 100f)
                    }
                    currentRows += makeActionRow(context, "Testar Som", "Toca o efeito de confirmação do console", "Reproduzir ›") {
                        ConsoleSoundManager.playSelect()
                    }
                    currentRows += makeToggleRow(context, "Silenciar Jogos", "Desativa saída de áudio do emulador", emuSettings.isAudioOutputDisabled, showStateLabel = true) {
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
            val (wrap, card, pair) = makeSidebarTab(context, label, p) {
                secIdx = i; pane = 0; ConsoleSoundManager.playMove(); renderSection()
            }
            sidebar.addView(wrap)
            sideWraps += wrap; sideCards += card; sideBars += pair.first; sideTexts += pair.second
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
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 8f))
        }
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
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 8f))
        }
        val rows = listOf(
            makeActionRow(context, "GameBanana — Mods & Cheats", "Galeria visual com fotos, filtros L/R e download direto", "Abrir ›", Color.parseColor("#F59E0B")) {
                ConsoleSoundManager.playSelect(); dialog.dismiss()
                Switch2GameBananaOverlay.show(context, selectedGame?.title)
            },
            makeActionRow(context, "Traduções PT-BR (CNX Updater)", "Baixa traduções em português direto para o console", "Buscar ›") {
                ConsoleSoundManager.playSelect(); dialog.dismiss()
                showCnxTranslationsForGame(context, selectedGame)
            },
            makeActionRow(context, "Pesquisar Tradução Manual", "Digite o nome do jogo para buscar traduções", "Buscar ›") {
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
        val scroll = Switch2UiKit.makeScrollPane(context, weight = 0f)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 12f))
        }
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
            val (wrap, ring, _) = Switch2UiKit.makeRingRow(context, pkg.title, pkg.subtitle, badge, onClick = act)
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
                    val rect = android.graphics.RectF(pad, h * 0.24f, w - pad, h - pad)
                    val rad = 7f * resources.displayMetrics.density
                    canvas.drawRoundRect(rect, rad, rad, paint)
                    val top = android.graphics.Path().apply {
                        moveTo(w * 0.34f, h * 0.24f)
                        lineTo(w * 0.40f, h * 0.12f)
                        lineTo(w * 0.60f, h * 0.12f)
                        lineTo(w * 0.66f, h * 0.24f)
                    }
                    canvas.drawPath(top, paint)
                    canvas.drawCircle(w / 2f, rect.centerY() + 1f * resources.displayMetrics.density, h * 0.19f, paint)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(px(context, 48f), px(context, 42f)).apply { bottomMargin = px(context, 12f) }
            })
            emptyBox.addView(TextView(context).apply {
                text = "Nenhuma captura ainda"
                textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.text); gravity = Gravity.CENTER
            })
            emptyBox.addView(TextView(context).apply {
                text = "Pressione Captura no controle para foto ou segure por 5s para vídeo de 1 min"
                textSize = 12.5f; setTextColor(p.muted); gravity = Gravity.CENTER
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

        val scroll = Switch2UiKit.makeScrollPane(context, weight = 0f)
        val grid = GridLayout(context).apply {
            columnCount = 4
            setPadding(px(context, 2f), px(context, 6f), px(context, 2f), px(context, 12f))
        }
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
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = px(context, 96f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
            }
            val ring = Switch2FocusRingView(context).apply {
                cornerRadiusDp = 12f; strokeWidthDp = 2.8f; visibility = View.INVISIBLE
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val thumb = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(p.surface)
                if (!f.extension.equals("mp4", true)) setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    setMargins(px(context, 4f), px(context, 4f), px(context, 4f), px(context, 4f))
                }
                setOnClickListener { idx = i; refresh(); ConsoleSoundManager.playSelect(); openViewer(i) }
            }
            wrap.addView(thumb); wrap.addView(ring); grid.addView(wrap); rings += ring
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
