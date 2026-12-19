package org.stratoemu.strato.ui

import android.view.View
import android.view.animation.OvershootInterpolator

/**
 * Animações únicas de assinatura para cada um dos 7 ícones da dock Switch 2
 * (disparadas imediatamente ao passar o foco por cada ícone, igual à versão web).
 */
object Switch2DockAnimator {

    fun animateFocusPass(iconView: View, index: Int) {
        val d = iconView.resources.displayMetrics.density
        iconView.animate().cancel()
        iconView.rotation = 0f
        iconView.translationY = 0f
        iconView.translationX = 0f
        iconView.scaleX = 1f
        iconView.scaleY = 1f

        when (index) {
            0 -> { // Controles: snap elástico
                iconView.translationY = -3.5f * d
                iconView.animate()
                    .translationY(0f)
                    .scaleX(1.06f)
                    .scaleY(1.06f)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(2.2f))
                    .start()
            }
            1 -> { // Tela: pop leve
                iconView.scaleX = 0.88f
                iconView.scaleY = 0.88f
                iconView.animate()
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .translationY(-1.5f * d)
                    .setDuration(280L)
                    .setInterpolator(OvershootInterpolator(2.0f))
                    .withEndAction {
                        iconView.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(140L).start()
                    }
                    .start()
            }
            2 -> { // Drivers GPU: inclinação + pulso
                iconView.rotation = -8f
                iconView.animate()
                    .rotation(10f)
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(1.7f))
                    .withEndAction {
                        iconView.animate().rotation(0f).scaleX(1f).scaleY(1f).setDuration(180L).start()
                    }
                    .start()
            }
            3 -> { // Traduções e Mods: bounce cubo + brilho
                iconView.translationY = 2.5f * d
                iconView.animate()
                    .translationY(-3f * d)
                    .scaleX(1.12f)
                    .scaleY(1.12f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(2.0f))
                    .withEndAction {
                        iconView.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(160L).start()
                    }
                    .start()
            }
            4 -> { // Álbum: elevação suave
                iconView.translationY = 3f * d
                iconView.scaleX = 0.92f
                iconView.scaleY = 0.92f
                iconView.animate()
                    .translationY(-1.5f * d)
                    .scaleX(1.08f)
                    .scaleY(1.08f)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(1.8f))
                    .withEndAction {
                        iconView.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(140L).start()
                    }
                    .start()
            }
            5 -> { // Importar Pasta: peek/abertura
                iconView.scaleY = 0.84f
                iconView.translationY = 1.5f * d
                iconView.animate()
                    .scaleY(1.08f)
                    .scaleX(1.06f)
                    .translationY(-2f * d)
                    .setDuration(250L)
                    .setInterpolator(OvershootInterpolator(2.0f))
                    .withEndAction {
                        iconView.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(150L).start()
                    }
                    .start()
            }
            6 -> { // Configurações: giro 45° clássico Switch 2
                iconView.animate()
                    .rotation(56f)
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(1.7f))
                    .withEndAction {
                        iconView.animate().rotation(45f).scaleX(1f).scaleY(1f).setDuration(130L).start()
                    }
                    .start()
            }
        }
    }

    fun animateExecuteBurst(iconView: View, index: Int) {
        iconView.animate().cancel()
        if (index == 6) {
            iconView.animate().rotation(135f).scaleX(0.92f).scaleY(0.92f).setDuration(160L).start()
        } else {
            iconView.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90L)
                .withEndAction {
                    iconView.animate().scaleX(1.08f).scaleY(1.08f).setDuration(140L)
                        .setInterpolator(OvershootInterpolator(2f)).start()
                }.start()
        }
    }
}
