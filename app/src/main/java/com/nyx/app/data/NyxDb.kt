package com.nyx.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local SQLite store. Planned upgrade (per spec): Room + SQLCipher with the key in Android Keystore.
 * The rest of the app only talks to [ChatRepository], so swapping this out is isolated.
 */
class NyxDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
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

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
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

    companion object {
        const val NAME = "nyx.db"
        const val VERSION = 4
    }
}
