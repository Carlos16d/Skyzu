package org.stratoemu.strato.utils

import android.graphics.Bitmap
import android.graphics.Color
import java.util.concurrent.ConcurrentHashMap

object BitmapColorExtractor {
    private val colorCache = ConcurrentHashMap<String, Int>()

    fun getCachedColor(key : String) : Int? = colorCache[key]

    fun extractDominantColor(key : String, bitmap : Bitmap?, fallbackColor : Int = Color.parseColor("#14182E")) : Int {
        colorCache[key]?.let { return it }
        if (bitmap == null || bitmap.isRecycled) return fallbackColor

        val scaled = Bitmap.createScaledBitmap(bitmap, 12, 12, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0

        for (x in 0 until scaled.width) {
            for (y in 0 until scaled.height) {
                val pixel = scaled.getPixel(x, y)
                if (Color.alpha(pixel) < 128) continue
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                if (r + g + b in 70..680) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
        }
        if (scaled != bitmap) scaled.recycle()

        val result = if (count == 0) {
            fallbackColor
        } else {
            val avgR = (rSum / count).toInt().coerceIn(0, 255)
            val avgG = (gSum / count).toInt().coerceIn(0, 255)
            val avgB = (bSum / count).toInt().coerceIn(0, 255)
            Color.rgb((avgR * 0.65f).toInt(), (avgG * 0.65f).toInt(), (avgB * 0.65f).toInt())
        }
        colorCache[key] = result
        return result
    }
}
