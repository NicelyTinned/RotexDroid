package com.rotexdroid

import java.io.File
import java.util.zip.ZipFile

/** Safely imports both legacy Format 2 and current Format 3 .rotexpack archives. */
object TexturePackImporter {
    private const val MAX_MANIFEST_BYTES = 1024L * 1024L
    private const val MAX_ENTRY_BYTES = 128L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 512L * 1024L * 1024L

    data class Result(
        val files: Map<String, File>,
        val additions: Set<String>,
        val deletions: Set<String>
    )

    fun read(pack: File, destination: File): Result {
        require(pack.isFile) { "The selected asset pack could not be read." }
        require(destination.mkdirs() || destination.isDirectory) { "Could not create the asset-pack import folder." }
        return ZipFile(pack).use { zip ->
            val manifestEntry = zip.getEntry("manifest.txt") ?: error("This is not a RotexDroid pack: manifest.txt is missing.")
            require(!manifestEntry.isDirectory && manifestEntry.size in 0..MAX_MANIFEST_BYTES) {
                "The asset-pack manifest is too large or invalid."
            }
            val manifest = zip.getInputStream(manifestEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val parsed = parseManifest(manifest)
            val allFiles = parsed.replacements + parsed.additions
            var totalCopied = 0L
            val copied = linkedMapOf<String, File>()

            allFiles.sorted().forEach { assetPath ->
                validateAssetPath(assetPath)
                val relative = assetPath.removePrefix("assets/content/")
                val section = if (assetPath in parsed.additions) "additions" else "replacements"
                val entryName = "$section/$relative"
                val entry = zip.getEntry(entryName)
                    ?: (if (parsed.legacy) zip.getEntry("replacements/$relative") else null)
                    ?: error("The pack is incomplete: $entryName is missing.")
                require(!entry.isDirectory && entry.size in 0..MAX_ENTRY_BYTES) {
                    "The asset '$assetPath' is too large or invalid."
                }
                val target = File(destination, relative).canonicalFile
                require(target.toPath().startsWith(destination.canonicalFile.toPath())) { "Unsafe file path in asset pack." }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copiedForEntry = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            copiedForEntry += count
                            totalCopied += count
                            require(copiedForEntry <= MAX_ENTRY_BYTES && totalCopied <= MAX_TOTAL_BYTES) {
                                "The asset pack exceeds the supported import size."
                            }
                            output.write(buffer, 0, count)
                        }
                        require(entry.size < 0 || copiedForEntry == entry.size) {
                            "The asset '$assetPath' is incomplete or corrupted."
                        }
                    }
                }
                copied[assetPath] = target
            }
            Result(copied, parsed.additions, parsed.deletions)
        }
    }

    private data class ParsedManifest(
        val replacements: Set<String>,
        val additions: Set<String>,
        val deletions: Set<String>,
        val legacy: Boolean
    )

    private fun parseManifest(text: String): ParsedManifest {
        val lines = text.lines().map { it.trim() }
        require(lines.firstOrNull() == "RotexDroid asset pack") { "Unrecognized asset-pack manifest." }
        val format = lines.firstOrNull { it.startsWith("Format:") }
            ?.substringAfter(':')?.trim()?.toIntOrNull()
            ?: error("The asset-pack manifest has no valid format version.")
        require(format in 2..3) { "This asset pack uses unsupported format version $format." }
        if (format == 2) {
            val legacyPaths = lines.dropWhile { it != "Format: 2" }.drop(1)
                .filter { it.startsWith("assets/content/") }.toSet()
            require(legacyPaths.isNotEmpty()) { "The legacy asset pack contains no asset paths." }
            legacyPaths.forEach(::validateAssetPath)
            return ParsedManifest(legacyPaths, emptySet(), emptySet(), true)
        }

        var section = ""
        val replacements = linkedSetOf<String>()
        val additions = linkedSetOf<String>()
        val deletions = linkedSetOf<String>()
        lines.forEach { line ->
            when (line) {
                "Replacements:" -> section = "replace"
                "Additions:" -> section = "add"
                "Deletions:" -> section = "delete"
                "" -> Unit
                else -> if (line.startsWith("assets/content/")) {
                    validateAssetPath(line)
                    when (section) {
                        "replace" -> replacements += line
                        "add" -> additions += line
                        "delete" -> deletions += line
                    }
                }
            }
        }
        require(replacements.intersect(additions).isEmpty()) { "The pack lists an asset as both a replacement and an addition." }
        require((replacements + additions).intersect(deletions).isEmpty()) { "The pack lists an asset as both changed and deleted." }
        require(replacements.isNotEmpty() || additions.isNotEmpty() || deletions.isNotEmpty()) {
            "The asset pack contains no changes."
        }
        return ParsedManifest(replacements, additions, deletions, false)
    }

    private fun validateAssetPath(path: String) {
        require(path.startsWith("assets/content/") && !path.contains('\\') &&
            path.removePrefix("assets/content/").split('/').all { it.isNotBlank() && it != "." && it != ".." }) {
            "Invalid asset path in pack: $path"
        }
    }
}
