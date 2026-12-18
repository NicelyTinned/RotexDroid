package com.rotexdroid

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

/** Reads the ZIP container inside an APK without extracting its full contents. */
object ApkAssetRepository {
    private const val CONTENT_ROOT = "assets/content/"
    private const val MAX_PREVIEW_BYTES = 64L * 1024 * 1024
    val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")
    val IMAGE_EXTENSIONS = AssetPreviewDecoder.IMAGE_EXTENSIONS
    val MODEL_EXTENSIONS = setOf("obj", "mtl", "gltf", "glb", "fbx")
    val AUDIO_EXTENSIONS = setOf("wav", "ogg", "mp3", "flac", "m4a")
    private val TEXT_EXTENSIONS = setOf(
        "txt", "json", "xml", "lua", "cfg", "ini", "conf", "properties",
        "fnt", "svg", "obj", "mtl", "vert", "frag", "glsl", "md", "csv", "yaml", "yml",
        "toml", "log", "html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx", "shader", "material", "gltf"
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

    /** Searches every file under assets/content/, returning full-path matches. */
    fun searchAssets(apk: File, query: String): List<AssetNode> {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return ZipFile(apk).use { zip ->
            val entries = zip.entries()
            buildList {
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !entry.name.startsWith(CONTENT_ROOT)) continue
                    val relative = entry.name.removePrefix(CONTENT_ROOT)
                    if (relative.lowercase().contains(needle)) {
                        add(AssetNode(entry.name, relative.substringAfterLast('/'), false, entry.size.coerceAtLeast(0L)))
                    }
                }
            }.sortedBy { it.path.lowercase() }
        }
    }

    fun containsEntry(apk: File, entryPath: String): Boolean {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        return ZipFile(apk).use { it.getEntry(entryPath)?.isDirectory == false }
    }

    fun readEntry(apk: File, entryPath: String): ByteArray? {
        require(apk.isFile) { "APK file does not exist: ${apk.name}" }
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry(entryPath) ?: return null
            if (entry.isDirectory) return null
            require(entry.size <= MAX_PREVIEW_BYTES || entry.size < 0) { "Asset is too large to preview safely (${entry.size} bytes)." }
            zip.getInputStream(entry).use { input ->
                val output = ByteArrayOutputStream(if (entry.size in 0..MAX_PREVIEW_BYTES) entry.size.toInt() else 8192)
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_PREVIEW_BYTES) { "Asset is larger than the 64 MB preview limit." }
                    output.write(buffer, 0, count)
                }
                return output.toByteArray()
            }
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

    fun isPreviewableImage(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

    fun isPreviewableFont(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in FONT_EXTENSIONS

    fun isPreviewableText(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS

    fun categoryFor(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when {
            ext in IMAGE_EXTENSIONS -> "Images"
            ext in FONT_EXTENSIONS -> "Fonts"
            ext in MODEL_EXTENSIONS -> "Models"
            ext in AUDIO_EXTENSIONS -> "Audio"
            ext in TEXT_EXTENSIONS -> "Text"
            else -> "Other"
        }
    }
}
