package org.stratoemu.strato.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView

/**
 * Overlay nativo de transição estilo Nintendo Switch 2 ao entrar em um jogo:
 * Mostra a capa do jogo, Joy-Con esquerdo/direito deslizando e barra de progresso ciano.
 */
class Switch2LaunchTransitionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val coverImg: ImageView
    private val titleTv: TextView
    private val jcLeft: View
    private val jcRight: View
    private val barFill: View

    init {
        val dp = context.resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        setBackgroundColor(Color.parseColor("#0B0D12"))
        isClickable = true
        isFocusable = true

        val center = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        val cardRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        jcLeft = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1CC8FF"))
                cornerRadii = floatArrayOf(px(14f).toFloat(), px(14f).toFloat(), 0f, 0f, 0f, 0f, px(14f).toFloat(), px(14f).toFloat())
            }
            layoutParams = LinearLayout.LayoutParams(px(14f), px(96f)).apply { rightMargin = px(8f) }
        }

        val card = MaterialCardView(context).apply {
            radius = px(14f).toFloat()
            cardElevation = px(8f).toFloat()
            setCardBackgroundColor(Color.parseColor("#1A1D24"))
            layoutParams = LinearLayout.LayoutParams(px(124f), px(124f))
        }
        coverImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        card.addView(coverImg)

        jcRight = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF5A5F"))
                cornerRadii = floatArrayOf(0f, 0f, px(14f).toFloat(), px(14f).toFloat(), px(14f).toFloat(), px(14f).toFloat(), 0f, 0f)
            }
            layoutParams = LinearLayout.LayoutParams(px(14f), px(96f)).apply { leftMargin = px(8f) }
        }

        cardRow.addView(jcLeft)
        cardRow.addView(card)
        cardRow.addView(jcRight)
        center.addView(cardRow)

        titleTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(px(24f), px(16f), px(24f), px(12f))
        }
        center.addView(titleTv)

        val barTrack = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(55, 255, 255, 255))
                cornerRadius = px(3f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(px(190f), px(5f))
        }
        barFill = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#45E4FF"))
                cornerRadius = px(3f).toFloat()
            }
            pivotX = 0f
            scaleX = 0f
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        barTrack.addView(barFill)
        center.addView(barTrack)
        addView(center)
    }

    fun playLaunch(title: String, cover: Bitmap?, onReadyToStart: () -> Unit) {
        val dp = context.resources.displayMetrics.density
        titleTv.text = title
        coverImg.setImageBitmap(cover)
        visibility = VISIBLE
        alpha = 0f
        scaleX = 0.96f
        scaleY = 0.96f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170L)
            .setInterpolator(DecelerateInterpolator()).start()

        jcLeft.translationY = -26f * dp
        jcLeft.alpha = 0f
        jcLeft.animate().translationY(0f).alpha(1f).setDuration(380L)
            .setInterpolator(OvershootInterpolator(1.3f)).start()

        jcRight.translationY = -30f * dp
        jcRight.alpha = 0f
        jcRight.animate().translationY(0f).alpha(1f).setStartDelay(70L).setDuration(420L)
            .setInterpolator(OvershootInterpolator(1.5f)).start()

        barFill.scaleX = 0f
        barFill.animate().scaleX(1f).setDuration(560L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction {
                onReadyToStart()
                postDelayed({ visibility = GONE }, 180L)
            }.start()
    }
}
