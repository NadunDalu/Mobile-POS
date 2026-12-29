package com.example.license

import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** What the licence server allows this phone to do. Only ever created from a signed token. */
data class Licence(
    val shopId: String,
    val shopName: String,
    val backupEmail: String,
    val plan: String,
    val isSuspended: Boolean,
    val deviceId: String,
    val issuedAt: Long,
    val expiresAt: Long,
    val offlineUntil: Long
)

enum class ReadOnlyReason { EXPIRED, SUSPENDED, OFFLINE_TOO_LONG, PHONE_REMOVED }

sealed interface LicenceState {
    data object Loading : LicenceState
    /** The app was built without a licence server address or key. */
    data object NotConfigured : LicenceState
    data object NotActivated : LicenceState
    data class Active(val licence: Licence, val daysUntilExpiry: Int, val daysUntilCheckNeeded: Int) : LicenceState
    /** Old records stay available, but new bills cannot be made. */
    data class ReadOnly(val licence: Licence, val reason: ReadOnlyReason) : LicenceState

    val currentLicence: Licence?
        get() = when (this) {
            is Active -> licence
            is ReadOnly -> licence
            else -> null
        }

    companion object {
        private const val DAY_MS = 86_400_000L

        /** [latestKnownTime] is the latest time ever seen, so turning the clock back gains nothing. */
        fun evaluate(licence: Licence, phoneRemoved: Boolean, now: Long, latestKnownTime: Long): LicenceState {
            val time = maxOf(now, latestKnownTime)
            val reason = when {
                phoneRemoved -> ReadOnlyReason.PHONE_REMOVED
                licence.isSuspended -> ReadOnlyReason.SUSPENDED
                time >= licence.expiresAt -> ReadOnlyReason.EXPIRED
                time >= licence.offlineUntil -> ReadOnlyReason.OFFLINE_TOO_LONG
                else -> return Active(
                    licence = licence,
                    daysUntilExpiry = daysLeft(licence.expiresAt - time),
                    daysUntilCheckNeeded = daysLeft(licence.offlineUntil - time)
                )
            }
            return ReadOnly(licence, reason)
        }

        private fun daysLeft(ms: Long): Int = ((ms + DAY_MS - 1) / DAY_MS).toInt()
    }
}

/** Token format: base64url(JSON) "." base64url(ECDSA P-256 signature as r||s). */
class LicenceVerifier(publicKeyBase64: String) {
    private val publicKey: PublicKey = KeyFactory.getInstance("EC")
        .generatePublic(X509EncodedKeySpec(Base64.decode(publicKeyBase64, Base64.DEFAULT)))

    /** Returns null unless the token was signed by the licence server for [deviceId]. */
    fun verify(token: String, deviceId: String): Licence? = try {
        val (body, signature) = token.split('.').also { require(it.size == 2) }
        val valid = Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKey)
            update(body.toByteArray(Charsets.US_ASCII))
            verify(EcdsaFormat.rawToDer(Base64.decode(signature, URL_SAFE)))
        }
        val json = JSONObject(Base64.decode(body, URL_SAFE).toString(Charsets.UTF_8))
        if (!valid || json.getInt("v") != 1 || json.getString("deviceId") != deviceId) null
        else Licence(
            shopId = json.getString("shopId"),
            shopName = json.getString("shopName"),
            backupEmail = json.getString("backupEmail"),
            plan = json.getString("plan"),
            isSuspended = json.getString("status") != "active",
            deviceId = deviceId,
            issuedAt = json.getLong("issuedAt"),
            expiresAt = json.getLong("expiresAt"),
            offlineUntil = json.getLong("offlineUntil")
        )
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val URL_SAFE = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    }
}

/** Java signs in DER, while the server's Web Crypto uses two fixed 32-byte numbers. */
object EcdsaFormat {
    private const val PART = 32

    fun rawToDer(raw: ByteArray): ByteArray {
        require(raw.size == PART * 2)
        val body = derInteger(raw.copyOfRange(0, PART)) + derInteger(raw.copyOfRange(PART, PART * 2))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    fun derToRaw(der: ByteArray): ByteArray {
        // P-256 signatures are always under 128 bytes, so every length is a single byte
        require(der.size >= 8 && der[0].toInt() == 0x30 && der[1].toInt() == der.size - 2)
        val rLength = der[3].toInt()
        val r = der.copyOfRange(4, 4 + rLength)
        val s = der.copyOfRange(6 + rLength, 6 + rLength + der[5 + rLength].toInt())
        return fixed(r) + fixed(s)
    }

    private fun derInteger(value: ByteArray): ByteArray {
        val firstDigit = value.indexOfFirst { it.toInt() != 0 }.let { if (it < 0) value.lastIndex else it }
        val trimmed = value.copyOfRange(firstDigit, value.size)
        val positive = if (trimmed[0] < 0) byteArrayOf(0) + trimmed else trimmed
        return byteArrayOf(0x02, positive.size.toByte()) + positive
    }

    private fun fixed(value: ByteArray): ByteArray {
        val digits = value.dropWhile { it.toInt() == 0 }.toByteArray()
        require(digits.size <= PART)
        return ByteArray(PART - digits.size) + digits
    }
}
