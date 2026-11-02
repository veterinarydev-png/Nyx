package com.nyx.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import com.nyx.app.BuildConfig
import com.nyx.app.R
import com.nyx.app.data.Conversation
import com.nyx.app.domain.Rules
import kotlinx.coroutines.launch

private const val HOUR_MS = 3_600_000L

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(
    container: AppContainer,
    onOpenChat: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFeatures: () -> Unit,
) {
    val chats = container.chats
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick by chats.changes.collectAsState()
    val all by produceState(emptyList<Conversation>(), tick) {
        chats.purgeExpired()
        value = chats.conversations()
    }

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Conversation?>(null) }
    var muteFor by remember { mutableStateOf<Conversation?>(null) }
    var ttlFor by remember { mutableStateOf<Conversation?>(null) }
    var showNewChat by remember { mutableStateOf(false) }

    val savedTitle = stringResource(R.string.saved_messages)
    val now = System.currentTimeMillis()

    fun titleOf(c: Conversation): String = if (c.isSaved) savedTitle else c.title

    val visible = all
        .filter { it.archived == showArchived }
        .filter { query.isBlank() || titleOf(it).contains(query, ignoreCase = true) }
    val archivedCount = all.count { it.archived }

    Scaffold(
        topBar = {
            NyxTopBar(
                title = stringResource(if (showArchived) R.string.archived else R.string.app_name),
                onBack = if (showArchived) ({ showArchived = false }) else null,
                actions = {
                    IconButton(onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNewChat = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.new_chat))
            }
        },
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
            TextButton(onClick = onOpenFeatures, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("المجموعات والبلاغات والإدارة")
            }
            if (searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (!showArchived && archivedCount > 0) {
                TextButton(
                    onClick = { showArchived = true },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Text(stringResource(R.string.archived_count, archivedCount))
                }
            }
            if (visible.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.no_chats),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(visible, key = { it.id }) { c ->
                        ConversationRow(
                            title = titleOf(c),
                            conv = c,
                            now = now,
                            onClick = { onOpenChat(c.id) },
                            onLongClick = { actionsFor = c },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    actionsFor?.let { c ->
        AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { actionsFor = null },
            title = { Text(titleOf(c)) },
            text = {
                Column {
                    ActionRow(if (c.pinned) R.string.unpin else R.string.pin_chat) {
                        scope.launch { chats.setPinned(c.id, !c.pinned) }
                        actionsFor = null
                    }
                    ActionRow(if (c.archived) R.string.unarchive else R.string.archive) {
                        scope.launch { chats.setArchived(c.id, !c.archived) }
                        actionsFor = null
                    }
                    ActionRow(R.string.mute) {
                        muteFor = c
                        actionsFor = null
                    }
                    ActionRow(R.string.disappearing_messages) {
                        ttlFor = c
                        actionsFor = null
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionsFor = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    muteFor?.let { c ->
        OptionsDialog(
            title = stringResource(R.string.mute),
            options = listOf(
                R.string.mute_8h to 8L * HOUR_MS,
                R.string.mute_week to 7L * 24L * HOUR_MS,
                R.string.mute_forever to Rules.MUTE_FOREVER,
                R.string.unmute to 0L,
            ),
            onPick = { value ->
                val until = when (value) {
                    0L -> 0L
                    Rules.MUTE_FOREVER -> Rules.MUTE_FOREVER
                    else -> System.currentTimeMillis() + value
                }
                scope.launch { chats.setMutedUntil(c.id, until) }
                muteFor = null
            },
            onDismiss = { muteFor = null },
        )
    }

    ttlFor?.let { c ->
        OptionsDialog(
            title = stringResource(R.string.disappearing_messages),
            options = listOf(
                R.string.ttl_off to 0L,
                R.string.ttl_30s to 30L,
                R.string.ttl_1h to 3_600L,
                R.string.ttl_24h to 86_400L,
                R.string.ttl_7d to 604_800L,
            ),
            onPick = { seconds ->
                scope.launch { chats.setTtlSeconds(c.id, seconds.toInt()) }
                ttlFor = null
            },
            onDismiss = { ttlFor = null },
        )
    }

    if (showNewChat) {
        var username by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val online = container.prefs.loggedIn
        AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { showNewChat = false },
            title = { Text(stringResource(R.string.new_chat)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (online) {
                        Text(stringResource(R.string.new_chat_online))
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it.trim() },
                            label = { Text(stringResource(R.string.username)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(stringResource(R.string.new_chat_needs_server))
                    }
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = {
                            scope.launch { chats.createDemoConversation("Demo contact") }
                            showNewChat = false
                        }) {
                            Text(stringResource(R.string.add_demo_chat))
                        }
                    }
                }
            },
            confirmButton = {
                if (online) {
                    TextButton(
                        enabled = !busy && Rules.isValidUsername(username),
                        onClick = {
                            busy = true
                            scope.launchOnline(context, onDone = { showNewChat = false }) {
                                try {
                                    container.online.requestChat(username)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.send_request))
                    }
                } else {
                    TextButton(onClick = { showNewChat = false }) { Text(stringResource(R.string.ok)) }
                }
            },
            dismissButton = {
                if (online) {
                    TextButton(onClick = { showNewChat = false }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    title: String,
    conv: Conversation,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(label = title)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (conv.pinned) Text(text = " \uD83D\uDCCC")
                if (conv.isMuted(now)) Text(text = " \uD83D\uDD15")
                if (conv.ttlSeconds > 0) Text(text = " \u23F1")
            }
            val subtitle = when {
                conv.status == Conversation.STATUS_PENDING && conv.requestedByMe ->
                    stringResource(R.string.waiting_acceptance)
                conv.status == Conversation.STATUS_PENDING -> stringResource(R.string.wants_to_chat)
                conv.status == Conversation.STATUS_REJECTED || conv.status == Conversation.STATUS_BLOCKED ->
                    stringResource(R.string.chat_closed)
                else -> conv.lastPreview
            }
            Text(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatStamp(conv.lastMessageAt, now),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (conv.unread > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = conv.unread.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
