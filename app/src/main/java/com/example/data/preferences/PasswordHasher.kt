package com.example.data.preferences

import android.util.Base64
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object PasswordHasher {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    data class HashedCredential(val saltBase64: String, val hashBase64: String)

    fun hashPassword(password: String): HashedCredential {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val hash = pbkdf2(password.toCharArray(), salt, ITERATIONS)
        return HashedCredential(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP)
        )
    }

    fun verifyPassword(password: String, saltBase64: String, expectedHashBase64: String): Boolean {
        if (saltBase64.isBlank() || expectedHashBase64.isBlank()) return false
        return try {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            val actual = pbkdf2(password.toCharArray(), salt, ITERATIONS)
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    internal fun pbkdf2(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } catch (_: NoSuchAlgorithmException) {
            // PBKDF2WithHmacSHA256 is only built in from Android 8.0 (API 26)
            pbkdf2Fallback(chars, salt, iterations)
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * PBKDF2-HMAC-SHA256 (RFC 8018) for a single 256-bit block. Produces the same output as the
     * platform implementation, so stored hashes stay valid after an OS upgrade.
     */
    internal fun pbkdf2Fallback(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(String(chars).toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(salt)
        var block = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val result = block.copyOf()
        repeat(iterations - 1) {
            block = mac.doFinal(block)
            for (i in result.indices) {
                result[i] = (result[i].toInt() xor block[i].toInt()).toByte()
            }
        }
        return result
    }
}
