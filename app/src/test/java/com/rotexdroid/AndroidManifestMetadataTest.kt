package com.rotexdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class AndroidManifestMetadataTest {
    @Test
    fun readsBaseApkManifestMetadata() {
        val result = AndroidManifestMetadata.parse(binaryManifest(splitName = null))

        assertEquals("com.roblox.client", result.packageName)
        assertNull(result.splitName)
        assertEquals(12345L, result.versionCode)
    }

    @Test
    fun readsConfigurationSplitManifestMetadata() {
        val result = AndroidManifestMetadata.parse(binaryManifest(splitName = "config.armeabi_v7a"))

        assertEquals("com.roblox.client", result.packageName)
        assertEquals("config.armeabi_v7a", result.splitName)
        assertEquals(12345L, result.versionCode)
    }

    private fun binaryManifest(splitName: String?): ByteArray {
        val strings = mutableListOf("manifest", "package", "versionCode")
        if (splitName != null) strings += "split"
        strings += "com.roblox.client"
        if (splitName != null) strings += splitName
        val indices = strings.withIndex().associate { it.value to it.index }

        val encodedStrings = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        strings.forEach { value ->
            offsets += encodedStrings.size()
            val utf8 = value.toByteArray(Charsets.UTF_8)
            writeLength8(encodedStrings, value.length)
            writeLength8(encodedStrings, utf8.size)
            encodedStrings.write(utf8)
            encodedStrings.write(0)
        }

        val stringsStart = 28 + strings.size * 4
        val stringPool = ByteArrayOutputStream().apply {
            writeU16(this, 0x0001)
            writeU16(this, 28)
            val poolSize = stringsStart + encodedStrings.size()
            writeU32(this, poolSize)
            writeU32(this, strings.size)
            writeU32(this, 0)
            writeU32(this, 0x100) // UTF-8 string pool
            writeU32(this, stringsStart)
            writeU32(this, 0)
            offsets.forEach { writeU32(this, it) }
            write(encodedStrings.toByteArray())
        }.toByteArray()

        val attributes = mutableListOf<ByteArray>()
        attributes += attribute(indices.getValue("package"), indices.getValue("com.roblox.client"), 0x03, indices.getValue("com.roblox.client"))
        attributes += attribute(indices.getValue("versionCode"), -1, 0x10, 12345)
        if (splitName != null) {
            attributes += attribute(indices.getValue("split"), indices.getValue(splitName), 0x03, indices.getValue(splitName))
        }

        val startElement = ByteArrayOutputStream().apply {
            val size = 8 + 8 + 20 + attributes.sumOf { it.size }
            writeU16(this, 0x0102)
            writeU16(this, 16)
            writeU32(this, size)
            writeU32(this, 1) // line number
            writeU32(this, -1) // comment
            writeU32(this, -1) // namespace
            writeU32(this, indices.getValue("manifest"))
            writeU16(this, 20) // attributeStart, relative to attrExt
            writeU16(this, 20) // attributeSize
            writeU16(this, attributes.size)
            writeU16(this, 0)
            writeU16(this, 0)
            writeU16(this, 0)
            attributes.forEach { write(it) }
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeU16(this, 0x0003) // RES_XML_TYPE
            writeU16(this, 8)
            writeU32(this, 8 + stringPool.size + startElement.size)
            write(stringPool)
            write(startElement)
        }.toByteArray()
    }

    private fun attribute(nameIndex: Int, valueIndex: Int, valueType: Int, valueData: Int): ByteArray {
        return ByteArrayOutputStream().apply {
            writeU32(this, -1) // no namespace
            writeU32(this, nameIndex)
            writeU32(this, valueIndex)
            writeU16(this, 8)
            write(0)
            write(valueType)
            writeU32(this, valueData)
        }.toByteArray()
    }

    private fun writeLength8(output: ByteArrayOutputStream, value: Int) {
        if (value < 0x80) output.write(value)
        else {
            output.write(0x80 or (value shr 8))
            output.write(value and 0xff)
        }
    }

    private fun writeU16(output: ByteArrayOutputStream, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
    }

    private fun writeU32(output: ByteArrayOutputStream, value: Int) {
        repeat(4) { shift -> output.write((value ushr (shift * 8)) and 0xff) }
    }
}
