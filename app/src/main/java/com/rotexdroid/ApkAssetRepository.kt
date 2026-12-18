package com.rotexdroid

import java.io.File
import java.util.zip.ZipFile

/** Reads the ZIP container inside an APK without extracting its full contents. */
object ApkAssetRepository {
    private const val CONTENT_ROOT = "assets/content/"
    val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
    private val TEXT_EXTENSIONS = setOf(
        "txt", "json", "xml", "lua", "cfg", "ini", "conf", "properties",
        "fnt", "svg", "obj", "mtl", "vert", "frag", "glsl", "md", "csv", "yaml", "yml"
    )

    fun listNodes(apk: File, relativeFolder: String = ""): List<AssetNode> {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        val cleanFolder = relativeFolder.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val prefix = CONTENT_ROOT + cleanFolder
        val directories = linkedSetOf<String>()
        val files = mutableListOf<AssetNode>()

        ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!name.startsWith(prefix) || name == prefix) continue
                val remainder = name.removePrefix(prefix).trimEnd('/')
                if (remainder.isEmpty()) continue
                val slashAt = remainder.indexOf('/')
                if (slashAt >= 0) {
                    directories += remainder.substring(0, slashAt)
                } else if (!entry.isDirectory) {
                    files += AssetNode(
                        path = prefix + remainder,
                        displayName = remainder,
                        isDirectory = false,
                        sizeBytes = entry.size.coerceAtLeast(0L)
                    )
                }
            }
        }

        val folderNodes = directories.map { directory ->
            AssetNode(
                path = prefix + directory + "/",
                displayName = directory,
                isDirectory = true
            )
        }
        return (folderNodes + files).sortedWith(
            compareBy<AssetNode> { !it.isDirectory }.thenBy { it.displayName.lowercase() }
        )
    }

    fun readEntry(apk: File, entryPath: String): ByteArray? {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry(entryPath) ?: return null
            if (entry.isDirectory) return null
            zip.getInputStream(entry).use { input -> return input.readBytes() }
        }
    }

    /** Finds matching files anywhere under assets/content/, not just in the open folder. */
    fun findAssetsByExtensions(apk: File, extensions: Set<String>): List<String> {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        val normalized = extensions.map { it.trimStart('.').lowercase() }.toSet()
        if (normalized.isEmpty()) return emptyList()

        return ZipFile(apk).use { zip ->
            val entries = zip.entries()
            buildList {
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !entry.name.startsWith(CONTENT_ROOT)) continue
                    val extension = entry.name.substringAfterLast('.', "").lowercase()
                    if (extension in normalized) add(entry.name)
                }
            }.sorted()
        }
    }

    fun isPreviewableImage(path: String): Boolean {
        val extension = path.substringAfterLast('.', "").lowercase()
        return extension in IMAGE_EXTENSIONS
    }

    fun isPreviewableFont(path: String): Boolean {
        return path.substringAfterLast('.', "").lowercase() in FONT_EXTENSIONS
    }

    fun isPreviewableText(path: String): Boolean {
        return path.substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS
    }
}
