package com.rotexdroid

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes the .rotexpack archive, including added files and staged deletions. */
object TexturePackExporter {
    fun write(
        output: OutputStream,
        replacements: Map<String, File>,
        additions: Set<String> = emptySet(),
        deletions: Set<String> = emptySet()
    ) {
        require(replacements.isNotEmpty() || deletions.isNotEmpty()) { "There are no staged asset changes to export." }
        require(additions.all { it in replacements.keys }) { "Every added asset must have an imported file." }
        require(deletions.intersect(replacements.keys).isEmpty()) { "An asset cannot be added/replaced and deleted in the same pack." }
        (replacements.keys + deletions).forEach(::validateAssetPath)

        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.txt"))
            val manifest = buildString {
                appendLine("RotexDroid asset pack")
                appendLine("Format: 3")
                appendLine("Note: paths refer to entries in assets/content/ of the source APK.")
                appendLine()
                appendLine("Replacements:")
                (replacements.keys - additions).sorted().forEach(::appendLine)
                appendLine()
                appendLine("Additions:")
                additions.sorted().forEach(::appendLine)
                appendLine()
                appendLine("Deletions:")
                deletions.sorted().forEach(::appendLine)
            }
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            replacements.toSortedMap().forEach { (assetPath, replacementFile) ->
                require(replacementFile.isFile) { "Staged asset file is missing: $assetPath" }
                val folder = if (assetPath in additions) "additions" else "replacements"
                val normalized = assetPath.removePrefix("assets/content/").replace('\\', '/')
                zip.putNextEntry(ZipEntry("$folder/$normalized"))
                replacementFile.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun validateAssetPath(path: String) {
        require(path.startsWith("assets/content/") && !path.contains('\\') &&
            path.removePrefix("assets/content/").split('/').all { it.isNotBlank() && it != "." && it != ".." }) {
            "Invalid asset path in pack: $path"
        }
    }
}
