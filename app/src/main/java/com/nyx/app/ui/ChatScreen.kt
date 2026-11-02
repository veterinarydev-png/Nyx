package com.nyx.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import com.nyx.app.R
import com.nyx.app.data.Conversation
import com.nyx.app.data.Message
import com.nyx.app.domain.Rules
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val REACTIONS = listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    container: AppContainer,
    conversationId: String,
    onBack: () -> Unit,
) {
    val chats = container.chats
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick by chats.changes.collectAsState()
    val activeChatScope = container.prefs.localChatScope

    val conv by produceState<Conversation?>(null, conversationId, tick, activeChatScope) {
        chats.purgeExpired()
        value = chats.conversation(conversationId)
    }
    val messages by produceState(emptyList<Message>(), conversationId, tick, activeChatScope) {
        value = chats.messages(conversationId)
    }

    var input by rememberSaveable { mutableStateOf("") }
    var draftLoaded by rememberSaveable { mutableStateOf(false) }
    var replyTo by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }
    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var reactFor by remember { mutableStateOf<Message?>(null) }
    var reportOpen by rememberSaveable { mutableStateOf(false) }
    var stickerPickerOpen by rememberSaveable { mutableStateOf(false) }
    var reportReason by rememberSaveable { mutableStateOf("مضايقة أو إساءة") }
    var reportDetails by rememberSaveable { mutableStateOf("") }
    var reportMessageId by rememberSaveable { mutableStateOf("") }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val remoteId = conv?.remoteId
        if (uri != null && remoteId != null) {
            scope.launch {
                try { container.online.sendAttachment(context, remoteId, uri); Toast.makeText(context, "تم إرسال المرفق", Toast.LENGTH_SHORT).show() }
                catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
            }
        } else if (uri != null) Toast.makeText(context, "المرفقات تتطلب محادثة متصلة بالسيرفر", Toast.LENGTH_LONG).show()
    }

    val savedTitle = stringResource(R.string.saved_messages)
    val listState = rememberLazyListState()

    // Restore the saved draft once.
    LaunchedEffect(conv?.id) {
        val c = conv
        if (c != null && !draftLoaded) {
            input = c.draft
            draftLoaded = true
        }
    }

    // Save the draft shortly after typing stops.
    LaunchedEffect(input, draftLoaded, editing) {
        if (draftLoaded && editing == null) {
            delay(400)
            chats.saveDraft(conversationId, input)
        }
    }

    LaunchedEffect(conversationId, messages.size) {
        chats.markRead(conversationId)
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun submit() {
        val text = input.trim()
        if (text.isEmpty()) return
        val toEdit = editing
        val quoted = replyTo
        scope.launch {
            if (toEdit != null) {
                val ok = chats.edit(toEdit.id, text)
                if (!ok) Toast.makeText(context, R.string.edit_not_allowed, Toast.LENGTH_SHORT).show()
                editing = null
            } else {
                chats.send(conversationId, text, quoted?.let { Rules.previewOf(it.body) })
                replyTo = null
            }
            input = ""
            container.sync.syncOnce()
        }
    }

    fun respond(action: String) {
        val remoteId = conv?.remoteId ?: return
        scope.launchOnline(context) { container.online.respond(remoteId, action) }
    }

    val current = conv

    Scaffold(
        topBar = {
            NyxTopBar(
                title = if (current == null) "" else if (current.isSaved) savedTitle else current.title,
                onBack = onBack,
                actions = {
                    if (current?.isRemote == true && !current.isSaved) {
                        TextButton(onClick = { reportOpen = true }) { Text("إبلاغ") }
                    }
                    if (current != null && current.ttlSeconds > 0) Text(text = "\u23F1  ")
                },
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                if (current != null && current.status == Conversation.STATUS_PENDING && !current.requestedByMe) {
                    RequestBar(
                        name = current.title,
                        onAccept = { respond("accept") },
                        onReject = { respond("reject") },
                        onBlock = { respond("block") },
                    )
                } else if (current != null && !current.canSend) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = stringResource(
                                if (current.status == Conversation.STATUS_PENDING) {
                                    R.string.waiting_note
                                } else {
                                    R.string.chat_closed_note
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                } else {
                    val banner = editing ?: replyTo
                    if (banner != null) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(if (editing != null) R.string.editing else R.string.replying) +
                                        ": " + Rules.previewOf(banner.body, 40),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = {
                                    if (editing != null) input = ""
                                    editing = null
                                    replyTo = null
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (current?.isRemote == true && current.canSend) {
                            TextButton(onClick = { stickerPickerOpen = true }) { Text("ستيكر") }
                            IconButton(onClick = { attachmentPicker.launch("*/*") }) {
                                Icon(Icons.Filled.AttachFile, contentDescription = "إرفاق ملف")
                            }
                        }
                        OutlinedTextField(
                            value = input,
                            onValueChange = { if (it.length <= Rules.MAX_MESSAGE_CHARS) input = it },
                            placeholder = { Text(stringResource(R.string.type_message)) },
                            maxLines = 5,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { submit() }, enabled = input.isNotBlank()) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.send),
                            )
                        }
                    }
                    if (current?.isRemote == true && current.canSend && !current.isSaved) {
                        LocationShareControls(
                            container = container,
                            scopeType = "direct",
                            scopeId = current.remoteId.orEmpty(),
                            sendOneShot = { marker ->
                                container.api.call(
                                    "POST", "/v1/messages",
                                    org.json.JSONObject()
                                        .put("conv_id", current.remoteId)
                                        .put("client_id", java.util.UUID.randomUUID().toString())
                                        .put("body", marker),
                                )
                                container.sync.syncOnce()
                            },
                        )
                    }
                }
            }
        },
    ) { inner ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(inner),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(messages, key = { it.seq }) { m ->
                MessageBubble(
                    message = m,
                    onClick = { if (m.mediaId != null) scope.launch {
                        try { container.online.downloadAttachment(context, m.mediaId) }
                        catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
                    } },
                    onLongPress = { actionsFor = m },
                )
            }
        }
    }

    if (stickerPickerOpen) {
        StickerPickerDialog(
            prefs = container.prefs,
            onDismiss = { stickerPickerOpen = false },
            onSelected = { sticker ->
                stickerPickerOpen = false
                scope.launch {
                    chats.send(conversationId, StickerCatalog.payload(sticker), null)
                    container.sync.syncOnce()
                }
            },
        )
    }

    actionsFor?.let { m ->
        val now = System.currentTimeMillis()
        AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { actionsFor = null },
            title = { Text(stringResource(R.string.message_actions)) },
            text = {
                Column {
                    if (!m.deletedForAll) {
                        ActionRow(R.string.reply) {
                            replyTo = m
                            editing = null
                            actionsFor = null
                        }
                        ActionRow(R.string.copy) {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("message", m.body))
                            actionsFor = null
                        }
                        ActionRow(R.string.react) {
                            reactFor = m
                            actionsFor = null
                        }
                        ActionRow(if (m.starred) R.string.unstar else R.string.star) {
                            scope.launch { chats.setStarred(m.id, !m.starred) }
                            actionsFor = null
                        }
                        if (m.fromMe && Rules.canEdit(m.createdAt, now)) {
                            ActionRow(R.string.edit) {
                                editing = m
                                replyTo = null
                                input = m.body
                                actionsFor = null
                            }
                        }
                    }
                    ActionRow(R.string.delete_for_me) {
                        scope.launch { chats.deleteForMe(m.id) }
                        actionsFor = null
                    }
                    if (m.remoteId != null && !m.deletedForAll) {
                        TextButton(onClick = {
                            reportMessageId = m.remoteId
                            reportOpen = true
                            actionsFor = null
                        }) { Text("إبلاغ عن الرسالة") }
                    }
                    if (m.fromMe && !m.deletedForAll && Rules.canDeleteForEveryone(m.createdAt, now)) {
                        ActionRow(R.string.delete_for_everyone) {
                            scope.launch {
                                chats.deleteForEveryone(m.id)
                                container.sync.syncOnce()
                            }
                            actionsFor = null
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionsFor = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (reportOpen) {
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { reportMessageId = ""; reportOpen = false },
            title = { Text(if (reportMessageId.isBlank()) "الإبلاغ عن المحادثة" else "الإبلاغ عن الرسالة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reportReason,
                        onValueChange = { reportReason = it.take(60) },
                        label = { Text("سبب البلاغ") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = reportDetails,
                        onValueChange = { reportDetails = it.take(2000) },
                        label = { Text("تفاصيل إضافية") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val remoteId = conv?.remoteId
                    if (remoteId == null || reportReason.isBlank()) {
                        Toast.makeText(context, "لا يمكن إرسال البلاغ لهذه المحادثة", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            try {
                                container.api.call(
                                    "POST", "/v1/reports",
                                    org.json.JSONObject()
                                        .put("conversation_id", remoteId)
                                        .put("message_id", reportMessageId)
                                        .put("reason", reportReason.trim())
                                        .put("details", reportDetails.trim()),
                                )
                                Toast.makeText(context, "تم إرسال البلاغ للمراجعة", Toast.LENGTH_SHORT).show()
                                reportDetails = ""
                                reportMessageId = ""
                                reportOpen = false
                            } catch (e: Exception) {
                                Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }, enabled = reportReason.isNotBlank()) { Text("إرسال") }
            },
            dismissButton = { TextButton(onClick = { reportMessageId = ""; reportOpen = false }) { Text("إلغاء") } },
        )
    }

    reactFor?.let { m ->
        AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { reactFor = null },
            title = { Text(stringResource(R.string.react)) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    REACTIONS.forEach { emoji ->
                        TextButton(onClick = {
                            scope.launch { chats.setReaction(m.id, if (m.reaction == emoji) null else emoji) }
                            reactFor = null
                        }) {
                            Text(text = emoji, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reactFor = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun RequestBar(
    name: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onBlock: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.request_banner, name))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAccept) { Text(stringResource(R.string.accept)) }
                TextButton(onClick = onReject) { Text(stringResource(R.string.reject)) }
                TextButton(onClick = onBlock) { Text(stringResource(R.string.block)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(message: Message, onClick: () -> Unit, onLongPress: () -> Unit) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = if (message.fromMe) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (message.fromMe) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier
                .widthIn(max = 300.dp)
                .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val quote = message.replyPreview
                if (!quote.isNullOrEmpty()) {
                    Text(
                        text = quote,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (message.deletedForAll) {
                    Text(
                        text = stringResource(R.string.message_deleted),
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (message.mediaId != null) {
                        Text(text = "📎 مرفق · اضغط للفتح", color = MaterialTheme.colorScheme.primary)
                    }
                    val sticker = StickerCatalog.decode(message.body)
                    val location = if (message.body.startsWith("NYX_LOCATION:")) {
                        runCatching { org.json.JSONObject(message.body.removePrefix("NYX_LOCATION:")) }.getOrNull()
                    } else null
                    if (sticker != null) {
                        if (sticker.openMojiCode != null) {
                            OpenMojiStickerImage(sticker, Modifier.size(104.dp), large = true)
                        } else {
                            Text(sticker.emoji, style = MaterialTheme.typography.displayLarge)
                        }
                        Text(sticker.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (location != null) {
                        val lat = location.optDouble("lat", Double.NaN)
                        val lon = location.optDouble("lon", Double.NaN)
                        TextButton(onClick = {
                            if (lat.isFinite() && lon.isFinite()) runCatching {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)))
                            }
                        }) { Text("📍 موقع على الخريطة") }
                    } else if (message.body.isNotBlank()) Text(text = message.body)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (message.starred) Text(text = "\u2605", style = MaterialTheme.typography.labelSmall)
                    if (message.editedAt > 0L && !message.deletedForAll) {
                        Text(
                            text = stringResource(R.string.edited),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = formatStamp(message.createdAt, now),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (message.state == Message.STATE_PENDING) {
                        Text(text = "\u23F3", style = MaterialTheme.typography.labelSmall)
                    } else if (message.state == Message.STATE_FAILED) {
                        Text(text = "\u26A0", style = MaterialTheme.typography.labelSmall)
                    }
                    val reaction = message.reaction
                    if (reaction != null) Text(text = reaction)
                }
            }
        }
    }
}
