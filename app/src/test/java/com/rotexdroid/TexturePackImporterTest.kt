package com.rotexdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TexturePackImporterTest {
    @Test
    fun importsFormatThreeReplacementAdditionAndDeletion() {
        val root = createTempDir(prefix = "rotex-pack-test-")
        try {
            val replacement = File(root, "replacement.dds").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val addition = File(root, "added.ttf").apply { writeBytes(byteArrayOf(4, 5)) }
            val archive = File(root, "sample.rotexpack")
            FileOutputStream(archive).use { output ->
                TexturePackExporter.write(
                    output,
                    mapOf(
                        "assets/content/textures/brick.dds" to replacement,
                        "assets/content/fonts/custom.ttf" to addition
                    ),
                    additions = setOf("assets/content/fonts/custom.ttf"),
                    deletions = setOf("assets/content/textures/old.dds")
                )
            }

            val imported = TexturePackImporter.read(archive, File(root, "imported"))
            assertEquals(
                setOf("assets/content/textures/brick.dds", "assets/content/fonts/custom.ttf"),
                imported.files.keys
            )
            assertEquals(setOf("assets/content/fonts/custom.ttf"), imported.additions)
            assertEquals(setOf("assets/content/textures/old.dds"), imported.deletions)
            assertTrue(imported.files.getValue("assets/content/textures/brick.dds").readBytes().contentEquals(byteArrayOf(1, 2, 3)))
            assertTrue(imported.files.getValue("assets/content/fonts/custom.ttf").readBytes().contentEquals(byteArrayOf(4, 5)))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun importsLegacyFormatTwoPacks() {
        val root = createTempDir(prefix = "rotex-pack-v2-test-")
        try {
            val archive = File(root, "legacy.rotexpacks")
            ZipOutputStream(archive.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.txt"))
                zip.write(("RotexDroid asset pack\nFormat: 2\nNote: paths refer to assets/content/\n\nassets/content/textures/legacy.dds\n").toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("replacements/textures/legacy.dds"))
                zip.write(byteArrayOf(8, 9))
                zip.closeEntry()
            }
            val imported = TexturePackImporter.read(archive, File(root, "imported"))
            assertEquals(setOf("assets/content/textures/legacy.dds"), imported.files.keys)
            assertTrue(imported.additions.isEmpty())
            assertTrue(imported.deletions.isEmpty())
            assertTrue(imported.files.values.single().readBytes().contentEquals(byteArrayOf(8, 9)))
        } finally {
            root.deleteRecursively()
        }
    }
}
