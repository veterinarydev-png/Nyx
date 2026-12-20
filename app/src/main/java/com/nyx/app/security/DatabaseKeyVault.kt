package com.nyx.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps a random SQLCipher passphrase with a non-exportable Android Keystore AES-GCM key.
 * Only the wrapped key is persisted in app-private preferences; the passphrase is never stored
 * as plaintext on disk.
 */
internal class DatabaseKeyVault(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    /** Returns the existing passphrase, or creates one for a database that does not exist yet. */
    fun loadOrCreateForEmptyDatabase(): String {
        return runCatching { loadExisting() }.getOrNull()
            ?: resetAndCreateForPlaintextDatabase()
    }

    /** Returns null only when no wrapped passphrase exists. A broken Keystore entry is an error. */
    fun loadExisting(): String? {
        val encoded = preferences.getString(WRAPPED_KEY_NAME, null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > IV_LENGTH + GCM_TAG_LENGTH_BYTES) {
            "Stored database key is invalid"
        }

        val iv = packed.copyOfRange(0, IV_LENGTH)
        val ciphertext = packed.copyOfRange(IV_LENGTH, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingMasterKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
        )
        val secret = cipher.doFinal(ciphertext)
        try {
            require(secret.size == SECRET_LENGTH_BYTES) { "Stored database key has an invalid length" }
            return secret.toHex()
        } finally {
            secret.fill(0)
        }
    }

    /**
     * Replaces a missing/corrupt wrapped key only when the caller has independently established
     * that the live database is still plaintext (or absent). Never call for an encrypted database.
     */
    fun resetAndCreateForPlaintextDatabase(): String {
        check(preferences.edit().remove(WRAPPED_KEY_NAME).commit()) {
            "Could not reset the wrapped database key"
        }
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) keyStore.deleteEntry(MASTER_KEY_ALIAS)
        return createAndStore()
    }

    fun delete() {
        check(preferences.edit().remove(WRAPPED_KEY_NAME).commit()) {
            "Could not clear the wrapped database key"
        }
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) keyStore.deleteEntry(MASTER_KEY_ALIAS)
    }

    private fun createAndStore(): String {
        val secret = ByteArray(SECRET_LENGTH_BYTES)
        SecureRandom().nextBytes(secret)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
            val packed = cipher.iv + cipher.doFinal(secret)
            val stored = Base64.encodeToString(packed, Base64.NO_WRAP)
            check(preferences.edit().putString(WRAPPED_KEY_NAME, stored).commit()) {
                "Could not persist the wrapped database key"
            }
            return secret.toHex()
        } finally {
            secret.fill(0)
        }
    }

    private fun getExistingMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        return keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Android Keystore database key is missing")
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun ByteArray.toHex(): String {
        val bytes = this
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                val value = byte.toInt() and 0xff
                append(HEX[value ushr 4])
                append(HEX[value and 0x0f])
            }
        }
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS = "nyx_chat_database_master_v1"
        const val PREFERENCES_NAME = "nyx_database_key"
        const val WRAPPED_KEY_NAME = "sqlcipher_passphrase_wrapped"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        const val SECRET_LENGTH_BYTES = 32
        const val HEX = "0123456789abcdef"
    }
}
