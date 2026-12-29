package com.example.license

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Identifies this phone with a key that Android never lets leave the device, so copying the app or
 * its data to another phone does not copy the licence.
 */
interface DeviceIdentity {
    val publicKey: ByteArray
    /** Returns an r||s signature. */
    fun sign(data: ByteArray): ByteArray

    val deviceId: String
        get() = MessageDigest.getInstance("SHA-256").digest(publicKey).joinToString("") { "%02x".format(it) }
}

class KeystoreDeviceIdentity : DeviceIdentity {
    private val keyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized
    private fun ensureKey() {
        if (keyStore.containsAlias(ALIAS)) return
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
            generateKeyPair()
        }
    }

    override val publicKey: ByteArray by lazy {
        ensureKey()
        keyStore.getCertificate(ALIAS).publicKey.encoded
    }

    override fun sign(data: ByteArray): ByteArray {
        ensureKey()
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyStore.getKey(ALIAS, null) as PrivateKey)
            update(data)
            sign()
        }
        return EcdsaFormat.derToRaw(der)
    }

    private companion object {
        const val ALIAS = "swifttill_device"
    }
}
