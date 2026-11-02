package com.nyx.app.domain

import java.security.MessageDigest
import java.util.Locale

/** Pure business rules (no Android imports) so they can be unit-tested on the JVM. */
object Rules {
    /** Placeholder terms version until the legal team provides the real text. */
    const val TERMS_VERSION = "draft-0"

    const val EDIT_WINDOW_MS = 15L * 60L * 1000L
    const val DELETE_FOR_ALL_WINDOW_MS = (2L * 24L + 12L) * 60L * 60L * 1000L
    const val MAX_MESSAGE_CHARS = 100_000
    const val MAX_PIN_ATTEMPTS = 5
    const val LOCKOUT_MS = 30_000L
    const val MUTE_FOREVER = Long.MAX_VALUE

    /** Screen protection is mandatory: never expose Nyx content in captures or the Recents preview. */
    const val DEFAULT_SCREEN_PROTECTION = true

    private val USERNAME_REGEX = Regex("^[A-Za-z0-9_]{3,20}$")

    fun isValidUsername(value: String): Boolean = USERNAME_REGEX.matches(value)

    fun isValidDisplayName(value: String): Boolean = value.trim().length in 1..50

    fun isValidPin(value: String): Boolean = value.length in 4..8 && value.all { it in '0'..'9' }

    fun normalizeServerUrl(value: String): String = value.trim().trimEnd('/')

    /**
     * Stable, non-reversible local database partition for a server account.
     * A username on a different server must never share the same local chat cache.
     */
    fun chatDataScope(serverUrl: String, username: String): String {
        val identity = normalizeServerUrl(serverUrl).lowercase(Locale.ROOT) +
            "\u0000" + username.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return "account_$hex"
    }

    fun isValidServerUrl(value: String): Boolean {
        val v = normalizeServerUrl(value)
        return v.startsWith("https://") && v.length in 12..200 && v.none { it.isWhitespace() }
    }

    fun isValidPassword(value: String): Boolean = value.length in 8..128

    fun canEdit(createdAt: Long, now: Long): Boolean = now - createdAt in 0L..EDIT_WINDOW_MS

    fun canDeleteForEveryone(createdAt: Long, now: Long): Boolean =
        now - createdAt in 0L..DELETE_FOR_ALL_WINDOW_MS

    fun previewOf(body: String, max: Int = 80): String {
        val oneLine = body.replace('\n', ' ').trim()
        return if (oneLine.length <= max) oneLine else oneLine.take(max) + "…"
    }
}
