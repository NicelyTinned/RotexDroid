package com.rotexdroid

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Calendar
import javax.security.auth.x500.X500Principal

/** A per-install signing identity stored in Android Keystore. The private key is not exportable. */
data class ApkSigningCredentials(
    val privateKey: PrivateKey,
    val certificate: X509Certificate
)

object ApkSigningIdentity {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "rotexdroid.user.apk.signing.v2"

    fun loadOrCreate(): ApkSigningCredentials {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (!keyStore.containsAlias(ALIAS)) {
            val now = Calendar.getInstance()
            val keyStart = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
            val notBefore = keyStart.time
            val notAfter = (now.clone() as Calendar).apply { add(Calendar.YEAR, 25) }.time
            val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val serial = BigInteger(1, serialBytes).max(BigInteger.ONE)

            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE_PROVIDER)
            generator.initialize(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                )
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setUserAuthenticationRequired(false)
                    .setKeyValidityStart(keyStart.time)
                    .setCertificateSubject(X500Principal("CN=RotexDroid Local APK Signer"))
                    .setCertificateSerialNumber(serial)
                    .setCertificateNotBefore(notBefore)
                    .setCertificateNotAfter(notAfter)
                    .build()
            )
            generator.generateKeyPair()
        }

        val privateKey = keyStore.getKey(ALIAS, null) as? PrivateKey
            ?: error("The RotexDroid signing key could not be loaded.")
        val certificate = keyStore.getCertificate(ALIAS) as? X509Certificate
            ?: error("The RotexDroid signing certificate could not be loaded.")
        require(certificate.publicKey.algorithm.equals("RSA", ignoreCase = true)) {
            "The stored signing key is not an RSA key."
        }
        return ApkSigningCredentials(privateKey, certificate)
    }
}
