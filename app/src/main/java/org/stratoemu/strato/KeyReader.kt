/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import java.io.File

object KeyReader {
    private val Tag = KeyReader::class.java.simpleName

    enum class ImportResult {
        Success,
        InvalidInputPath,
        InvalidKeys,
        DeletePreviousFailed,
        MoveFailed,
    }

    enum class KeyType(val keyName : String, val fileName : String) {
        Title("title_keys", "title.keys"), Prod("prod_keys", "prod.keys");

        companion object {
            fun parse(keyName : String) = values().first { it.keyName == keyName }
            fun parse(documentFile : DocumentFile) = values().first { it.fileName == documentFile.name }
            fun parseOrNull(documentFile : DocumentFile) = documentFile.name?.lowercase()?.let { n -> values().find { it.fileName == n } }
        }
    }

    fun importFromLocation(context : Context, searchLocation : Uri) = importFromDirectory(context, DocumentFile.fromTreeUri(context, searchLocation)!!)

    private fun importFromDirectory(context : Context, directory : DocumentFile) {
        directory.listFiles().forEach { file ->
            if (file.isDirectory) {
                importFromDirectory(context, file)
            } else {
                KeyType.parseOrNull(file)?.let { try { import(context, file.uri, it) } catch (e : Exception) { Log.w(Tag, "Skipping key ${file.name}: ${e.message}") } }
            }
        }
    }

    /**
     * Reads keys file, trims and writes to internal app data storage, it makes sure file is properly formatted
     */
    fun import(context : Context, uri : Uri, keyType : KeyType) : ImportResult {
        Log.i(Tag, "Parsing ${keyType.name} $uri")

        if (!DocumentFile.isDocumentUri(context, uri))
            return ImportResult.InvalidInputPath

        val outputDirectory = File("${context.filesDir.canonicalFile}/keys/")
        if (!outputDirectory.exists())
            outputDirectory.mkdirs()

        val outputFile = File(outputDirectory, keyType.fileName)
        val tmpOutputFile = File("${outputFile}.tmp")
        var valid = false

        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            tmpOutputFile.bufferedWriter().use { writer ->
                valid = inputStream.bufferedReader().useLines { writeKeys(it, keyType, writer) > 0 }
            }
        }

        val cleanup = {
            try {
                tmpOutputFile.delete()
            } catch (_ : Exception) {
            }
        }

        if (!valid) {
            cleanup()
            return ImportResult.InvalidKeys
        }

        if (outputFile.exists() && !outputFile.delete()) {
            cleanup()
            return ImportResult.DeletePreviousFailed
        }

        if (!tmpOutputFile.renameTo(outputFile)) {
            cleanup()
            return ImportResult.MoveFailed
        }

        return ImportResult.Success
    }

    /**
     * Writes the keys of a keys file as "name=value" lines. What isn't a key (comments, empty lines, text that isn't a key) is left out instead of making the whole file invalid, since the files that the tools make aren't always clean (a byte order mark at the start, "#" comments, a note after the key...)
     *
     * @return How many keys were written, none means that the file isn't a keys file
     */
    internal fun writeKeys(lines : Sequence<String>, keyType : KeyType, writer : Appendable) : Int {
        var written = 0
        for ((index, rawLine) in lines.withIndex()) {
            val line = (if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine).trim()
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#"))
                continue

            val separator = line.indexOf('=')
            if (separator <= 0)
                continue

            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).substringBefore(';').substringBefore('#').trim().lowercase()
            val valid = when (keyType) {
                KeyType.Title -> key.length == 32 && isHexString(key) && value.length == 32 && isHexString(value)
                KeyType.Prod -> key.contains("_") && value.isNotEmpty() && isHexString(value)
            }
            if (!valid)
                continue

            writer.append("$key=$value\n")
            written++
        }

        return written
    }

    private fun isHexString(str : String) : Boolean {
        for (c in str)
            if (!(c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F')) return false
        return true
    }
}
