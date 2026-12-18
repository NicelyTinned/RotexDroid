package com.rotexdroid

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

object WorkspaceManager {
    fun workspace(context: Context): File = File(context.filesDir, "workspace").apply { mkdirs() }

    fun copyInstalledApks(context: Context, paths: List<String>): List<ApkPart> {
        val destination = File(workspace(context), "installed-${System.currentTimeMillis()}").apply { mkdirs() }
        val copied = mutableListOf<ApkPart>()
        paths.forEachIndexed { index, path ->
            val source = File(path)
            if (!source.isFile) return@forEachIndexed
            val targetName = source.name.ifBlank { if (index == 0) "base.apk" else "split-$index.apk" }
            val target = File(destination, targetName)
            source.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            copied += ApkPart(target, target.name, index == 0 || target.name.equals("base.apk", true))
        }
        return copied
    }

    fun copyImportedApks(context: Context, resolver: ContentResolver, uris: List<Uri>): List<ApkPart> {
        val destination = File(workspace(context), "imported-${System.currentTimeMillis()}").apply { mkdirs() }
        val imported = mutableListOf<Pair<File, String>>()
        uris.forEachIndexed { index, uri ->
            val displayName = queryDisplayName(resolver, uri) ?: "imported-${index + 1}.apk"
            if (!displayName.endsWith(".apk", ignoreCase = true)) return@forEachIndexed
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val output = File(destination, "${index}_$safeName")
            val input = resolver.openInputStream(uri) ?: return@forEachIndexed
            input.use { source ->
                output.outputStream().use { destinationStream -> source.copyTo(destinationStream) }
            }
            imported += output to displayName
        }

        val baseIndex = imported.indexOfFirst { it.second.equals("base.apk", ignoreCase = true) }
        return imported.mapIndexed { index, (file, originalName) ->
            ApkPart(file, originalName, index == baseIndex || (baseIndex == -1 && index == 0))
        }
    }

    fun copyImportedAssets(context: Context, resolver: ContentResolver, uris: List<Uri>): List<Pair<String, File>> {
        val directory = File(workspace(context), "asset-imports-${System.currentTimeMillis()}").apply { mkdirs() }
        return uris.mapIndexedNotNull { index, uri ->
            val displayName = queryDisplayName(resolver, uri) ?: return@mapIndexedNotNull null
            val safeName = displayName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
            require(safeName.isNotBlank() && safeName != "." && safeName != "..") { "One selected asset has an invalid filename." }
            val target = File(directory, "${index}_$safeName")
            val input = resolver.openInputStream(uri) ?: return@mapIndexedNotNull null
            input.use { source -> target.outputStream().use { destination -> source.copyTo(destination) } }
            safeName to target
        }
    }

    fun copyReplacement(context: Context, resolver: ContentResolver, uri: Uri): File {
        val directory = File(workspace(context), "replacements-${System.currentTimeMillis()}").apply { mkdirs() }
        val originalName = queryDisplayName(resolver, uri) ?: "replacement.bin"
        val extension = originalName.substringAfterLast('.', "bin")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .take(12)
            .ifBlank { "bin" }
        val output = File(directory, "replacement-${System.currentTimeMillis()}.$extension")
        val input = resolver.openInputStream(uri) ?: error("Could not open the selected replacement file.")
        input.use { source ->
            output.outputStream().use { destinationStream -> source.copyTo(destinationStream) }
        }
        return output
    }

    fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
