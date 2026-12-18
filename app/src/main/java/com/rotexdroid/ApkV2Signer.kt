package com.rotexdroid

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAKey
import java.security.cert.X509Certificate

/** Minimal APK Signature Scheme v2 signer for an APK ZIP with no pre-existing signing block. */
object ApkV2Signer {
    private const val V2_BLOCK_ID = 0x7109871aL
    private const val RSA_PKCS1_SHA256 = 0x0103
    private const val CHUNK_SIZE = 1024 * 1024
    private val MAGIC = "APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII)

    fun sign(unsignedApk: File, signedApk: File, privateKey: PrivateKey, certificate: X509Certificate) {
        require(unsignedApk.isFile) { "Unsigned APK does not exist." }
        require(privateKey.algorithm.equals("RSA", ignoreCase = true)) { "Only RSA signing keys are supported." }
        require(certificate.publicKey.algorithm.equals("RSA", ignoreCase = true)) { "The signing certificate must contain an RSA key." }
        certificate.checkValidity()

        RandomAccessFile(unsignedApk, "r").use { input ->
            val eocdOffset = findEocd(input)
            val eocd = readBytes(input, eocdOffset, (input.length() - eocdOffset).toInt())
            val centralDirectoryOffset = uint32(eocd, 16)
            val centralDirectorySize = uint32(eocd, 12)
            require(uint16(eocd, 4) == 0 && uint16(eocd, 6) == 0) { "Multi-disk ZIP files are not valid APK inputs." }
            require(centralDirectoryOffset != 0xffffffffL && centralDirectorySize != 0xffffffffL) {
                "ZIP64 APKs are not supported by this builder."
            }
            require(centralDirectoryOffset + centralDirectorySize == eocdOffset) {
                "The APK ZIP layout is unsupported or contains a ZIP64 directory."
            }

            val certificateBytes = certificate.encoded
            val publicKeyBytes = certificate.publicKey.encoded
            val rsaBytes = (((certificate.publicKey as RSAKey).modulus.bitLength()) + 7) / 8
            val placeholder = buildSigningBlock(
                buildV2Value(certificateBytes, publicKeyBytes, ByteArray(32), ByteArray(rsaBytes))
            )
            val patchedEocd = eocd.copyOf()
            val updatedCentralDirectoryOffset = centralDirectoryOffset + placeholder.size
            require(updatedCentralDirectoryOffset <= 0xffffffffL) { "The patched APK is too large for classic ZIP offsets." }
            putUint32(patchedEocd, 16, updatedCentralDirectoryOffset)

            // Per the APK Signature Scheme v2 spec, the digest covers the EOCD with its central
            // directory offset still pointing at the start of the signing block (i.e. the ORIGINAL
            // central directory offset). Verifiers substitute that value before hashing, so the
            // shifted offset in patchedEocd must only be written to the output file, never hashed.
            val contentDigest = computeContentDigest(
                input,
                centralDirectoryOffset,
                eocdOffset,
                eocd
            )
            val signedData = buildSignedData(certificateBytes, contentDigest)
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(privateKey)
            signer.update(signedData)
            val signatureBytes = signer.sign()
            val finalBlock = buildSigningBlock(
                buildV2Value(certificateBytes, publicKeyBytes, contentDigest, signatureBytes)
            )
            require(finalBlock.size == placeholder.size) {
                "The signing block size changed unexpectedly while creating the signature."
            }

            signedApk.parentFile?.mkdirs()
            FileOutputStream(signedApk).use { output ->
                copyRange(input, output, 0L, centralDirectoryOffset)
                output.write(finalBlock)
                copyRange(input, output, centralDirectoryOffset, eocdOffset - centralDirectoryOffset)
                output.write(patchedEocd)
            }
        }
    }

    private fun findEocd(file: RandomAccessFile): Long {
        val length = file.length()
        val lowerBound = (length - 22L - 65535L).coerceAtLeast(0L)
        var offset = length - 22L
        while (offset >= lowerBound) {
            file.seek(offset)
            if (readIntLe(file) == 0x06054b50L) {
                file.seek(offset + 20)
                val commentLength = readUnsignedShortLe(file)
                if (offset + 22L + commentLength == length) return offset
            }
            offset--
        }
        error("Could not find the APK ZIP end-of-central-directory record.")
    }

    private fun computeContentDigest(
        file: RandomAccessFile,
        centralDirectoryOffset: Long,
        eocdOffset: Long,
        patchedEocd: ByteArray
    ): ByteArray {
        val chunkDigests = ByteArrayOutputStream()
        var chunkCount = 0

        fun digestFileSection(start: Long, length: Long) {
            var position = start
            var remaining = length
            val buffer = ByteArray(CHUNK_SIZE)
            while (remaining > 0) {
                val size = minOf(CHUNK_SIZE.toLong(), remaining).toInt()
                file.seek(position)
                file.readFully(buffer, 0, size)
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                digest.update(0xa5.toByte())
                digest.update(le32(size))
                digest.update(buffer, 0, size)
                chunkDigests.write(digest.digest())
                position += size
                remaining -= size
                chunkCount++
            }
        }

        fun digestByteArraySection(bytes: ByteArray) {
            var position = 0
            while (position < bytes.size) {
                val size = minOf(CHUNK_SIZE, bytes.size - position)
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                digest.update(0xa5.toByte())
                digest.update(le32(size))
                digest.update(bytes, position, size)
                chunkDigests.write(digest.digest())
                position += size
                chunkCount++
            }
        }

        digestFileSection(0L, centralDirectoryOffset)
        digestFileSection(centralDirectoryOffset, eocdOffset - centralDirectoryOffset)
        digestByteArraySection(patchedEocd)

        val finalDigest = java.security.MessageDigest.getInstance("SHA-256")
        finalDigest.update(0x5a.toByte())
        finalDigest.update(le32(chunkCount))
        finalDigest.update(chunkDigests.toByteArray())
        return finalDigest.digest()
    }

    private fun buildSignedData(certificate: ByteArray, contentDigest: ByteArray): ByteArray {
        val digestRecord = concat(le32(RSA_PKCS1_SHA256), lengthPrefixed(contentDigest))
        val digests = lengthPrefixed(digestRecord)
        val certificates = lengthPrefixed(certificate)
        val attributes = ByteArray(0)
        return concat(lengthPrefixed(digests), lengthPrefixed(certificates), lengthPrefixed(attributes))
    }

    private fun buildV2Value(
        certificate: ByteArray,
        publicKey: ByteArray,
        contentDigest: ByteArray,
        signature: ByteArray
    ): ByteArray {
        val signedData = buildSignedData(certificate, contentDigest)
        val signatureRecord = concat(le32(RSA_PKCS1_SHA256), lengthPrefixed(signature))
        val signatures = lengthPrefixed(signatureRecord)
        val signer = concat(lengthPrefixed(signedData), lengthPrefixed(signatures), lengthPrefixed(publicKey))
        val signers = lengthPrefixed(signer)
        return lengthPrefixed(signers)
    }

    private fun buildSigningBlock(v2Value: ByteArray): ByteArray {
        val pair = concat(le64(4L + v2Value.size), le32(V2_BLOCK_ID), v2Value)
        val size = pair.size.toLong() + 24L
        return concat(le64(size), pair, le64(size), MAGIC)
    }

    private fun lengthPrefixed(bytes: ByteArray): ByteArray = concat(le32(bytes.size), bytes)

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(arrays.sumOf { it.size })
        arrays.forEach(output::write)
        return output.toByteArray()
    }

    private fun le32(value: Int): ByteArray = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte()
    )

    private fun le32(value: Long): ByteArray = le32(value.toInt())

    private fun le64(value: Long): ByteArray = concat(le32(value.toInt()), le32((value ushr 32).toInt()))

    private fun uint16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun uint32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xffL) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xffL) shl 24)

    private fun putUint32(bytes: ByteArray, offset: Int, value: Long) {
        repeat(4) { index -> bytes[offset + index] = (value ushr (index * 8)).toByte() }
    }

    private fun readIntLe(file: RandomAccessFile): Long =
        readUnsignedShortLe(file).toLong() or (readUnsignedShortLe(file).toLong() shl 16)

    private fun readUnsignedShortLe(file: RandomAccessFile): Int {
        val low = file.read()
        val high = file.read()
        if (low < 0 || high < 0) return -1
        return low or (high shl 8)
    }

    private fun readBytes(file: RandomAccessFile, start: Long, count: Int): ByteArray {
        val bytes = ByteArray(count)
        file.seek(start)
        file.readFully(bytes)
        return bytes
    }

    private fun copyRange(file: RandomAccessFile, output: FileOutputStream, start: Long, length: Long) {
        file.seek(start)
        var remaining = length
        val buffer = ByteArray(128 * 1024)
        while (remaining > 0) {
            val count = minOf(buffer.size.toLong(), remaining).toInt()
            file.readFully(buffer, 0, count)
            output.write(buffer, 0, count)
            remaining -= count
        }
    }
}
