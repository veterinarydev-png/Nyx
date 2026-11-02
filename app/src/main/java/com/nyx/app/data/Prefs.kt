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
        private set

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

    /** The preference contains ciphertext only; the AES key itself is non-exportable in Android Keystore. */
    val authToken: String?
        get() = sp.getString("auth_token_enc", null)?.let { encrypted ->
            runCatching { tokenVault.decrypt(encrypted) }.getOrNull()
        }

    var syncCursor: Long
        get() = sp.getLong("sync_cursor", 0L)
        set(value) {
            sp.edit().putLong("sync_cursor", value).apply()
        }

    fun saveSession(url: String, token: String, username: String) {
        val encryptedToken = tokenVault.encrypt(token)
        sp.edit()
            .putString("server_url", url)
            .putString("auth_token_enc", encryptedToken)
            .remove("auth_token")
            .putString("account_username", username)
            .putLong("sync_cursor", 0L)
            .apply()
        serverUrl = url
        accountUsername = username
        loggedIn = true
    }

    fun clearSession() {
        sp.edit()
            .remove("auth_token_enc")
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
        private set
    private var _showOnline by mutableStateOf(sp.getBoolean("show_online", true))
    val showOnline: Boolean get() = _showOnline
        private set
    private var _readReceipts by mutableStateOf(sp.getBoolean("read_receipts", true))
    val readReceipts: Boolean get() = _readReceipts
        private set
    private var _ghostMode by mutableStateOf(sp.getBoolean("ghost_mode", false))
    val ghostMode: Boolean get() = _ghostMode
        private set
    private var _hideNotificationContent by mutableStateOf(sp.getBoolean("hide_notif_content", false))
    val hideNotificationContent: Boolean get() = _hideNotificationContent
        private set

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

    // ---- app lock ----
    var lockEnabled by mutableStateOf(sp.contains("pin_hash"))
        private set
    var biometricEnabled by mutableStateOf(sp.getBoolean("biometric", false))
        private set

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
        biometricEnabled = false
    }

    fun setBiometricEnabled(v: Boolean) {
        biometricEnabled = v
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
        biometricEnabled = false
        screenProtection = Rules.DEFAULT_SCREEN_PROTECTION
        serverUrl = ""
        accountUsername = ""
        loggedIn = false
    }

    private companion object {
        const val FILE = "nyx_prefs"
    }
}
