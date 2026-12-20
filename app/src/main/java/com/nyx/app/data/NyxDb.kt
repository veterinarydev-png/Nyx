package com.nyx.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase as AndroidSQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper as AndroidSQLiteOpenHelper
import android.system.ErrnoException
import android.system.Os
import com.nyx.app.security.DatabaseKeyVault
import java.io.File
import java.io.RandomAccessFile
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper as SQLCipherOpenHelper

/**
 * Local chat database. SQLCipher encrypts every database page; its random passphrase is wrapped
 * by an AES-GCM key held in Android Keystore.
 */
class NyxDb private constructor(context: Context, passphrase: String) :
    SQLCipherOpenHelper(
        context,
        NAME,
        passphrase,
        null,
        VERSION,
        0,
        null,
        null,
        false,
    ) {

    constructor(context: Context) : this(
        context.applicationContext,
        NyxDatabaseEncryption.prepare(context.applicationContext),
    )

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        upgradeSchema(db, oldVersion, newVersion)
    }

    companion object {
        const val NAME = "nyx.db"
        const val VERSION = 4

        /** Called only after the live database file has been deleted successfully. */
        fun destroyEncryptionKey(context: Context) {
            DatabaseKeyVault(context.applicationContext).delete()
        }

        private fun createSchema(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE conversations (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    pinned INTEGER NOT NULL DEFAULT 0,
                    archived INTEGER NOT NULL DEFAULT 0,
                    muted_until INTEGER NOT NULL DEFAULT 0,
                    ttl_seconds INTEGER NOT NULL DEFAULT 0,
                    last_message_at INTEGER NOT NULL DEFAULT 0,
                    last_preview TEXT NOT NULL DEFAULT '',
                    unread INTEGER NOT NULL DEFAULT 0,
                    draft TEXT NOT NULL DEFAULT '',
                    created_at INTEGER NOT NULL,
                    remote_id TEXT,
                    peer_username TEXT NOT NULL DEFAULT '',
                    status TEXT NOT NULL DEFAULT 'active',
                    requested_by_me INTEGER NOT NULL DEFAULT 0,
                    owner_scope TEXT NOT NULL DEFAULT 'device'
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE messages (
                    seq INTEGER PRIMARY KEY AUTOINCREMENT,
                    id TEXT NOT NULL UNIQUE,
                    conversation_id TEXT NOT NULL,
                    client_id TEXT NOT NULL UNIQUE,
                    from_me INTEGER NOT NULL,
                    body TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    edited_at INTEGER NOT NULL DEFAULT 0,
                    deleted_for_all INTEGER NOT NULL DEFAULT 0,
                    reply_preview TEXT,
                    starred INTEGER NOT NULL DEFAULT 0,
                    reaction TEXT,
                    expires_at INTEGER NOT NULL DEFAULT 0,
                    remote_id TEXT,
                    state INTEGER NOT NULL DEFAULT 0,
                    pending_op TEXT,
                    media_id TEXT,
                    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX idx_messages_conv ON messages(conversation_id, seq)")
            db.execSQL("CREATE UNIQUE INDEX idx_conv_remote ON conversations(remote_id)")
            db.execSQL("CREATE UNIQUE INDEX idx_msg_remote ON messages(remote_id)")
        }

        private fun upgradeSchema(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            require(oldVersion <= newVersion) { "Database downgrade is not supported" }
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN remote_id TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN peer_username TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN status TEXT NOT NULL DEFAULT 'active'")
                db.execSQL("ALTER TABLE conversations ADD COLUMN requested_by_me INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN remote_id TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN state INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN pending_op TEXT")
                db.execSQL("CREATE UNIQUE INDEX idx_conv_remote ON conversations(remote_id)")
                db.execSQL("CREATE UNIQUE INDEX idx_msg_remote ON messages(remote_id)")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE messages ADD COLUMN media_id TEXT")
            }
            if (oldVersion < 4) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN owner_scope TEXT NOT NULL DEFAULT 'device'")
            }
        }
    }
}

/**
 * Performs a one-time, crash-safe conversion of the previously plaintext SQLite database.
 * The original file stays in place until the encrypted copy passes an integrity check. A single
 * same-directory POSIX rename then atomically replaces it.
 */
private object NyxDatabaseEncryption {
    private const val SQLITE_HEADER = "SQLite format 3\u0000"
    private const val ENCRYPTED_TEMP_SUFFIX = ".sqlcipher-migration"

    fun prepare(context: Context): String {
        System.loadLibrary("sqlcipher")
        val databaseFile = context.getDatabasePath(NyxDb.NAME)
        check(databaseFile.parentFile?.let { it.exists() || it.mkdirs() } == true) {
            "Could not create the database directory"
        }
        val temporaryFile = File(databaseFile.parentFile, databaseFile.name + ENCRYPTED_TEMP_SUFFIX)
        val keyVault = DatabaseKeyVault(context)

        if (!databaseFile.exists()) {
            removeDatabaseSidecars(databaseFile)
            removeDatabaseSidecars(temporaryFile)
            deleteIfPresent(temporaryFile)
            return keyVault.loadOrCreateForEmptyDatabase()
        }

        if (isPlaintextSQLite(databaseFile)) {
            val passphrase = runCatching { keyVault.loadExisting() }.getOrNull()
                ?: keyVault.resetAndCreateForPlaintextDatabase()
            deleteIfPresent(temporaryFile)
            removeDatabaseSidecars(temporaryFile)
            migratePlaintextDatabase(context, databaseFile, temporaryFile, passphrase)
            return passphrase
        }

        val passphrase = keyVault.loadExisting()
            ?: throw IllegalStateException(
                "Encrypted Nyx database exists but its Android Keystore key is unavailable. " +
                    "The database was preserved; do not delete it.",
            )
        deleteIfPresent(temporaryFile)
        removeDatabaseSidecars(temporaryFile)
        verifyEncryptedDatabase(databaseFile, passphrase)
        return passphrase
    }

    private fun migratePlaintextDatabase(
        context: Context,
        plaintextFile: File,
        encryptedTemporaryFile: File,
        passphrase: String,
    ) {
        // Apply any older schema upgrades using the original Android SQLite engine first.
        val legacyHelper = LegacyPlaintextNyxDbHelper(context)
        val legacyVersion = try {
            legacyHelper.writableDatabase.version
        } finally {
            legacyHelper.close()
        }
        check(legacyVersion == NyxDb.VERSION) {
            "Legacy database schema could not be upgraded safely"
        }

        val source = SQLiteDatabase.openDatabase(
            plaintextFile.absolutePath,
            ByteArray(0),
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null,
            null,
        )
        var targetAttached = false
        try {
            val checkpointResult = source.rawQuery(
                "PRAGMA wal_checkpoint(FULL)",
                emptyArray<String>(),
            ).use { cursor ->
                check(cursor.moveToFirst() && cursor.columnCount >= 3) {
                    "WAL checkpoint did not return its status"
                }
                Triple(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
            }
            SqliteMigrationGuards.requireCompleteWalCheckpoint(
                busy = checkpointResult.first,
                logFrames = checkpointResult.second,
                checkpointedFrames = checkpointResult.third,
            )

            val journalMode = source.rawQuery(
                "PRAGMA journal_mode=DELETE",
                emptyArray<String>(),
            ).use { cursor ->
                check(cursor.moveToFirst()) { "SQLite did not return the journal mode" }
                cursor.getString(0)
            }
            SqliteMigrationGuards.requireDeleteJournalMode(journalMode)

            val attach = source.compileStatement("ATTACH DATABASE ? AS encrypted KEY ?")
            try {
                attach.bindString(1, encryptedTemporaryFile.absolutePath)
                attach.bindString(2, passphrase)
                attach.execute()
                targetAttached = true
            } finally {
                attach.close()
            }

            source.rawQuery("SELECT sqlcipher_export('encrypted')", emptyArray<String>()).use { cursor ->
                check(cursor.moveToFirst()) { "SQLCipher did not export the legacy database" }
            }
            source.execSQL("PRAGMA encrypted.user_version = ${NyxDb.VERSION}")
            source.rawQuery("PRAGMA encrypted.integrity_check", emptyArray<String>()).use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0) == "ok") {
                    "Encrypted database integrity check failed"
                }
            }
            source.execSQL("DETACH DATABASE encrypted")
            targetAttached = false
        } finally {
            if (targetAttached) runCatching { source.execSQL("DETACH DATABASE encrypted") }
            source.close()
        }

        // The source connection is closed before inspecting sidecars. Never unlink a WAL
        // containing frames that were not checkpointed into the database file.
        SqliteMigrationGuards.requireNoPendingWal(
            File(plaintextFile.absolutePath + "-wal"),
        )
        SqliteMigrationGuards.requireNoPendingWal(
            File(encryptedTemporaryFile.absolutePath + "-wal"),
        )
        removeDatabaseSidecars(encryptedTemporaryFile)
        removeDatabaseSidecars(plaintextFile)
        verifyEncryptedDatabase(encryptedTemporaryFile, passphrase)

        // The temporary encrypted file is in the same directory, so rename is atomic on Android.
        try {
            Os.rename(encryptedTemporaryFile.absolutePath, plaintextFile.absolutePath)
        } catch (error: ErrnoException) {
            throw IllegalStateException(
                "Could not atomically replace the plaintext database; the original was retained",
                error,
            )
        }

        removeDatabaseSidecars(plaintextFile)
        verifyEncryptedDatabase(plaintextFile, passphrase)
    }

    private fun verifyEncryptedDatabase(file: File, passphrase: String) {
        check(file.exists() && file.length() > 0L) { "Encrypted database file is missing or empty" }
        check(!isPlaintextSQLite(file)) { "Database conversion did not produce encrypted content" }

        val database = SQLiteDatabase.openDatabase(
            file.absolutePath,
            passphrase.toByteArray(Charsets.UTF_8),
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null,
            null,
        )
        try {
            val integrity = database.rawQuery("PRAGMA integrity_check", emptyArray<String>()).use { cursor ->
                check(cursor.moveToFirst()) { "Database integrity check returned no result" }
                cursor.getString(0)
            }
            check(integrity == "ok") { "Database integrity check failed" }
            check(database.version == NyxDb.VERSION) { "Encrypted database schema version is invalid" }
        } finally {
            database.close()
        }
    }

    private fun isPlaintextSQLite(file: File): Boolean {
        if (!file.isFile || file.length() < SQLITE_HEADER.length) return false
        return runCatching {
            RandomAccessFile(file, "r").use { handle ->
                val header = ByteArray(SQLITE_HEADER.length)
                handle.readFully(header)
                String(header, Charsets.US_ASCII) == SQLITE_HEADER
            }
        }.getOrDefault(false)
    }

    private fun deleteIfPresent(file: File) {
        check(!file.exists() || file.delete()) { "Could not remove stale database file: ${file.name}" }
    }

    private fun removeDatabaseSidecars(file: File) {
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            val sidecar = File(file.absolutePath + suffix)
            check(!sidecar.exists() || sidecar.delete()) {
                "Could not remove stale database sidecar: ${sidecar.name}"
            }
        }
    }
}

/** Used only to upgrade an existing plaintext database before it is exported to SQLCipher. */
private class LegacyPlaintextNyxDbHelper(context: Context) :
    AndroidSQLiteOpenHelper(context, NyxDb.NAME, null, NyxDb.VERSION) {

    override fun onConfigure(db: AndroidSQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: AndroidSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE conversations (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                kind TEXT NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                muted_until INTEGER NOT NULL DEFAULT 0,
                ttl_seconds INTEGER NOT NULL DEFAULT 0,
                last_message_at INTEGER NOT NULL DEFAULT 0,
                last_preview TEXT NOT NULL DEFAULT '',
                unread INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                remote_id TEXT,
                peer_username TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'active',
                requested_by_me INTEGER NOT NULL DEFAULT 0,
                owner_scope TEXT NOT NULL DEFAULT 'device'
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                seq INTEGER PRIMARY KEY AUTOINCREMENT,
                id TEXT NOT NULL UNIQUE,
                conversation_id TEXT NOT NULL,
                client_id TEXT NOT NULL UNIQUE,
                from_me INTEGER NOT NULL,
                body TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                edited_at INTEGER NOT NULL DEFAULT 0,
                deleted_for_all INTEGER NOT NULL DEFAULT 0,
                reply_preview TEXT,
                starred INTEGER NOT NULL DEFAULT 0,
                reaction TEXT,
                expires_at INTEGER NOT NULL DEFAULT 0,
                remote_id TEXT,
                state INTEGER NOT NULL DEFAULT 0,
                pending_op TEXT,
                media_id TEXT,
                FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_messages_conv ON messages(conversation_id, seq)")
        db.execSQL("CREATE UNIQUE INDEX idx_conv_remote ON conversations(remote_id)")
        db.execSQL("CREATE UNIQUE INDEX idx_msg_remote ON messages(remote_id)")
    }

    override fun onUpgrade(db: AndroidSQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN remote_id TEXT")
            db.execSQL("ALTER TABLE conversations ADD COLUMN peer_username TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conversations ADD COLUMN status TEXT NOT NULL DEFAULT 'active'")
            db.execSQL("ALTER TABLE conversations ADD COLUMN requested_by_me INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE messages ADD COLUMN remote_id TEXT")
            db.execSQL("ALTER TABLE messages ADD COLUMN state INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE messages ADD COLUMN pending_op TEXT")
            db.execSQL("CREATE UNIQUE INDEX idx_conv_remote ON conversations(remote_id)")
            db.execSQL("CREATE UNIQUE INDEX idx_msg_remote ON messages(remote_id)")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE messages ADD COLUMN media_id TEXT")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN owner_scope TEXT NOT NULL DEFAULT 'device'")
        }
    }
}
