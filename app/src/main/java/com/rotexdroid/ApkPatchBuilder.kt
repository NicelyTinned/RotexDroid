package com.rotexdroid

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Applies only staged assets under assets/content/, leaving executable APK code untouched. */
object ApkPatchBuilder {
    data class Result(val patchedApkCount: Int, val patchedAssetCount: Int, val isSplitPackage: Boolean)

    fun build(
        parts: List<ApkPart>,
        replacements: Map<String, File>,
        output: File,
        signing: ApkSigningCredentials,
        deletions: Set<String> = emptySet()
    ): Result {
        require(parts.isNotEmpty()) { "Import the Roblox base APK and any required split APKs first." }
        require(replacements.isNotEmpty() || deletions.isNotEmpty()) { "Stage at least one asset change before building." }
        require(parts.count { it.isBase } == 1 || parts.size == 1) { "Select exactly one base APK along with its splits." }
        (replacements.keys + deletions).forEach(::validateAssetPath)
        require(replacements.keys.intersect(deletions).isEmpty()) { "An asset cannot be changed and deleted in the same build." }
        replacements.forEach { (path, file) -> require(file.isFile) { "Staged asset file is missing: $path" } }

        val matches = replacements.keys.associateWith { target ->
            parts.filter { part -> ZipFile(part.file).use { it.getEntry(target) != null } }
        }
        val deletionMatches = deletions.associateWith { target ->
            parts.filter { part -> ZipFile(part.file).use { it.getEntry(target) != null } }
        }
        val missingDeletions = deletionMatches.filterValues { it.isEmpty() }.keys
        require(missingDeletions.isEmpty()) {
            "These assets marked for deletion were not found in the imported APK set: ${missingDeletions.joinToString()}"
        }
        val duplicatedDeletions = deletionMatches.filterValues { it.size > 1 }.keys
        require(duplicatedDeletions.isEmpty()) {
            "These assets occur in more than one APK split and cannot be deleted unambiguously: ${duplicatedDeletions.joinToString()}"
        }
        val duplicated = matches.filterValues { it.size > 1 }.keys
        require(duplicated.isEmpty()) {
            "These staged assets occur in more than one APK split, so the target is ambiguous: ${duplicated.joinToString()}"
        }
        val basePart = parts.singleOrNull { it.isBase } ?: parts.single()
        // A path absent from all imported splits is a new asset and is inserted into base.apk.
        val additions = matches.filterValues { it.isEmpty() }.keys

        val workDir = File(output.parentFile ?: output.absoluteFile.parentFile, "rotex-patch-${System.nanoTime()}")
        require(workDir.mkdirs()) { "Could not create the temporary patch workspace." }
        try {
            val patchedFiles = mutableListOf<Pair<String, File>>()
            val usedNames = mutableSetOf<String>()
            parts.forEachIndexed { index, part ->
                val partReplacements = replacements.filterKeys { path -> matches[path]?.singleOrNull() == part }
                val partAdditions = if (part == basePart) additions.associateWith { replacements.getValue(it) } else emptyMap()
                val partDeletions = deletions.filter { path -> deletionMatches[path]?.singleOrNull() == part }.toSet()
                val unsigned = File(workDir, "part-$index-unsigned.apk")
                val signed = File(workDir, "part-$index-signed.apk")
                rewriteApk(part.file, unsigned, partReplacements, partDeletions, partAdditions)
                ApkV2Signer.sign(unsigned, signed, signing.privateKey, signing.certificate)
                var outputName = safeApkName(part.displayName, part.isBase, index)
                if (!usedNames.add(outputName.lowercase(Locale.ROOT))) {
                    outputName = "split-$index-$outputName"
                    require(usedNames.add(outputName.lowercase(Locale.ROOT))) { "The imported APK files have duplicate names." }
                }
                patchedFiles += outputName to signed
            }

            output.parentFile?.mkdirs()
            if (patchedFiles.size == 1) {
                patchedFiles.single().second.copyTo(output, overwrite = true)
            } else {
                ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { archive ->
                    archive.putNextEntry(ZipEntry("INSTALL.txt"))
                    archive.write(
                        ("RotexDroid patched split APK set\n\n" +
                            "Extract all APK files into one folder. Install the complete set together, not one APK at a time.\n" +
                            "With Android platform-tools, run: adb install-multiple *.apk\n\n" +
                            "All APKs in this set are signed with the same RotexDroid device-local key.\n")
                            .toByteArray(Charsets.UTF_8)
                    )
                    archive.closeEntry()
                    patchedFiles.forEach { (name, file) ->
                        archive.putNextEntry(ZipEntry(name))
                        file.inputStream().use { it.copyTo(archive) }
                        archive.closeEntry()
                    }
                }
            }
            return Result(parts.size, replacements.size + deletions.size, parts.size > 1)
        } finally {
            workDir.deleteRecursively()
        }
    }

    internal fun rewriteApk(
        source: File,
        destination: File,
        replacements: Map<String, File>,
        deletions: Set<String>,
        additions: Map<String, File>
    ) {
        val foundTargets = mutableSetOf<String>()
        val foundDeletions = mutableSetOf<String>()
        ZipFile(source).use { input ->
            val counted = CountingOutputStream(FileOutputStream(destination))
            ZipOutputStream(counted).use { output ->
                val entries = input.entries()
                while (entries.hasMoreElements()) {
                    val original = entries.nextElement()
                    if (original.isDirectory || isOldSignatureFile(original.name)) continue
                    if (original.name in deletions) {
                        foundDeletions += original.name
                        continue
                    }
                    val replacement = replacements[original.name]
                    val storedMetadata = if (original.method == ZipEntry.STORED) {
                        if (replacement != null) crcAndSize(replacement) else {
                            val crc = CRC32()
                            var total = 0L
                            input.getInputStream(original).use { source ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = source.read(buffer)
                                    if (read < 0) break
                                    crc.update(buffer, 0, read)
                                    total += read
                                }
                            }
                            total to crc.value
                        }
                    } else null
                    val entry = ZipEntry(original.name).apply {
                        time = original.time
                        comment = original.comment
                        if (storedMetadata != null) {
                            method = ZipEntry.STORED
                            size = storedMetadata.first
                            compressedSize = storedMetadata.first
                            crc = storedMetadata.second
                            extra = alignmentExtra(original.name, counted.count)
                        } else {
                            method = ZipEntry.DEFLATED
                            extra = null
                        }
                    }
                    output.putNextEntry(entry)
                    val stream = replacement?.inputStream() ?: input.getInputStream(original)
                    stream.use { it.copyTo(output, 64 * 1024) }
                    if (replacement != null) foundTargets += original.name
                    output.closeEntry()
                }
                val notFound = replacements.keys - foundTargets
                require(notFound.isEmpty()) { "Could not apply staged replacement(s): ${notFound.joinToString()}" }
                val missingDeletions = deletions - foundDeletions
                require(missingDeletions.isEmpty()) { "Could not delete staged asset(s): ${missingDeletions.joinToString()}" }
                additions.toSortedMap().forEach { (path, file) ->
                    require(path.startsWith("assets/content/")) { "Only assets under assets/content/ can be added: $path" }
                    val entry = ZipEntry(path).apply { method = ZipEntry.DEFLATED }
                    output.putNextEntry(entry)
                    file.inputStream().use { it.copyTo(output, 64 * 1024) }
                    output.closeEntry()
                }
            }
        }
    }

    /** ZIP extra-field padding aligns stored native libraries and resources for Android mmap access. */
    private fun alignmentExtra(entryName: String, currentOffset: Long): ByteArray {
        val alignment = if (entryName.lowercase(Locale.ROOT).endsWith(".so")) 16 * 1024 else 4
        val nameLength = entryName.toByteArray(Charsets.UTF_8).size
        val padding = (alignment - ((currentOffset + 30L + nameLength + 4L) % alignment)).rem(alignment).toInt()
        return byteArrayOf(0x35, 0xd9.toByte(), padding.toByte(), (padding ushr 8).toByte()) + ByteArray(padding)
    }

    private fun crcAndSize(file: File): Pair<Long, Long> {
        val crc = CRC32()
        var size = 0L
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
                size += read
            }
        }
        return size to crc.value
    }

    private class CountingOutputStream(output: FileOutputStream) : FilterOutputStream(output) {
        var count: Long = 0
            private set

        override fun write(value: Int) {
            out.write(value)
            count++
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            out.write(bytes, offset, length)
            count += length
        }
    }

    private fun isOldSignatureFile(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        if (!normalized.startsWith("META-INF/", ignoreCase = true)) return false
        val leaf = normalized.substringAfterLast('/')
        if (leaf.contains('/')) return false
        val upper = leaf.uppercase(Locale.ROOT)
        return upper == "MANIFEST.MF" || upper.endsWith(".SF") || upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") || upper.endsWith(".EC")
    }

    private fun validateAssetPath(path: String) {
        require(path.startsWith("assets/content/")) { "Only assets under assets/content/ can be patched: $path" }
        require(!path.contains('\\') && !path.split('/').any { it == ".." || it.isEmpty() }) {
            "Invalid APK asset path: $path"
        }
    }

    private fun safeApkName(displayName: String, isBase: Boolean, index: Int): String {
        val cleaned = displayName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        val withExtension = if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "$cleaned.apk"
        return if (isBase) "base.apk" else if (withExtension.equals("base.apk", ignoreCase = true)) "split-$index.apk" else withExtension
    }
}
