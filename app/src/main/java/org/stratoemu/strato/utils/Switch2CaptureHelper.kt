package org.stratoemu.strato.utils

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Utilitário nativo de captura de tela para o Skyzu (HOME e EmulationActivity/Vulkan SurfaceView).
 * Uso: acionado apenas pelo botão físico Captura/Share do controle (ou F12/PrintScreen) — sem botão virtual fixo.
 */
object Switch2CaptureHelper {

    fun albumDir(activity: Activity): File =
        File(activity.getExternalFilesDir(null), "skyzu_album").apply { mkdirs() }

    fun captureActivity(
        activity: Activity,
        label: String = "Skyzu",
        gameSurfaceView: SurfaceView? = null,
        onSaved: ((File) -> Unit)? = null
    ) {
        val targetView: View = gameSurfaceView ?: activity.window.decorView.rootView
        val w = targetView.width
        val h = targetView.height
        if (w <= 0 || h <= 0) return

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val saveBlock = { ok: Boolean ->
            if (ok) {
                try {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val safe = label.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "Skyzu" }
                    val outFile = File(albumDir(activity), "${safe}_$stamp.png")
                    FileOutputStream(outFile).use { fos ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    }
                    ConsoleSoundManager.playShutter()
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Captura salva no Álbum!", Toast.LENGTH_SHORT).show()
                        onSaved?.invoke(outFile)
                    }
                } catch (_: Exception) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Falha ao salvar captura", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            bitmap.recycle()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (gameSurfaceView != null) {
                    PixelCopy.request(
                        gameSurfaceView,
                        bitmap,
                        { result -> saveBlock(result == PixelCopy.SUCCESS) },
                        Handler(Looper.getMainLooper())
                    )
                } else {
                    PixelCopy.request(
                        activity.window,
                        bitmap,
                        { result -> saveBlock(result == PixelCopy.SUCCESS) },
                        Handler(Looper.getMainLooper())
                    )
                }
                return
            } catch (_: Exception) {
                // Fallback para View.draw caso o Surface não esteja pronto
            }
        }

        try {
            val canvas = android.graphics.Canvas(bitmap)
            targetView.draw(canvas)
            saveBlock(true)
        } catch (_: Exception) {
            bitmap.recycle()
        }
    }
}
