package com.nyx.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nyx.app.domain.Rules
import com.nyx.app.security.TokenVault

/**
 * Small settings store. Values the UI reads are Compose state, so screens update by themselves.
 * Privacy toggles are stored now and start to take effect once a server is connected.
 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val tokenVault = TokenVault()

    init {
        // Migrate legacy plaintext tokens once, then remove the old preference key.
        val legacyToken = sp.getString("auth_token", null)
        if (!legacyToken.isNullOrBlank()) {
            runCatching { tokenVault.encrypt(legacyToken) }
                .onSuccess { encrypted ->
                    sp.edit().putString("auth_token_enc", encrypted).remove("auth_token").apply()
                }
                .onFailure {
                    // Do not keep a plaintext credential if secure migration fails.
                    sp.edit().remove("auth_token").apply()
                }
        }
    }

    // ---- terms ----
    var termsVersion by mutableStateOf(sp.getString("terms_version", "") ?: "")
        private set
    var termsAcceptedAt by mutableStateOf(sp.getLong("terms_accepted_at", 0L))
        private set

    val termsAccepted: Boolean get() = termsVersion == Rules.TERMS_VERSION

    fun acceptTerms(version: String) {
        val now = System.currentTimeMillis()
        sp.edit().putString("terms_version", version).putLong("terms_accepted_at", now).apply()
        termsVersion = version
        termsAcceptedAt = now
    }

    // ---- profile (username is permanent) ----
    var displayName by mutableStateOf(sp.getString("display_name", "") ?: "")
        private set
    var username by mutableStateOf(sp.getString("username", "") ?: "")
        private set
    var bio by mutableStateOf(sp.getString("bio", "") ?: "")
        private set

    val hasProfile: Boolean get() = username.isNotEmpty()

    fun createProfile(name: String, user: String, about: String) {
        sp.edit().putString("display_name", name).putString("username", user).putString("bio", about).apply()
        displayName = name
        username = user
        bio = about
    }

    fun updateProfile(name: String, about: String) {
        sp.edit().putString("display_name", name).putString("bio", about).apply()
        displayName = name
        bio = about
    }

    // ---- appearance: 0 = system, 1 = light, 2 = dark ----
    private var _themeMode by mutableStateOf(sp.getInt("theme_mode", 0))
    val themeMode: Int get() = _themeMode

    fun setThemeMode(mode: Int) {
        _themeMode = mode
        sp.edit().putInt("theme_mode", mode).apply()
    }

    // ---- mandatory screen protection (not user-disableable) ----
    // Ignore legacy opt-out values saved by earlier test builds.
    var screenProtection by mutableStateOf(Rules.DEFAULT_SCREEN_PROTECTION)
        private set

    // ---- server account ----
    var serverUrl by mutableStateOf(sp.getString("server_url", "") ?: "")
        private set
    var accountUsername by mutableStateOf(sp.getString("account_username", "") ?: "")
        private set
    var loggedIn by mutableStateOf(authToken != null)
        private set

    /**
     * Each signed-in account gets an isolated local chat partition. Local-only content stays
     * in the device partition while signed out and is not mixed into a remote account cache.
     */
    val localChatScope: String
        get() = if (loggedIn && serverUrl.isNotBlank() && accountUsername.isNotBlank()) {
            Rules.chatDataScope(serverUrl, accountUsername)
        } else {
            "device"
        }

    /** The preference contains ciphertext only; the AES key itself is non-exportable in Android Keystore. */
    val authToken: String?
        get() = sp.getString("auth_token_enc", null)?.let { encrypted ->
            runCatching { tokenVault.decrypt(encrypted) }.getOrNull()
        }

    /** Refresh tokens rotate; keep them encrypted with the same non-exportable Keystore key. */
    val authRefreshToken: String?
        get() = sp.getString("refresh_token_enc", null)?.let { encrypted ->
            runCatching { tokenVault.decrypt(encrypted) }.getOrNull()
        }

    var syncCursor: Long
        get() = sp.getLong("sync_cursor", 0L)
        set(value) {
            sp.edit().putLong("sync_cursor", value).apply()
        }

    fun saveSession(url: String, token: String, username: String, refreshToken: String? = null) {
        val encryptedToken = tokenVault.encrypt(token)
        val edit = sp.edit()
            .putString("server_url", url)
            .putString("auth_token_enc", encryptedToken)
            .remove("auth_token")
            .putString("account_username", username)
            .putLong("sync_cursor", 0L)
        if (!refreshToken.isNullOrBlank()) {
            edit.putString("refresh_token_enc", tokenVault.encrypt(refreshToken))
        } else {
            edit.remove("refresh_token_enc")
        }
        edit.apply()
        serverUrl = url
        accountUsername = username
        loggedIn = true
    }

    /** Atomically replace rotated Auth tokens without resetting the sync cursor or account cache. */
    fun updateSessionTokens(token: String, refreshToken: String) {
        require(token.isNotBlank() && refreshToken.isNotBlank()) { "session tokens must not be blank" }
        sp.edit()
            .putString("auth_token_enc", tokenVault.encrypt(token))
            .putString("refresh_token_enc", tokenVault.encrypt(refreshToken))
            .remove("auth_token")
            .apply()
        loggedIn = true
    }

    fun clearSession() {
        sp.edit()
            .remove("auth_token_enc")
            .remove("refresh_token_enc")
            .remove("auth_token")
            .remove("account_username")
            .putLong("sync_cursor", 0L)
            .apply()
        accountUsername = ""
        loggedIn = false
    }

    // ---- privacy toggles ----
    private var _showLastSeen by mutableStateOf(sp.getBoolean("show_last_seen", true))
    val showLastSeen: Boolean get() = _showLastSeen
    private var _showOnline by mutableStateOf(sp.getBoolean("show_online", true))
    val showOnline: Boolean get() = _showOnline
    private var _readReceipts by mutableStateOf(sp.getBoolean("read_receipts", true))
    val readReceipts: Boolean get() = _readReceipts
    private var _ghostMode by mutableStateOf(sp.getBoolean("ghost_mode", false))
    val ghostMode: Boolean get() = _ghostMode
    private var _hideNotificationContent by mutableStateOf(sp.getBoolean("hide_notif_content", false))
    val hideNotificationContent: Boolean get() = _hideNotificationContent

    fun setShowLastSeen(v: Boolean) {
        _showLastSeen = v
        sp.edit().putBoolean("show_last_seen", v).apply()
    }

    fun setShowOnline(v: Boolean) {
        _showOnline = v
        sp.edit().putBoolean("show_online", v).apply()
    }

    fun setReadReceipts(v: Boolean) {
        _readReceipts = v
        sp.edit().putBoolean("read_receipts", v).apply()
    }

    fun setGhostMode(v: Boolean) {
        _ghostMode = v
        sp.edit().putBoolean("ghost_mode", v).apply()
    }

    fun setHideNotificationContent(v: Boolean) {
        _hideNotificationContent = v
        sp.edit().putBoolean("hide_notif_content", v).apply()
    }

    // ---- per-account chat/group controls ----
    private fun scopeKey(scopeType: String, scopeId: String, name: String): String {
        val owner = localChatScope
        val safeType = scopeType.filter { it.isLetterOrDigit() || it == '_' }
        val safeId = scopeId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        return "scope_${owner}_${safeType}_${safeId}_${name}"
    }

    fun scopeFlag(scopeType: String, scopeId: String, name: String): Boolean =
        sp.getBoolean(scopeKey(scopeType, scopeId, name), false)

    fun setScopeFlag(scopeType: String, scopeId: String, name: String, enabled: Boolean) {
        sp.edit().putBoolean(scopeKey(scopeType, scopeId, name), enabled).apply()
    }

    fun scopeMutedUntil(scopeType: String, scopeId: String): Long =
        sp.getLong(scopeKey(scopeType, scopeId, "muted_until"), 0L)

    fun setScopeMutedUntil(scopeType: String, scopeId: String, until: Long) {
        sp.edit().putLong(scopeKey(scopeType, scopeId, "muted_until"), until).apply()
    }

    // Sticker preferences are scoped to the signed-in account and remain available offline.
    private fun stickerPreferenceKey(name: String) = scopeKey("account", "sticker_catalog", name)

    fun stickerFavorites(): Set<String> =
        sp.getStringSet(stickerPreferenceKey("favorites"), emptySet())?.toSet().orEmpty()

    fun setStickerFavorite(id: String, enabled: Boolean) {
        if (id.isBlank() || id.length > 48) return
        val updated = stickerFavorites().toMutableSet()
        if (enabled) updated.add(id) else updated.remove(id)
        sp.edit().putStringSet(stickerPreferenceKey("favorites"), updated).apply()
    }

    fun recentStickers(): List<String> =
        sp.getString(stickerPreferenceKey("recent"), "").orEmpty()
            .split('|').filter { it.isNotBlank() }.distinct().take(40)

    fun addRecentSticker(id: String) {
        if (id.isBlank() || id.length > 48 || id.contains('|')) return
        val updated = (listOf(id) + recentStickers().filterNot { it == id }).take(40)
        sp.edit().putString(stickerPreferenceKey("recent"), updated.joinToString("|")).apply()
    }

    // ---- app lock ----
    var lockEnabled by mutableStateOf(sp.contains("pin_hash"))
        private set
    private var _biometricEnabled by mutableStateOf(sp.getBoolean("biometric", false))
    val biometricEnabled: Boolean get() = _biometricEnabled

    val pinSalt: String? get() = sp.getString("pin_salt", null)
    val pinHash: String? get() = sp.getString("pin_hash", null)
    val lockoutUntil: Long get() = sp.getLong("lockout_until", 0L)

    fun enableLock(saltB64: String, hashB64: String) {
        sp.edit()
            .putString("pin_salt", saltB64)
            .putString("pin_hash", hashB64)
            .putInt("failed", 0)
            .putLong("lockout_until", 0L)
            .apply()
        lockEnabled = true
    }

    fun disableLock() {
        sp.edit()
            .remove("pin_salt").remove("pin_hash").remove("failed").remove("lockout_until")
            .putBoolean("biometric", false)
            .apply()
        lockEnabled = false
        _biometricEnabled = false
    }

    fun setBiometricEnabled(v: Boolean) {
        _biometricEnabled = v
        sp.edit().putBoolean("biometric", v).apply()
    }

    fun registerFailure(now: Long) {
        val failed = sp.getInt("failed", 0) + 1
        if (failed >= Rules.MAX_PIN_ATTEMPTS) {
            sp.edit().putInt("failed", 0).putLong("lockout_until", now + Rules.LOCKOUT_MS).apply()
        } else {
            sp.edit().putInt("failed", failed).apply()
        }
    }

    fun resetAttempts() {
        sp.edit().putInt("failed", 0).putLong("lockout_until", 0L).apply()
    }

    /** Emergency wipe of every stored setting, profile and the PIN. */
    fun clearAll() {
        sp.edit().clear().apply()
        runCatching { tokenVault.deleteKey() }
        termsVersion = ""
        termsAcceptedAt = 0L
        displayName = ""
        username = ""
        bio = ""
        _themeMode = 0
        _showLastSeen = true
        _showOnline = true
        _readReceipts = true
        _ghostMode = false
        _hideNotificationContent = false
        lockEnabled = false
        _biometricEnabled = false
        screenProtection = Rules.DEFAULT_SCREEN_PROTECTION
        serverUrl = ""
        accountUsername = ""
        loggedIn = false
    }

    private companion object {
        const val FILE = "nyx_prefs"
    }
}
