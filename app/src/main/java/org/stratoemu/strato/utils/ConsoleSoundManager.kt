package org.stratoemu.strato.utils

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sintetiza sons curtos e suaves estilo console Nintendo Switch sem precisar de arquivos externos.
 */
object ConsoleSoundManager {
    private val scope = CoroutineScope(Dispatchers.Default)

    fun playMove() = playTone(freqStart = 520.0, freqEnd = 620.0, durationMs = 28, volume = 0.14f)

    fun playSelect() = playTone(freqStart = 660.0, freqEnd = 980.0, durationMs = 55, volume = 0.18f)

    fun playBack() = playTone(freqStart = 540.0, freqEnd = 360.0, durationMs = 45, volume = 0.15f)

    fun playLaunch() = playTone(freqStart = 523.25, freqEnd = 1046.5, durationMs = 110, volume = 0.22f)

    private fun playTone(freqStart : Double, freqEnd : Double, durationMs : Int, volume : Float) {
        scope.launch {
            try {
                val sampleRate = 22050
                val numSamples = (sampleRate * durationMs) / 1000
                val buffer = ShortArray(numSamples)

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / numSamples
                    val freq = freqStart + (freqEnd - freqStart) * t
                    val envelope = exp(-4.5 * t)
                    val sample = sin(2.0 * PI * freq * (i.toDouble() / sampleRate)) * envelope * volume
                    buffer[i] = (sample * Short.MAX_VALUE).toInt().toShort()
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
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(buffer.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(buffer, 0, buffer.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 30L)
                track.release()
            } catch (_ : Exception) {
            }
        }
    }
}
