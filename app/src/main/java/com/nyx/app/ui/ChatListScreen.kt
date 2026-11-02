package com.nyx.app.ui

import android.widget.Toast

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import kotlinx.coroutines.delay
import org.json.JSONObject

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
    val activeChatScope = container.prefs.localChatScope
    val all by produceState(emptyList<Conversation>(), tick, activeChatScope) {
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
    val stories = remember { mutableStateListOf<JSONObject>() }
    var showCreateStory by remember { mutableStateOf(false) }
    var storyBody by rememberSaveable { mutableStateOf("") }
    var readingStory by remember { mutableStateOf<JSONObject?>(null) }
    var preferenceRefresh by remember { mutableStateOf(0) }

    val savedTitle = stringResource(R.string.saved_messages)
    val now = System.currentTimeMillis()

    suspend fun loadStories() {
        if (!container.prefs.loggedIn) return
        val response = container.api.call("GET", "/v1/stories")
        val array = response.optJSONArray("stories") ?: org.json.JSONArray()
        stories.clear()
        for (i in 0 until array.length()) stories.add(array.getJSONObject(i))
    }

    LaunchedEffect(container.prefs.loggedIn) {
        if (!container.prefs.loggedIn) {
            stories.clear()
            return@LaunchedEffect
        }
        while (true) {
            runCatching { loadStories() }
            delay(30_000L)
        }
    }

    fun titleOf(c: Conversation): String = if (c.isSaved) savedTitle else c.title

    val visible = all
        .filter { it.archived == showArchived }
        .filter { query.isBlank() || titleOf(it).contains(query, ignoreCase = true) }
        .sortedWith(
            compareByDescending<Conversation> { it.pinned }
                .thenByDescending { container.prefs.scopeFlag("chat", it.remoteId ?: it.id, "vip") }
                .thenByDescending { container.prefs.scopeFlag("chat", it.remoteId ?: it.id, "favorite") }
                .thenByDescending { it.lastMessageAt }
        )
    preferenceRefresh
    val archivedCount = all.count { it.archived }

    Scaffold(
        bottomBar = {
            NyxBottomBar("chats") { destination ->
                when (destination) {
                    "groups" -> onOpenFeatures()
                    "settings" -> onOpenSettings()
                }
            }
        },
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
            if (container.prefs.loggedIn) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("الاستوريز", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StoryBubble(
                            label = "قصتك",
                            initial = "+",
                            isMine = true,
                            onClick = { storyBody = ""; showCreateStory = true },
                        )
                        stories.forEach { story ->
                            val label = story.optString("display_name", story.optString("username")).ifBlank {
                                story.optString("username")
                            }
                            StoryBubble(
                                label = label,
                                initial = label.take(1).uppercase().ifBlank { "N" },
                                isMine = story.optInt("is_mine") == 1,
                                onClick = { readingStory = story },
                            )
                        }
                    }
                }
                HorizontalDivider()
            }
            Text(
                "المحادثات",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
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
                            isVip = container.prefs.scopeFlag("chat", c.remoteId ?: c.id, "vip"),
                            isFavorite = container.prefs.scopeFlag("chat", c.remoteId ?: c.id, "favorite"),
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
                    TextButton(onClick = {
                        val id = c.remoteId ?: c.id
                        container.prefs.setScopeFlag("chat", id, "favorite", !container.prefs.scopeFlag("chat", id, "favorite"))
                        preferenceRefresh++
                        actionsFor = null
                    }) { Text(if (container.prefs.scopeFlag("chat", c.remoteId ?: c.id, "favorite")) "إزالة من المفضلة" else "إضافة إلى المفضلة") }
                    TextButton(onClick = {
                        val id = c.remoteId ?: c.id
                        container.prefs.setScopeFlag("chat", id, "vip", !container.prefs.scopeFlag("chat", id, "vip"))
                        preferenceRefresh++
                        actionsFor = null
                    }) { Text(if (container.prefs.scopeFlag("chat", c.remoteId ?: c.id, "vip")) "إلغاء أولوية VIP" else "جعل إشعارات المحادثة VIP") }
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
                R.string.mute_1h to HOUR_MS,
                R.string.mute_8h to 8L * HOUR_MS,
                R.string.mute_24h to 24L * HOUR_MS,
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
                container.prefs.setScopeMutedUntil("chat", c.remoteId ?: c.id, until)
                preferenceRefresh++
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

 
    if (showCreateStory) {
        AlertDialog(
            onDismissRequest = { showCreateStory = false },
            title = { Text("إضافة Story نصية") },
            text = {
                Column {
                    Text("تظهر لجهات اتصالك النشطة لمدة 24 ساعة.")
                    OutlinedTextField(
                        value = storyBody,
                        onValueChange = { storyBody = it.take(1000) },
                        label = { Text("اكتب قصتك") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch {
                    try {
                        container.api.call("POST", "/v1/stories", JSONObject().put("body", storyBody.trim()))
                        storyBody = ""
                        showCreateStory = false
                        loadStories()
                    } catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
                } }, enabled = storyBody.isNotBlank()) { Text("نشر") }
            },
            dismissButton = { TextButton(onClick = { showCreateStory = false }) { Text("إلغاء") } },
        )
    }

    readingStory?.let { story ->
        AlertDialog(
            onDismissRequest = { readingStory = null },
            title = { Text(story.optString("display_name", story.optString("username"))) },
            text = { Text(story.optString("body")) },
            confirmButton = {
                if (story.optInt("is_mine") == 1) {
                    TextButton(onClick = { scope.launch {
                        try {
                            container.api.call("DELETE", "/v1/stories/${story.optString("id")}")
                            readingStory = null
                            loadStories()
                        } catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
                    } }) { Text("حذف القصة") }
                }
            },
            dismissButton = { TextButton(onClick = { readingStory = null }) { Text("إغلاق") } },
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
    isVip: Boolean,
    isFavorite: Boolean,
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
                if (isFavorite) Text(text = " ★")
                if (isVip) Text(text = " VIP")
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


@Composable
private fun StoryBubble(
    label: String,
    initial: String,
    isMine: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.width(68.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .border(
                    2.dp,
                    Brush.sweepGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary,
                            MaterialTheme.colorScheme.primary,
                        ),
                    ),
                    CircleShape,
                )
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        initial,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
