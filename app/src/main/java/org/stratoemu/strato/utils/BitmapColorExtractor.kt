package org.stratoemu.strato.utils

import android.graphics.Bitmap
import android.graphics.Color

object BitmapColorExtractor {
    fun extractDominantColor(bitmap : Bitmap?, fallbackColor : Int = Color.parseColor("#14182E")) : Int {
        if (bitmap == null || bitmap.isRecycled) return fallbackColor

        val scaled = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0

        for (x in 0 until scaled.width) {
            for (y in 0 until scaled.height) {
                val pixel = scaled.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                if (alpha < 128) continue
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                // Ignora pixels muito escuros ou muito brancos para pegar cor vibrante
                if (r + g + b in 70..680) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
        }
        if (scaled != bitmap) scaled.recycle()
        if (count == 0) return fallbackColor

        val avgR = (rSum / count).toInt().coerceIn(0, 255)
        val avgG = (gSum / count).toInt().coerceIn(0, 255)
        val avgB = (bSum / count).toInt().coerceIn(0, 255)

        // Escurece levemente para manter bom contraste de texto branco
        return Color.rgb((avgR * 0.65f).toInt(), (avgG * 0.65f).toInt(), (avgB * 0.65f).toInt())
    }
}
