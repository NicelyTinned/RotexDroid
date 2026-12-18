package com.rotexdroid

import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

/**
 * Minimal reader for the binary AndroidManifest.xml stored inside APKs.
 * PackageManager.getPackageArchiveInfo() is intended for standalone APK archives and can
 * return null for configuration split APKs. Reading the manifest directly avoids treating
 * a split as though it were a separately installable base package.
 */
data class AndroidManifestMetadata(
    val packageName: String,
    val splitName: String?,
    val versionCode: Long
) {
    companion object {
        private const val MANIFEST_ENTRY = "AndroidManifest.xml"
        private const val RES_STRING_POOL_TYPE = 0x0001
        private const val RES_XML_START_ELEMENT_TYPE = 0x0102
        private const val TYPE_STRING = 0x03
        private const val TYPE_INT_DEC = 0x10
        private const val TYPE_INT_HEX = 0x11

        fun readFromApk(apk: File): AndroidManifestMetadata {
            require(apk.isFile) { "APK file does not exist: ${apk.name}" }
            val manifestBytes = ZipFile(apk).use { zip ->
                val entry = zip.getEntry(MANIFEST_ENTRY)
                    ?: error("${apk.name} is not a valid APK: AndroidManifest.xml is missing.")
                require(entry.size in 1..(8L * 1024L * 1024L)) {
                    "${apk.name} has an invalid or unusually large AndroidManifest.xml."
                }
                zip.getInputStream(entry).use { it.readBytes() }
            }
            return parse(manifestBytes)
        }

        internal fun parse(bytes: ByteArray): AndroidManifestMetadata {
            require(bytes.size >= 8) { "AndroidManifest.xml is too small to be valid." }
            require(u16(bytes, 0) == 0x0003) { "AndroidManifest.xml is not Android binary XML." }
            val declaredSize = u32(bytes, 4)
            require(declaredSize in 8..bytes.size.toLong()) { "AndroidManifest.xml has an invalid size header." }

            var strings: List<String> = emptyList()
            var offset = u16(bytes, 2)
            val end = declaredSize.toInt()

            while (offset + 8 <= end) {
                val type = u16(bytes, offset)
                val headerSize = u16(bytes, offset + 2)
                val chunkSize = u32(bytes, offset + 4)
                require(headerSize >= 8 && chunkSize >= headerSize && offset + chunkSize <= end) {
                    "AndroidManifest.xml contains an invalid binary XML chunk."
                }

                when (type) {
                    RES_STRING_POOL_TYPE -> strings = parseStringPool(bytes, offset, headerSize, chunkSize.toInt())
                    RES_XML_START_ELEMENT_TYPE -> {
                        val elementNameIndex = u32(bytes, offset + 20).toInt()
                        val elementName = strings.getOrNull(elementNameIndex)
                        if (elementName == "manifest") {
                            val attributeStart = u16(bytes, offset + 24)
                            val attributeSize = u16(bytes, offset + 26)
                            val attributeCount = u16(bytes, offset + 28)
                            require(attributeSize >= 20) { "The manifest contains malformed attributes." }
                            val attributesOffset = offset + 16 + attributeStart
                            require(attributesOffset.toLong() + attributeSize.toLong() * attributeCount <= offset + chunkSize) {
                                "The manifest attribute table is truncated."
                            }

                            var packageName: String? = null
                            var splitName: String? = null
                            var versionCode: Long? = null
                            var versionCodeMajor = 0L

                            repeat(attributeCount) { index ->
                                val attr = attributesOffset + index * attributeSize
                                val nameIndex = u32(bytes, attr + 4).toInt()
                                val name = strings.getOrNull(nameIndex) ?: return@repeat
                                val rawIndex = u32(bytes, attr + 8).toInt()
                                val valueType = bytes[attr + 15].toInt() and 0xff
                                val valueData = u32(bytes, attr + 16)
                                val rawString = strings.getOrNull(rawIndex)
                                when (name) {
                                    "package" -> packageName = rawString ?: typedString(strings, valueType, valueData)
                                    "split" -> splitName = rawString ?: typedString(strings, valueType, valueData)
                                    "versionCode" -> versionCode = typedInteger(rawString, valueType, valueData, name)
                                    "versionCodeMajor" -> versionCodeMajor = typedInteger(rawString, valueType, valueData, name) ?: 0L
                                }
                            }

                            val resolvedPackage = packageName?.takeIf { it.isNotBlank() }
                                ?: error("The APK manifest does not declare a package name.")
                            val resolvedVersion = versionCode
                                ?: error("The APK manifest does not declare android:versionCode.")
                            return AndroidManifestMetadata(
                                packageName = resolvedPackage,
                                splitName = splitName?.takeIf { it.isNotBlank() },
                                versionCode = (versionCodeMajor shl 32) or (resolvedVersion and 0xffffffffL)
                            )
                        }
                    }
                }
                offset += chunkSize.toInt()
            }
            error("AndroidManifest.xml does not contain a manifest root element.")
        }

        private fun parseStringPool(bytes: ByteArray, offset: Int, headerSize: Int, chunkSize: Int): List<String> {
            require(headerSize >= 28 && offset + chunkSize <= bytes.size) { "The manifest string pool is malformed." }
            val stringCount = u32(bytes, offset + 8).toInt()
            val flags = u32(bytes, offset + 16).toInt()
            val stringsStart = u32(bytes, offset + 20).toInt()
            require(stringCount in 0..100_000) { "The manifest string pool has an unreasonable size." }
            require(stringsStart in headerSize..chunkSize) { "The manifest string pool has an invalid string offset." }
            require(offset + 28L + stringCount.toLong() * 4L <= offset + chunkSize) {
                "The manifest string offset table is truncated."
            }
            val utf8 = (flags and 0x100) != 0
            return List(stringCount) { index ->
                val stringOffset = u32(bytes, offset + 28 + index * 4).toInt()
                val start = offset + stringsStart + stringOffset
                require(start in offset until (offset + chunkSize)) { "The manifest contains an invalid string offset." }
                if (utf8) {
                    val (_, afterUtf16Length) = readLength8(bytes, start, offset + chunkSize)
                    val (byteLength, afterByteLength) = readLength8(bytes, start + afterUtf16Length, offset + chunkSize)
                    val textStart = start + afterUtf16Length + afterByteLength
                    require(textStart.toLong() + byteLength < offset + chunkSize) { "A manifest UTF-8 string is truncated." }
                    String(bytes, textStart, byteLength, Charsets.UTF_8)
                } else {
                    val (charLength, lengthBytes) = readLength16(bytes, start, offset + chunkSize)
                    val byteLength = charLength * 2
                    val textStart = start + lengthBytes
                    require(textStart.toLong() + byteLength + 2 <= offset + chunkSize) { "A manifest UTF-16 string is truncated." }
                    String(bytes, textStart, byteLength, Charset.forName("UTF-16LE"))
                }
            }
        }

        private fun readLength8(bytes: ByteArray, offset: Int, limit: Int): Pair<Int, Int> {
            require(offset < limit) { "A manifest string length is truncated." }
            val first = bytes[offset].toInt() and 0xff
            return if ((first and 0x80) != 0) {
                require(offset + 1 < limit) { "A manifest string length is truncated." }
                (((first and 0x7f) shl 8) or (bytes[offset + 1].toInt() and 0xff)) to 2
            } else first to 1
        }

        private fun readLength16(bytes: ByteArray, offset: Int, limit: Int): Pair<Int, Int> {
            require(offset + 2 <= limit) { "A manifest string length is truncated." }
            val first = u16(bytes, offset)
            return if ((first and 0x8000) != 0) {
                require(offset + 4 <= limit) { "A manifest string length is truncated." }
                (((first and 0x7fff) shl 16) or u16(bytes, offset + 2)) to 4
            } else first to 2
        }

        private fun typedString(strings: List<String>, type: Int, data: Long): String? {
            return if (type == TYPE_STRING) strings.getOrNull(data.toInt()) else null
        }

        private fun typedInteger(raw: String?, type: Int, data: Long, attribute: String): Long? {
            if (raw != null) return raw.toLongOrNull() ?: raw.removePrefix("0x").toLongOrNull(16)
                ?: error("The manifest $attribute value is invalid.")
            return when (type) {
                TYPE_INT_DEC, TYPE_INT_HEX -> data
                else -> error("The manifest $attribute value is not an integer.")
            }
        }

        private fun u16(bytes: ByteArray, offset: Int): Int {
            require(offset >= 0 && offset + 2 <= bytes.size) { "Unexpected end of AndroidManifest.xml." }
            return (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
        }

        private fun u32(bytes: ByteArray, offset: Int): Long {
            require(offset >= 0 && offset + 4 <= bytes.size) { "Unexpected end of AndroidManifest.xml." }
            return (bytes[offset].toLong() and 0xff) or
                ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                ((bytes[offset + 2].toLong() and 0xff) shl 16) or
                ((bytes[offset + 3].toLong() and 0xff) shl 24)
        }
    }
}
