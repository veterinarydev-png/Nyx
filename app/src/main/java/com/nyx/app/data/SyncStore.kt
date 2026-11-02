package com.nyx.app.data

/** A change made on this device that still has to be sent to the server. */
data class OutboxItem(
    /** send | edit | delete */
    val kind: String,
    val localId: String,
    val remoteConvId: String,
    val remoteMsgId: String?,
    val clientId: String,
    val body: String,
    val replyPreview: String?,
)

/** What the sync engine needs from local storage. Implemented by [LocalChatRepository]. */
interface SyncStore {
    suspend fun outbox(): List<OutboxItem>
    suspend fun markSent(localId: String, remoteId: String)
    suspend fun markFailed(localId: String)
    suspend fun clearOp(localId: String)

    suspend fun applyConversation(
        remoteId: String,
        status: String,
        requestedByMe: Boolean,
        peerUsername: String,
        peerName: String,
    )

    suspend fun applyMessage(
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
    )
}
