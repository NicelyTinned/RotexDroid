package com.rotexdroid

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A platform-independent decoded raster, making the format parsers easy to test. */
data class DecodedRaster(
    val width: Int,
    val height: Int,
    val argb: IntArray
) {
    init {
        require(width > 0 && height > 0 && argb.size == width * height)
    }
}

/**
 * Texture preview support for formats Android's BitmapFactory does not decode.
 * Supports DDS (BC1/DXT1, BC2/DXT3, BC3/DXT5, BC4, BC5 and uncompressed RGB(A)),
 * TGA (true-colour/grayscale, raw/RLE), QOI, PNM and uncompressed KTX/KTX2.
 * BitmapFactory remains the fallback for PNG/JPEG/WebP/BMP/GIF.
 */
object AssetPreviewDecoder {
    private const val MAX_PIXELS = 16_777_216L
    private val customExtensions = setOf("dds", "tga", "qoi", "ppm", "pgm", "pnm", "ktx", "ktx2")
    val IMAGE_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "bmp", "gif",
        "dds", "tga", "qoi", "ppm", "pgm", "pnm", "ktx", "ktx2",
        "astc", "basis", "pvr", "hdr", "exr", "heic", "heif", "avif", "jp2", "j2k"
    )

    /** Creates a labelled-by-the-UI raw-byte visual when a real decoder is unavailable. */
    fun createByteVisualization(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val maxBytes = 65_536
        val sampleSize = minOf(bytes.size, maxBytes)
        val width = minOf(256, sampleSize)
        val height = ((sampleSize + width - 1) / width).coerceAtLeast(1)
        val pixels = IntArray(width * height)
        for (index in pixels.indices) {
            val offset = (index * sampleSize / pixels.size).coerceAtMost(sampleSize - 1)
            val r = bytes[offset].toInt() and 0xff
            val g = bytes[(offset + 1).coerceAtMost(sampleSize - 1)].toInt() and 0xff
            val b = bytes[(offset + 2).coerceAtMost(sampleSize - 1)].toInt() and 0xff
            pixels[index] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    fun decodeBitmap(bytes: ByteArray, path: String): Bitmap? {
        val ext = extension(path)
        val raster = decodeRaster(bytes, ext)
        if (raster != null) {
            return Bitmap.createBitmap(raster.argb, raster.width, raster.height, Bitmap.Config.ARGB_8888)
        }
        if (ext in customExtensions) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight > MAX_PIXELS * 16) return null
        var sample = 1
        while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > MAX_PIXELS) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    fun decodeRaster(bytes: ByteArray, pathOrExtension: String): DecodedRaster? = runCatching {
        when (extension(pathOrExtension)) {
            "dds" -> decodeDds(bytes)
            "tga" -> decodeTga(bytes)
            "qoi" -> decodeQoi(bytes)
            "ppm", "pgm", "pnm" -> decodePnm(bytes)
            "ktx" -> decodeKtx1(bytes)
            "ktx2" -> decodeKtx2(bytes)
            else -> null
        }
    }.getOrNull()

    fun isCustomImage(path: String): Boolean = extension(path) in customExtensions

    fun extractGlbJson(bytes: ByteArray): String? {
        if (bytes.size < 20 || !bytes.startsWithAscii("glTF") || bytes.intLE(4) != 2) return null
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val length = bytes.intLE(offset)
            val type = bytes.intLE(offset + 4)
            if (length < 0 || offset.toLong() + 8 + length > bytes.size) return null
            if (type == 0x4e4f534a) {
                return bytes.copyOfRange(offset + 8, offset + 8 + length)
                    .toString(Charsets.UTF_8)
                    .trimEnd(' ', '\u0000', '\n', '\r', '\t')
                    .take(32_000)
            }
            offset += 8 + length
        }
        return null
    }

    fun inspect(path: String, bytes: ByteArray): List<String> {
        val ext = extension(path).uppercase().ifBlank { "UNKNOWN" }
        val details = mutableListOf("Format: $ext", "Size: ${formatBytes(bytes.size.toLong())}")
        when {
            bytes.startsWithAscii("DDS ") && bytes.size >= 128 -> {
                val width = bytes.intLE(16)
                val height = bytes.intLE(12)
                val fourCc = bytes.intLE(84)
                val code = if (fourCc == 0x30315844 && bytes.size >= 148) {
                    when (bytes.intLE(128)) {
                        70, 71, 72 -> "DX10 BC1"
                        73, 74, 75 -> "DX10 BC2"
                        76, 77, 78 -> "DX10 BC3"
                        79, 80 -> "DX10 BC4 UNORM"
                        81 -> "DX10 BC4 SNORM (not decoded yet)"
                        82, 83 -> "DX10 BC5 UNORM"
                        84 -> "DX10 BC5 SNORM (not decoded yet)"
                        97, 98, 99 -> "DX10 BC7 (not decoded yet)"
                        else -> "DX10 format ${bytes.intLE(128)}"
                    }
                } else when (fourCc) {
                    0x31545844 -> "DXT1 / BC1"
                    0x33545844 -> "DXT3 / BC2"
                    0x35545844 -> "DXT5 / BC3"
                    0x31495441, 0x55344342 -> "ATI1 / BC4"
                    0x32595441, 0x55354342 -> "ATI2 / BC5"
                    0 -> "Uncompressed pixel data"
                    else -> "FourCC 0x${fourCc.toUInt().toString(16)}"
                }
                details += listOf("Dimensions: ${width} × $height", "Compression: $code")
            }
            bytes.size >= 64 && bytes.copyOfRange(0, 12).contentEquals(byteArrayOf(0xAB.toByte(), 0x4B, 0x54, 0x58, 0x20, 0x31, 0x31, 0xBB.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)) -> {
                details += listOf("Container: KTX 1", "Dimensions: ${bytes.intLE(36)} × ${bytes.intLE(40)}", "GL internal format: 0x${bytes.intLE(28).toUInt().toString(16)}")
            }
            bytes.size >= 80 && bytes.copyOfRange(0, 12).contentEquals(byteArrayOf(0xAB.toByte(), 0x4B, 0x54, 0x58, 0x20, 0x32, 0x30, 0xBB.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)) -> {
                details += listOf("Container: KTX 2", "Dimensions: ${bytes.intLE(20)} × ${bytes.intLE(24)}", "Vulkan format: ${bytes.intLE(12)}", "Supercompression: ${bytes.intLE(44)}")
            }
            bytes.startsWithAscii("qoif") && bytes.size >= 14 -> {
                details += "Dimensions: ${bytes.intBE(4)} × ${bytes.intBE(8)}"
            }
            bytes.startsWithAscii("glTF") && bytes.size >= 20 -> {
                details += listOf("Container: glTF binary (GLB)", "Version: ${bytes.intLE(4)}", "Declared length: ${formatBytes(bytes.intLE(8).toLong())}")
            }
            bytes.startsWithAscii("Kaydara FBX Binary") && bytes.size >= 27 -> {
                details += listOf("Container: FBX binary model", "Version: ${bytes.intLE(23)}")
            }
            bytes.startsWithAscii("RIFF") && bytes.size >= 12 && bytes.ascii(8, 4) == "WAVE" -> {
                details += "Container: RIFF / WAVE audio"
                val fmt = findAscii(bytes, "fmt ")
                if (fmt >= 0 && fmt + 24 <= bytes.size) {
                    details += listOf(
                        "Channels: ${bytes.ushortLE(fmt + 10)}",
                        "Sample rate: ${bytes.intLE(fmt + 12)} Hz",
                        "Bits per sample: ${bytes.ushortLE(fmt + 22)}"
                    )
                }
            }
            else -> details += "Header: ${bytes.take(24).joinToString(" ") { "%02X".format(it.toInt() and 0xff) }.ifBlank { "empty" }}"
        }
        return details
    }

    private fun decodeDds(bytes: ByteArray): DecodedRaster? {
        if (bytes.size < 128 || !bytes.startsWithAscii("DDS ")) return null
        if (bytes.intLE(4) != 124 || bytes.intLE(76) != 32) return null
        val width = bytes.intLE(16)
        val height = bytes.intLE(12)
        validateDimensions(width, height)

        var flags = bytes.intLE(80)
        var fourCc = bytes.intLE(84)
        var bitCount = bytes.intLE(88)
        var redMask = bytes.intLE(92)
        var greenMask = bytes.intLE(96)
        var blueMask = bytes.intLE(100)
        var alphaMask = bytes.intLE(104)
        var dataOffset = 128

        if (fourCc == 0x30315844) { // "DX10"
            if (bytes.size < 148) return null
            val dxgi = bytes.intLE(128)
            val resourceDimension = bytes.intLE(132)
            val arraySize = bytes.intLE(140)
            if (resourceDimension != 3 || arraySize != 1) return null // 2D, single-layer texture only.
            dataOffset = 148
            when (dxgi) {
                70, 71, 72 -> fourCc = 0x31545844 // BC1
                73, 74, 75 -> fourCc = 0x33545844 // BC2
                76, 77, 78 -> fourCc = 0x35545844 // BC3
                79, 80 -> fourCc = 0x31495441 // BC4 UNORM
                82, 83 -> fourCc = 0x32595441 // BC5 UNORM
                81, 84 -> return null // Signed BC formats need signed endpoint reconstruction.
                27, 28, 29 -> { // R8G8B8A8
                    fourCc = 0; bitCount = 32; flags = flags or 0x40
                    redMask = 0x000000ff; greenMask = 0x0000ff00; blueMask = 0x00ff0000; alphaMask = -0x1000000
                }
                87, 90, 91 -> { // B8G8R8A8
                    fourCc = 0; bitCount = 32; flags = flags or 0x40
                    redMask = 0x00ff0000; greenMask = 0x0000ff00; blueMask = 0x000000ff; alphaMask = -0x1000000
                }
                88, 92, 93 -> { // B8G8R8X8 (unused alpha byte)
                    fourCc = 0; bitCount = 32; flags = flags or 0x40
                    redMask = 0x00ff0000; greenMask = 0x0000ff00; blueMask = 0x000000ff; alphaMask = 0
                }
                else -> return null
            }
        }

        return when (fourCc) {
            0x31545844 -> decodeBc(bytes, dataOffset, width, height, 8, BcMode.BC1)
            0x33545844 -> decodeBc(bytes, dataOffset, width, height, 16, BcMode.BC2)
            0x35545844 -> decodeBc(bytes, dataOffset, width, height, 16, BcMode.BC3)
            0x31495441, 0x55344342 -> decodeBc(bytes, dataOffset, width, height, 8, BcMode.BC4)
            0x32595441, 0x55354342 -> decodeBc(bytes, dataOffset, width, height, 16, BcMode.BC5)
            0 -> {
                if ((flags and 0x40) == 0 || bitCount !in setOf(8, 16, 24, 32)) return null
                decodeMaskedPixels(bytes, dataOffset, width, height, bitCount, redMask, greenMask, blueMask, alphaMask)
            }
            else -> null
        }
    }

    private enum class BcMode { BC1, BC2, BC3, BC4, BC5 }

    private fun decodeBc(
        bytes: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        blockBytes: Int,
        mode: BcMode
    ): DecodedRaster? {
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val required = blocksX.toLong() * blocksY * blockBytes
        if (required > Int.MAX_VALUE || offset.toLong() + required > bytes.size) return null
        val pixels = IntArray(width * height)
        var blockOffset = offset
        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val blockPixels = when (mode) {
                    BcMode.BC1 -> decodeBcColorBlock(bytes, blockOffset, transparent = true)
                    BcMode.BC2 -> {
                        val colors = decodeBcColorBlock(bytes, blockOffset + 8, transparent = false)
                        for (i in 0 until 16) {
                            val nibble = (bytes.u8(blockOffset + i / 2) ushr ((i % 2) * 4)) and 0x0f
                            colors[i] = (colors[i] and 0x00ffffff) or ((nibble * 17) shl 24)
                        }
                        colors
                    }
                    BcMode.BC3 -> {
                        val colors = decodeBcColorBlock(bytes, blockOffset + 8, transparent = false)
                        val alpha = decodeBc4(bytes, blockOffset)
                        for (i in 0 until 16) colors[i] = (colors[i] and 0x00ffffff) or (alpha[i] shl 24)
                        colors
                    }
                    BcMode.BC4 -> decodeBc4(bytes, blockOffset).map { 0xff000000.toInt() or (it shl 16) or (it shl 8) or it }.toIntArray()
                    BcMode.BC5 -> {
                        val red = decodeBc4(bytes, blockOffset)
                        val green = decodeBc4(bytes, blockOffset + 8)
                        IntArray(16) { i ->
                            val nx = red[i] / 127.5 - 1.0
                            val ny = green[i] / 127.5 - 1.0
                            val nz = sqrt(max(0.0, 1.0 - nx * nx - ny * ny))
                            val b = ((nz + 1.0) * 127.5).roundToInt().coerceIn(0, 255)
                            0xff000000.toInt() or (red[i] shl 16) or (green[i] shl 8) or b
                        }
                    }
                }
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) continue
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        if (x < width) pixels[y * width + x] = blockPixels[py * 4 + px]
                    }
                }
                blockOffset += blockBytes
            }
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun decodeBcColorBlock(bytes: ByteArray, offset: Int, transparent: Boolean): IntArray {
        val c0 = bytes.ushortLE(offset)
        val c1 = bytes.ushortLE(offset + 2)
        val palette = IntArray(4)
        palette[0] = rgb565(c0)
        palette[1] = rgb565(c1)
        if (c0 > c1 || !transparent) {
            palette[2] = mixColor(palette[0], palette[1], 2, 1, 3)
            palette[3] = mixColor(palette[0], palette[1], 1, 2, 3)
        } else {
            palette[2] = mixColor(palette[0], palette[1], 1, 1, 2)
            palette[3] = 0x00000000
        }
        val selectors = bytes.uintLE(offset + 4)
        return IntArray(16) { i -> palette[((selectors ushr (2 * i)) and 0x3).toInt()] }
    }

    private fun decodeBc4(bytes: ByteArray, offset: Int): IntArray {
        val a0 = bytes.u8(offset)
        val a1 = bytes.u8(offset + 1)
        val palette = IntArray(8)
        palette[0] = a0
        palette[1] = a1
        if (a0 > a1) {
            for (i in 1..6) palette[i + 1] = ((7 - i) * a0 + i * a1) / 7
        } else {
            for (i in 1..4) palette[i + 1] = ((5 - i) * a0 + i * a1) / 5
            palette[6] = 0
            palette[7] = 255
        }
        val selectors = bytes.ulong48LE(offset + 2)
        return IntArray(16) { i -> palette[((selectors ushr (3 * i)) and 0x7).toInt()] }
    }

    private fun decodeMaskedPixels(
        bytes: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        bitCount: Int,
        redMask: Int,
        greenMask: Int,
        blueMask: Int,
        alphaMask: Int
    ): DecodedRaster? {
        val bytesPerPixel = bitCount / 8
        val required = width.toLong() * height * bytesPerPixel
        if (offset.toLong() + required > bytes.size) return null
        val pixels = IntArray(width * height)
        var pos = offset
        for (i in pixels.indices) {
            val raw = when (bytesPerPixel) {
                1 -> bytes.u8(pos).toLong()
                2 -> bytes.ushortLE(pos).toLong()
                3 -> (bytes.u8(pos).toLong() or (bytes.u8(pos + 1).toLong() shl 8) or (bytes.u8(pos + 2).toLong() shl 16))
                else -> bytes.uintLE(pos)
            }
            val r = extractMask(raw, redMask)
            val g = extractMask(raw, greenMask)
            val b = extractMask(raw, blueMask)
            val a = if (alphaMask == 0) 255 else extractMask(raw, alphaMask)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            pos += bytesPerPixel
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun extractMask(value: Long, mask: Int): Int {
        if (mask == 0) return 0
        val unsignedMask = mask.toLong() and 0xffffffffL
        val shift = java.lang.Long.numberOfTrailingZeros(unsignedMask)
        val maxValue = unsignedMask ushr shift
        val component = (value and unsignedMask) ushr shift
        return ((component * 255L + maxValue / 2) / maxValue).toInt().coerceIn(0, 255)
    }

    private fun decodeTga(bytes: ByteArray): DecodedRaster? {
        if (bytes.size < 18) return null
        val idLength = bytes.u8(0)
        val colorMapType = bytes.u8(1)
        val imageType = bytes.u8(2)
        val width = bytes.ushortLE(12)
        val height = bytes.ushortLE(14)
        val depth = bytes.u8(16)
        if (colorMapType != 0 || imageType !in setOf(2, 3, 10, 11)) return null
        if (imageType in setOf(2, 10) && depth !in setOf(24, 32)) return null
        if (imageType in setOf(3, 11) && depth != 8) return null
        validateDimensions(width, height)
        val bytesPerPixel = depth / 8
        var pos = 18 + idLength
        if (pos > bytes.size) return null
        val total = width * height
        val pixels = IntArray(total)
        val rle = imageType == 10 || imageType == 11
        val topOrigin = (bytes.u8(17) and 0x20) != 0
        val rightOrigin = (bytes.u8(17) and 0x10) != 0
        var emitted = 0
        while (emitted < total) {
            var run = 1
            var repeated = false
            if (rle) {
                if (pos >= bytes.size) return null
                val packet = bytes.u8(pos++)
                run = (packet and 0x7f) + 1
                repeated = (packet and 0x80) != 0
                if (emitted + run > total) return null
            }
            val repeatedPixel = if (repeated) readTgaPixel(bytes, pos, bytesPerPixel, imageType) else null
            if (repeated) pos += bytesPerPixel
            repeat(run) {
                val pixel = repeatedPixel ?: readTgaPixel(bytes, pos, bytesPerPixel, imageType).also { pos += bytesPerPixel }
                val sourceIndex = emitted++
                val sourceX = sourceIndex % width
                val sourceY = sourceIndex / width
                val x = if (rightOrigin) width - 1 - sourceX else sourceX
                val y = if (topOrigin) sourceY else height - 1 - sourceY
                pixels[y * width + x] = pixel
            }
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun readTgaPixel(bytes: ByteArray, offset: Int, bpp: Int, type: Int): Int {
        require(offset + bpp <= bytes.size) { "Truncated TGA pixel data" }
        return if (type == 3 || type == 11) {
            val gray = bytes.u8(offset)
            0xff000000.toInt() or (gray shl 16) or (gray shl 8) or gray
        } else {
            val b = bytes.u8(offset)
            val g = bytes.u8(offset + 1)
            val r = bytes.u8(offset + 2)
            val a = if (bpp == 4) bytes.u8(offset + 3) else 255
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun decodeQoi(bytes: ByteArray): DecodedRaster? {
        if (bytes.size < 22 || !bytes.startsWithAscii("qoif")) return null
        val width = bytes.intBE(4)
        val height = bytes.intBE(8)
        validateDimensions(width, height)
        val channels = bytes.u8(12)
        if (channels !in 3..4) return null
        val pixels = IntArray(width * height)
        val index = IntArray(64)
        var r = 0
        var g = 0
        var b = 0
        var a = 255
        var pos = 14
        var run = 0
        var out = 0
        while (out < pixels.size) {
            if (run > 0) {
                run--
            } else {
                if (pos >= bytes.size) return null
                val tag = bytes.u8(pos++)
                when {
                    tag == 0xfe -> {
                        if (pos + 3 > bytes.size) return null
                        r = bytes.u8(pos++); g = bytes.u8(pos++); b = bytes.u8(pos++)
                    }
                    tag == 0xff -> {
                        if (pos + 4 > bytes.size) return null
                        r = bytes.u8(pos++); g = bytes.u8(pos++); b = bytes.u8(pos++); a = bytes.u8(pos++)
                    }
                    tag and 0xc0 == 0x00 -> {
                        val pixel = index[tag and 0x3f]
                        a = (pixel ushr 24) and 0xff
                        r = (pixel ushr 16) and 0xff
                        g = (pixel ushr 8) and 0xff
                        b = pixel and 0xff
                    }
                    tag and 0xc0 == 0x40 -> {
                        r = (r + ((tag ushr 4) and 0x03) - 2) and 0xff
                        g = (g + ((tag ushr 2) and 0x03) - 2) and 0xff
                        b = (b + (tag and 0x03) - 2) and 0xff
                    }
                    tag and 0xc0 == 0x80 -> {
                        if (pos >= bytes.size) return null
                        val second = bytes.u8(pos++)
                        val dg = (tag and 0x3f) - 32
                        r = (r + dg + ((second ushr 4) and 0x0f) - 8) and 0xff
                        g = (g + dg) and 0xff
                        b = (b + dg + (second and 0x0f) - 8) and 0xff
                    }
                    else -> run = tag and 0x3f
                }
                val hash = (r * 3 + g * 5 + b * 7 + a * 11) % 64
                index[hash] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            pixels[out++] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun decodePnm(bytes: ByteArray): DecodedRaster? {
        val reader = PnmReader(bytes)
        val magic = reader.token() ?: return null
        if (magic !in setOf("P2", "P3", "P5", "P6")) return null
        val width = reader.token()?.toIntOrNull() ?: return null
        val height = reader.token()?.toIntOrNull() ?: return null
        val maxValue = reader.token()?.toIntOrNull() ?: return null
        if (maxValue !in 1..65535) return null
        validateDimensions(width, height)
        val channels = if (magic == "P3" || magic == "P6") 3 else 1
        val binary = magic == "P5" || magic == "P6"
        val sampleBytes = if (maxValue > 255) 2 else 1
        val count = width * height * channels
        val samples = IntArray(count)
        if (binary) {
            val bytesPerSample = sampleBytes
            if (reader.position.toLong() + count.toLong() * bytesPerSample > bytes.size) return null
            for (i in 0 until count) {
                samples[i] = if (sampleBytes == 1) bytes.u8(reader.position++) else {
                    val value = (bytes.u8(reader.position) shl 8) or bytes.u8(reader.position + 1)
                    reader.position += 2
                    value
                }
            }
        } else {
            for (i in 0 until count) samples[i] = reader.token()?.toIntOrNull() ?: return null
        }
        val pixels = IntArray(width * height)
        for (i in pixels.indices) {
            val base = i * channels
            val scale: (Int) -> Int = { (it.coerceIn(0, maxValue) * 255 + maxValue / 2) / maxValue }
            val r = scale(samples[base])
            val g = if (channels == 3) scale(samples[base + 1]) else r
            val b = if (channels == 3) scale(samples[base + 2]) else r
            pixels[i] = 0xff000000.toInt() or (r shl 16) or (g shl 8) or b
        }
        return DecodedRaster(width, height, pixels)
    }

    private class PnmReader(private val bytes: ByteArray) {
        var position: Int = 0

        fun token(): String? {
            while (position < bytes.size) {
                val c = bytes.u8(position)
                if (c == '#'.code) {
                    while (position < bytes.size && bytes.u8(position) != 10 && bytes.u8(position) != 13) position++
                } else if (c <= 32) {
                    position++
                } else break
            }
            if (position >= bytes.size) return null
            val start = position
            while (position < bytes.size) {
                val c = bytes.u8(position)
                if (c <= 32 || c == '#'.code) break
                position++
            }
            val result = bytes.copyOfRange(start, position).toString(Charsets.US_ASCII)
            if (position < bytes.size) {
                val first = bytes.u8(position++)
                if (first == 13 && position < bytes.size && bytes.u8(position) == 10) position++
            }
            return result
        }
    }

    private fun decodeKtx1(bytes: ByteArray): DecodedRaster? {
        val signature = byteArrayOf(0xAB.toByte(), 0x4B, 0x54, 0x58, 0x20, 0x31, 0x31, 0xBB.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
        if (bytes.size < 68 || !bytes.copyOfRange(0, 12).contentEquals(signature)) return null
        if (bytes.intLE(12) != 0x04030201) return null // Little-endian KTX only.
        val glType = bytes.intLE(16)
        val glTypeSize = bytes.intLE(20)
        val glFormat = bytes.intLE(24)
        val width = bytes.intLE(36)
        val height = bytes.intLE(40)
        val depth = bytes.intLE(44)
        val arrays = bytes.intLE(48)
        val faces = bytes.intLE(52)
        val keyBytes = bytes.intLE(60)
        if (glType != 0x1401 || glTypeSize != 1 || glFormat !in setOf(0x1907, 0x1908, 0x80e0, 0x80e1)) return null
        if (depth != 0 || arrays != 0 || faces != 1) return null
        validateDimensions(width, height)
        val channels = if (glFormat == 0x1908 || glFormat == 0x80e1) 4 else 3
        val dataOffset = 64L + keyBytes
        if (dataOffset + 4 > bytes.size) return null
        val imageSize = bytes.intLE(dataOffset.toInt())
        val pixelOffset = dataOffset.toInt() + 4
        if (imageSize < 0 || pixelOffset.toLong() + imageSize > bytes.size) return null
        return rasterFromKtx1(bytes, pixelOffset, width, height, channels, glFormat == 0x80e1 || glFormat == 0x80e0)
    }

    private fun decodeKtx2(bytes: ByteArray): DecodedRaster? {
        val signature = byteArrayOf(0xAB.toByte(), 0x4B, 0x54, 0x58, 0x20, 0x32, 0x30, 0xBB.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
        if (bytes.size < 104 || !bytes.copyOfRange(0, 12).contentEquals(signature)) return null
        val vkFormat = bytes.intLE(12)
        val width = bytes.intLE(20)
        val height = bytes.intLE(24)
        val depth = bytes.intLE(28)
        val layers = bytes.intLE(32)
        val faces = bytes.intLE(36)
        val levels = bytes.intLE(40)
        val supercompression = bytes.intLE(44)
        if (depth != 0 || layers > 1 || faces != 1 || levels < 1 || supercompression != 0) return null
        val channelFormat = when (vkFormat) {
            23, 29 -> 3 // R8G8B8
            37, 43 -> 4 // R8G8B8A8
            44, 50 -> -4 // B8G8R8A8
            else -> return null
        }
        validateDimensions(width, height)
        val offset = bytes.longLE(80)
        val length = bytes.longLE(88)
        if (offset < 0 || length < 0 || length > bytes.size.toLong() || offset > bytes.size.toLong() - length || offset > Int.MAX_VALUE) return null
        return rasterFromChannels(bytes, offset.toInt(), width, height, kotlin.math.abs(channelFormat), channelFormat < 0)
    }


    private fun rasterFromKtx1(
        bytes: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        channels: Int,
        bgra: Boolean
    ): DecodedRaster? {
        val rowBytes = width * channels
        val rowStride = (rowBytes + 3) and -4
        if (offset.toLong() + rowStride.toLong() * height > bytes.size) return null
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            var pos = offset + y * rowStride
            for (x in 0 until width) {
                val c0 = bytes.u8(pos++)
                val c1 = bytes.u8(pos++)
                val c2 = bytes.u8(pos++)
                val alpha = if (channels == 4) bytes.u8(pos++) else 255
                val r = if (bgra) c2 else c0
                val b = if (bgra) c0 else c2
                pixels[y * width + x] = (alpha shl 24) or (r shl 16) or (c1 shl 8) or b
            }
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun rasterFromChannels(
        bytes: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        channels: Int,
        bgra: Boolean
    ): DecodedRaster? {
        val needed = width.toLong() * height * channels
        if (offset < 0 || offset.toLong() + needed > bytes.size) return null
        val pixels = IntArray(width * height)
        var pos = offset
        for (i in pixels.indices) {
            val c0 = bytes.u8(pos++)
            val c1 = bytes.u8(pos++)
            val c2 = bytes.u8(pos++)
            val alpha = if (channels == 4) bytes.u8(pos++) else 255
            val r = if (bgra) c2 else c0
            val b = if (bgra) c0 else c2
            pixels[i] = (alpha shl 24) or (r shl 16) or (c1 shl 8) or b
        }
        return DecodedRaster(width, height, pixels)
    }

    private fun validateDimensions(width: Int, height: Int) {
        require(width in 1..16384 && height in 1..16384) { "Image dimensions are invalid or too large." }
        require(width.toLong() * height <= MAX_PIXELS) { "Image is too large to preview safely." }
    }

    private fun rgb565(value: Int): Int {
        val r = ((value ushr 11) and 0x1f) * 255 / 31
        val g = ((value ushr 5) and 0x3f) * 255 / 63
        val b = (value and 0x1f) * 255 / 31
        return 0xff000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    private fun mixColor(a: Int, b: Int, weightA: Int, weightB: Int, divisor: Int): Int {
        val alpha = (((a ushr 24) and 0xff) * weightA + ((b ushr 24) and 0xff) * weightB) / divisor
        val red = (((a ushr 16) and 0xff) * weightA + ((b ushr 16) and 0xff) * weightB) / divisor
        val green = (((a ushr 8) and 0xff) * weightA + ((b ushr 8) and 0xff) * weightB) / divisor
        val blue = ((a and 0xff) * weightA + (b and 0xff) * weightB) / divisor
        return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun extension(value: String): String = value.substringAfterLast('.', "").lowercase()

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${bytes / (1024 * 1024)} MB"
    }

    private fun findAscii(bytes: ByteArray, text: String): Int {
        val pattern = text.toByteArray(Charsets.US_ASCII)
        for (i in 0..bytes.size - pattern.size) {
            if (pattern.indices.all { bytes[i + it] == pattern[it] }) return i
        }
        return -1
    }

    private fun ByteArray.startsWithAscii(value: String): Boolean = size >= value.length && ascii(0, value.length) == value
    private fun ByteArray.ascii(offset: Int, length: Int): String = copyOfRange(offset, offset + length).toString(Charsets.US_ASCII)
    private fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xff
    private fun ByteArray.ushortLE(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)
    private fun ByteArray.intLE(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8) or (u8(offset + 2) shl 16) or (u8(offset + 3) shl 24)
    private fun ByteArray.uintLE(offset: Int): Long = intLE(offset).toLong() and 0xffffffffL
    private fun ByteArray.ulong48LE(offset: Int): Long = (0 until 6).fold(0L) { acc, index -> acc or (u8(offset + index).toLong() shl (index * 8)) }
    private fun ByteArray.longLE(offset: Int): Long = ByteBuffer.wrap(this, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long
    private fun ByteArray.intBE(offset: Int): Int = (u8(offset) shl 24) or (u8(offset + 1) shl 16) or (u8(offset + 2) shl 8) or u8(offset + 3)
}
