package org.stratoemu.strato.ui

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.card.MaterialCardView
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.utils.ConsoleSoundManager
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Kit visual nativo estilo Nintendo Switch 2 (100% Kotlin + Canvas/Views, sem WebView nem Compose).
 * - Recorte estrito no corpo rolável + cabeçalho/rodapé opacos elevados (nunca há sangria sobre o rodapé).
 * - RingFrameLayout: mede o conteúdo primeiro e trava o anel de foco exatamente nos limites do item.
 * - Switch2SliderView: controle deslizante limpo com trilha azul e botão circular branco (sem SeekBar roxo).
 */
object Switch2UiKit {

    data class Palette(
        val bg: Int,
        val surface: Int,
        val surface2: Int,
        val slotEmpty: Int,
        val text: Int,
        val muted: Int,
        val accent: Int,
        val dockBg: Int,
        val divider: Int,
        val isDark: Boolean
    )

    fun palette(context: Context): Palette {
        val theme = try {
            AppSettings(context).appTheme
        } catch (_: Exception) {
            0
        }
        return when (theme) {
            1 -> Palette(
                bg = Color.parseColor("#2B2D33"),
                surface = Color.parseColor("#3A3D47"),
                surface2 = Color.parseColor("#4D515E"),
                slotEmpty = Color.parseColor("#353740"),
                text = Color.WHITE,
                muted = Color.argb(214, 244, 246, 250),
                accent = Color.parseColor("#47C4FF"),
                dockBg = Color.parseColor("#363943"),
                divider = Color.argb(42, 255, 255, 255),
                isDark = true
            )
            2 -> Palette(
                bg = Color.parseColor("#000000"),
                surface = Color.parseColor("#16181F"),
                surface2 = Color.parseColor("#262934"),
                slotEmpty = Color.parseColor("#16171B"),
                text = Color.WHITE,
                muted = Color.argb(214, 255, 255, 255),
                accent = Color.parseColor("#47C4FF"),
                dockBg = Color.parseColor("#161820"),
                divider = Color.argb(46, 255, 255, 255),
                isDark = true
            )
            else -> Palette(
                bg = Color.parseColor("#EBEBED"),
                surface = Color.parseColor("#FFFFFF"),
                surface2 = Color.parseColor("#DFE1E6"),
                slotEmpty = Color.parseColor("#E2E3E7"),
                text = Color.parseColor("#18181D"),
                muted = Color.argb(184, 24, 24, 29),
                accent = Color.parseColor("#0A66E0"),
                dockBg = Color.parseColor("#F6F6F8"),
                divider = Color.argb(28, 0, 0, 0),
                isDark = false
            )
        }
    }

    fun px(context: Context, dp: Float): Int =
        (dp * context.resources.displayMetrics.density).roundToInt()

    fun createFullscreenDialog(context: Context, translucent: Boolean = false): Dialog {
        val style = if (translucent) {
            android.R.style.Theme_Translucent_NoTitleBar_Fullscreen
        } else {
            android.R.style.Theme_NoTitleBar_Fullscreen
        }
        return Dialog(context, style).apply {
            window?.let { w ->
                w.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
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

    /** Aplica animação suave de entrada estilo Switch 2 em overlays. */
    fun animateOverlayEnter(root: View, radialAlbumReveal: Boolean = false) {
        if (radialAlbumReveal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            root.post {
                val w = root.width
                val h = root.height
                if (w > 0 && h > 0 && root.isAttachedToWindow) {
                    val cx = w / 2
                    val cy = (h * 0.84f).toInt()
                    val endR = hypot(w.toDouble(), h.toDouble()).toFloat()
                    root.alpha = 1f
                    ViewAnimationUtils.createCircularReveal(root, cx, cy, endR * 0.08f, endR).apply {
                        duration = 320L
                        interpolator = DecelerateInterpolator(2.2f)
                        start()
                    }
                }
            }
        } else {
            root.alpha = 0f
            root.scaleX = 0.98f
            root.scaleY = 0.98f
            root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(170L)
                .setInterpolator(DecelerateInterpolator(1.8f))
                .start()
        }
    }

    /** Cria o círculo preto/branco autêntico dos botões Switch 2 (A, B, X, Y, +, L, R). */
    fun makeButtonCap(
        context: Context,
        glyph: String,
        sizeDp: Float = 20f,
        isShoulder: Boolean = false
    ): TextView {
        val p = palette(context)
        val sz = px(context, sizeDp)
        return TextView(context).apply {
            text = glyph
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (glyph.length > 1) 9.8f else 11.2f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.bg)
            includeFontPadding = false
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(p.text)
                if (isShoulder) {
                    cornerRadius = px(context, 5f).toFloat()
                } else {
                    shape = GradientDrawable.OVAL
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                if (isShoulder) px(context, sizeDp + 9f) else sz,
                sz
            )
        }
    }

    /** Par [Círculo] + Rótulo clicável do rodapé Switch 2. */
    fun makeHintItem(
        context: Context,
        glyph: String,
        label: String,
        isShoulder: Boolean = false,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val p = palette(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 6f), px(context, 3f), px(context, 6f), px(context, 3f))
            addView(makeButtonCap(context, glyph, 20f, isShoulder))
            addView(TextView(context).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.text)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = px(context, 6f) }
            })
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    /** Aplica o círculo diretamente em TextViews do main_activity.xml. */
    fun styleCircleCap(view: TextView, bgColor: Int, textColor: Int) {
        view.setTextColor(textColor)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
        }
    }

    /**
     * FrameLayout que SEMPRE mede o filho de conteúdo primeiro e trava o Switch2FocusRingView
     * exatamente no tamanho real do conteúdo. Impede o bug de anel esticado na altura da sidebar!
     */
    class RingFrameLayout(
        context: Context,
        val ring: Switch2FocusRingView,
        private val content: View
    ) : FrameLayout(context) {
        init {
            clipChildren = false
            clipToPadding = false
            addView(content)
            addView(
                ring,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            )
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val lp = (content.layoutParams as? MarginLayoutParams)
                ?: MarginLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).also {
                    content.layoutParams = it
                }
            val childWSpec = getChildMeasureSpec(
                widthMeasureSpec,
                paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin,
                lp.width
            )
            val childHSpec = getChildMeasureSpec(
                heightMeasureSpec,
                paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin,
                lp.height
            )
            content.measure(childWSpec, childHSpec)
            val w = content.measuredWidth + lp.leftMargin + lp.rightMargin + paddingLeft + paddingRight
            val h = content.measuredHeight + lp.topMargin + lp.bottomMargin + paddingTop + paddingBottom
            val resolvedW = resolveSize(w, widthMeasureSpec)
            val resolvedH = resolveSize(h, heightMeasureSpec)
            ring.measure(
                MeasureSpec.makeMeasureSpec(resolvedW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(resolvedH, MeasureSpec.EXACTLY)
            )
            setMeasuredDimension(resolvedW, resolvedH)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val lp = content.layoutParams as? MarginLayoutParams
            val cl = paddingLeft + (lp?.leftMargin ?: 0)
            val ct = paddingTop + (lp?.topMargin ?: 0)
            content.layout(cl, ct, cl + content.measuredWidth, ct + content.measuredHeight)
            ring.layout(0, 0, right - left, bottom - top)
        }
    }

    /** ScrollView com recorte estrito nas bordas para nunca vazar sobre cabeçalho ou rodapé. */
    fun makeScrollPane(context: Context, weight: Float = 1f): ScrollView =
        ScrollView(context).apply {
            clipChildren = true
            clipToPadding = true
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = if (weight > 0f) {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight)
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
        }

    /**
     * Scaffold padrão Switch 2 com cabeçalho/rodapé opacos e corpo estritamente recortado.
     * Suporta avatar circular no cabeçalho (Perfil / Editar Ícone / Personagem / Cor de Fundo).
     */
    fun buildScaffold(
        context: Context,
        title: String,
        leftHint: String,
        hints: List<Triple<String, String, (() -> Unit)?>> = listOf(
            Triple("B", "Voltar", null),
            Triple("A", "OK", null)
        ),
        radialReveal: Boolean = false,
        headerAvatar: Pair<Bitmap?, Int>? = null,
        onClose: () -> Unit
    ): Triple<Dialog, LinearLayout, Palette> {
        val p = palette(context)
        val dialog = createFullscreenDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            clipChildren = true
            clipToPadding = true
        }

        // Cabeçalho opaco e elevado
        val headerWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(px(context, 22f), px(context, 10f), px(context, 22f), 0)
            elevation = px(context, 6f).toFloat()
            clipChildren = true
            clipToPadding = true
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 2f), 0, px(context, 2f), px(context, 9f))
        }
        if (headerAvatar != null) {
            val avCard = MaterialCardView(context).apply {
                radius = px(context, 15f).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(headerAvatar.second)
                strokeWidth = px(context, 1f)
                strokeColor = Color.argb(40, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(px(context, 30f), px(context, 30f)).apply {
                    rightMargin = px(context, 10f)
                }
            }
            val avImg = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                headerAvatar.first?.let {
                    setImageBitmap(org.stratoemu.strato.utils.ProfileManager.renderAvatarWithShadow(
                        it,
                        org.stratoemu.strato.utils.ProfileManager.isAvatarShadowEnabled(context)
                    ))
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            org.stratoemu.strato.utils.ProfileManager.applyAvatarShadow(context, avCard)
            avCard.addView(avImg)
            header.addView(avCard)
        } else {
            header.addView(View(context).apply {
                background = GradientDrawable().apply {
                    setColor(p.accent)
                    cornerRadius = px(context, 3f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(px(context, 5f), px(context, 21f)).apply {
                    rightMargin = px(context, 10f)
                }
            })
        }
        header.addView(TextView(context).apply {
            text = title
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.text)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerWrap.addView(header)
        headerWrap.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 1f))
        })
        root.addView(headerWrap)

        // Corpo estritamente recortado (conteúdo rolado NUNCA sangra no cabeçalho ou rodapé)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(px(context, 22f), px(context, 8f), px(context, 22f), px(context, 6f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(body)

        // Rodapé opaco e elevado com badges circulares autênticos
        val footerWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(px(context, 22f), 0, px(context, 22f), px(context, 8f))
            elevation = px(context, 6f).toFloat()
            clipChildren = true
            clipToPadding = true
        }
        footerWrap.addView(View(context).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(context, 1f))
        })
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 2f), px(context, 6f), px(context, 2f), 0)
        }
        footer.addView(TextView(context).apply {
            text = leftHint
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.muted)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        hints.forEach { (glyph, label, cb) ->
            footer.addView(
                makeHintItem(
                    context = context,
                    glyph = glyph,
                    label = label,
                    isShoulder = glyph.contains("/") || glyph == "L" || glyph == "R",
                    onClick = cb ?: if (glyph == "B") {
                        {
                            ConsoleSoundManager.playBack()
                            onClose()
                            dialog.dismiss()
                        }
                    } else null
                )
            )
        }
        footerWrap.addView(footer)
        root.addView(footerWrap)

        dialog.setContentView(root)
        animateOverlayEnter(root, radialAlbumReveal = radialReveal)
        return Triple(dialog, body, p)
    }

    /** Card/Linha Switch 2 com fundo surface limpo, RingFrameLayout exato e borda sutil opcional. */
    fun makeRingRow(
        context: Context,
        title: String,
        subtitle: String?,
        rightView: View?,
        onClick: () -> Unit,
        leftView: View? = null,
        titleColor: Int? = null,
        strokeColor: Int? = null,
        cardBgColor: Int? = null,
        cornerDp: Float = 13f
    ): Triple<FrameLayout, Switch2FocusRingView, LinearLayout> {
        val p = palette(context)
        val ring = Switch2FocusRingView(context).apply {
            cornerRadiusDp = cornerDp + 2f
            strokeWidthDp = 2.8f
            visibility = View.INVISIBLE
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(context, 16f), px(context, 12f), px(context, 16f), px(context, 12f))
            background = GradientDrawable().apply {
                setColor(cardBgColor ?: p.surface)
                cornerRadius = px(context, cornerDp).toFloat()
                val sc = strokeColor ?: if (p.isDark) Color.argb(24, 255, 255, 255) else Color.argb(20, 0, 0, 0)
                setStroke(px(context, 1f), sc)
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px(context, 4f), px(context, 3f), px(context, 4f), px(context, 3f)) }
            setOnClickListener { onClick() }
        }
        if (leftView != null) card.addView(leftView)
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(context).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(titleColor ?: p.text)
        })
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(TextView(context).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(p.muted)
            })
        }
        card.addView(textCol)
        if (rightView != null) card.addView(rightView)

        val wrap = RingFrameLayout(context, ring, card).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = px(context, 4f) }
        }
        return Triple(wrap, ring, card)
    }

    /** Toggle animado em pílula estilo Nintendo Switch 2. */
    class Switch2ToggleView(context: Context, initialChecked: Boolean = false) : View(context) {
        private val p = palette(context)
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 0, 0, 0) }
        private val rect = RectF()
        private var progress = if (initialChecked) 1f else 0f
        private var anim: ValueAnimator? = null

        var isChecked: Boolean = initialChecked
            set(value) {
                if (field == value) return
                field = value
                anim?.cancel()
                anim = ValueAnimator.ofFloat(progress, if (value) 1f else 0f).apply {
                    duration = 210L
                    interpolator = OvershootInterpolator(1.3f)
                    addUpdateListener {
                        progress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

        init {
            layoutParams = LinearLayout.LayoutParams(px(context, 48f), px(context, 26f))
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = h / 2f
            val offColor = if (p.isDark) Color.parseColor("#555966") else Color.parseColor("#C7CBD4")
            val onColor = p.accent
            val t = progress.coerceIn(0f, 1f)
            val red = (Color.red(offColor) + (Color.red(onColor) - Color.red(offColor)) * t).toInt()
            val green = (Color.green(offColor) + (Color.green(onColor) - Color.green(offColor)) * t).toInt()
            val blue = (Color.blue(offColor) + (Color.blue(onColor) - Color.blue(offColor)) * t).toInt()
            trackPaint.color = Color.rgb(red, green, blue)
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, trackPaint)

            val pad = px(context, 3f).toFloat()
            val thumbR = (h - pad * 2f) / 2f
            val cx = pad + thumbR + (w - pad * 2f - thumbR * 2f) * progress
            canvas.drawCircle(cx, h / 2f + px(context, 1f), thumbR, shadowPaint)
            canvas.drawCircle(cx, h / 2f, thumbR, thumbPaint)
        }
    }

    /** Controle deslizante nativo estilo Switch 2 (trilha azul + polegar circular limpo, zero roxo!). */
    class Switch2SliderView(
        context: Context,
        private val minVal: Int = 0,
        private val maxVal: Int = 50,
        initialVal: Int = 10,
        private val onChange: (Int) -> Unit
    ) : View(context) {
        private val p = palette(context)
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent }
        private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rect = RectF()

        var value: Int = initialVal.coerceIn(minVal, maxVal)
            set(v) {
                val c = v.coerceIn(minVal, maxVal)
                if (field != c) {
                    field = c
                    invalidate()
                }
            }

        init {
            minimumHeight = px(context, 28f)
        }

        private fun ratio(): Float =
            if (maxVal <= minVal) 0f else (value - minVal).toFloat() / (maxVal - minVal).toFloat()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val thumbR = px(context, 9f).toFloat()
            val trackH = px(context, 5.5f).toFloat()
            val left = thumbR + px(context, 1f)
            val right = (w - thumbR - px(context, 1f)).coerceAtLeast(left + 1f)
            val cy = h / 2f
            val tx = left + (right - left) * ratio()

            trackPaint.color = if (p.isDark) Color.parseColor("#474B57") else Color.parseColor("#D5D8DF")
            rect.set(left, cy - trackH / 2f, right, cy + trackH / 2f)
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, trackPaint)

            rect.set(left, cy - trackH / 2f, tx.coerceAtLeast(left), cy + trackH / 2f)
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, fillPaint)

            canvas.drawCircle(tx, cy, thumbR + px(context, 1.5f), thumbRingPaint)
            canvas.drawCircle(tx, cy, thumbR, thumbPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val thumbR = px(context, 9f).toFloat()
                    val left = thumbR + px(context, 1f)
                    val right = (width - thumbR - px(context, 1f)).coerceAtLeast(left + 1f)
                    val t = ((event.x - left) / (right - left)).coerceIn(0f, 1f)
                    val next = (minVal + t * (maxVal - minVal)).roundToInt()
                    if (next != value) {
                        value = next
                        onChange(next)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
