package com.example

import android.util.Base64
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.license.DeviceIdentity
import com.example.license.EcdsaFormat
import com.example.license.Licence
import com.example.license.LicenceRepository
import com.example.license.LicenceState
import com.example.license.LicenceVerifier
import com.example.license.ReadOnlyReason
import com.example.util.HttpResponse
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

private const val DAY = 86_400_000L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LicenceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverKeys = newKeys()
    private val phone = FakePhone()
    private var now = 1_000 * DAY

    private fun newKeys(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private inner class FakePhone : DeviceIdentity {
        val keys = newKeys()
        var isBroken = false
        override val publicKey: ByteArray
            get() = if (isBroken) throw java.security.KeyStoreException("broken") else keys.public.encoded
        override fun sign(data: ByteArray): ByteArray = EcdsaFormat.derToRaw(der(keys, data))
    }

    private fun der(keys: KeyPair, data: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(data); sign() }

    private fun token(
        signer: KeyPair = serverKeys,
        shopId: String = "SHOP-1",
        status: String = "active",
        deviceId: String = phone.deviceId,
        issuedAt: Long = now,
        expiresAt: Long = now + 30 * DAY
    ): String {
        val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        val json = JSONObject().put("v", 1).put("shopId", shopId).put("shopName", "City Mart").put("backupEmail", "a@gmail.com")
            .put("plan", "monthly").put("status", status).put("deviceId", deviceId)
            .put("issuedAt", issuedAt).put("expiresAt", expiresAt).put("offlineUntil", issuedAt + 14 * DAY)
        val body = Base64.encodeToString(json.toString().toByteArray(), flags)
        return body + "." + Base64.encodeToString(EcdsaFormat.derToRaw(der(signer, body.toByteArray())), flags)
    }

    private fun publicKey(keys: KeyPair) = Base64.encodeToString(keys.public.encoded, Base64.NO_WRAP)

    private var reply: () -> HttpResponse = { granted() }
    private fun granted(token: String = token()) = HttpResponse(200, JSONObject().put("token", token).toString(), null)
    private fun refused(status: Int, code: String) =
        HttpResponse(status, JSONObject().put("error", code).put("message", "Refused: $code").toString(), null)

    private val requests = mutableListOf<JSONObject>()
    private val repository by lazy {
        LicenceRepository(
            store = PreferenceDataStoreFactory.create { folder.root.resolve("licence.preferences_pb") },
            identity = phone,
            serverUrl = "https://licences.test/",
            publicKey = publicKey(serverKeys),
            now = { now },
            post = { url, headers, body ->
                val signature = Base64.decode(headers.getValue("X-Device-Signature"), Base64.NO_WRAP)
                assertTrue(
                    Signature.getInstance("SHA256withECDSA").run {
                        initVerify(phone.keys.public); update(body); verify(EcdsaFormat.rawToDer(signature))
                    }
                )
                requests += JSONObject(String(body)).put("url", url)
                reply()
            }
        )
    }

    @Test
    fun `signature formats convert both ways`() {
        repeat(300) { i ->
            val signature = der(serverKeys, "message $i".toByteArray())
            val raw = EcdsaFormat.derToRaw(signature)
            assertEquals(64, raw.size)
            assertArrayEquals(signature, EcdsaFormat.rawToDer(raw))
        }
    }

    @Test
    fun `token made by the real server code is accepted`() {
        // Produced by signToken in license-server/src/crypto.js with a throwaway key
        val key = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBKZzpWoekEkDDuQWSrhKk3ndudRC8yhT1Cyg3lMjk8fxC9hHLSnNjbM3L73sZbv/vD47t8kaM7eqAAuG1URbXw=="
        val token = "eyJ2IjoxLCJzaG9wSWQiOiJTSE9QLUZJWFRVUkUxIiwic2hvcE5hbWUiOiLgt4Pgt5Lgtqfgt5IgTWFydCIsImJhY2t1cEVtYWlsIjoiYUBnbWFpbC5jb20iLCJwbGFuIjoieWVhcmx5Iiwic3RhdHVzIjoiYWN0aXZlIiwiZGV2aWNlSWQiOiJwaG9uZS0xIiwiaXNzdWVkQXQiOjEwMDAsImV4cGlyZXNBdCI6MzAwMCwib2ZmbGluZVVudGlsIjoyMDAwfQ.PDg4sP16PVhgbm1dNBZXEcmnX7fX08EWbkWy8Kv-cXbI3tYjOFSxW-j2zSK5uHi9YE5OtHqRb1w1svp35O-fEw"
        val licence = LicenceVerifier(key).verify(token, "phone-1")
        assertEquals("SHOP-FIXTURE1", licence?.shopId)
        assertEquals("සිටි Mart", licence?.shopName)
        assertNull(LicenceVerifier(key).verify(token, "phone-2"))
    }

    @Test
    fun `changed, foreign and copied tokens are refused`() {
        val verifier = LicenceVerifier(publicKey(serverKeys))
        val good = token()
        assertEquals("SHOP-1", verifier.verify(good, phone.deviceId)?.shopId)
        val otherBody = token(expiresAt = now + 999 * DAY).substringBefore('.')
        assertNull(verifier.verify(otherBody + "." + good.substringAfter('.'), phone.deviceId))
        assertNull(verifier.verify(token(signer = newKeys()), phone.deviceId))
        assertNull(verifier.verify(good, FakePhone().deviceId))
        assertNull(verifier.verify("rubbish", phone.deviceId))
    }

    @Test
    fun `licence state covers expiry, suspension, removal and long offline use`() {
        val licence = Licence("S", "S", "e", "monthly", false, "d", 0, 30 * DAY, 14 * DAY)
        fun reason(l: Licence, at: Long, removed: Boolean = false, latest: Long = 0) =
            (LicenceState.evaluate(l, removed, at, latest) as? LicenceState.ReadOnly)?.reason
        assertNull(reason(licence, 13 * DAY))
        assertEquals(ReadOnlyReason.OFFLINE_TOO_LONG, reason(licence, 14 * DAY))
        assertEquals(ReadOnlyReason.EXPIRED, reason(licence, 30 * DAY))
        assertEquals(ReadOnlyReason.SUSPENDED, reason(licence.copy(isSuspended = true), DAY))
        assertEquals(ReadOnlyReason.PHONE_REMOVED, reason(licence, DAY, removed = true))
        // Turning the clock back does not bring the licence back
        assertEquals(ReadOnlyReason.EXPIRED, reason(licence, DAY, latest = 31 * DAY))
    }

    @Test
    fun `activation, suspension, removal and reactivation`() = runTest {
        assertEquals(LicenceState.NotActivated, repository.currentState())

        assertTrue(repository.activate(" shop-1 ", "CODE").isSuccess)
        assertEquals("SHOP-1", requests.last().getString("shopId"))
        assertEquals("https://licences.test/api/v1/activate", requests.last().getString("url"))
        assertTrue(repository.currentState() is LicenceState.Active)

        reply = { granted(token(status = "suspended")) }
        repository.refresh()
        assertEquals(ReadOnlyReason.SUSPENDED, (repository.currentState() as LicenceState.ReadOnly).reason)

        reply = { refused(403, "device_removed") }
        assertEquals("Refused: device_removed", repository.refresh().exceptionOrNull()?.message)
        assertEquals(ReadOnlyReason.PHONE_REMOVED, (repository.currentState() as LicenceState.ReadOnly).reason)

        reply = { granted() }
        assertTrue(repository.activate("SHOP-1", "NEW").isSuccess)
        assertTrue(repository.currentState() is LicenceState.Active)
    }

    @Test
    fun `losing the connection keeps the licence and a new licence is only stored if genuine`() = runTest {
        repository.activate("SHOP-1", "CODE")
        reply = { throw IOException() }
        assertTrue(repository.refresh().isFailure)
        reply = { granted(token(signer = newKeys(), expiresAt = now + 999 * DAY)) }
        assertTrue(repository.refresh().isFailure)
        val state = repository.currentState() as LicenceState.Active
        assertEquals(30, state.daysUntilExpiry)
    }

    @Test
    fun `a phone with one shop's records cannot be activated for another shop`() = runTest {
        repository.activate("SHOP-1", "CODE")
        val sent = requests.size
        assertTrue(repository.activate("SHOP-2", "CODE").isFailure)
        assertEquals(sent, requests.size)
    }

    @Test
    fun `a phone with faulty key storage is not licensed and does not crash`() = runTest {
        repository.activate("SHOP-1", "CODE")
        phone.isBroken = true
        assertEquals(LicenceState.NotActivated, repository.currentState())
        assertTrue(repository.activate("SHOP-1", "CODE").isFailure)
        phone.isBroken = false
        assertTrue(repository.currentState() is LicenceState.Active)
    }

    @Test
    fun `refresh is only sent when due`() = runTest {
        repository.activate("SHOP-1", "CODE")
        val sent = requests.size
        repository.refreshIfDue()
        assertEquals(sent, requests.size)
        now += DAY
        repository.refreshIfDue(lastBackupAt = 5)
        assertEquals(5, requests.last().getLong("lastBackupAt"))
    }
}
