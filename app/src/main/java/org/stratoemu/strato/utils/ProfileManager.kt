package org.stratoemu.strato.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.widget.ImageView
import com.google.android.material.card.MaterialCardView
import org.json.JSONArray
import org.json.JSONObject
import org.stratoemu.strato.R
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Gerenciador de Perfis Multi-Conta + Papéis de Parede do Skyzu Switch 2.
 * 100% compatível com todas as chamadas originais de ProfileManager no MainActivity.kt
 * e adiciona: criar/trocar/excluir contas, 12 cores de fundo, 171 avatares em assets/avatars/
 * e plano de fundo estático ou dinâmico.
 */
object ProfileManager {
    private const val PREFS = "skyzu_console_prefs"
    private const val KEY_ACCOUNTS_JSON = "profile_accounts_json"
    private const val KEY_ACTIVE_ID = "profile_active_id"
    private const val KEY_AUTO_ROTATE = "console_auto_rotate"
    private const val KEY_WALLPAPER_PRESET = "wallpaper_preset"
    private const val KEY_WALLPAPER_DYNAMIC = "wallpaper_dynamic"
    private const val KEY_WALLPAPER_CUSTOM = "wallpaper_custom_enabled"

    // Mantidos por compatibilidade caso algum código leia diretamente
    private const val KEY_NAME = "profile_name"
    private const val KEY_AVATAR_ASSET = "profile_avatar_asset"
    private const val KEY_AVATAR_BG = "profile_avatar_bg"
    private const val KEY_CUSTOM_PHOTO = "profile_custom_photo"

    data class ProfileAccount(
        val id: String,
        val name: String,
        val avatarAsset: String,
        val bgColor: Int,
        val useCustomPhoto: Boolean = false
    )

    val avatarBgColors = listOf(
        Color.parseColor("#E53935"),
        Color.parseColor("#1E88E5"),
        Color.parseColor("#43A047"),
        Color.parseColor("#FDD835"),
        Color.parseColor("#8E24AA"),
        Color.parseColor("#FB8C00"),
        Color.parseColor("#00ACC1"),
        Color.parseColor("#EC407A"),
        Color.parseColor("#5C6BC0"),
        Color.parseColor("#26A69A"),
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#1E1E24")
    )

    fun listAssetAvatars(context: Context): List<String> = try {
        context.assets.list("avatars")
            ?.filter { it.endsWith(".webp", ignoreCase = true) || it.endsWith(".png", ignoreCase = true) }
            ?.sorted()
            ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun loadAssetAvatar(context: Context, filename: String): Bitmap? = try {
        context.assets.open("avatars/$filename").use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) {
        null
    }

    private fun defaultAsset(context: Context): String =
        listAssetAvatars(context).firstOrNull() ?: "avatar_001.webp"

    fun getAccounts(context: Context): MutableList<ProfileAccount> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null)
        val list = mutableListOf<ProfileAccount>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list += ProfileAccount(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", "Jogador ${i + 1}"),
                        avatarAsset = o.optString("avatarAsset", defaultAsset(context)),
                        bgColor = o.optInt("bgColor", avatarBgColors[i % avatarBgColors.size]),
                        useCustomPhoto = o.optBoolean("useCustomPhoto", false)
                    )
                }
            } catch (_: Exception) {}
        }
        if (list.isEmpty()) {
            val legacyName = prefs.getString(KEY_NAME, "Jogador 1") ?: "Jogador 1"
            val legacyAsset = prefs.getString(KEY_AVATAR_ASSET, defaultAsset(context)) ?: defaultAsset(context)
            val legacyBg = prefs.getInt(KEY_AVATAR_BG, avatarBgColors[1])
            val legacyCustom = prefs.getBoolean(KEY_CUSTOM_PHOTO, false)
            list += ProfileAccount("default", legacyName, legacyAsset, legacyBg, legacyCustom)
            saveAccounts(context, list, "default")
        }
        return list
    }

    private fun saveAccounts(context: Context, list: List<ProfileAccount>, activeId: String) {
        val arr = JSONArray()
        list.forEach { acc ->
            arr.put(JSONObject().apply {
                put("id", acc.id)
                put("name", acc.name)
                put("avatarAsset", acc.avatarAsset)
                put("bgColor", acc.bgColor)
                put("useCustomPhoto", acc.useCustomPhoto)
            })
        }
        val active = list.firstOrNull { it.id == activeId } ?: list.first()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACCOUNTS_JSON, arr.toString())
            .putString(KEY_ACTIVE_ID, active.id)
            .putString(KEY_NAME, active.name)
            .putString(KEY_AVATAR_ASSET, active.avatarAsset)
            .putInt(KEY_AVATAR_BG, active.bgColor)
            .putBoolean(KEY_CUSTOM_PHOTO, active.useCustomPhoto)
            .apply()
    }

    fun getActiveAccount(context: Context): ProfileAccount {
        val list = getAccounts(context)
        val activeId = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_ID, list.first().id)
        return list.firstOrNull { it.id == activeId } ?: list.first()
    }

    fun setActiveAccount(context: Context, id: String) {
        val list = getAccounts(context)
        if (list.any { it.id == id }) saveAccounts(context, list, id)
    }

    fun createAccount(context: Context, name: String): ProfileAccount {
        val list = getAccounts(context)
        val avatars = listAssetAvatars(context)
        val nextAvatar = if (avatars.isNotEmpty()) avatars[list.size % avatars.size] else defaultAsset(context)
        val acc = ProfileAccount(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Jogador ${list.size + 1}" },
            avatarAsset = nextAvatar,
            bgColor = avatarBgColors[list.size % avatarBgColors.size],
            useCustomPhoto = false
        )
        list += acc
        saveAccounts(context, list, acc.id)
        return acc
    }

    fun deleteAccount(context: Context, id: String): Boolean {
        val list = getAccounts(context)
        if (list.size <= 1) return false
        val filtered = list.filterNot { it.id == id }
        if (filtered.size == list.size) return false
        File(context.filesDir, "user_avatar_$id.png").delete()
        val nextActive = filtered.first().id
        saveAccounts(context, filtered, nextActive)
        return true
    }

    private fun updateActive(context: Context, transform: (ProfileAccount) -> ProfileAccount) {
        val list = getAccounts(context)
        val activeId = getActiveAccount(context).id
        val updated = list.map { if (it.id == activeId) transform(it) else it }
        saveAccounts(context, updated, activeId)
    }

    // Métodos originais preservados 100%
    fun getUserName(context: Context): String = getActiveAccount(context).name
    fun setUserName(context: Context, name: String) = updateActive(context) { it.copy(name = name.ifBlank { "Jogador 1" }) }

    fun getAvatarBgColor(context: Context): Int = getActiveAccount(context).bgColor
    fun setAvatarBgColor(context: Context, color: Int) = updateActive(context) { it.copy(bgColor = color) }

    fun setAssetAvatar(context: Context, filename: String) = updateActive(context) {
        it.copy(avatarAsset = filename, useCustomPhoto = false)
    }

    fun isAutoRotateEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_ROTATE, false)

    fun setAutoRotateEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_ROTATE, enabled).apply()
    }

    // Plano de Fundo e Dinâmico
    fun getWallpaperPreset(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_WALLPAPER_PRESET, "none") ?: "none"

    fun setWallpaperPreset(context: Context, preset: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_WALLPAPER_PRESET, preset).apply()
    }

    fun isDynamicWallpaper(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WALLPAPER_DYNAMIC, false)

    fun setDynamicWallpaper(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WALLPAPER_DYNAMIC, enabled).apply()
    }

    fun hasCustomWallpaper(context: Context): Boolean =
        File(context.filesDir, "custom_wallpaper.jpg").exists() &&
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WALLPAPER_CUSTOM, false)

    fun saveCustomWallpaper(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input) ?: return false
                val maxDim = 1280f
                val scale = (maxDim / maxOf(bmp.width, bmp.height).coerceAtLeast(1)).coerceAtMost(1f)
                val out = if (scale < 1f) {
                    Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
                } else bmp
                FileOutputStream(File(context.filesDir, "custom_wallpaper.jpg")).use { fos ->
                    out.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                }
                if (out != bmp) out.recycle()
                bmp.recycle()
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(KEY_WALLPAPER_CUSTOM, true)
                    .putString(KEY_WALLPAPER_PRESET, "custom")
                    .apply()
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun loadCustomWallpaper(context: Context): Bitmap? {
        val f = File(context.filesDir, "custom_wallpaper.jpg")
        return if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }

    fun clearCustomWallpaper(context: Context) {
        File(context.filesDir, "custom_wallpaper.jpg").delete()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_WALLPAPER_CUSTOM, false)
            .putString(KEY_WALLPAPER_PRESET, "none")
            .apply()
    }

    fun saveCustomPhoto(context: Context, uri: Uri): Boolean {
        val active = getActiveAccount(context)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input) ?: return false
                val scaled = Bitmap.createScaledBitmap(bmp, 256, 256, true)
                val outFile = File(context.filesDir, "user_avatar_${active.id}.png")
                FileOutputStream(outFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
                if (scaled != bmp) scaled.recycle()
                bmp.recycle()
                updateActive(context) { it.copy(useCustomPhoto = true) }
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun applyAccountAvatar(context: Context, account: ProfileAccount, imageView: ImageView, cardView: MaterialCardView? = null) {
        cardView?.setCardBackgroundColor(account.bgColor)
        if (account.useCustomPhoto) {
            val file = File(context.filesDir, "user_avatar_${account.id}.png")
            val legacy = File(context.filesDir, "user_avatar.png")
            val target = if (file.exists()) file else legacy
            if (target.exists()) {
                val bmp = BitmapFactory.decodeFile(target.absolutePath)
                if (bmp != null) {
                    imageView.setImageBitmap(bmp)
                    return
                }
            }
        }
        val bmp = loadAssetAvatar(context, account.avatarAsset)
        if (bmp != null) {
            imageView.setImageBitmap(bmp)
        } else {
            imageView.setImageResource(R.drawable.ic_avatar_7)
        }
    }

    fun applyAvatar(context: Context, imageView: ImageView, cardView: MaterialCardView? = null) {
        applyAccountAvatar(context, getActiveAccount(context), imageView, cardView)
    }

    // Preferências de Controle Switch 2 (Pro 2 / Joy-Con E / Joy-Con D + Dead Zones)
    private const val KEY_CTRL_MODE = "ctrl_mode_idx"
    private const val KEY_DEADZONE_L = "ctrl_deadzone_left"
    private const val KEY_DEADZONE_R = "ctrl_deadzone_right"
    private const val KEY_DEADZONE_TRIG = "ctrl_deadzone_trigger"

    fun getControllerMode(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CTRL_MODE, 0)

    fun setControllerMode(context: Context, idx: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CTRL_MODE, idx).apply()
    }

    fun getStickDeadZoneLeft(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_L, 12)

    fun setStickDeadZoneLeft(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_L, pct.coerceIn(0, 45)).apply()
    }

    fun getStickDeadZoneRight(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_R, 12)

    fun setStickDeadZoneRight(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_R, pct.coerceIn(0, 45)).apply()
    }

    fun getTriggerDeadZone(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_TRIG, 8)

    fun setTriggerDeadZone(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_TRIG, pct.coerceIn(0, 45)).apply()
    }

    fun getFriendCode(context: Context): String {
        val acc = getActiveAccount(context)
        val hash = (acc.id.hashCode() and 0xFFFF)
        return String.format("SKZ-%04d-%04d", 2026, hash % 10000)
    }
}
