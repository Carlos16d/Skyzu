/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.stratoemu.strato.getPublicFilesDir
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Utilities to install and manage updates/DLCs/Mods for a specific title.
 *
 * - Updates and DLC: installed by the native code into <publicAppFilesPath>/switch/nand/user/Contents/installed/<title id>/
 * - Mods:            extracted to <publicAppFilesPath>/mods/<titleId>/romfs/
 */
object ContentInstaller {
    /**
     * The outcome of installing an NSP that has updates and/or DLC
     */
    data class InstallResult(val success : Boolean, val updates : Int, val dlc : Int, val versionName : String, val error : String)

    private fun modsDir(context : Context, titleId : String) =
        File(context.getPublicFilesDir(), "mods/$titleId")

    private fun modsRomfsDir(context : Context, titleId : String) =
        File(modsDir(context, titleId), "romfs")

    private fun queryDisplayName(context : Context, uri : Uri) : String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx < 0 || !c.moveToFirst()) null else c.getString(idx)
        }

    // --- JNI ---

    /**
     * @return "O:<updates>:<dlc>:<update version name>" if the installation worked or "E:<error message>" if it didn't
     */
    @JvmStatic
    private external fun nativeInstallNsp(nspFd : Int, publicAppFilesPath : String, privateAppFilesPath : String, expectedBaseTitleId : Long) : String

    /**
     * @param kind 0 to count the installed update (0 or 1), 1 to count the installed DLC
     */
    @JvmStatic
    private external fun nativeCountInstalled(publicAppFilesPath : String, baseTitleId : Long, kind : Int) : Int

    @JvmStatic
    private external fun nativeDeleteInstalled(publicAppFilesPath : String, baseTitleId : Long) : Int

    @JvmStatic
    private external fun nativeGetInstalledVersion(publicAppFilesPath : String, privateAppFilesPath : String, baseTitleId : Long) : String

    /**
     * @return One line per installed update or DLC (including the ones that are turned off): "<title id in hex>;<0 = update, 1 = DLC>;<version>;<1 = on, 0 = off>;<size in MiB>;<name>"
     */
    @JvmStatic
    private external fun nativeListInstalled(publicAppFilesPath : String, privateAppFilesPath : String, baseTitleId : Long) : String

    @JvmStatic
    private external fun nativeSetInstalledEnabled(publicAppFilesPath : String, contentTitleId : Long, enabled : Boolean) : Boolean

    @JvmStatic
    private external fun nativeRemoveInstalled(publicAppFilesPath : String, contentTitleId : Long) : Boolean

    /**
     * An update or DLC that is installed for a game
     */
    data class InstalledItem(val contentTitleId : Long, val isUpdate : Boolean, val version : Long, val enabled : Boolean, val sizeMb : Long, val name : String)

    // --- Updates / DLC ---

    /**
     * Lists every update and DLC installed for the given game, the ones that are turned off are included
     */
    fun listInstalled(context : Context, titleId : String) : List<InstalledItem> {
        val baseId = titleId.toULongOrNull(16)?.toLong() ?: return emptyList()
        return try {
            val publicPath = context.getPublicFilesDir().canonicalPath + "/"
            val privatePath = context.filesDir.canonicalPath + "/"
            nativeListInstalled(publicPath, privatePath, baseId).lines().mapNotNull { line ->
                val parts = line.split(";", limit = 6)
                if (parts.size < 6) return@mapNotNull null
                InstalledItem(
                    parts[0].toULongOrNull(16)?.toLong() ?: return@mapNotNull null,
                    parts[1] == "0",
                    parts[2].toLongOrNull() ?: 0L,
                    parts[3] == "1",
                    parts[4].toLongOrNull() ?: 0L,
                    parts[5]
                )
            }
        } catch (e : Exception) {
            emptyList()
        }
    }

    fun setInstalledEnabled(context : Context, contentTitleId : Long, enabled : Boolean) {
        try {
            nativeSetInstalledEnabled(context.getPublicFilesDir().canonicalPath + "/", contentTitleId, enabled)
        } catch (e : Exception) {
        }
    }

    fun removeInstalled(context : Context, contentTitleId : Long) {
        try {
            nativeRemoveInstalled(context.getPublicFilesDir().canonicalPath + "/", contentTitleId)
        } catch (e : Exception) {
        }
    }


    /**
     * Opens the picked NSP and passes its fd to the native installer, which installs every update and DLC that it contains.
     * This can take a long time for big files, so it must not be called from the main thread.
     */
    fun installUpdate(context : Context, titleId : String, uri : Uri) : InstallResult {
        return try {
            val baseId = titleId.toULongOrNull(16)?.toLong() ?: 0L
            val reply = context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val publicPath = context.getPublicFilesDir().canonicalPath + "/"
                val privatePath = context.filesDir.canonicalPath + "/"
                nativeInstallNsp(pfd.detachFd(), publicPath, privatePath, baseId)
            } ?: return InstallResult(false, 0, 0, "", "Couldn't open the file")

            if (reply.startsWith("O:")) {
                val parts = reply.split(":", limit = 4)
                InstallResult(true, parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2)?.toIntOrNull() ?: 0, parts.getOrNull(3) ?: "", "")
            } else {
                InstallResult(false, 0, 0, "", reply.removePrefix("E:"))
            }
        } catch (e : Exception) {
            InstallResult(false, 0, 0, "", e.message ?: "Unknown error")
        }
    }

    /**
     * Counts the updates (0 or 1) and DLC that are installed for the given base title
     */
    fun countUpdates(context : Context, titleId : String) : Int {
        val baseId = titleId.toULongOrNull(16)?.toLong() ?: return 0
        val publicPath = context.getPublicFilesDir().canonicalPath + "/"
        return try {
            nativeCountInstalled(publicPath, baseId, 0) + nativeCountInstalled(publicPath, baseId, 1)
        } catch (e : Exception) {
            0
        }
    }

    fun deleteUpdates(context : Context, titleId : String) {
        val baseId = titleId.toULongOrNull(16)?.toLong() ?: return
        val publicPath = context.getPublicFilesDir().canonicalPath + "/"
        try {
            nativeDeleteInstalled(publicPath, baseId)
        } catch (e : Exception) {
        }
    }

    // --- Mods ---

    /**
     * A mod that is installed for a game, every mod is a folder in mods/<titleId>/ and it is turned off by a ".disabled" file in its folder
     */
    data class ModItem(val name : String, val enabled : Boolean, val files : Int)

    private val modContentFolder = Regex("(^|/)(romfs|exefs|cheats)/", RegexOption.IGNORE_CASE)

    private fun sanitizeModName(name : String) : String =
        name.replace(Regex("[^A-Za-z0-9 ._()\\[\\]-]"), "_").trim().trim('.').ifEmpty { "Mod" }

    /**
     * Before there were multiple mods, a single mod was kept in mods/<titleId>/romfs, it becomes a regular mod called "Legacy"
     */
    private fun migrateLegacyMod(context : Context, titleId : String) {
        val legacyRomfs = modsRomfsDir(context, titleId)
        if (!legacyRomfs.isDirectory)
            return
        val legacy = File(modsDir(context, titleId), "Legacy")
        if (legacy.exists())
            return
        legacy.mkdirs()
        legacyRomfs.renameTo(File(legacy, "romfs"))
    }

    /**
     * Installs the mod in a zip, the name of the zip is the name of the mod. Installing a mod with a name that is already installed replaces it.
     * The files in the folders called romfs, exefs and cheats of the zip are kept in the same folders, a zip without them is treated as a romfs.
     */
    fun installMod(context : Context, titleId : String, uri : Uri) : Boolean {
        var modDir : File? = null
        return try {
            migrateLegacyMod(context, titleId)

            val displayName = queryDisplayName(context, uri) ?: "Mod"
            val dir = File(modsDir(context, titleId), sanitizeModName(displayName.substringBeforeLast('.', displayName)))
            modDir = dir
            dir.deleteRecursively()
            if (!File(dir, "romfs").mkdirs()) return false
            val rootPath = dir.canonicalPath + "/"

            var extracted = 0
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val raw = entry.name.replace('\\', '/')
                        val match = modContentFolder.find(raw)
                        val folder = match?.groupValues?.get(2)?.lowercase() ?: "romfs"
                        val relative = if (match != null) raw.substring(match.range.last + 1) else raw

                        if (relative.isNotEmpty() && !relative.endsWith("/")) {
                            val outFile = File(File(dir, folder), relative)
                            if (outFile.canonicalPath.startsWith(rootPath)) { // Never write outside of the mod folder
                                outFile.parentFile?.mkdirs()
                                outFile.outputStream().use { output -> zip.copyTo(output) }
                                extracted++
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: return false

            if (extracted == 0)
                dir.deleteRecursively()
            extracted > 0
        } catch (e : Exception) {
            modDir?.deleteRecursively()
            false
        }
    }

    fun listMods(context : Context, titleId : String) : List<ModItem> {
        migrateLegacyMod(context, titleId)
        return modsDir(context, titleId).listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name.lowercase() }
            ?.map { dir -> ModItem(dir.name, !File(dir, ".disabled").exists(), dir.walkTopDown().count { it.isFile && it.name != ".disabled" }) }
            ?: emptyList()
    }

    fun setModEnabled(context : Context, titleId : String, name : String, enabled : Boolean) {
        val marker = File(File(modsDir(context, titleId), name), ".disabled")
        if (enabled) marker.delete() else marker.createNewFile()
    }

    fun removeMod(context : Context, titleId : String, name : String) {
        File(modsDir(context, titleId), name).deleteRecursively()
    }

    fun countMods(context : Context, titleId : String) : Int = listMods(context, titleId).size

    fun deleteMods(context : Context, titleId : String) {
        modsDir(context, titleId).deleteRecursively()
    }

    // --- Version ---

    fun getInstalledVersion(context : Context, titleId : String) : String {
        return try {
            val publicPath = context.getPublicFilesDir().canonicalPath + "/"
            val privatePath = context.filesDir.canonicalPath + "/"
            val baseId = titleId.toULongOrNull(16)?.toLong() ?: return ""
            val v = nativeGetInstalledVersion(publicPath, privatePath, baseId)
            v ?: ""
        } catch (e : Exception) {
            ""
        }
    }
}
