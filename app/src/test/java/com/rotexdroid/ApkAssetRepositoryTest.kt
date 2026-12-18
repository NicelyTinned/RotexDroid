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
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.dds"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.tga"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.ktx2"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.astc"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.basis"))
        assertTrue(ApkAssetRepository.isPreviewableImage("assets/content/textures/example.pvr"))
        assertTrue(ApkAssetRepository.isPreviewableFont("assets/content/fonts/example.ttf"))
        assertTrue(ApkAssetRepository.isPreviewableFont("assets/content/fonts/example.OTF"))
        assertTrue(ApkAssetRepository.isPreviewableText("assets/content/configs/example.json"))
        assertTrue(ApkAssetRepository.isPreviewableText("assets/content/scripts/example.lua"))
    }

    @Test
    fun searchesAcrossFoldersAndCategorizesGameAssets() {
        val apk = File.createTempFile("rotex-search-test", ".apk")
        try {
            ZipOutputStream(apk.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("assets/content/textures/sky/skybox.dds")); zip.write(byteArrayOf(1)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/models/avatar.obj")); zip.write(byteArrayOf(2)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/config/settings.toml")); zip.write(byteArrayOf(3)); zip.closeEntry()
            }
            val found = ApkAssetRepository.searchAssets(apk, "sky")
            assertEquals(listOf("assets/content/textures/sky/skybox.dds"), found.map { it.path })
            assertEquals("Images", ApkAssetRepository.categoryFor(found.single().path))
            assertEquals("Models", ApkAssetRepository.categoryFor("assets/content/models/avatar.obj"))
            assertEquals("Text", ApkAssetRepository.categoryFor("assets/content/config/settings.toml"))
        } finally {
            apk.delete()
        }
    }

    @Test
    fun findsFontsRecursivelyAcrossContentFolder() {
        val apk = File.createTempFile("rotex-font-test", ".apk")
        try {
            ZipOutputStream(apk.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("assets/content/fonts/ui.ttf")); zip.write(byteArrayOf(1)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/avatar/body/face.otf")); zip.write(byteArrayOf(2)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/content/textures/ignored.png")); zip.write(byteArrayOf(3)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("assets/other/not-content.ttf")); zip.write(byteArrayOf(4)); zip.closeEntry()
            }

            val fonts = ApkAssetRepository.findAssetsByExtensions(apk, ApkAssetRepository.FONT_EXTENSIONS)
            assertEquals(
                listOf("assets/content/avatar/body/face.otf", "assets/content/fonts/ui.ttf"),
                fonts
            )
        } finally {
            apk.delete()
        }
    }
}
