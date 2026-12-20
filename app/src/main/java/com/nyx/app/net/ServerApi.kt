package com.nyx.app.net

import com.nyx.app.BuildConfig
import com.nyx.app.data.Prefs
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject

/** The server answered with an error status. [message] comes from the server (or is a generic fallback). */
class ApiException(val code: Int, message: String) : Exception(message)

/** Minimal JSON-over-HTTPS client (no extra dependencies). */
class ServerApi(private val prefs: Prefs) {

    private val _adminReauthRequired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val adminReauthRequired = _adminReauthRequired.asSharedFlow()

    private fun notifyAdminReauthRequired(code: Int) {
        if (code == 428) _adminReauthRequired.tryEmit(Unit)
    }

    private fun publishableKeyFor(baseUrl: String): String? {
        val configuredHost = runCatching { URI(BuildConfig.SUPABASE_PROJECT_URL).host }.getOrNull()
            ?: return null
        val requestHost = runCatching { URI(baseUrl).host }.getOrNull()
            ?: return null
        return BuildConfig.SUPABASE_PUBLISHABLE_KEY.takeIf {
            it.isNotBlank() && requestHost.equals(configuredHost, ignoreCase = true)
        }
    }

    /**
     * Calls the server. With [baseUrl] == null it uses the saved server + token; with an explicit
     * [baseUrl] it sends no token (used by register/login).
     */
    suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
        baseUrl: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        val base = (baseUrl ?: prefs.serverUrl).trimEnd('/')
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            // Supabase's publishable key is a public project identifier, never a service secret.
            // Cloudflare safely ignores this header while it remains the default backend.
            publishableKeyFor(base)?.let { conn.setRequestProperty("apikey", it) }
            extraHeaders.forEach { (name, value) ->
                require(name.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "invalid header name" }
                require(value.length <= 4096 && !value.contains('\r') && !value.contains('\n')) { "invalid header value" }
                conn.setRequestProperty(name, value)
            }
            if (baseUrl == null) {
                val token = prefs.authToken
                if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            notifyAdminReauthRequired(code)
            if (code !in 200..299) throw ApiException(code, errorText(text, code))
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    /** Upload raw attachment bytes to the authenticated R2 proxy endpoint. */
    suspend fun uploadBinary(path: String, bytes: ByteArray, mimeType: String, fileName: String): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = URL(prefs.serverUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.setRequestProperty("Authorization", "Bearer ${prefs.authToken ?: throw ApiException(401, "login required")}")
                publishableKeyFor(prefs.serverUrl)?.let { conn.setRequestProperty("apikey", it) }
                conn.setRequestProperty("Content-Type", mimeType)
                conn.setRequestProperty("X-File-Name", fileName.take(180))
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                notifyAdminReauthRequired(code)
                if (code !in 200..299) throw ApiException(code, errorText(response, code))
                if (response.isBlank()) JSONObject() else JSONObject(response)
            } finally { conn.disconnect() }
        }

    /** Download an authenticated attachment; binary content is not passed through JSON parsing. */
    suspend fun downloadBinary(path: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val conn = URL(prefs.serverUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            prefs.authToken?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            publishableKeyFor(prefs.serverUrl)?.let { conn.setRequestProperty("apikey", it) }
            val code = conn.responseCode
            notifyAdminReauthRequired(code)
            if (code !in 200..299) {
                val error = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw ApiException(code, errorText(error, code))
            }
            val mime = conn.contentType?.substringBefore(';') ?: "application/octet-stream"
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 25 * 1024 * 1024) throw ApiException(413, "attachment exceeds 25 MB")
            bytes to mime
        } finally { conn.disconnect() }
    }

    private fun errorText(text: String, code: Int): String {
        return try {
            JSONObject(text).optString("error", "HTTP $code")
        } catch (e: org.json.JSONException) {
            "HTTP $code"
        }
    }
}
