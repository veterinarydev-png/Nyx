package com.nyx.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import net.zetetic.database.sqlcipher.SQLiteDatabase
import com.nyx.app.domain.Rules
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * On-device storage. It is also the local cache for server chats: the sync engine writes through the
 * [SyncStore] methods, and the screens only ever read from here.
 */
class LocalChatRepository(
    private val context: Context,
    private var helper: NyxDb,
    private val ownerScope: () -> String = { DEVICE_SCOPE },
) : ChatRepository, SyncStore {

    init {
        // Older app versions stored every account's remote chats in one shared table.
        // Claim those rows only when a valid account is already signed in; otherwise quarantine
        // them until a later server sync can restore the correct account's history.
        val scope = currentScope()
        val legacyOwner = if (scope == DEVICE_SCOPE) LEGACY_UNCLAIMED_SCOPE else scope
        helper.writableDatabase.execSQL(
            "UPDATE conversations SET owner_scope=? WHERE owner_scope='device' AND remote_id IS NOT NULL",
            arrayOf(legacyOwner),
        )
    }

    private fun currentScope(): String = ownerScope().takeIf { it.isNotBlank() } ?: DEVICE_SCOPE

    private val changeCounter = MutableStateFlow(0L)
    override val changes: StateFlow<Long> = changeCounter

    private fun bump() {
        changeCounter.value = changeCounter.value + 1L
    }

    // ---------- reads ----------

    override suspend fun conversations(): List<Conversation> = withContext(Dispatchers.IO) {
        val out = ArrayList<Conversation>()
        helper.readableDatabase.rawQuery(
            "SELECT $CONV_COLUMNS FROM conversations WHERE owner_scope=? ORDER BY pinned DESC, last_message_at DESC",
            arrayOf(currentScope()),
        ).use { c ->
            while (c.moveToNext()) out.add(readConversation(c))
        }
        out
    }

    override suspend fun conversation(id: String): Conversation? = withContext(Dispatchers.IO) {
        findConversation(helper.readableDatabase, id, currentScope())
    }

    override suspend fun messages(conversationId: String): List<Message> = withContext(Dispatchers.IO) {
        val out = ArrayList<Message>()
        helper.readableDatabase.rawQuery(
            "SELECT $MSG_COLUMNS FROM messages WHERE conversation_id=? " +
                "AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?) ORDER BY seq ASC",
            arrayOf(conversationId, currentScope()),
        ).use { c ->
            while (c.moveToNext()) out.add(readMessage(c))
        }
        out
    }

    // ---------- conversations ----------

    override suspend fun ensureSavedMessages(): String = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        val existing = firstString(db, "SELECT id FROM conversations WHERE kind=? AND owner_scope=? LIMIT 1", Conversation.KIND_SAVED, currentScope())
        if (existing != null) return@withContext existing
        val id = UUID.randomUUID().toString()
        insertConversation(db, id, "Saved messages", Conversation.KIND_SAVED)
        bump()
        id
    }

    override suspend fun createDemoConversation(title: String): String = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        insertConversation(db, id, title, Conversation.KIND_DIRECT)
        insertMessage(db, id, false, "Hi! This is a demo conversation.", now - 60_000L, null, 0L)
        insertMessage(db, id, false, "Long-press a message to see the actions.", now - 30_000L, null, 0L)
        val cv = ContentValues().apply { put("unread", 2) }
        db.update("conversations", cv, "id=?", arrayOf(id))
        recomputeTail(db, id)
        bump()
        id
    }

    override suspend fun setPinned(conversationId: String, pinned: Boolean) =
        updateConversation(conversationId) { put("pinned", if (pinned) 1 else 0) }

    override suspend fun setArchived(conversationId: String, archived: Boolean) =
        updateConversation(conversationId) { put("archived", if (archived) 1 else 0) }

    override suspend fun setMutedUntil(conversationId: String, until: Long) =
        updateConversation(conversationId) { put("muted_until", until) }

    override suspend fun setTtlSeconds(conversationId: String, seconds: Int) =
        updateConversation(conversationId) { put("ttl_seconds", seconds) }

    override suspend fun saveDraft(conversationId: String, text: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply { put("draft", text) }
            helper.writableDatabase.update("conversations", cv, "id=? AND owner_scope=?", arrayOf(conversationId, currentScope()))
        }
    }

    override suspend fun markRead(conversationId: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply { put("unread", 0) }
            val rows = helper.writableDatabase.update(
                "conversations", cv, "id=? AND owner_scope=? AND unread>0", arrayOf(conversationId, currentScope()),
            )
            if (rows > 0) bump()
        }
    }

    // ---------- messages ----------

    override suspend fun send(conversationId: String, body: String, replyPreview: String?): Boolean =
        withContext(Dispatchers.IO) {
            val text = body.trim()
            if (text.isEmpty() || text.length > Rules.MAX_MESSAGE_CHARS) return@withContext false
            val db = helper.writableDatabase
            val conv = findConversation(db, conversationId, currentScope()) ?: return@withContext false
            if (!conv.canSend) return@withContext false
            val now = System.currentTimeMillis()
            val expires = if (conv.ttlSeconds > 0) now + conv.ttlSeconds * 1000L else 0L
            val state = if (conv.isRemote) Message.STATE_PENDING else Message.STATE_SYNCED
            insertMessage(db, conversationId, true, text, now, replyPreview, expires, state = state)
            recomputeTail(db, conversationId)
            bump()
            true
        }

    override suspend fun edit(messageId: String, newBody: String): Boolean = withContext(Dispatchers.IO) {
        val text = newBody.trim()
        if (text.isEmpty() || text.length > Rules.MAX_MESSAGE_CHARS) return@withContext false
        val db = helper.writableDatabase
        val m = findMessage(db, messageId) ?: return@withContext false
        val now = System.currentTimeMillis()
        if (!m.fromMe || m.deletedForAll || !Rules.canEdit(m.createdAt, now)) return@withContext false
        val cv = ContentValues().apply {
            put("body", text)
            put("edited_at", now)
            if (m.remoteId != null) put("pending_op", "edit")
        }
        db.update("messages", cv, "id=?", arrayOf(messageId))
        recomputeTail(db, m.conversationId)
        bump()
        true
    }

    override suspend fun deleteForMe(messageId: String) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            val m = findMessage(db, messageId) ?: return@withContext
            db.delete("messages", "id=?", arrayOf(messageId))
            recomputeTail(db, m.conversationId)
            bump()
        }
    }

    override suspend fun deleteForEveryone(messageId: String): Boolean = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        val m = findMessage(db, messageId) ?: return@withContext false
        val now = System.currentTimeMillis()
        if (!m.fromMe || m.deletedForAll || !Rules.canDeleteForEveryone(m.createdAt, now)) {
            return@withContext false
        }
        val cv = ContentValues().apply {
            put("body", "")
            put("deleted_for_all", 1)
            putNull("reaction")
            putNull("reply_preview")
            if (m.remoteId != null) {
                put("pending_op", "delete")
            } else if (m.state == Message.STATE_PENDING) {
                // never reached the server: just cancel the send
                put("state", Message.STATE_SYNCED)
            }
        }
        db.update("messages", cv, "id=?", arrayOf(messageId))
        recomputeTail(db, m.conversationId)
        bump()
        true
    }

    override suspend fun setReaction(messageId: String, emoji: String?) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues()
            if (emoji == null) cv.putNull("reaction") else cv.put("reaction", emoji)
            val db = helper.writableDatabase
            if (findMessage(db, messageId) == null) return@withContext
            db.update(
                "messages", cv,
                "id=? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(messageId, currentScope()),
            )
            bump()
        }
    }

    override suspend fun setStarred(messageId: String, starred: Boolean) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply { put("starred", if (starred) 1 else 0) }
            val db = helper.writableDatabase
            if (findMessage(db, messageId) == null) return@withContext
            db.update(
                "messages", cv,
                "id=? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(messageId, currentScope()),
            )
            bump()
        }
    }

    override suspend fun purgeExpired() {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            val now = System.currentTimeMillis().toString()
            val affected = ArrayList<String>()
            db.rawQuery(
                "SELECT DISTINCT m.conversation_id FROM messages m JOIN conversations c ON c.id=m.conversation_id " +
                    "WHERE m.expires_at > 0 AND m.expires_at <= ? AND c.owner_scope=?",
                arrayOf(now, currentScope()),
            ).use { c ->
                while (c.moveToNext()) affected.add(c.getString(0))
            }
            if (affected.isEmpty()) return@withContext
            db.delete(
                "messages",
                "expires_at > 0 AND expires_at <= ? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(now, currentScope()),
            )
            for (id in affected) recomputeTail(db, id)
            bump()
        }
    }

    override suspend fun wipe() {
        withContext(Dispatchers.IO) {
            helper.close()
            val deleted = context.deleteDatabase(NyxDb.NAME)
            val databasePath = context.getDatabasePath(NyxDb.NAME).absolutePath
            val leftovers = listOf("-wal", "-shm", "-journal")
                .map { java.io.File(databasePath + it) }
                .any { it.exists() }
            check(deleted || (!context.getDatabasePath(NyxDb.NAME).exists() && !leftovers)) {
                "Could not delete the local encrypted database"
            }
            // Invalidate the old passphrase only after the database and sidecars are removed.
            NyxDb.destroyEncryptionKey(context)
            // Keep the repository usable with a fresh key after the emergency wipe.
            helper = NyxDb(context)
        }
        bump()
    }

    // ---------- sync store ----------

    override suspend fun outbox(): List<OutboxItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<OutboxItem>()
        helper.readableDatabase.rawQuery(
            "SELECT m.id, m.client_id, m.body, m.reply_preview, m.remote_id, m.pending_op, c.remote_id " +
                "FROM messages m JOIN conversations c ON c.id = m.conversation_id " +
                "WHERE c.remote_id IS NOT NULL AND c.owner_scope=? AND " +
                "((m.state = 1 AND m.remote_id IS NULL) OR (m.remote_id IS NOT NULL AND m.pending_op IS NOT NULL)) " +
                "ORDER BY m.seq ASC",
            arrayOf(currentScope()),
        ).use { c ->
            while (c.moveToNext()) {
                val remoteMsgId = if (c.isNull(4)) null else c.getString(4)
                val kind = if (remoteMsgId == null) "send" else c.getString(5)
                out.add(
                    OutboxItem(
                        kind = kind,
                        localId = c.getString(0),
                        remoteConvId = c.getString(6),
                        remoteMsgId = remoteMsgId,
                        clientId = c.getString(1),
                        body = c.getString(2),
                        replyPreview = if (c.isNull(3)) null else c.getString(3),
                    ),
                )
            }
        }
        out
    }

    override suspend fun markSent(localId: String, remoteId: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply {
                put("remote_id", remoteId)
                put("state", Message.STATE_SYNCED)
            }
            helper.writableDatabase.update(
                "messages", cv,
                "id=? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(localId, currentScope()),
            )
            bump()
        }
    }

    override suspend fun markFailed(localId: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply { put("state", Message.STATE_FAILED) }
            helper.writableDatabase.update(
                "messages", cv,
                "id=? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(localId, currentScope()),
            )
            bump()
        }
    }

    override suspend fun clearOp(localId: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply { putNull("pending_op") }
            helper.writableDatabase.update(
                "messages", cv,
                "id=? AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
                arrayOf(localId, currentScope()),
            )
        }
    }

    override suspend fun applyConversation(
        remoteId: String,
        status: String,
        requestedByMe: Boolean,
        peerUsername: String,
        peerName: String,
    ) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            val title = peerName.ifBlank { peerUsername }
            val existing = firstString(db, "SELECT id FROM conversations WHERE remote_id=? AND owner_scope=?", remoteId, currentScope())
            if (existing == null) {
                val now = System.currentTimeMillis()
                val incomingRequest = status == Conversation.STATUS_PENDING && !requestedByMe
                val cv = ContentValues().apply {
                    put("id", UUID.randomUUID().toString())
                    put("title", title)
                    put("kind", Conversation.KIND_DIRECT)
                    put("remote_id", remoteId)
                    put("peer_username", peerUsername)
                    put("status", status)
                    put("requested_by_me", if (requestedByMe) 1 else 0)
                    put("owner_scope", currentScope())
                    put("unread", if (incomingRequest) 1 else 0)
                    put("last_message_at", now)
                    put("created_at", now)
                }
                db.insertOrThrow("conversations", null, cv)
            } else {
                val cv = ContentValues().apply {
                    put("title", title)
                    put("peer_username", peerUsername)
                    put("status", status)
                    put("requested_by_me", if (requestedByMe) 1 else 0)
                }
                db.update("conversations", cv, "id=?", arrayOf(existing))
            }
            bump()
        }
    }

    override suspend fun applyMessage(
        remoteId: String,
        remoteConvId: String,
        fromMe: Boolean,
        clientId: String,
        body: String,
        replyPreview: String?,
        createdAt: Long,
        editedAt: Long,
        deleted: Boolean,
        mediaId: String?,
    ) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            val convLocalId = firstString(db, "SELECT id FROM conversations WHERE remote_id=? AND owner_scope=?", remoteConvId, currentScope())
                ?: return@withContext
            val newBody = if (deleted) "" else body

            var found = firstString(db, "SELECT id FROM messages WHERE remote_id=? AND conversation_id=?", remoteId, convLocalId)
            if (found == null && fromMe) {
                found = firstString(db, "SELECT id FROM messages WHERE client_id=? AND conversation_id=?", clientId, convLocalId)
            }

            if (found != null) {
                // Do not overwrite a local edit that has not been pushed yet.
                db.execSQL(
                    "UPDATE messages SET remote_id=?, state=0, " +
                        "body=CASE WHEN pending_op IS NULL THEN ? ELSE body END, " +
                        "edited_at=CASE WHEN pending_op IS NULL THEN ? ELSE edited_at END, " +
                        "deleted_for_all=CASE WHEN pending_op IS NULL THEN ? ELSE deleted_for_all END, " +
                        "media_id=CASE WHEN pending_op IS NULL THEN NULLIF(?, '') ELSE media_id END " +
                        "WHERE id=?",
                    arrayOf<Any>(remoteId, newBody, editedAt, if (deleted) 1 else 0, mediaId ?: "", found),
                )
                if (deleted) {
                    db.execSQL(
                        "UPDATE messages SET reaction=NULL, reply_preview=NULL WHERE id=?",
                        arrayOf<Any>(found),
                    )
                }
            } else {
                var ttl = 0
                db.rawQuery("SELECT ttl_seconds FROM conversations WHERE id=?", arrayOf(convLocalId)).use { c ->
                    if (c.moveToFirst()) ttl = c.getInt(0)
                }
                val now = System.currentTimeMillis()
                val cv = ContentValues().apply {
                    put("id", UUID.randomUUID().toString())
                    put("remote_id", remoteId)
                    put("client_id", if (fromMe) clientId else "r:$remoteId")
                    put("conversation_id", convLocalId)
                    put("from_me", if (fromMe) 1 else 0)
                    put("body", newBody)
                    put("created_at", createdAt)
                    put("edited_at", editedAt)
                    put("deleted_for_all", if (deleted) 1 else 0)
                    if (mediaId == null) putNull("media_id") else put("media_id", mediaId)
                    if (replyPreview == null || deleted) putNull("reply_preview") else put("reply_preview", replyPreview)
                    put("expires_at", if (ttl > 0) now + ttl * 1000L else 0L)
                    put("state", Message.STATE_SYNCED)
                }
                db.insertOrThrow("messages", null, cv)
                if (!fromMe && !deleted) {
                    db.execSQL("UPDATE conversations SET unread = unread + 1 WHERE id=?", arrayOf<Any>(convLocalId))
                }
            }
            recomputeTail(db, convLocalId)
            bump()
        }
    }

    // ---------- helpers ----------

    private suspend fun updateConversation(id: String, fill: ContentValues.() -> Unit) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply(fill)
            helper.writableDatabase.update("conversations", cv, "id=? AND owner_scope=?", arrayOf(id, currentScope()))
            bump()
        }
    }

    private fun firstString(db: SQLiteDatabase, sql: String, vararg args: String): String? =
        db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun insertConversation(db: SQLiteDatabase, id: String, title: String, kind: String) {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id)
            put("title", title)
            put("kind", kind)
            put("last_message_at", now)
            put("created_at", now)
            put("owner_scope", currentScope())
        }
        db.insertOrThrow("conversations", null, cv)
    }

    private fun insertMessage(
        db: SQLiteDatabase,
        conversationId: String,
        fromMe: Boolean,
        body: String,
        createdAt: Long,
        replyPreview: String?,
        expiresAt: Long,
        state: Int = Message.STATE_SYNCED,
    ) {
        val cv = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("client_id", UUID.randomUUID().toString())
            put("conversation_id", conversationId)
            put("from_me", if (fromMe) 1 else 0)
            put("body", body)
            put("created_at", createdAt)
            if (replyPreview == null) putNull("reply_preview") else put("reply_preview", replyPreview)
            put("expires_at", expiresAt)
            put("state", state)
        }
        db.insertOrThrow("messages", null, cv)
    }

    /** Recomputes the preview / timestamp shown in the chat list from the latest remaining message. */
    private fun recomputeTail(db: SQLiteDatabase, conversationId: String) {
        var preview = ""
        var at = 0L
        db.rawQuery(
            "SELECT body, created_at, deleted_for_all FROM messages WHERE conversation_id=? ORDER BY seq DESC LIMIT 1",
            arrayOf(conversationId),
        ).use { c ->
            if (c.moveToFirst()) {
                preview = if (c.getInt(2) == 1) "" else Rules.previewOf(c.getString(0))
                at = c.getLong(1)
            }
        }
        if (at == 0L) {
            db.execSQL(
                "UPDATE conversations SET last_preview='', last_message_at=created_at WHERE id=?",
                arrayOf<Any>(conversationId),
            )
        } else {
            val cv = ContentValues().apply {
                put("last_preview", preview)
                put("last_message_at", at)
            }
            db.update("conversations", cv, "id=?", arrayOf(conversationId))
        }
    }

    private fun findConversation(db: SQLiteDatabase, id: String, scope: String): Conversation? =
        db.rawQuery("SELECT $CONV_COLUMNS FROM conversations WHERE id=? AND owner_scope=?", arrayOf(id, scope)).use { c ->
            if (c.moveToFirst()) readConversation(c) else null
        }

    private fun findMessage(db: SQLiteDatabase, id: String): Message? =
        db.rawQuery(
            "SELECT $MSG_COLUMNS FROM messages WHERE id=? " +
                "AND conversation_id IN (SELECT id FROM conversations WHERE owner_scope=?)",
            arrayOf(id, currentScope()),
        ).use { c ->
            if (c.moveToFirst()) readMessage(c) else null
        }

    private fun readConversation(c: Cursor) = Conversation(
        id = c.getString(0),
        title = c.getString(1),
        kind = c.getString(2),
        pinned = c.getInt(3) == 1,
        archived = c.getInt(4) == 1,
        mutedUntil = c.getLong(5),
        ttlSeconds = c.getInt(6),
        lastMessageAt = c.getLong(7),
        lastPreview = c.getString(8),
        unread = c.getInt(9),
        draft = c.getString(10),
        remoteId = if (c.isNull(11)) null else c.getString(11),
        peerUsername = c.getString(12),
        status = c.getString(13),
        requestedByMe = c.getInt(14) == 1,
    )

    private fun readMessage(c: Cursor) = Message(
        seq = c.getLong(0),
        id = c.getString(1),
        conversationId = c.getString(2),
        fromMe = c.getInt(3) == 1,
        body = c.getString(4),
        createdAt = c.getLong(5),
        editedAt = c.getLong(6),
        deletedForAll = c.getInt(7) == 1,
        replyPreview = if (c.isNull(8)) null else c.getString(8),
        starred = c.getInt(9) == 1,
        reaction = if (c.isNull(10)) null else c.getString(10),
        expiresAt = c.getLong(11),
        remoteId = if (c.isNull(12)) null else c.getString(12),
        state = c.getInt(13),
        pendingOp = if (c.isNull(14)) null else c.getString(14),
        mediaId = if (c.isNull(15)) null else c.getString(15),
    )

    private companion object {
        const val DEVICE_SCOPE = "device"
        const val LEGACY_UNCLAIMED_SCOPE = "legacy-unclaimed"
        const val CONV_COLUMNS =
            "id,title,kind,pinned,archived,muted_until,ttl_seconds,last_message_at,last_preview,unread,draft," +
                "remote_id,peer_username,status,requested_by_me"
        const val MSG_COLUMNS =
            "seq,id,conversation_id,from_me,body,created_at,edited_at,deleted_for_all,reply_preview,starred," +
                "reaction,expires_at,remote_id,state,pending_op,media_id"
    }
}
