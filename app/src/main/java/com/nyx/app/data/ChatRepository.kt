package com.nyx.app.data

import kotlinx.coroutines.flow.StateFlow

/**
 * The only door between the UI and message storage.
 * [LocalChatRepository] works fully on-device. A remote backend can later be added by implementing
 * this same interface (sync, delivery, accounts) without touching the screens.
 */
interface ChatRepository {
    /** Increments after every write; screens re-query when it changes. */
    val changes: StateFlow<Long>

    suspend fun conversations(): List<Conversation>
    suspend fun conversation(id: String): Conversation?
    suspend fun messages(conversationId: String): List<Message>

    /** Returns the id of the "saved messages" chat (chat with yourself), creating it if needed. */
    suspend fun ensureSavedMessages(): String

    /** Debug helper: a fake contact with two incoming messages, to exercise the UI. */
    suspend fun createDemoConversation(title: String): String

    suspend fun send(conversationId: String, body: String, replyPreview: String?): Boolean
    suspend fun edit(messageId: String, newBody: String): Boolean
    suspend fun deleteForMe(messageId: String)
    suspend fun deleteForEveryone(messageId: String): Boolean
    suspend fun setReaction(messageId: String, emoji: String?)
    suspend fun setStarred(messageId: String, starred: Boolean)

    suspend fun setPinned(conversationId: String, pinned: Boolean)
    suspend fun setArchived(conversationId: String, archived: Boolean)
    suspend fun setMutedUntil(conversationId: String, until: Long)
    suspend fun setTtlSeconds(conversationId: String, seconds: Int)
    suspend fun saveDraft(conversationId: String, text: String)
    suspend fun markRead(conversationId: String)

    /** Removes disappearing messages whose time is up. */
    suspend fun purgeExpired()

    /** Emergency wipe: deletes the whole local database. */
    suspend fun wipe()
}
