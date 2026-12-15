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
    private const val KEY_ICON_SHADOW = "profile_icon_shadow"
    private const val KEY_CTRL_MODE = "controller_visual_mode"
    private const val KEY_LEFT_DEADZONE = "analog_left_deadzone"
    private const val KEY_RIGHT_DEADZONE = "analog_right_deadzone"
    private const val KEY_HUD_PRESET = "hud_preset"
    private const val KEY_HUD_PREFIX = "hud_metric_"

    const val HUD_OFF = 0
    const val HUD_SIMPLE = 1
    const val HUD_BASIC = 2
    const val HUD_COMPLETE = 3
    const val HUD_CUSTOM = 4

    val avatarBgColors = listOf(
        Color.parseColor("#64B5F6"), Color.parseColor("#42A5F5"), Color.parseColor("#1E88E5"),
        Color.parseColor("#0D47A1"), Color.parseColor("#1A237E"), Color.parseColor("#0A0F3D"),
        Color.parseColor("#9575CD"), Color.parseColor("#7E57C2"), Color.parseColor("#5E35B1"),
        Color.parseColor("#4527A0"), Color.parseColor("#311B92"), Color.parseColor("#1A0A4A"),
        Color.parseColor("#CE93D8"), Color.parseColor("#BA68C8"), Color.parseColor("#AB47BC"),
        Color.parseColor("#8E24AA"), Color.parseColor("#6A1B9A"), Color.parseColor("#38006B"),
        Color.parseColor("#F48FB1"), Color.parseColor("#EC407A"), Color.parseColor("#D81B60"),
        Color.parseColor("#AD1457"), Color.parseColor("#880E4F"), Color.parseColor("#4A0025"),
        Color.parseColor("#EF9A9A"), Color.parseColor("#EF5350"), Color.parseColor("#E53935"),
        Color.parseColor("#C62828"), Color.parseColor("#8E0000"), Color.parseColor("#4E0000"),
        Color.parseColor("#FFCC80"), Color.parseColor("#FFA726"), Color.parseColor("#FB8C00"),
        Color.parseColor("#EF6C00"), Color.parseColor("#E65100"), Color.parseColor("#7A2900"),
        Color.parseColor("#FFF59D"), Color.parseColor("#FFEE58"), Color.parseColor("#FDD835"),
        Color.parseColor("#FBC02D"), Color.parseColor("#F57F17"), Color.parseColor("#7D5700"),
        Color.parseColor("#A5D6A7"), Color.parseColor("#66BB6A"), Color.parseColor("#43A047"),
        Color.parseColor("#2E7D32"), Color.parseColor("#1B5E20"), Color.parseColor("#0A3310"),
        Color.parseColor("#80DEEA"), Color.parseColor("#26C6DA"), Color.parseColor("#00ACC1"),
        Color.parseColor("#00838F"), Color.parseColor("#006064"), Color.parseColor("#00363A"),
        Color.parseColor("#ECEFF1"), Color.parseColor("#CFD8DC"), Color.parseColor("#90A4AE"),
        Color.parseColor("#546E7A"), Color.parseColor("#263238"), Color.parseColor("#0B0C10")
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_AVATAR_BG, avatarBgColors[2])

    fun setAvatarBgColor(context : Context, color : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_AVATAR_BG, color).apply()
    }

    fun setAssetAvatar(context : Context, filename : String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_AVATAR_ASSET, filename)
            .putBoolean(KEY_CUSTOM_PHOTO, false)
            .apply()
    }

    fun isIconShadowEnabled(context : Context) : Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ICON_SHADOW, true)

    fun setIconShadowEnabled(context : Context, enabled : Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ICON_SHADOW, enabled).apply()
    }

    fun getControllerModeIndex(context : Context) : Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CTRL_MODE, 0)

    fun setControllerModeIndex(context : Context, idx : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CTRL_MODE, idx % 3).apply()
    }

    fun getLeftDeadZone(context : Context) : Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LEFT_DEADZONE, 12).coerceIn(0, 40)

    fun setLeftDeadZone(context : Context, pct : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LEFT_DEADZONE, pct.coerceIn(0, 40)).apply()
    }

    fun getRightDeadZone(context : Context) : Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_RIGHT_DEADZONE, 12).coerceIn(0, 40)

    fun setRightDeadZone(context : Context, pct : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_RIGHT_DEADZONE, pct.coerceIn(0, 40)).apply()
    }

    fun getHudPreset(context : Context) : Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_HUD_PRESET, HUD_SIMPLE).coerceIn(0, 4)

    fun setHudPreset(context : Context, preset : Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_HUD_PRESET, preset.coerceIn(0, 4)).apply()
    }

    fun getHudMetricEnabled(context : Context, key : String, defaultVal : Boolean = true) : Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HUD_PREFIX + key, defaultVal)

    fun setHudMetricEnabled(context : Context, key : String, enabled : Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HUD_PREFIX + key, enabled).apply()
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
        val defaultAvatar = listAssetAvatars(context).firstOrNull() ?: "avatar_001.webp"
        val assetName = prefs.getString(KEY_AVATAR_ASSET, defaultAvatar) ?: defaultAvatar
        val assetBmp = loadAssetAvatar(context, assetName)
        if (assetBmp != null) {
            imageView.setImageBitmap(assetBmp)
        } else {
            imageView.setImageResource(R.drawable.ic_avatar_7)
        }
    }
}
