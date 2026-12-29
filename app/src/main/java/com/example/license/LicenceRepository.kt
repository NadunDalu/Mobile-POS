package com.example.license

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.util.Http
import com.example.util.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Context.licenceDataStore: DataStore<Preferences> by preferencesDataStore(name = "swifttill_licence")

class LicenceRepository internal constructor(
    private val store: DataStore<Preferences>,
    private val identity: DeviceIdentity,
    private val serverUrl: String,
    publicKey: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val post: suspend (url: String, headers: Map<String, String>, body: ByteArray) -> HttpResponse =
        { url, headers, body -> Http.request(url, "POST", headers, body) }
) {
    private object Keys {
        val TOKEN = stringPreferencesKey("token")
        val SHOP_ID = stringPreferencesKey("shop_id")
        val PHONE_REMOVED = booleanPreferencesKey("phone_removed")
        val LATEST_TIME = longPreferencesKey("latest_time")
    }

    private val verifier = runCatching { LicenceVerifier(publicKey) }.getOrNull()?.takeIf { serverUrl.startsWith("https://") }
    private val requestLock = Mutex()

    private val clock: Flow<Long> = flow {
        while (true) {
            val time = now()
            rememberTime(time)
            emit(time)
            delay(CLOCK_INTERVAL_MS)
        }
    }

    val state: Flow<LicenceState> = combine(store.data, clock) { prefs, _ -> evaluate(prefs) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    suspend fun currentState(): LicenceState = withContext(Dispatchers.Default) { evaluate(store.data.first()) }

    private fun evaluate(prefs: Preferences): LicenceState {
        val verifier = verifier ?: return LicenceState.NotConfigured
        val token = prefs[Keys.TOKEN] ?: return LicenceState.NotActivated
        // A phone whose secure key storage fails cannot prove its licence, but must not crash
        val deviceId = runCatching { identity.deviceId }.getOrNull() ?: return LicenceState.NotActivated
        val licence = verifier.verify(token, deviceId) ?: return LicenceState.NotActivated
        return LicenceState.evaluate(licence, prefs[Keys.PHONE_REMOVED] ?: false, now(), prefs[Keys.LATEST_TIME] ?: 0L)
    }

    private suspend fun rememberTime(time: Long) {
        if (time - (store.data.first()[Keys.LATEST_TIME] ?: 0L) > TIME_SAVE_INTERVAL_MS) {
            store.edit { if (time > (it[Keys.LATEST_TIME] ?: 0L)) it[Keys.LATEST_TIME] = time }
        }
    }

    suspend fun activate(shopId: String, code: String): Result<Licence> = request {
        val cleanId = shopId.trim().uppercase()
        val boundShop = store.data.first()[Keys.SHOP_ID]
        // Keeps one shop's records from ending up under another shop's account
        if (boundShop != null && boundShop != cleanId) {
            error("This phone holds records for $boundShop. Use that shop's ID, or clear the app's data to start a new shop.")
        }
        val response = send(
            "activate",
            JSONObject()
                .put("shopId", cleanId)
                .put("code", code.trim())
                .put("publicKey", Base64.encodeToString(identity.publicKey, Base64.NO_WRAP))
                .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".take(80))
        )
        if (!response.isSuccess) error(messageFrom(response))
        save(response)
    }

    /** Fetches the latest licence. [lastBackupAt] lets the supplier see that backups are running. */
    suspend fun refresh(lastBackupAt: Long = 0L): Result<Licence> = request {
        val shopId = currentState().currentLicence?.shopId ?: error("This phone is not activated.")
        val response = send(
            "refresh",
            JSONObject().put("shopId", shopId).put("deviceId", identity.deviceId).put("lastBackupAt", lastBackupAt)
        )
        if (response.status == 403 && errorCode(response) == "device_removed") {
            store.edit { it[Keys.PHONE_REMOVED] = true }
        }
        if (!response.isSuccess) error(messageFrom(response))
        save(response)
    }

    suspend fun refreshIfDue(lastBackupAt: Long = 0L) {
        val state = currentState()
        val licence = state.currentLicence ?: return
        val age = now() - licence.issuedAt
        if (state is LicenceState.ReadOnly || age !in 0..REFRESH_INTERVAL_MS) refresh(lastBackupAt)
    }

    private suspend fun send(action: String, payload: JSONObject): HttpResponse {
        val body = payload.put("action", action).put("appVersion", BuildConfig.VERSION_NAME).toString().toByteArray()
        val headers = mapOf(
            "Content-Type" to "application/json",
            "X-Device-Signature" to Base64.encodeToString(identity.sign(body), Base64.NO_WRAP)
        )
        return post("${serverUrl.trimEnd('/')}/api/v1/$action", headers, body)
    }

    private suspend fun save(response: HttpResponse): Licence {
        val token = JSONObject(response.text).getString("token")
        val licence = verifier?.verify(token, identity.deviceId)
            ?: error("The licence could not be verified. Please update the app or contact your supplier.")
        store.edit {
            it[Keys.TOKEN] = token
            it[Keys.SHOP_ID] = licence.shopId
            it[Keys.PHONE_REMOVED] = false
            // The server's time is trusted, which also repairs a clock that was once set too far ahead
            it[Keys.LATEST_TIME] = licence.issuedAt
        }
        return licence
    }

    private suspend fun request(block: suspend () -> Licence): Result<Licence> = requestLock.withLock {
        try {
            Result.success(withContext(Dispatchers.Default) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(Http.describe(e, "Could not reach the licence server."), e))
        }
    }

    private fun errorCode(response: HttpResponse): String? =
        runCatching { JSONObject(response.text).getString("error") }.getOrNull()

    private fun messageFrom(response: HttpResponse): String =
        runCatching { JSONObject(response.text).getString("message") }.getOrNull()
            ?: "The licence server is not available right now. Please try again later."

    companion object {
        private const val CLOCK_INTERVAL_MS = 60_000L
        private const val TIME_SAVE_INTERVAL_MS = 10 * 60_000L
        private const val REFRESH_INTERVAL_MS = 12 * 60 * 60_000L

        @Volatile
        private var instance: LicenceRepository? = null

        fun get(context: Context): LicenceRepository = instance ?: synchronized(this) {
            instance ?: LicenceRepository(
                store = context.applicationContext.licenceDataStore,
                identity = KeystoreDeviceIdentity(),
                serverUrl = BuildConfig.LICENSE_SERVER_URL,
                publicKey = BuildConfig.LICENSE_PUBLIC_KEY
            ).also { instance = it }
        }
    }
}
