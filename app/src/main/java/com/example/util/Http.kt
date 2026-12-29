package com.example.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpResponse(val status: Int, val text: String, val location: String?) {
    val isSuccess: Boolean get() = status in 200..299
}

object Http {
    private const val TIMEOUT_MS = 30_000

    /** Sends one HTTPS request. The response goes to [saveTo] when given, otherwise to memory. */
    suspend fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        upload: File? = null,
        saveTo: File? = null
    ): HttpResponse = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only secure connections are allowed." }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            headers.forEach(connection::setRequestProperty)
            if (body != null || upload != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(upload?.length() ?: body!!.size.toLong())
                connection.outputStream.use { out ->
                    if (upload != null) upload.inputStream().use { it.copyTo(out) } else out.write(body!!)
                }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = when {
                stream == null -> ""
                saveTo != null && status in 200..299 -> {
                    stream.use { input -> saveTo.outputStream().use { input.copyTo(it) } }
                    ""
                }
                else -> stream.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            HttpResponse(status, text, connection.getHeaderField("Location"))
        } finally {
            connection.disconnect()
        }
    }

    const val OFFLINE_MESSAGE = "No internet connection. Connect to Wi-Fi or mobile data and try again."

    fun describe(error: Throwable, fallback: String): String =
        if (error is IOException && error.message.isNullOrBlank() || error is java.net.UnknownHostException ||
            error is java.net.SocketException || error is java.net.SocketTimeoutException
        ) OFFLINE_MESSAGE else error.message ?: fallback
}
