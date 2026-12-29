package com.example.backup

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import com.example.util.Http
import com.example.util.HttpResponse
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DriveBackup(val id: String, val name: String, val createdAt: Long, val sizeBytes: Long)

/** The owner has to approve Drive access on screen by opening [intent]. */
class DriveConsentRequired(val intent: PendingIntent) : IOException("Connect Google Drive to turn on weekly backups.")

/** Stores backups in the shop owner's Drive. The app can only see files that it created itself. */
class DriveClient(private val context: Context) {

    /** Returns an access token for exactly [email], the address the shop was registered with. */
    private suspend fun connect(email: String): String {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(SCOPE)))
            .setAccount(Account(email, "com.google"))
            .build()
        val result = suspendCancellableCoroutine { continuation ->
            Identity.getAuthorizationClient(context).authorize(request)
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener {
                    continuation.resumeWithException(
                        IOException("Could not connect to Google Drive. Check that $email is added to this phone's Google accounts.", it)
                    )
                }
        }
        if (result.hasResolution()) throw DriveConsentRequired(result.pendingIntent!!)
        val token = result.accessToken ?: throw IOException("Google Drive did not give access. Please try again.")

        val user = JSONObject(call(token, "$API/about?fields=user(emailAddress)").text).getJSONObject("user")
        if (!sameAccount(user.getString("emailAddress"), email)) {
            throw IOException("Backups for this shop must use $email. Choose that Google account.")
        }
        return token
    }

    suspend fun checkConnection(email: String) {
        connect(email)
    }

    suspend fun upload(email: String, file: File, name: String, shopId: String, createdAt: Long) {
        val token = connect(email)
        val metadata = JSONObject()
            .put("name", name)
            .put("parents", JSONArray().put(folderId(token)))
            .put("appProperties", JSONObject().put("shopId", shopId).put("createdAt", createdAt.toString()))
        val session = call(
            token,
            "$UPLOAD_API/files?uploadType=resumable&fields=id,md5Checksum",
            method = "POST",
            json = metadata
        ).location ?: throw IOException("Google Drive did not accept the backup. Please try again.")
        val saved = JSONObject(call(token, session, method = "PUT", upload = file).text)
        if (!saved.getString("md5Checksum").equals(md5(file), ignoreCase = true)) {
            delete(token, saved.getString("id"))
            throw IOException("The backup was damaged while uploading. Please try again.")
        }
    }

    suspend fun list(email: String, shopId: String): List<DriveBackup> {
        val token = connect(email)
        val query = "appProperties has { key='shopId' and value='${quoted(shopId)}' } and trashed=false"
        val backups = mutableListOf<DriveBackup>()
        var page: String? = null
        do {
            val response = JSONObject(
                call(
                    token,
                    "$API/files?q=${encoded(query)}&pageSize=200&fields=${encoded("nextPageToken,files(id,name,size,appProperties)")}" +
                        page?.let { "&pageToken=${encoded(it)}" }.orEmpty()
                ).text
            )
            val files = response.getJSONArray("files")
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                backups += DriveBackup(
                    id = file.getString("id"),
                    name = file.getString("name"),
                    createdAt = file.getJSONObject("appProperties").optLong("createdAt"),
                    sizeBytes = file.optLong("size")
                )
            }
            page = response.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        return backups.sortedByDescending { it.createdAt }
    }

    suspend fun download(email: String, id: String, target: File) {
        call(connect(email), "$API/files/${encoded(id)}?alt=media", saveTo = target)
    }

    suspend fun delete(email: String, backup: DriveBackup) {
        delete(connect(email), backup.id)
    }

    private suspend fun delete(token: String, id: String) {
        call(token, "$API/files/${encoded(id)}", method = "DELETE")
    }

    private suspend fun folderId(token: String): String {
        val query = "mimeType='$FOLDER_TYPE' and name='$FOLDER_NAME' and trashed=false"
        val found = JSONObject(call(token, "$API/files?q=${encoded(query)}&fields=${encoded("files(id)")}").text).getJSONArray("files")
        if (found.length() > 0) return found.getJSONObject(0).getString("id")
        val folder = JSONObject().put("name", FOLDER_NAME).put("mimeType", FOLDER_TYPE)
        return JSONObject(call(token, "$API/files?fields=id", method = "POST", json = folder).text).getString("id")
    }

    private suspend fun call(
        token: String,
        url: String,
        method: String = "GET",
        json: JSONObject? = null,
        upload: File? = null,
        saveTo: File? = null
    ): HttpResponse {
        val headers = buildMap {
            put("Authorization", "Bearer $token")
            if (json != null) put("Content-Type", "application/json; charset=UTF-8")
            if (upload != null) put("Content-Type", "application/octet-stream")
        }
        val response = Http.request(url, method, headers, json?.toString()?.toByteArray(), upload, saveTo)
        if (response.isSuccess) return response
        val reason = runCatching {
            JSONObject(response.text).getJSONObject("error").getJSONArray("errors").getJSONObject(0).getString("reason")
        }.getOrNull()
        throw IOException(
            when {
                reason == "storageQuotaExceeded" -> "Google Drive is full. Free some space, then back up again."
                response.status == 404 -> "That backup is no longer in Google Drive."
                else -> "Google Drive could not complete the request (${response.status}). Please try again."
            }
        )
    }

    private suspend fun md5(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_NAME = "SwiftTill Backups"
        private const val FOLDER_TYPE = "application/vnd.google-apps.folder"

        private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")
        private fun quoted(text: String): String = text.replace("\\", "\\\\").replace("'", "\\'")

        /** Gmail ignores dots and anything after "+", so those differences are not a different account. */
        internal fun sameAccount(a: String, b: String): Boolean = normalized(a) == normalized(b)

        private fun normalized(email: String): String {
            val name = email.trim().lowercase().substringBeforeLast('@')
            val domain = email.trim().lowercase().substringAfterLast('@')
            return if (domain == "gmail.com" || domain == "googlemail.com") {
                "${name.substringBefore('+').replace(".", "")}@gmail.com"
            } else "$name@$domain"
        }
    }
}
