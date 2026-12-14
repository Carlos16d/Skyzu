package org.stratoemu.strato.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.widget.ImageView
import com.google.android.material.card.MaterialCardView
import org.stratoemu.strato.R
import java.io.File
import java.io.FileOutputStream

object ProfileManager {
    private const val PREFS = "skyzu_console_prefs"
    private const val KEY_NAME = "profile_name"
    private const val KEY_AVATAR_ASSET = "profile_avatar_asset"
    private const val KEY_AVATAR_BG = "profile_avatar_bg"
    private const val KEY_CUSTOM_PHOTO = "profile_custom_photo"
    private const val KEY_AUTO_ROTATE = "console_auto_rotate"

    val avatarBgColors = listOf(
        Color.parseColor("#E53935"),
        Color.parseColor("#1E88E5"),
        Color.parseColor("#43A047"),
        Color.parseColor("#FDD835"),
        Color.parseColor("#8E24AA"),
        Color.parseColor("#FB8C00"),
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#1E1E24")
    )

    fun listAssetAvatars(context : Context) : List<String> = try {
        context.assets.list("avatars")?.filter { it.endsWith(".webp", ignoreCase = true) || it.endsWith(".png", ignoreCase = true) }?.sorted() ?: emptyList()
    } catch (_ : Exception) {
        emptyList()
    }

    fun loadAssetAvatar(context : Context, filename : String) : Bitmap? = try {
        context.assets.open("avatars/$filename").use { BitmapFactory.decodeStream(it) }
    } catch (_ : Exception) {
        null
    }

    fun getUserName(context : Context) : String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NAME, "Jogador 1") ?: "Jogador 1"

    fun setUserName(context : Context, name : String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_NAME, name.ifBlank { "Jogador 1" }).apply()
    }

    fun getAvatarBgColor(context : Context) : Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_AVATAR_BG, avatarBgColors[1])

    fun setAvatarBgColor(context : Context, color : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_AVATAR_BG, color).apply()
    }

    fun setAssetAvatar(context : Context, filename : String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_AVATAR_ASSET, filename)
            .putBoolean(KEY_CUSTOM_PHOTO, false)
            .apply()
    }

    fun isAutoRotateEnabled(context : Context) : Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_ROTATE, false)

    fun setAutoRotateEnabled(context : Context, enabled : Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_ROTATE, enabled).apply()
    }

    fun saveCustomPhoto(context : Context, uri : Uri) : Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input) ?: return false
                val scaled = Bitmap.createScaledBitmap(bmp, 256, 256, true)
                val outFile = File(context.filesDir, "user_avatar.png")
                FileOutputStream(outFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
                if (scaled != bmp) scaled.recycle()
                bmp.recycle()
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CUSTOM_PHOTO, true).apply()
                true
            } ?: false
        } catch (_ : Exception) {
            false
        }
    }

    fun applyAvatar(context : Context, imageView : ImageView, cardView : MaterialCardView? = null) {
        cardView?.setCardBackgroundColor(getAvatarBgColor(context))
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val useCustom = prefs.getBoolean(KEY_CUSTOM_PHOTO, false)
        val file = File(context.filesDir, "user_avatar.png")
        if (useCustom && file.exists()) {
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            if (bmp != null) {
                imageView.setImageBitmap(bmp)
                return
            }
        }
        val defaultAvatar = listAssetAvatars(context).firstOrNull() ?: "avatar_000.webp"
        val assetName = prefs.getString(KEY_AVATAR_ASSET, defaultAvatar) ?: defaultAvatar
        val assetBmp = loadAssetAvatar(context, assetName)
        if (assetBmp != null) {
            imageView.setImageBitmap(assetBmp)
        } else {
            imageView.setImageResource(R.drawable.ic_avatar_7)
        }
    }
}
