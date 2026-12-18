package com.rotexdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetPreviewDecoderTest {
    @Test
    fun decodesDdsDxt1Blocks() {
        val dds = ByteArray(136)
        dds[0] = 'D'.code.toByte(); dds[1] = 'D'.code.toByte(); dds[2] = 'S'.code.toByte(); dds[3] = ' '.code.toByte()
        putIntLe(dds, 4, 124)
        putIntLe(dds, 8, 0x00001007)
        putIntLe(dds, 12, 4)
        putIntLe(dds, 16, 4)
        putIntLe(dds, 28, 1)
        putIntLe(dds, 76, 32)
        putIntLe(dds, 80, 0x4)
        putIntLe(dds, 84, 0x31545844) // DXT1
        putShortLe(dds, 128, 0xf800) // red
        putShortLe(dds, 130, 0x07e0) // green
        // All selectors choose endpoint zero.

        val decoded = AssetPreviewDecoder.decodeRaster(dds, "sample.dds")
        assertNotNull(decoded)
        assertEquals(4, decoded!!.width)
        assertEquals(4, decoded.height)
        assertEquals(0xffff0000.toInt(), decoded.argb[0])
        assertTrue(ApkAssetRepository.isPreviewableImage("sample.DDS"))
    }

    @Test
    fun decodesDdsDx10RgbaFormat() {
        val dds = ByteArray(152)
        dds[0] = 'D'.code.toByte(); dds[1] = 'D'.code.toByte(); dds[2] = 'S'.code.toByte(); dds[3] = ' '.code.toByte()
        putIntLe(dds, 4, 124); putIntLe(dds, 8, 0x1007); putIntLe(dds, 12, 1); putIntLe(dds, 16, 1)
        putIntLe(dds, 76, 32); putIntLe(dds, 80, 4); putIntLe(dds, 84, 0x30315844)
        putIntLe(dds, 128, 28); putIntLe(dds, 132, 3); putIntLe(dds, 140, 1)
        dds[148] = 10; dds[149] = 20; dds[150] = 30; dds[151] = 0xff.toByte()
        assertEquals(0xff0a141e.toInt(), AssetPreviewDecoder.decodeRaster(dds, "dx10.dds")!!.argb[0])
    }

    @Test
    fun decodesDdsBc2Bc3Bc4AndBc5() {
        val bc2 = ddsHeader(4, 4, 0x33545844, 16).apply {
            for (i in 128 until 136) this[i] = 0xff.toByte()
            putShortLe(this, 136, 0xf800)
            putShortLe(this, 138, 0x07e0)
        }
        assertEquals(0xffff0000.toInt(), AssetPreviewDecoder.decodeRaster(bc2, "x.dds")!!.argb[0])

        val bc3 = ddsHeader(4, 4, 0x35545844, 16).apply {
            this[128] = 0xff.toByte(); this[129] = 0
            putShortLe(this, 136, 0xf800); putShortLe(this, 138, 0x07e0)
        }
        assertEquals(0xffff0000.toInt(), AssetPreviewDecoder.decodeRaster(bc3, "x.dds")!!.argb[0])

        val bc4 = ddsHeader(4, 4, 0x31495441, 8).apply { this[128] = 128.toByte(); this[129] = 0 }
        assertEquals(0xff808080.toInt(), AssetPreviewDecoder.decodeRaster(bc4, "x.dds")!!.argb[0])

        val bc5 = ddsHeader(4, 4, 0x32595441, 16).apply {
            this[128] = 128.toByte(); this[129] = 0
            this[136] = 128.toByte(); this[137] = 0
        }
        assertEquals(0xff8080ff.toInt(), AssetPreviewDecoder.decodeRaster(bc5, "x.dds")!!.argb[0])
    }

    @Test
    fun decodesTgaTrueColorPixels() {
        val tga = ByteArray(18 + 6)
        tga[2] = 2 // uncompressed true colour
        putShortLe(tga, 12, 2)
        putShortLe(tga, 14, 1)
        tga[16] = 24
        tga[17] = 0x20 // top-left origin
        // TGA stores BGR: blue then green.
        tga[18] = 0xff.toByte(); tga[19] = 0; tga[20] = 0
        tga[21] = 0; tga[22] = 0xff.toByte(); tga[23] = 0

        val decoded = AssetPreviewDecoder.decodeRaster(tga, "sample.tga")
        assertNotNull(decoded)
        assertEquals(0xff0000ff.toInt(), decoded!!.argb[0])
        assertEquals(0xff00ff00.toInt(), decoded.argb[1])
    }

    @Test
    fun decodesQoiRunLengthPixel() {
        val qoi = "qoif".toByteArray(Charsets.US_ASCII) + byteArrayOf(
            0, 0, 0, 2, 0, 0, 0, 1, 4, 0,
            0xff.toByte(), 0xff.toByte(), 0, 0, 0xff.toByte(), 0xc1.toByte(),
            0, 0, 0, 0, 0, 0, 0, 1
        )
        val decoded = AssetPreviewDecoder.decodeRaster(qoi, "sample.qoi")
        assertNotNull(decoded)
        assertEquals(2, decoded!!.width)
        assertEquals(decoded.argb[0], decoded.argb[1])
    }

    @Test
    fun decodesBinaryPpm() {
        val header = "P6\n1 1\n255\n".toByteArray(Charsets.US_ASCII)
        val ppm = header + byteArrayOf(0xff.toByte(), 0x20, 0x10)
        val decoded = AssetPreviewDecoder.decodeRaster(ppm, "sample.ppm")
        assertNotNull(decoded)
        assertEquals(0xffff2010.toInt(), decoded!!.argb[0])
    }

    @Test
    fun decodesUncompressedKtxAndKtx2() {
        val ktxSignature = byteArrayOf(0xab.toByte(), 0x4b, 0x54, 0x58, 0x20, 0x31, 0x31, 0xbb.toByte(), 0x0d, 0x0a, 0x1a, 0x0a)
        val ktx = ByteArray(72)
        ktxSignature.copyInto(ktx)
        putIntLe(ktx, 12, 0x04030201); putIntLe(ktx, 16, 0x1401); putIntLe(ktx, 20, 1)
        putIntLe(ktx, 24, 0x1908); putIntLe(ktx, 28, 0x8058); putIntLe(ktx, 32, 0x1908)
        putIntLe(ktx, 36, 1); putIntLe(ktx, 40, 1); putIntLe(ktx, 52, 1); putIntLe(ktx, 56, 1)
        putIntLe(ktx, 64, 4); ktx[68] = 1; ktx[69] = 2; ktx[70] = 3; ktx[71] = 0xff.toByte()
        assertEquals(0xff010203.toInt(), AssetPreviewDecoder.decodeRaster(ktx, "x.ktx")!!.argb[0])

        val ktx2Signature = byteArrayOf(0xab.toByte(), 0x4b, 0x54, 0x58, 0x20, 0x32, 0x30, 0xbb.toByte(), 0x0d, 0x0a, 0x1a, 0x0a)
        val ktx2 = ByteArray(108)
        ktx2Signature.copyInto(ktx2)
        putIntLe(ktx2, 12, 37); putIntLe(ktx2, 16, 1); putIntLe(ktx2, 20, 1); putIntLe(ktx2, 24, 1)
        putIntLe(ktx2, 36, 1); putIntLe(ktx2, 40, 1)
        putLongLe(ktx2, 80, 104); putLongLe(ktx2, 88, 4); putLongLe(ktx2, 96, 4)
        ktx2[104] = 4; ktx2[105] = 5; ktx2[106] = 6; ktx2[107] = 0xff.toByte()
        assertEquals(0xff040506.toInt(), AssetPreviewDecoder.decodeRaster(ktx2, "x.ktx2")!!.argb[0])
    }

    @Test
    fun extractsJsonFromGlbContainer() {
        val json = "{}  ".toByteArray(Charsets.UTF_8)
        val glb = ByteArray(12 + 8 + json.size)
        "glTF".toByteArray().copyInto(glb)
        putIntLe(glb, 4, 2); putIntLe(glb, 8, glb.size)
        putIntLe(glb, 12, json.size); putIntLe(glb, 16, 0x4e4f534a)
        json.copyInto(glb, 20)
        assertEquals("{}", AssetPreviewDecoder.extractGlbJson(glb))
    }

    @Test
    fun rejectsUnsupportedDdsCompressionInsteadOfPretendingToPreview() {
        val dds = ByteArray(128)
        dds[0] = 'D'.code.toByte(); dds[1] = 'D'.code.toByte(); dds[2] = 'S'.code.toByte(); dds[3] = ' '.code.toByte()
        putIntLe(dds, 4, 124)
        putIntLe(dds, 12, 4)
        putIntLe(dds, 16, 4)
        putIntLe(dds, 76, 32)
        putIntLe(dds, 80, 4)
        putIntLe(dds, 84, 0x20374342) // BC7
        assertNull(AssetPreviewDecoder.decodeRaster(dds, "sample.dds"))
    }

    private fun ddsHeader(width: Int, height: Int, fourCc: Int, blockBytes: Int): ByteArray {
        val bytes = ByteArray(128 + blockBytes)
        bytes[0] = 'D'.code.toByte(); bytes[1] = 'D'.code.toByte(); bytes[2] = 'S'.code.toByte(); bytes[3] = ' '.code.toByte()
        putIntLe(bytes, 4, 124); putIntLe(bytes, 8, 0x00001007)
        putIntLe(bytes, 12, height); putIntLe(bytes, 16, width); putIntLe(bytes, 28, 1)
        putIntLe(bytes, 76, 32); putIntLe(bytes, 80, 4); putIntLe(bytes, 84, fourCc)
        return bytes
    }

    private fun putIntLe(array: ByteArray, offset: Int, value: Int) {
        repeat(4) { array[offset + it] = (value ushr (it * 8)).toByte() }
    }

    private fun putLongLe(array: ByteArray, offset: Int, value: Long) {
        repeat(8) { array[offset + it] = (value ushr (it * 8)).toByte() }
    }

    private fun putShortLe(array: ByteArray, offset: Int, value: Int) {
        array[offset] = value.toByte()
        array[offset + 1] = (value ushr 8).toByte()
    }
}
