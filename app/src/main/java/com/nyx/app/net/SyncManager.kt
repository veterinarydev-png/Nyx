package com.nyx.app.net

import com.nyx.app.data.Prefs
import com.nyx.app.data.SyncStore
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import org.json.JSONException
import org.json.JSONObject

enum class SyncStatus { IDLE, OK, OFFLINE, ERROR }

/**
 * Local-first sync: pushes what was written on this device, then pulls new events from the server
 * and writes them into local storage. Safe to call at any time; it never throws.
 */
class SyncManager(
    private val prefs: Prefs,
    private val api: ServerApi,
    private val store: SyncStore,
) {
    private val mutex = Mutex()
    private val current = MutableStateFlow(SyncStatus.IDLE)
    val status: StateFlow<SyncStatus> = current

    /**
     * Serialize login/logout/session replacement with in-flight sync work. Without this lock,
     * an old account's outbox could race with a newly installed bearer token.
     */
    suspend fun <T> withSessionChange(block: suspend () -> T): T {
        mutex.lock()
        return try {
            block()
        } finally {
            mutex.unlock()
        }
    }

    suspend fun syncOnce() {
        if (!prefs.loggedIn) return
        if (!mutex.tryLock()) return
        try {
            pushOutbox()
            pull()
            current.value = SyncStatus.OK
        } catch (e: ApiException) {
            if (e.code == 401) {
                prefs.clearSession()
                current.value = SyncStatus.IDLE
            } else {
                current.value = SyncStatus.ERROR
            }
        } catch (e: IOException) {
            current.value = SyncStatus.OFFLINE
        } catch (e: JSONException) {
            current.value = SyncStatus.ERROR
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun pushOutbox() {
        for (item in store.outbox()) {
            try {
                when (item.kind) {
                    "send" -> {
                        val body = JSONObject()
                            .put("conv_id", item.remoteConvId)
                            .put("client_id", item.clientId)
                            .put("body", item.body)
                        if (item.replyPreview != null) body.put("reply_preview", item.replyPreview)
                        val r = api.call("POST", "/v1/messages", body)
                        store.markSent(item.localId, r.getString("id"))
                    }
                    "edit" -> {
                        api.call(
                            "POST",
                            "/v1/messages/" + item.remoteMsgId + "/edit",
                            JSONObject().put("body", item.body),
                        )
                        store.clearOp(item.localId)
                    }
                    "delete" -> {
                        api.call("POST", "/v1/messages/" + item.remoteMsgId + "/delete", JSONObject())
                        store.clearOp(item.localId)
                    }
                }
            } catch (e: ApiException) {
                // A client error for this one item means retrying will never help: drop it. Anything else aborts the run.
                val permanent = e.code in 400..499 && e.code != 401 && e.code != 429
                if (!permanent) throw e
                if (item.kind == "send") store.markFailed(item.localId) else store.clearOp(item.localId)
            }
        }
    }

    private suspend fun pull() {
        var cursor = prefs.syncCursor
        while (true) {
            val r = api.call("GET", "/v1/sync?cursor=$cursor")
            val events = r.getJSONArray("events")
            for (i in 0 until events.length()) {
                val e = events.getJSONObject(i)
                val d = e.getJSONObject("data")
                when (e.getString("type")) {
                    "conv" -> store.applyConversation(
                        remoteId = d.getString("id"),
                        status = d.getString("status"),
                        requestedByMe = d.getBoolean("requested_by_me"),
                        peerUsername = d.getString("peer_username"),
                        peerName = d.getString("peer_name"),
                    )
                    "msg" -> store.applyMessage(
                        remoteId = d.getString("id"),
                        remoteConvId = d.getString("conv_id"),
                        fromMe = d.getBoolean("from_me"),
                        clientId = d.getString("client_id"),
                        body = d.getString("body"),
                        replyPreview = if (d.isNull("reply_preview")) null else d.getString("reply_preview"),
                        createdAt = d.getLong("created_at"),
                        editedAt = d.getLong("edited_at"),
                        deleted = d.getBoolean("deleted"),
                        mediaId = if (d.isNull("media_id")) null else d.optString("media_id").takeIf { it.isNotBlank() },
                    )
                }
                cursor = e.getLong("id")
            }
            prefs.syncCursor = cursor
            if (!r.optBoolean("more", false)) break
        }
    }
}
