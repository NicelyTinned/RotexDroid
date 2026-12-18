package com.rotexdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkAssetRepositoryTest {
    @Test
    fun listsImmediateDirectoriesAndFiles() {
        val apk = File.createTempFile("rotex-test", ".apk")
        try {
            ZipOutputStream(apk.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("assets/content/textures/")); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/textures/brick.png")); zip.write(byteArrayOf(1, 2)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/textures/terrain/grass.png")); zip.write(byteArrayOf(3)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/fonts/font.ttf")); zip.write(byteArrayOf(4)); zip.closeEntry()
            }

            val nodes = ApkAssetRepository.listNodes(apk, "textures")
            assertEquals(listOf("terrain", "brick.png"), nodes.map { it.displayName })
            assertTrue(nodes.first().isDirectory)
            assertEquals(2L, nodes.last().sizeBytes)
        } finally {
            apk.delete()
        }
    }

    @Test
    fun recognizesCommonPreviewFormats() {
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.PNG"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.webp"))
    }
}
