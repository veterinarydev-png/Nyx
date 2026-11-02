package com.nyx.app.data

data class Conversation(
    val id: String,
    val title: String,
    val kind: String,
    val pinned: Boolean,
    val archived: Boolean,
    val mutedUntil: Long,
    val ttlSeconds: Int,
    val lastMessageAt: Long,
    val lastPreview: String,
    val unread: Int,
    val draft: String,
    /** Server id of the chat; null for chats that only exist on this device. */
    val remoteId: String?,
    val peerUsername: String,
    /** active | pending | rejected | blocked */
    val status: String,
    val requestedByMe: Boolean,
) {
    val isSaved: Boolean get() = kind == KIND_SAVED
    val isRemote: Boolean get() = remoteId != null
    val canSend: Boolean get() = status == STATUS_ACTIVE

    fun isMuted(now: Long): Boolean = mutedUntil > now

    companion object {
        const val KIND_SAVED = "saved"
        const val KIND_DIRECT = "direct"
        const val STATUS_ACTIVE = "active"
        const val STATUS_PENDING = "pending"
        const val STATUS_REJECTED = "rejected"
        const val STATUS_BLOCKED = "blocked"
    }
}

data class Message(
    val seq: Long,
    val id: String,
    val conversationId: String,
    val fromMe: Boolean,
    val body: String,
    val createdAt: Long,
    val editedAt: Long,
    val deletedForAll: Boolean,
    val replyPreview: String?,
    val starred: Boolean,
    val reaction: String?,
    val expiresAt: Long,
    val remoteId: String?,
    /** 0 = synced or local only, 1 = waiting to be sent, 2 = failed */
    val state: Int,
    /** edit | delete | null: a change waiting to be pushed to the server */
    val pendingOp: String?,
    val mediaId: String? = null,
) {
    companion object {
        const val STATE_SYNCED = 0
        const val STATE_PENDING = 1
        const val STATE_FAILED = 2
    }
}
