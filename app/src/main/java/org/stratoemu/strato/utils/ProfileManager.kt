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
 * 100% compatível com todas as chamadas originais de ProfileManager no MainActivity.kt.
 * Inclui paleta completa de 96 cores Switch 2 e opção de sombra do avatar.
 */
object ProfileManager {
    private const val PREFS = "skyzu_console_prefs"
    private const val KEY_ACCOUNTS_JSON = "profile_accounts_json"
    private const val KEY_ACTIVE_ID = "profile_active_id"
    private const val KEY_AUTO_ROTATE = "console_auto_rotate"
    private const val KEY_WALLPAPER_PRESET = "wallpaper_preset"
    private const val KEY_WALLPAPER_DYNAMIC = "wallpaper_dynamic"
    private const val KEY_WALLPAPER_CUSTOM = "wallpaper_custom_enabled"
    private const val KEY_AVATAR_SHADOW = "profile_avatar_shadow"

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

    /** Paleta completa Nintendo Switch 2 / Web (16 grupos x 6 tons = 96 cores exatas). */
    val avatarBgColors = listOf(
        // 1. Coral / Switch Red (6)
        Color.parseColor("#FFCDD2"), Color.parseColor("#FF6E77"), Color.parseColor("#FF3B47"),
        Color.parseColor("#E60012"), Color.parseColor("#A80010"), Color.parseColor("#5C000A"),
        // 2. Vermilion / Tangerine (6)
        Color.parseColor("#FFCCBC"), Color.parseColor("#FF8A65"), Color.parseColor("#FF5722"),
        Color.parseColor("#E64A19"), Color.parseColor("#B7330E"), Color.parseColor("#631904"),
        // 3. Vivid Orange / Apricot (6)
        Color.parseColor("#FFE0B2"), Color.parseColor("#FFB74D"), Color.parseColor("#FF9800"),
        Color.parseColor("#EF6C00"), Color.parseColor("#B54D00"), Color.parseColor("#612700"),
        // 4. Amber / Gold (6)
        Color.parseColor("#FFF3C4"), Color.parseColor("#FFD54F"), Color.parseColor("#FFC107"),
        Color.parseColor("#FFA000"), Color.parseColor("#C27500"), Color.parseColor("#6B3E00"),
        // 5. Sun Yellow (6)
        Color.parseColor("#FFF9C4"), Color.parseColor("#FFF176"), Color.parseColor("#FFEB3B"),
        Color.parseColor("#FDD835"), Color.parseColor("#C9A800"), Color.parseColor("#695600"),
        // 6. Lime / Neon Green (6)
        Color.parseColor("#F0F4C3"), Color.parseColor("#DCE775"), Color.parseColor("#C0CA33"),
        Color.parseColor("#9E9D24"), Color.parseColor("#6B6B0D"), Color.parseColor("#3B3B00"),
        // 7. Leaf / Mint Green (6)
        Color.parseColor("#C8E6C9"), Color.parseColor("#81C784"), Color.parseColor("#4CAF50"),
        Color.parseColor("#2E7D32"), Color.parseColor("#1B5E20"), Color.parseColor("#08300C"),
        // 8. Teal / Emerald (6)
        Color.parseColor("#B2DFDB"), Color.parseColor("#4DB6AC"), Color.parseColor("#009688"),
        Color.parseColor("#00796B"), Color.parseColor("#004D40"), Color.parseColor("#002922"),
        // 9. Cyan / Joy-Con Aqua (6)
        Color.parseColor("#B2EBF2"), Color.parseColor("#4DD0E1"), Color.parseColor("#00C8FF"),
        Color.parseColor("#0097A7"), Color.parseColor("#006064"), Color.parseColor("#003033"),
        // 10. Sky & Electric Blue (6)
        Color.parseColor("#90CAF9"), Color.parseColor("#42A5F5"), Color.parseColor("#1E88E5"),
        Color.parseColor("#0055FF"), Color.parseColor("#0033B3"), Color.parseColor("#00145C"),
        // 11. Indigo & Royal Blue (6)
        Color.parseColor("#9FA8DA"), Color.parseColor("#7986CB"), Color.parseColor("#5C6BC0"),
        Color.parseColor("#3F51B5"), Color.parseColor("#283593"), Color.parseColor("#121858"),
        // 12. Violet & Grape (6)
        Color.parseColor("#CE93D8"), Color.parseColor("#9575CD"), Color.parseColor("#7E57C2"),
        Color.parseColor("#5E35B1"), Color.parseColor("#3D1E82"), Color.parseColor("#1B0B47"),
        // 13. Orchid & Magenta (6)
        Color.parseColor("#E1BEE7"), Color.parseColor("#BA68C8"), Color.parseColor("#AB47BC"),
        Color.parseColor("#8E24AA"), Color.parseColor("#6A1B9A"), Color.parseColor("#38006B"),
        // 14. Rose & Berry Pink (6)
        Color.parseColor("#F8BBD0"), Color.parseColor("#F06292"), Color.parseColor("#EC407A"),
        Color.parseColor("#D81B60"), Color.parseColor("#9E0E45"), Color.parseColor("#52001F"),
        // 15. Slate / Steel Blue (6)
        Color.parseColor("#CBD5E1"), Color.parseColor("#94A3B8"), Color.parseColor("#64748B"),
        Color.parseColor("#475569"), Color.parseColor("#334155"), Color.parseColor("#0F172A"),
        // 16. Pure White to Obsidian (6)
        Color.parseColor("#FFFFFF"), Color.parseColor("#D4D4D8"), Color.parseColor("#A1A1AA"),
        Color.parseColor("#52525B"), Color.parseColor("#27272A"), Color.parseColor("#09090B")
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

    /**
     * Renderiza uma sombra projetada real sob a silhueta (canal alfa) do personagem,
     * idêntica ao CSS `.avatar-shadow img { filter: drop-shadow(2px 4px 3px rgba(0,0,0,0.45)); }`.
     * Também funciona perfeitamente mesmo sobre temas escuros/OLED e fundos coloridos!
     */
    fun renderAvatarWithShadow(source: Bitmap, enabled: Boolean): Bitmap {
        if (!enabled) return source
        return try {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            val alphaBmp = source.extractAlpha()
            val blurRadius = (minOf(w, h) * 0.045f).coerceAtLeast(3f)
            val dx = w * 0.032f
            val dy = h * 0.052f
            val shadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(145, 0, 0, 0)
                maskFilter = android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawBitmap(alphaBmp, dx, dy, shadowPaint)
            alphaBmp.recycle()
            canvas.drawBitmap(source, 0f, 0f, null)
            out
        } catch (_: Exception) {
            source
        }
    }

    fun getAvatarBitmap(
        context: Context,
        account: ProfileAccount = getActiveAccount(context),
        withShadow: Boolean = false
    ): Bitmap? {
        val raw = if (account.useCustomPhoto) {
            val file = File(context.filesDir, "user_avatar_${account.id}.png")
            val legacy = File(context.filesDir, "user_avatar.png")
            val target = if (file.exists()) file else legacy
            if (target.exists()) BitmapFactory.decodeFile(target.absolutePath) else null
        } else {
            null
        } ?: loadAssetAvatar(context, account.avatarAsset)
        return if (raw != null && withShadow) renderAvatarWithShadow(raw, true) else raw
    }

    fun isAvatarShadowEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AVATAR_SHADOW, true)

    fun setAvatarShadowEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AVATAR_SHADOW, enabled)
            .apply()
    }

    fun applyAvatarShadow(context: Context, cardView: MaterialCardView?, enabled: Boolean = isAvatarShadowEnabled(context)) {
        if (cardView == null) return
        val density = context.resources.displayMetrics.density
        cardView.cardElevation = if (enabled) 7f * density else 0f
        cardView.translationZ = if (enabled) 2f * density else 0f
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            cardView.outlineAmbientShadowColor = if (enabled) Color.argb(165, 0, 0, 0) else Color.TRANSPARENT
            cardView.outlineSpotShadowColor = if (enabled) Color.argb(200, 0, 0, 0) else Color.TRANSPARENT
        }
    }

    fun applyAvatarBitmap(context: Context, source: Bitmap?, imageView: ImageView, enabled: Boolean = isAvatarShadowEnabled(context)) {
        if (source == null) {
            imageView.setImageResource(R.drawable.ic_avatar_7)
            return
        }
        imageView.setImageBitmap(renderAvatarWithShadow(source, enabled))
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
                        bgColor = o.optInt("bgColor", Color.parseColor("#E60012")),
                        useCustomPhoto = o.optBoolean("useCustomPhoto", false)
                    )
                }
            } catch (_: Exception) {}
        }
        if (list.isEmpty()) {
            val legacyName = prefs.getString(KEY_NAME, "Jogador 1") ?: "Jogador 1"
            val legacyAsset = prefs.getString(KEY_AVATAR_ASSET, defaultAsset(context)) ?: defaultAsset(context)
            val legacyBg = prefs.getInt(KEY_AVATAR_BG, Color.parseColor("#E60012"))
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
        val defaultPalette = listOf(
            Color.parseColor("#E60012"),
            Color.parseColor("#0A66E0"),
            Color.parseColor("#00A651"),
            Color.parseColor("#FF9800"),
            Color.parseColor("#7E3AF2"),
            Color.parseColor("#FF3B4E")
        )
        val acc = ProfileAccount(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Jogador ${list.size + 1}" },
            avatarAsset = nextAvatar,
            bgColor = defaultPalette[list.size % defaultPalette.size],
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

    fun applyAccountAvatar(
        context: Context,
        account: ProfileAccount,
        imageView: ImageView,
        cardView: MaterialCardView? = null,
        shadowOverride: Boolean? = null
    ) {
        val shadowOn = shadowOverride ?: isAvatarShadowEnabled(context)
        cardView?.setCardBackgroundColor(account.bgColor)
        applyAvatarShadow(context, cardView, shadowOn)
        val bmp = getAvatarBitmap(context, account, withShadow = false)
        if (bmp != null) {
            imageView.setImageBitmap(renderAvatarWithShadow(bmp, shadowOn))
        } else {
            imageView.setImageResource(R.drawable.ic_avatar_7)
        }
    }

    fun applyAvatar(context: Context, imageView: ImageView, cardView: MaterialCardView? = null) {
        applyAccountAvatar(context, getActiveAccount(context), imageView, cardView)
    }

    // Preferências de Controle Switch 2 (Pro 2 / Joy-Con E / Joy-Con D + Dead Zones + Vibração HD)
    private const val KEY_CTRL_MODE = "ctrl_mode_idx"
    private const val KEY_DEADZONE_L = "ctrl_deadzone_left"
    private const val KEY_DEADZONE_R = "ctrl_deadzone_right"
    private const val KEY_DEADZONE_TRIG = "ctrl_deadzone_trigger"
    private const val KEY_HD_RUMBLE = "ctrl_hd_rumble"
    private const val KEY_FACE_LAYOUT = "ctrl_face_layout"
    private const val KEY_AUTO_MAP = "ctrl_auto_map"

    fun getControllerMode(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CTRL_MODE, 0)

    fun setControllerMode(context: Context, idx: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CTRL_MODE, idx).apply()
    }

    fun getStickDeadZoneLeft(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_L, 10)

    fun setStickDeadZoneLeft(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_L, pct.coerceIn(0, 45)).apply()
    }

    fun getStickDeadZoneRight(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_R, 10)

    fun setStickDeadZoneRight(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_R, pct.coerceIn(0, 45)).apply()
    }

    fun getTriggerDeadZone(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_DEADZONE_TRIG, 10)

    fun setTriggerDeadZone(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DEADZONE_TRIG, pct.coerceIn(0, 45)).apply()
    }

    fun isHdRumbleEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HD_RUMBLE, true)

    fun setHdRumbleEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HD_RUMBLE, enabled).apply()
    }

    fun getControllerFaceLayout(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_FACE_LAYOUT, 1)

    fun setControllerFaceLayout(context: Context, idx: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_FACE_LAYOUT, idx.coerceIn(0, 1)).apply()
    }

    fun isAutoMapControllersEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_MAP, true)

    fun setAutoMapControllersEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_MAP, enabled).apply()
    }

    fun getFriendCode(context: Context): String {
        val acc = getActiveAccount(context)
        val hash = (acc.id.hashCode() and 0xFFFF)
        return String.format("SKZ-%04d-%04d", 2026, hash % 10000)
    }
}
