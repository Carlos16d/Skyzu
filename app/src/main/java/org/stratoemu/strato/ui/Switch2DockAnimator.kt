package org.stratoemu.strato.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Animações únicas de assinatura para cada um dos 7 ícones da dock Switch 2
 * (fiéis aos keyframes web em src/index.css: joyconSnap, screenPop, chipFrameTilt,
 * boxBounce, albumSunRise, folderFlapTilt, gearClickFocus 45° / gearClickExec 135°).
 */
object Switch2DockAnimator {

    private var activeSet: AnimatorSet? = null

    fun resetIcon(iconView: View, index: Int) {
        iconView.animate().cancel()
        iconView.translationX = 0f
        iconView.translationY = 0f
        iconView.rotation = if (index == 6) 0f else 0f
        iconView.scaleX = 1f
        iconView.scaleY = 1f
        iconView.alpha = 1f
    }

    fun animateFocusPass(iconView: View, index: Int) {
        val d = iconView.resources.displayMetrics.density
        activeSet?.cancel()
        iconView.animate().cancel()
        iconView.rotation = 0f
        iconView.translationY = 0f
        iconView.translationX = 0f
        iconView.scaleX = 1f
        iconView.scaleY = 1f
        iconView.alpha = 1f

        val anim = when (index) {
            0 -> AnimatorSet().apply { // Controles: snap elástico Joy-Con
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.TRANSLATION_Y, 0f, -4.5f * d, 1.8f * d, 0f),
                    ObjectAnimator.ofFloat(iconView, View.ROTATION, 0f, -6f, 4f, 0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.14f, 1.02f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.14f, 1.02f)
                )
                duration = 380L
                interpolator = DecelerateInterpolator()
            }
            1 -> AnimatorSet().apply { // Tela e Gráficos: pop + gleam
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 0.88f, 1.18f, 1.02f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 0.88f, 1.18f, 1.02f),
                    ObjectAnimator.ofFloat(iconView, View.TRANSLATION_Y, 0f, -2.5f * d, 0f),
                    ObjectAnimator.ofFloat(iconView, View.ALPHA, 1f, 0.78f, 1f)
                )
                duration = 400L
                interpolator = OvershootInterpolator(1.6f)
            }
            2 -> AnimatorSet().apply { // Drivers GPU: tilt + pulse chip
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.ROTATION, 0f, -12f, 12f, -4f, 0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.16f, 1.0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.16f, 1.0f)
                )
                duration = 420L
                interpolator = DecelerateInterpolator()
            }
            3 -> AnimatorSet().apply { // Traduções e Mods: bounce cubo + twinkle
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.TRANSLATION_Y, 0f, 3f * d, -4.5f * d, 1f * d, 0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.10f, 1.18f, 1.0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 0.90f, 1.18f, 1.0f)
                )
                duration = 420L
                interpolator = OvershootInterpolator(1.5f)
            }
            4 -> AnimatorSet().apply { // Álbum: elevação solar suave
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.TRANSLATION_Y, 3f * d, -3f * d, 0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 0.92f, 1.15f, 1.02f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 0.92f, 1.15f, 1.02f),
                    ObjectAnimator.ofFloat(iconView, View.ALPHA, 0.85f, 1f)
                )
                duration = 380L
                interpolator = OvershootInterpolator(1.4f)
            }
            5 -> AnimatorSet().apply { // Importar: abertura de pasta (flap/peek)
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 0.82f, 1.15f, 1.0f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.12f, 0.98f, 1.0f),
                    ObjectAnimator.ofFloat(iconView, View.TRANSLATION_Y, 0f, 2f * d, -3.5f * d, 0f)
                )
                duration = 400L
                interpolator = OvershootInterpolator(1.6f)
            }
            else -> AnimatorSet().apply { // Configurações: giro 45° clássico Switch 2
                playTogether(
                    ObjectAnimator.ofFloat(iconView, View.ROTATION, 0f, 58f, 45f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.15f, 1.03f),
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.15f, 1.03f)
                )
                duration = 380L
                interpolator = OvershootInterpolator(1.5f)
            }
        }
        activeSet = anim
        anim.start()
    }

    fun animateExecuteBurst(iconView: View, index: Int) {
        activeSet?.cancel()
        iconView.animate().cancel()
        if (index == 6) {
            iconView.animate()
                .rotation(iconView.rotation + 90f)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(150L)
                .withEndAction {
                    iconView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(140L)
                        .setInterpolator(OvershootInterpolator(1.8f)).start()
                }
                .start()
        } else {
            iconView.animate()
                .scaleX(0.84f)
                .scaleY(0.84f)
                .setDuration(85L)
                .withEndAction {
                    iconView.animate()
                        .scaleX(1.16f)
                        .scaleY(1.16f)
                        .setDuration(160L)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .withEndAction {
                            iconView.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                        }
                        .start()
                }
                .start()
        }
    }
}
