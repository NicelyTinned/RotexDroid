package com.rotexdroid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkPatchBuilderTest {
    @Test
    fun rewritesExistingAddsNewAndDeletesEntries() {
        val root = createTempDir(prefix = "rotex-apk-rewrite-")
        try {
            val source = File(root, "source.apk")
            ZipOutputStream(source.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("assets/content/textures/brick.dds"))
                zip.write(byteArrayOf(1, 1, 1))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/remove.bin"))
                zip.write(byteArrayOf(2, 2))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("res/keep.txt"))
                zip.write("keep".toByteArray())
                zip.closeEntry()
            }
            val replacement = File(root, "brick.dds").apply { writeBytes(byteArrayOf(9, 8, 7)) }
            val addition = File(root, "new.ttf").apply { writeBytes(byteArrayOf(6, 5, 4)) }
            val output = File(root, "output.apk")

            ApkPatchBuilder.rewriteApk(
                source,
                output,
                replacements = mapOf("assets/content/textures/brick.dds" to replacement),
                deletions = setOf("assets/content/remove.bin"),
                additions = mapOf("assets/content/fonts/new.ttf" to addition)
            )

            ZipFile(output).use { zip ->
                assertArrayEquals(byteArrayOf(9, 8, 7), zip.getInputStream(zip.getEntry("assets/content/textures/brick.dds")).readBytes())
                assertNull(zip.getEntry("assets/content/remove.bin"))
                assertArrayEquals(byteArrayOf(6, 5, 4), zip.getInputStream(zip.getEntry("assets/content/fonts/new.ttf")).readBytes())
                assertNotNull(zip.getEntry("res/keep.txt"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
