package com.nyx.app.net

import android.content.Context
import android.net.Uri
import android.os.Build
import com.nyx.app.data.Prefs
import com.nyx.app.domain.Rules
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Account and chat-request actions that need the server. Errors surface as [ApiException] / IOException. */
class OnlineService(
    private val prefs: Prefs,
    private val api: ServerApi,
    private val sync: SyncManager,
) {
    /**
     * Returns true when registration is already authenticated, false when email OTP confirmation
     * is required. The caller must keep the form open until confirmSignupEmail succeeds.
     */
    suspend fun register(
        url: String, username: String, displayName: String, password: String,
        email: String, phoneE164: String, birthDate: String,
    ): Boolean {
        val base = Rules.normalizeServerUrl(url)
        val body = JSONObject()
            .put("username", username)
            .put("display_name", displayName)
            .put("password", password)
            .put("email", email.trim().lowercase())
            .put("phone_e164", phoneE164.trim())
            .put("birth_date", birthDate.trim())
            .put("device_name", deviceLabel())
            .put("platform", "android")
        val r = api.call("POST", "/v1/register", body, baseUrl = base)
        val token = r.optString("token")
        if (token.isBlank()) {
            if (r.optBoolean("verification_required") || r.optBoolean("email_verification_required")) return false
            throw IllegalStateException("الخادم لم يُرجع جلسة تسجيل دخول صالحة")
        }
        sync.withSessionChange {
            prefs.saveSession(base, token, username, r.optString("refresh_token").takeIf { it.isNotBlank() })
        }
        sync.syncOnce()
        return true
    }

    suspend fun confirmSignupEmail(url: String, email: String, code: String, username: String) {
        val base = Rules.normalizeServerUrl(url)
        val result = api.call(
            "POST", "/v1/email/verification/confirm-signup",
            JSONObject().put("email", email.trim().lowercase()).put("code", code.trim())
                .put("device_name", deviceLabel()).put("platform", "android"),
            baseUrl = base,
        )
        sync.withSessionChange {
            prefs.saveSession(
                base, result.getString("token"),
                result.optJSONObject("user")?.optString("username").orEmpty().ifBlank { username },
                result.optString("refresh_token").takeIf { it.isNotBlank() },
            )
        }
        sync.syncOnce()
    }
    suspend fun login(url: String, username: String, password: String) {
        val base = Rules.normalizeServerUrl(url)
        val body = JSONObject().put("username", username).put("password", password)
            .put("device_name", deviceLabel()).put("platform", "android")
        val r = api.call("POST", "/v1/login", body, baseUrl = base)
        sync.withSessionChange { prefs.saveSession(base, r.getString("token"), username, r.optString("refresh_token").takeIf { it.isNotBlank() }) }
        sync.syncOnce()
    }

    suspend fun googleSignIn(url: String, idToken: String, username: String = "", phoneE164: String = "", birthDate: String = "", displayName: String = "") {
        val base = Rules.normalizeServerUrl(url)
        val body = JSONObject().put("id_token", idToken).put("username", username)
            .put("phone_e164", phoneE164).put("birth_date", birthDate).put("display_name", displayName)
            .put("device_name", deviceLabel()).put("platform", "android")
        val result = api.call("POST", "/v1/auth/google", body, baseUrl = base)
        val account = result.optJSONObject("user")
        val accountName = account?.optString("username").orEmpty().ifBlank { username }
        sync.withSessionChange { prefs.saveSession(base, result.getString("token"), accountName, result.optString("refresh_token").takeIf { it.isNotBlank() }) }
        sync.syncOnce()
    }

    suspend fun requestPasswordReset(url: String, email: String) {
        val base = Rules.normalizeServerUrl(url)
        api.call("POST", "/v1/password/reset-request", JSONObject().put("email", email.trim().lowercase()), baseUrl = base)
    }

    suspend fun resetPassword(url: String, email: String, code: String, newPassword: String) {
        val base = Rules.normalizeServerUrl(url)
        api.call("POST", "/v1/password/reset", JSONObject().put("email", email.trim().lowercase()).put("code", code).put("new_password", newPassword), baseUrl = base)
    }

    suspend fun updateAccountProfile(email: String, phoneE164: String, birthDate: String): Boolean {
        val result = api.call(
            "PUT", "/v1/me/profile",
            JSONObject().put("email", email.trim().lowercase()).put("phone_e164", phoneE164.trim()).put("birth_date", birthDate.trim()),
        )
        return result.optBoolean("email_verified")
    }

    suspend fun requestEmailVerification() {
        api.call("POST", "/v1/email/verification/request", JSONObject())
    }

    suspend fun confirmEmailVerification(code: String) {
        api.call("POST", "/v1/email/verification/confirm", JSONObject().put("code", code))
    }

    private fun deviceLabel(): String =
        (Build.MANUFACTURER + " " + Build.MODEL).trim().take(80).ifBlank { "Android device" }
    suspend fun recoverAccount(url: String, username: String, recoveryCode: String, newPassword: String) {
        val base = Rules.normalizeServerUrl(url)
        api.call(
            "POST", "/v1/recover",
            JSONObject().put("username", username).put("recovery_code", recoveryCode).put("new_password", newPassword),
            baseUrl = base,
        )
    }

    /** Revoke this server token first; always clear it locally even when the device is offline. */
    suspend fun logout(pushToken: String? = null) {
        sync.withSessionChange {
            try {
                if (prefs.authToken != null) api.call("POST", "/v1/logout", JSONObject().put("device_token", pushToken ?: ""))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Local sign-out must still work offline. The server token will expire automatically.
            } finally {
                prefs.clearSession()
            }
        }
    }

    /** Revoke every active session for this account, including sessions on other devices. */
    suspend fun logoutAllDevices() {
        sync.withSessionChange {
            try {
                if (prefs.authToken != null) api.call("POST", "/v1/logout-all", JSONObject())
            } finally {
                prefs.clearSession()
            }
        }
    }

    private fun readAttachment(context: Context, uri: Uri): Pair<ByteArray, String> {
        val type = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("تعذر قراءة الملف")
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        input.use { stream ->
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                if (total > 25 * 1024 * 1024) throw IllegalArgumentException("الملف يجب ألا يتجاوز 25 MB")
                output.write(buffer, 0, count)
            }
        }
        if (total == 0) throw IllegalArgumentException("الملف فارغ")
        return output.toByteArray() to type
    }

    /** Upload an attachment and publish its message. R2 must be bound to the Worker. */
    suspend fun sendAttachment(context: Context, remoteConversationId: String, uri: Uri) {
        val (bytes, type) = readAttachment(context, uri)
        val encoded = java.net.URLEncoder.encode("direct", "UTF-8")
        val scope = java.net.URLEncoder.encode(remoteConversationId, "UTF-8")
        val uploaded = api.uploadBinary("/v1/media/upload?scope_type=$encoded&scope_id=$scope", bytes, type, "attachment")
        api.call("POST", "/v1/messages", JSONObject()
            .put("conv_id", remoteConversationId)
            .put("client_id", java.util.UUID.randomUUID().toString())
            .put("body", "")
            .put("media_id", uploaded.getString("id")))
        sync.syncOnce()
    }

    suspend fun sendGroupAttachment(context: Context, groupId: String, uri: Uri) {
        val (bytes, type) = readAttachment(context, uri)
        val uploaded = api.uploadBinary("/v1/media/upload?scope_type=group&scope_id=" +
            java.net.URLEncoder.encode(groupId, "UTF-8"), bytes, type, "attachment")
        api.call("POST", "/v1/groups/$groupId/messages", JSONObject()
            .put("client_id", java.util.UUID.randomUUID().toString())
            .put("body", "")
            .put("media_id", uploaded.getString("id")))
        sync.syncOnce()
    }

    suspend fun downloadAttachment(
        context: Context,
        mediaId: String,
        reportId: String? = null,
        adminReason: String? = null,
    ) {
        val params = mutableListOf<String>()
        reportId?.let { params += "report_id=" + java.net.URLEncoder.encode(it, "UTF-8") }
        adminReason?.takeIf { it.isNotBlank() }?.let {
            params += "admin=1"
            params += "reason=" + java.net.URLEncoder.encode(it, "UTF-8")
        }
        val suffix = params.takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?") ?: ""
        val (bytes, mime) = api.downloadBinary("/v1/media/$mediaId$suffix")
        val extension = when (mime) {
            "image/jpeg" -> ".jpg"; "image/png" -> ".png"; "image/webp" -> ".webp"
            "video/mp4" -> ".mp4"; "video/webm" -> ".webm"
            "audio/mpeg" -> ".mp3"; "audio/mp4" -> ".m4a"; "audio/ogg" -> ".ogg"
            "application/pdf" -> ".pdf"; "text/plain" -> ".txt"; else -> ".bin"
        }
        val dir = java.io.File(context.cacheDir, "nyx_media").apply { mkdirs() }
        val file = java.io.File(dir, mediaId + extension)
        file.writeBytes(bytes)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { context.startActivity(intent) }
        catch (_: android.content.ActivityNotFoundException) { throw IllegalStateException("لا يوجد تطبيق لفتح هذا النوع من الملفات") }
    }

    suspend fun requestChat(username: String) {
        api.call("POST", "/v1/requests", JSONObject().put("username", username))
        sync.syncOnce()
    }

    /** action: accept | reject | block */
    suspend fun respond(remoteConversationId: String, action: String) {
        api.call(
            "POST",
            "/v1/requests/" + remoteConversationId + "/respond",
            JSONObject().put("action", action),
        )
        sync.syncOnce()
    }
}
