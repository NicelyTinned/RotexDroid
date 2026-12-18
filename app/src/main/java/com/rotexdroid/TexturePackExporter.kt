package com.rotexdroid

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object TexturePackExporter {
    fun write(output: OutputStream, replacements: Map<String, File>) {
        require(replacements.isNotEmpty()) { "There are no texture replacements to export." }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.txt"))
            val manifest = buildString {
                appendLine("RotexDroid texture pack")
                appendLine("Format: 1")
                appendLine("Note: paths refer to entries in assets/content/ of the source APK.")
                appendLine()
                replacements.keys.sorted().forEach(::appendLine)
            }
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            replacements.toSortedMap().forEach { (assetPath, replacementFile) ->
                require(replacementFile.isFile) { "Replacement file is missing: $assetPath" }
                val normalized = assetPath.removePrefix("assets/content/").replace('\\', '/')
                zip.putNextEntry(ZipEntry("replacements/$normalized"))
                replacementFile.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
