package org.stratoemu.strato.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sintetizador de efeitos sonoros estéreo inspirado no Nintendo Switch 2.
 * Mantém compatibilidade total com todas as chamadas existentes (playMove, playSelect, playBack, playLaunch)
 * e adiciona volume ajustável (0..100%), som de conexão/desconexão de controle e obturador de captura.
 */
object ConsoleSoundManager {
    private const val PREFS = "skyzu_console_prefs"
    private const val KEY_SFX_VOLUME = "sfx_volume_float"
    private const val KEY_SFX_ENABLED = "sfx_enabled"
    private const val SAMPLE_RATE = 44100

    private val scope = CoroutineScope(Dispatchers.Default)

    @Volatile
    var volume: Float = 0.85f
        private set

    @Volatile
    var enabled: Boolean = true
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        volume = prefs.getFloat(KEY_SFX_VOLUME, 0.85f).coerceIn(0f, 1f)
        enabled = prefs.getBoolean(KEY_SFX_ENABLED, true)
    }

    fun setVolume(context: Context, value: Float) {
        volume = value.coerceIn(0f, 1f)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SFX_VOLUME, volume)
            .apply()
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SFX_ENABLED, enabled)
            .apply()
    }

    /** Compatibilidade direta com o Skyzu original + suporte opcional a pan estéreo (-1..1). */
    fun playMove(pan: Float = 0f, pitchMul: Float = 1f) {
        playChord(
            notes = listOf(ToneSpec(580.0 * pitchMul, 740.0 * pitchMul, 0, 34, 0.42f, 0.14f)),
            pan = pan
        )
    }

    fun playDockTick(index: Int, total: Int) {
        val pan = if (total > 1) ((index.toFloat() / (total - 1)) * 1.4f - 0.7f) else 0f
        val pitch = 0.92f + (index % 7) * 0.032f
        playChord(
            notes = listOf(
                ToneSpec(690.0 * pitch, 890.0 * pitch, 0, 38, 0.40f, 0.16f),
                ToneSpec(1380.0 * pitch, 1520.0 * pitch, 0, 22, 0.14f, 0f)
            ),
            pan = pan
        )
    }

    fun playSelect() {
        playChord(
            notes = listOf(
                ToneSpec(620.0, 930.0, 0, 62, 0.44f, 0.18f),
                ToneSpec(1240.0, 1480.0, 18, 56, 0.24f, 0.08f)
            )
        )
    }

    fun playBack() {
        playChord(
            notes = listOf(
                ToneSpec(540.0, 355.0, 0, 56, 0.40f, 0.12f)
            )
        )
    }

    fun playLaunch() {
        playChord(
            notes = listOf(
                ToneSpec(523.25, 523.25, 0, 110, 0.36f, 0.18f),
                ToneSpec(659.25, 659.25, 42, 130, 0.34f, 0.16f),
                ToneSpec(1046.50, 1046.50, 88, 190, 0.42f, 0.14f)
            )
        )
    }

    fun playToggle(on: Boolean) {
        if (on) {
            playChord(listOf(ToneSpec(540.0, 860.0, 0, 46, 0.38f, 0.12f)))
        } else {
            playChord(listOf(ToneSpec(660.0, 410.0, 0, 46, 0.34f, 0.10f)))
        }
    }

    fun playControllerConnect() {
        playChord(
            notes = listOf(
                ToneSpec(587.33, 587.33, 0, 72, 0.40f, 0.14f),
                ToneSpec(880.00, 910.00, 68, 140, 0.46f, 0.18f)
            )
        )
    }

    fun playControllerDisconnect() {
        playChord(
            notes = listOf(
                ToneSpec(660.0, 520.0, 0, 70, 0.38f, 0.10f),
                ToneSpec(440.0, 330.0, 62, 120, 0.36f, 0.08f)
            )
        )
    }

    fun playShutter() {
        playChord(
            notes = listOf(
                ToneSpec(1650.0, 620.0, 0, 42, 0.48f, 0.22f),
                ToneSpec(980.0, 420.0, 38, 48, 0.36f, 0.12f)
            )
        )
    }

    fun playError() {
        playChord(
            notes = listOf(
                ToneSpec(240.0, 195.0, 0, 90, 0.42f, 0.14f),
                ToneSpec(210.0, 165.0, 82, 110, 0.42f, 0.10f)
            )
        )
    }

    private data class ToneSpec(
        val freqStart: Double,
        val freqEnd: Double,
        val delayMs: Int,
        val durationMs: Int,
        val gain: Float,
        val harmonic: Float
    )

    private fun playChord(notes: List<ToneSpec>, pan: Float = 0f) {
        if (!enabled || volume <= 0.01f) return
        val master = (volume * 1.15f).coerceAtMost(1.35f)
        val clampedPan = pan.coerceIn(-1f, 1f)
        val angle = (clampedPan + 1f) * (PI / 4.0)
        val leftGain = cos(angle).toFloat()
        val rightGain = sin(angle).toFloat()

        scope.launch {
            try {
                val totalMs = notes.maxOf { it.delayMs + it.durationMs } + 24
                val totalSamples = (SAMPLE_RATE * totalMs) / 1000
                val stereo = ShortArray(totalSamples * 2)

                notes.forEach { n ->
                    val startSample = (SAMPLE_RATE * n.delayMs) / 1000
                    val numSamples = (SAMPLE_RATE * n.durationMs) / 1000
                    var phase = 0.0
                    for (i in 0 until numSamples) {
                        val idx = startSample + i
                        if (idx >= totalSamples) break
                        val t = i.toDouble() / numSamples
                        val freq = n.freqStart + (n.freqEnd - n.freqStart) * t
                        phase += (2.0 * PI * freq) / SAMPLE_RATE
                        val attack = (i / (SAMPLE_RATE * 0.004)).coerceAtMost(1.0)
                        val decay = exp(-5.2 * t)
                        val raw = (sin(phase) + n.harmonic * sin(phase * 2.0)) * attack * decay * n.gain * master
                        val l = (stereo[idx * 2] / 32767f + (raw * leftGain).toFloat()).coerceIn(-1f, 1f)
                        val r = (stereo[idx * 2 + 1] / 32767f + (raw * rightGain).toFloat()).coerceIn(-1f, 1f)
                        stereo[idx * 2] = (l * 32767f).toInt().toShort()
                        stereo[idx * 2 + 1] = (r * 32767f).toInt().toShort()
                    }
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(stereo.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(stereo, 0, stereo.size)
                track.play()
                Thread.sleep(totalMs.toLong() + 30L)
                track.release()
            } catch (_: Exception) {
            }
        }
    }
}
