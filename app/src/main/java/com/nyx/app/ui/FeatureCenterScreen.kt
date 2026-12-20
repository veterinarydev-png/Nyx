package com.nyx.app.ui

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.Toast
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import com.nyx.app.security.ParentLiveRtcEngine
import com.nyx.app.net.ApiException
import org.webrtc.SurfaceViewRenderer
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeatureCenterScreen(
    container: AppContainer,
    onBack: () -> Unit,
    initialGroupId: String? = null,
    initialTab: String? = null,
    onNavigateMain: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val tabs = listOf("groups" to "المجموعات", "report" to "بلاغ", "parent" to "الإشراف الأبوي", "admin" to "الإدارة")
    var tab by rememberSaveable { mutableStateOf(initialTab ?: "groups") }
    var role by remember { mutableStateOf("user") }
    var adminReauthDialog by remember { mutableStateOf(false) }
    var adminReauthPassword by remember { mutableStateOf("") }
    var adminReauthExpiresAt by remember { mutableStateOf(0L) }
    var canReviewReports by remember { mutableStateOf(false) }
    var canManageUsers by remember { mutableStateOf(false) }
    var canManageGroups by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var groupName by rememberSaveable { mutableStateOf("") }
    var groupDescription by rememberSaveable { mutableStateOf("") }
    var groupEditName by rememberSaveable { mutableStateOf("") }
    var groupEditDescription by rememberSaveable { mutableStateOf("") }
    var groupMembers by rememberSaveable { mutableStateOf("") }
    var selectedGroup by rememberSaveable { mutableStateOf(initialGroupId.orEmpty()) }
    var groupActionsFor by remember { mutableStateOf<JSONObject?>(null) }
    var groupMuteFor by remember { mutableStateOf<JSONObject?>(null) }
    var groupPreferenceRefresh by remember { mutableStateOf(0) }
    var selectedGroupName by rememberSaveable { mutableStateOf("") }
    var groupInput by rememberSaveable { mutableStateOf("") }
    var groupStickerPickerOpen by rememberSaveable { mutableStateOf(false) }
    var groupMemberUsername by rememberSaveable { mutableStateOf("") }
    val groups = remember { mutableStateListOf<JSONObject>() }
    val groupMessages = remember { mutableStateListOf<JSONObject>() }
    val groupMemberItems = remember { mutableStateListOf<JSONObject>() }
    var reportTarget by rememberSaveable { mutableStateOf("") }
    var reportReason by rememberSaveable { mutableStateOf("مضايقة أو إساءة") }
    var reportDetails by rememberSaveable { mutableStateOf("") }
    var reportConversationId by rememberSaveable { mutableStateOf("") }
    var reportMessageId by rememberSaveable { mutableStateOf("") }
    var reportGroupId by rememberSaveable { mutableStateOf("") }
    var reportGroupMessageId by rememberSaveable { mutableStateOf("") }
    var childUsername by rememberSaveable { mutableStateOf("") }
    val parentLinks = remember { mutableStateListOf<JSONObject>() }
    val parentLiveRequests = remember { mutableStateListOf<JSONObject>() }
    val parentLiveSessions = remember { mutableStateListOf<JSONObject>() }
    var parentLiveEnabled by remember { mutableStateOf(false) }
    var parentLiveCallEngine by remember { mutableStateOf<ParentLiveRtcEngine?>(null) }
    var parentLiveCallSessionId by rememberSaveable { mutableStateOf("") }
    var parentLiveCallChildSide by rememberSaveable { mutableStateOf(false) }
    var parentLiveCallVideo by rememberSaveable { mutableStateOf(false) }
    var pendingChildLiveSession by remember { mutableStateOf<JSONObject?>(null) }
    var adminStats by remember { mutableStateOf<JSONObject?>(null) }
    val reports = remember { mutableStateListOf<JSONObject>() }
    var reportContextForId by remember { mutableStateOf("") }
    var reportContext by remember { mutableStateOf<JSONObject?>(null) }
    val adminAuditEvents = remember { mutableStateListOf<JSONObject>() }
    val adminUsers = remember { mutableStateListOf<JSONObject>() }
    val adminAccounts = remember { mutableStateListOf<JSONObject>() }
    val parentAdminLinks = remember { mutableStateListOf<JSONObject>() }
    val adminGroups = remember { mutableStateListOf<JSONObject>() }
    val parentalConversations = remember { mutableStateListOf<JSONObject>() }
    val parentalGroups = remember { mutableStateListOf<JSONObject>() }
    val parentalMessages = remember { mutableStateListOf<JSONObject>() }
    var selectedParentLinkId by rememberSaveable { mutableStateOf("") }
    var selectedParentChildId by rememberSaveable { mutableStateOf("") }
    var selectedParentScope by rememberSaveable { mutableStateOf("") }
    var parentalResult by remember { mutableStateOf("") }
    val sensitiveConversations = remember { mutableStateListOf<JSONObject>() }
    var newAdminUsername by rememberSaveable { mutableStateOf("") }
    var newAdminEmail by rememberSaveable { mutableStateOf("") }
    var newAdminCanReviewReports by rememberSaveable { mutableStateOf(true) }
    var newAdminCanManageUsers by rememberSaveable { mutableStateOf(false) }
    var newAdminCanManageGroups by rememberSaveable { mutableStateOf(false) }
    var sensitiveUserId by rememberSaveable { mutableStateOf("") }
    var sensitiveReason by rememberSaveable { mutableStateOf("") }
    var sensitiveResult by remember { mutableStateOf("") }
    var conversationId by rememberSaveable { mutableStateOf("") }
    var conversationResult by remember { mutableStateOf("") }
    var bootstrapSecret by remember { mutableStateOf("") }
    var adminGroupId by rememberSaveable { mutableStateOf("") }
    var adminGroupResult by remember { mutableStateOf("") }
    var adminGroupMembersResult by remember { mutableStateOf("") }
    var mediaIdForAdmin by rememberSaveable { mutableStateOf("") }

    fun clearAdminSensitiveState() {
        adminStats = null
        reports.clear()
        adminAuditEvents.clear()
        adminUsers.clear()
        adminAccounts.clear()
        parentAdminLinks.clear()
        adminGroups.clear()
        parentalConversations.clear()
        parentalGroups.clear()
        parentalMessages.clear()
        sensitiveConversations.clear()
        reportContext = null
        reportContextForId = ""
        sensitiveResult = ""
        conversationResult = ""
        adminGroupResult = ""
        adminGroupMembersResult = ""
        parentalResult = ""
    }

    LaunchedEffect(initialGroupId, initialTab) {
        if (!initialGroupId.isNullOrBlank()) {
            selectedGroup = initialGroupId
            tab = "groups"
        } else if (initialTab == "admin" || initialTab == "parent") {
            tab = initialTab
        }
    }

    suspend fun loadGroups() {
        val response = container.api.call("GET", "/v1/groups")
        groups.clear(); val arr = response.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until arr.length()) groups.add(arr.getJSONObject(i))
    }
    suspend fun loadGroupMessages(groupId: String) {
        val response = container.api.call("GET", "/v1/groups/$groupId/messages")
        groupMessages.clear(); val arr = response.optJSONArray("messages") ?: JSONArray()
        for (i in 0 until arr.length()) groupMessages.add(arr.getJSONObject(i))
    }
    suspend fun loadGroupMembers(groupId: String) {
        val response = container.api.call("GET", "/v1/groups/$groupId/members")
        groupMemberItems.clear(); val arr = response.optJSONArray("members") ?: JSONArray()
        for (i in 0 until arr.length()) groupMemberItems.add(arr.getJSONObject(i))
    }
    val groupAttachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val currentGroup = selectedGroup
        if (uri != null && currentGroup.isNotBlank()) scope.launch {
            try { container.online.sendGroupAttachment(context, currentGroup, uri); loadGroupMessages(currentGroup) }
            catch (e: Exception) { notice = userFacingError(e) }
        }
    }

    suspend fun loadParentLinks() {
        val response = container.api.call("GET", "/v1/parent-links")
        parentLinks.clear(); val arr = response.optJSONArray("links") ?: JSONArray()
        for (i in 0 until arr.length()) parentLinks.add(arr.getJSONObject(i))
    }
    suspend fun loadParentLiveData() {
        try {
            val requestResponse = container.api.call("GET", "/v1/parent-live/requests")
            parentLiveRequests.clear(); val requests = requestResponse.optJSONArray("requests") ?: JSONArray()
            for (i in 0 until requests.length()) parentLiveRequests.add(requests.getJSONObject(i))
            val sessionResponse = container.api.call("GET", "/v1/parent-live/sessions")
            parentLiveSessions.clear(); val sessions = sessionResponse.optJSONArray("sessions") ?: JSONArray()
            for (i in 0 until sessions.length()) parentLiveSessions.add(sessions.getJSONObject(i))
            parentLiveEnabled = true
        } catch (e: ApiException) {
            if (e.code == 503) {
                parentLiveEnabled = false
                parentLiveRequests.clear(); parentLiveSessions.clear()
            } else throw e
        }
    }
    val parentLivePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val session = pendingChildLiveSession
        if (session != null) scope.launch {
            val mode = session.optString("media_mode", "audio_video")
            val microphoneGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val cameraGranted = mode != "audio_video" || grants[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (!microphoneGranted || !cameraGranted) {
                runCatching { container.api.call("POST", "/v1/parent-live/${session.optString("id")}/end", JSONObject()) }
                notice = "تم إلغاء الجلسة لأن أذونات المايك أو الكاميرا لم تُمنح."
            } else {
                var engine: ParentLiveRtcEngine? = null
                try {
                    container.api.call("POST", "/v1/parent-live/${session.optString("id")}/start",
                        JSONObject().put("microphone_permission_granted", true).put("camera_permission_granted", cameraGranted))
                    engine = ParentLiveRtcEngine(context, container.api, session.optString("id"), childSide = true, audioVideo = mode == "audio_video")
                    // Persist the session identity before starting capture; Android supplies the native privacy indicator.
                    parentLiveCallSessionId = session.optString("id")
                    parentLiveCallChildSide = true
                    parentLiveCallVideo = mode == "audio_video"
                    engine.start()
                    parentLiveCallEngine = engine
                    notice = "تم بدء جلسة الإشراف المباشر."
                    loadParentLiveData()
                } catch (e: Exception) {
                    engine?.closeLocalResources()
                    parentLiveCallEngine = null
                    parentLiveCallSessionId = ""
                    runCatching { container.api.call("POST", "/v1/parent-live/${session.optString("id")}/end", JSONObject()) }
                    notice = userFacingError(e)
                }
            }
            pendingChildLiveSession = null
        }
    }

    suspend fun loadAdmin() {
        val me = container.api.call("GET", "/v1/me")
        role = me.optString("role", "user")
        if (role == "admin" || role == "super_admin") {
            if (adminReauthExpiresAt <= System.currentTimeMillis()) {
                clearAdminSensitiveState()
                adminReauthDialog = true
                return
            }
        }
        val caps = me.optJSONArray("capabilities") ?: JSONArray()
        canReviewReports = role == "super_admin" || (0 until caps.length()).any { caps.optString(it) == "review_reports" }
        canManageUsers = role == "super_admin" || (0 until caps.length()).any { caps.optString(it) == "manage_users" }
        canManageGroups = role == "super_admin" || (0 until caps.length()).any { caps.optString(it) == "manage_groups" }
        if (role == "admin" || role == "super_admin") {
            if (canReviewReports) {
                adminStats = container.api.call("GET", "/v1/admin/stats")
                val r = container.api.call("GET", "/v1/admin/reports?status=open")
                reports.clear(); val ra = r.optJSONArray("reports") ?: JSONArray()
                for (i in 0 until ra.length()) reports.add(ra.getJSONObject(i))
            }
            if (canManageUsers) {
                val u = container.api.call("GET", "/v1/admin/users")
                adminUsers.clear(); val ua = u.optJSONArray("users") ?: JSONArray()
                for (i in 0 until ua.length()) adminUsers.add(ua.getJSONObject(i))
            }
            if (canManageGroups) {
                val g = container.api.call("GET", "/v1/admin/groups")
                adminGroups.clear(); val ga = g.optJSONArray("groups") ?: JSONArray()
                for (i in 0 until ga.length()) adminGroups.add(ga.getJSONObject(i))
            }
            if (role == "super_admin") {
                val auditResponse = container.api.call("GET", "/v1/admin/audit")
                adminAuditEvents.clear(); val auditArray = auditResponse.optJSONArray("events") ?: JSONArray()
                for (i in 0 until auditArray.length()) adminAuditEvents.add(auditArray.getJSONObject(i))
                val a = container.api.call("GET", "/v1/admin/admins")
                adminAccounts.clear(); val aa = a.optJSONArray("admins") ?: JSONArray()
                for (i in 0 until aa.length()) adminAccounts.add(aa.getJSONObject(i))
                val pl = container.api.call("GET", "/v1/admin/parent-links")
                parentAdminLinks.clear(); val pla = pl.optJSONArray("links") ?: JSONArray()
                for (i in 0 until pla.length()) parentAdminLinks.add(pla.getJSONObject(i))
            }
        }
    }

    suspend fun loadParentChildOverview(linkId: String, childId: String) {
        selectedParentLinkId = linkId
        selectedParentChildId = childId
        val base = "/v1/parent-links/$linkId/children/$childId"
        val conversationsResponse = container.api.call("GET", "$base/conversations")
        val conversationArray = conversationsResponse.optJSONArray("conversations") ?: JSONArray()
        parentalConversations.clear()
        for (i in 0 until conversationArray.length()) parentalConversations.add(conversationArray.getJSONObject(i))
        val groupsResponse = container.api.call("GET", "$base/groups")
        val groupArray = groupsResponse.optJSONArray("groups") ?: JSONArray()
        parentalGroups.clear()
        for (i in 0 until groupArray.length()) parentalGroups.add(groupArray.getJSONObject(i))
        parentalMessages.clear()
        parentalResult = "تم تحميل المحادثات والمجموعات المرتبطة بالحساب."
    }

    suspend fun loadParentConversationMessages(conversationId: String) {
        val response = container.api.call("GET", "/v1/parent-links/$selectedParentLinkId/children/$selectedParentChildId/conversations/$conversationId/messages")
        val array = response.optJSONArray("messages") ?: JSONArray()
        parentalMessages.clear()
        for (i in 0 until array.length()) parentalMessages.add(array.getJSONObject(i))
        selectedParentScope = "محادثة $conversationId"
    }

    suspend fun loadParentGroupMessages(groupId: String) {
        val response = container.api.call("GET", "/v1/parent-links/$selectedParentLinkId/children/$selectedParentChildId/groups/$groupId/messages")
        val array = response.optJSONArray("messages") ?: JSONArray()
        parentalMessages.clear()
        for (i in 0 until array.length()) parentalMessages.add(array.getJSONObject(i))
        selectedParentScope = "مجموعة $groupId"
    }

    DisposableEffect(parentLiveCallEngine) {
        val engine = parentLiveCallEngine
        onDispose {
            if (engine != null) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { engine.end() }
        }
    }

    val appVisible by container.foreground.collectAsState()

    LaunchedEffect(Unit) {
        container.api.adminReauthRequired.collect {
            adminReauthExpiresAt = 0L
            adminReauthPassword = ""
            clearAdminSensitiveState()
            adminReauthDialog = role == "admin" || role == "super_admin"
            notice = "انتهت صلاحية تأكيد هوية الإدارة. أعد إدخال كلمة المرور."
        }
    }

    LaunchedEffect(adminReauthExpiresAt, role) {
        if (adminReauthExpiresAt > 0L && (role == "admin" || role == "super_admin")) {
            val remaining = adminReauthExpiresAt - System.currentTimeMillis()
            if (remaining > 0L) kotlinx.coroutines.delay(remaining)
            if (adminReauthExpiresAt > 0L) {
                adminReauthExpiresAt = 0L
                clearAdminSensitiveState()
                if (tab == "admin") adminReauthDialog = true
                notice = "انتهت صلاحية تأكيد هوية الإدارة. أعد إدخال كلمة المرور قبل المتابعة."
            }
        }
    }

    LaunchedEffect(appVisible) {
        if (!appVisible) {
            parentLiveCallEngine?.let { engine ->
                runCatching { engine.end() }
                parentLiveCallEngine = null
                parentLiveCallSessionId = ""
                notice = "انتهت جلسة الإشراف تلقائيًا عند مغادرة Nyx للشاشة."
            }
        }
    }

    LaunchedEffect(tab, selectedGroup) {
        notice = ""
        if (!container.prefs.loggedIn) return@LaunchedEffect
        try {
            when (tab) {
                "groups" -> {
                    loadGroups()
                    if (selectedGroup.isNotBlank()) {
                        groups.firstOrNull { it.optString("id") == selectedGroup }?.let { selectedGroupName = it.optString("name") }
                        loadGroupMessages(selectedGroup)
                        loadGroupMembers(selectedGroup)
                    }
                    while (true) {
                        kotlinx.coroutines.delay(6000)
                        if (selectedGroup.isBlank()) loadGroups() else {
                            loadGroupMessages(selectedGroup)
                            loadGroupMembers(selectedGroup)
                        }
                    }
                }
                "parent" -> {
                    loadParentLinks()
                    loadParentLiveData()
                    while (true) {
                        kotlinx.coroutines.delay(2500)
                        loadParentLinks()
                        loadParentLiveData()
                    }
                }
                "admin" -> loadAdmin()
            }
        } catch (e: Exception) { notice = userFacingError(e) }
    }

    Scaffold(
        topBar = { NyxTopBar(title = "ميزات Nyx", onBack = onBack) },
        bottomBar = { NyxBottomBar("groups", onNavigateMain) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tabs.forEach { (key, label) -> TextButton(onClick = { tab = key; notice = "" }) { Text(label) } }
            }
            if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error)
            if (!container.prefs.loggedIn) {
                Text("سجّل الدخول إلى حساب Nyx لتستخدم المجموعات والبلاغات والإدارة.")
            } else when (tab) {
                "groups" -> {
                    if (selectedGroup.isBlank()) {
                        Text("إنشاء مجموعة", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(groupName, { groupName = it }, label = { Text("اسم المجموعة") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(groupDescription, { groupDescription = it }, label = { Text("وصف المجموعة (اختياري)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(groupMembers, { groupMembers = it }, label = { Text("أسماء المستخدمين مفصولة بفواصل") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            scope.launch { try {
                                val names = JSONArray(groupMembers.split(',').map { it.trim() }.filter { it.isNotBlank() })
                                container.api.call("POST", "/v1/groups", JSONObject().put("name", groupName).put("description", groupDescription).put("members", names))
                                groupName = ""; groupDescription = ""; groupMembers = ""; loadGroups()
                                notice = "تم إنشاء المجموعة"
                            } catch (e: Exception) { notice = userFacingError(e) } }
                        }, enabled = groupName.isNotBlank()) { Text("إنشاء") }
                        HorizontalDivider()
                        Text("مجموعاتي", style = MaterialTheme.typography.titleMedium)
                        val sortedGroups = groups.sortedWith(
                            compareByDescending<JSONObject> { group ->
                                container.prefs.scopeFlag("group", group.optString("id"), "pinned")
                            }.thenByDescending { group ->
                                container.prefs.scopeFlag("group", group.optString("id"), "vip")
                            }.thenByDescending { group ->
                                container.prefs.scopeFlag("group", group.optString("id"), "favorite")
                            }.thenByDescending { group -> group.optLong("last_message_at") }
                        )
                        groupPreferenceRefresh
                        LazyColumn { items(sortedGroups, key = { it.optString("id") }) { group ->
                            val groupId = group.optString("id")
                            Card(Modifier.fillMaxWidth().combinedClickable(
                                onClick = {
                                    selectedGroup = groupId; selectedGroupName = group.optString("name")
                                    groupEditName = group.optString("name"); groupEditDescription = group.optString("description")
                                },
                                onLongClick = { groupActionsFor = group },
                            )) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Text(group.optString("name"), style = MaterialTheme.typography.titleMedium)
                                            if (container.prefs.scopeFlag("group", groupId, "pinned")) Text("  📌")
                                            if (container.prefs.scopeFlag("group", groupId, "favorite")) Text("  ★")
                                            if (container.prefs.scopeFlag("group", groupId, "vip")) Text("  VIP")
                                            if (container.prefs.scopeMutedUntil("group", groupId) > System.currentTimeMillis()) Text("  🔕")
                                        }
                                        Text("${group.optInt("member_count")} أعضاء · ${group.optString("last_message", "لا توجد رسائل")}")
                                    }
                                    TextButton(onClick = { groupActionsFor = group }) { Text("⋮") }
                                }
                            }
                        } }
                    } else {
                        val selectedGroupRole = groups.firstOrNull { it.optString("id") == selectedGroup }?.optString("role") ?: "member"
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            TextButton(onClick = { selectedGroup = ""; groupMessages.clear(); groupMemberItems.clear() }) { Text("رجوع") }
                            Text(selectedGroupName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = {
                                    groups.firstOrNull { it.optString("id") == selectedGroup }
                                        ?.let { groupActionsFor = it }
                                },
                            ) { Text("⋮") }
                            if (selectedGroupRole != "owner") TextButton(onClick = { scope.launch { try {
                                container.api.call("DELETE", "/v1/groups/$selectedGroup/membership")
                                selectedGroup = ""; groupMessages.clear(); groupMemberItems.clear(); loadGroups(); notice = "غادرت المجموعة"
                            } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("مغادرة") }
                            if (selectedGroupRole == "owner") TextButton(onClick = { scope.launch { try {
                                container.api.call("DELETE", "/v1/groups/$selectedGroup")
                                selectedGroup = ""; groupMessages.clear(); groupMemberItems.clear(); loadGroups(); notice = "تم حذف المجموعة"
                            } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("حذف") }
                        }
                        if (selectedGroupRole == "owner" || selectedGroupRole == "admin") {
                            OutlinedTextField(groupEditName, { groupEditName = it }, label = { Text("اسم المجموعة") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(groupEditDescription, { groupEditDescription = it }, label = { Text("الوصف") }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = { scope.launch { try {
                                container.api.call("PUT", "/v1/groups/$selectedGroup", JSONObject().put("name", groupEditName).put("description", groupEditDescription))
                                selectedGroupName = groupEditName; loadGroups(); notice = "تم تحديث بيانات المجموعة"
                            } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = groupEditName.isNotBlank()) { Text("حفظ بيانات المجموعة") }
                        }
                        Text("الأعضاء", style = MaterialTheme.typography.titleSmall)
                        LazyColumn(Modifier.height(105.dp)) { items(groupMemberItems, key = { it.optString("id") }) { member ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("@${member.optString("username")} · ${member.optString("role")}")
                                if (selectedGroupRole == "owner" && member.optString("role") != "owner") {
                                    Row {
                                        TextButton(onClick = { scope.launch { try {
                                            val action = if (member.optString("role") == "admin") "demote" else "promote"
                                            container.api.call("POST", "/v1/groups/$selectedGroup/members", JSONObject().put("username", member.optString("username")).put("action", action))
                                            loadGroupMembers(selectedGroup)
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text(if (member.optString("role") == "admin") "خفض" else "ترقية") }
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/groups/$selectedGroup/members", JSONObject().put("username", member.optString("username")).put("action", "remove"))
                                            loadGroupMembers(selectedGroup)
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("إزالة") }
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/groups/$selectedGroup/members", JSONObject().put("username", member.optString("username")).put("action", "transfer_owner"))
                                            loadGroupMembers(selectedGroup); loadGroups(); notice = "تم نقل ملكية المجموعة"
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("نقل الملكية") }
                                    }
                                }
                            }
                        } }
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(groupMessages, key = { it.optString("id") }) { msg ->
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text("@${msg.optString("username")}", style = MaterialTheme.typography.labelSmall)
                                        if (!msg.isNull("media_id") && msg.optString("media_id").isNotBlank()) {
                                            Text("📎 مرفق · اضغط للفتح", color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.clickable { scope.launch {
                                                    try { container.online.downloadAttachment(context, msg.optString("media_id")) }
                                                    catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
                                                } })
                                        }
                                        val sticker = StickerCatalog.decode(msg.optString("body"))
                                        if (sticker != null) {
                                            if (sticker.openMojiCode != null) {
                                                OpenMojiStickerImage(sticker, Modifier.size(104.dp), large = true)
                                            } else {
                                                Text(sticker.emoji, style = MaterialTheme.typography.displayLarge)
                                            }
                                            Text(sticker.label, style = MaterialTheme.typography.labelSmall)
                                        } else if (msg.optString("body").startsWith("NYX_LOCATION:")) {
                                            val location = runCatching { JSONObject(msg.optString("body").removePrefix("NYX_LOCATION:")) }.getOrNull()
                                            TextButton(onClick = {
                                                val lat = location?.optDouble("lat", Double.NaN) ?: Double.NaN
                                                val lon = location?.optDouble("lon", Double.NaN) ?: Double.NaN
                                                if (lat.isFinite() && lon.isFinite()) runCatching {
                                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)))
                                                }
                                            }) { Text("📍 موقع على الخريطة") }
                                        } else if (msg.optString("body").isNotBlank()) Text(msg.optString("body"))
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/reports", JSONObject()
                                                .put("target_username", msg.optString("username"))
                                                .put("reason", "محتوى مخالف في مجموعة")
                                                .put("details", "بلاغ على رسالة داخل مجموعة $selectedGroupName")
                                                .put("group_id", selectedGroup)
                                                .put("group_message_id", msg.optString("id")))
                                            notice = "تم إرسال البلاغ للمراجعة"
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("إبلاغ عن الرسالة") }
                                    }
                                }
                            }
                        }
                        if (selectedGroupRole == "owner" || selectedGroupRole == "admin") Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(groupMemberUsername, { groupMemberUsername = it }, label = { Text("عضو") }, modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { try {
                                container.api.call("POST", "/v1/groups/$selectedGroup/members", JSONObject().put("username", groupMemberUsername).put("action", "add"))
                                groupMemberUsername = ""; notice = "تمت إضافة العضو"
                            } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = groupMemberUsername.isNotBlank()) { Text("إضافة") }
                            TextButton(onClick = { scope.launch { try {
                                container.api.call("POST", "/v1/groups/$selectedGroup/members", JSONObject().put("username", groupMemberUsername).put("action", "remove"))
                                groupMemberUsername = ""; notice = "تمت إزالة العضو"
                            } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = groupMemberUsername.isNotBlank()) { Text("إزالة") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { groupStickerPickerOpen = true }) { Text("ستيكر") }
                            TextButton(onClick = { groupAttachmentPicker.launch("*/*") }) { Text("إرفاق") }
                            OutlinedTextField(groupInput, { groupInput = it }, label = { Text("رسالة المجموعة") }, modifier = Modifier.weight(1f))
                            Button(onClick = { scope.launch { try {
                                container.api.call("POST", "/v1/groups/$selectedGroup/messages", JSONObject().put("client_id", java.util.UUID.randomUUID().toString()).put("body", groupInput))
                                groupInput = ""; loadGroupMessages(selectedGroup)
                            } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = groupInput.isNotBlank()) { Text("إرسال") }
                        }
                        LocationShareControls(
                            container = container,
                            scopeType = "group",
                            scopeId = selectedGroup,
                            sendOneShot = { marker ->
                                container.api.call("POST", "/v1/groups/$selectedGroup/messages",
                                    JSONObject().put("client_id", java.util.UUID.randomUUID().toString()).put("body", marker))
                                loadGroupMessages(selectedGroup)
                            },
                        )
                    }
                }
                "report" -> {
                    Text("الإبلاغ عن حساب", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(reportTarget, { reportTarget = it }, label = { Text("اسم المستخدم (اختياري)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(reportReason, { reportReason = it }, label = { Text("سبب البلاغ") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(reportDetails, { reportDetails = it }, label = { Text("التفاصيل") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    Button(onClick = { scope.launch { try {
                        container.api.call(
                            "POST",
                            "/v1/reports",
                            JSONObject()
                                .put("target_username", reportTarget)
                                .put("reason", reportReason)
                                .put("details", reportDetails),
                        )
                        reportTarget = ""; reportDetails = ""; notice = "تم إرسال البلاغ للمراجعة"
                    } catch (e: Exception) { notice = "تعذر إرسال البلاغ حاليًا" } } }, enabled = reportReason.isNotBlank()) { Text("إرسال البلاغ") }
                }
                "parent" -> {
                    Text("الإشراف الأبوي", style = MaterialTheme.typography.titleMedium)
                    parentLiveCallEngine?.let { activeEngine ->
                        if (!parentLiveCallChildSide && parentLiveCallVideo) {
                            LiveVideoPreview(activeEngine, childSide = false)
                        }
                    }
                    Text(
                        "Nyx يجمع بين المراسلة والإشراف الأسري في تطبيق واحد. جلسة الكاميرا أو المايك لا تبدأ إلا بعد طلب ولي الأمر وموافقة القاصر من جهازه ومنح أذونات Android. أثناء الاستخدام يعتمد التطبيق على مؤشر الخصوصية الأصلي من نظام Android، من دون مؤشر إضافي داخل Nyx.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!parentLiveEnabled) {
                        Text("الإشراف الأساسي متاح. البث المباشر غير متاح حاليًا، وسيظهر هنا عند استكمال متطلبات الأمان.")
                    } else {
                        Text("لا يوجد حد زمني أقصى للجلسة. تنتهي عند إيقافها من أي طرف أو مغادرة Nyx للواجهة أو انقطاع اتصال أحد الجهازين.", style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                    Text("إرسال طلب ربط ولي أمر", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(childUsername, { childUsername = it }, label = { Text("اسم مستخدم حساب الابن") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { scope.launch {
                        try {
                            container.api.call("POST", "/v1/parent-links", JSONObject().put("child_username", childUsername.trim()))
                            childUsername = ""
                            loadParentLinks()
                            notice = "تم إرسال طلب الربط. يجب أن يقبله صاحب الحساب الآخر."
                        } catch (e: Exception) { notice = userFacingError(e) }
                    } }, enabled = childUsername.isNotBlank()) { Text("إرسال طلب الربط") }
                    HorizontalDivider()
                    Text("طلبات وروابط الإشراف", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.height(230.dp)) { items(parentLinks, key = { it.optString("id") }) { link ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text("${link.optString("guardian_username")} ← ${link.optString("child_username")} · ${link.optString("status")}")
                            val isGuardian = link.optString("guardian_username") == container.prefs.username
                            val isChild = link.optString("child_username") == container.prefs.username
                            if (isChild && link.optString("status") == "pending") {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { scope.launch { try {
                                        container.api.call("POST", "/v1/parent-links/${link.optString("id")}/respond", JSONObject().put("action", "accept"))
                                        loadParentLinks()
                                        notice = "تم قبول طلب الربط. يظل الاطلاع على بيانات الحساب متوقفًا حتى التحقق من صفة ولي الأمر."
                                    } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("قبول الربط") }
                                    TextButton(onClick = { scope.launch { try {
                                        container.api.call("POST", "/v1/parent-links/${link.optString("id")}/respond", JSONObject().put("action", "reject"))
                                        loadParentLinks()
                                        notice = "تم رفض طلب الربط."
                                    } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("رفض") }
                                }
                            }
                            if (isGuardian && link.optString("status") == "active") {
                                if (!link.isNull("guardian_verified_at")) {
                                    TextButton(onClick = { scope.launch { try {
                                        loadParentChildOverview(link.optString("id"), link.optString("child_id"))
                                    } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("عرض نشاط الحساب المرتبط") }
                                } else {
                                    Text("بانتظار تحقق Super Admin من صفة ولي الأمر قبل إتاحة بيانات الحساب.", style = MaterialTheme.typography.bodySmall)
                                }
                                if (parentLiveEnabled && !link.isNull("guardian_verified_at")) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/parent-links/${link.optString("id")}/children/${link.optString("child_id")}/live-sessions", JSONObject().put("media_mode", "audio_video"))
                                            loadParentLiveData()
                                            notice = "تم إرسال طلب الكاميرا والمايك. لن يبدأ البث قبل موافقة صاحب الجهاز ومنح أذونات Android."
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("طلب كاميرا + مايك") }
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/parent-links/${link.optString("id")}/children/${link.optString("child_id")}/live-sessions", JSONObject().put("media_mode", "audio"))
                                            loadParentLiveData()
                                            notice = "تم إرسال طلب المايك فقط؛ ينتظر موافقة صاحب الجهاز."
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("طلب مايك فقط") }
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                    } }
                    if (parentLiveEnabled) {
                        if (parentLiveRequests.isNotEmpty()) {
                            Text("طلبات وصلت لهذا الجهاز", style = MaterialTheme.typography.titleSmall)
                            LazyColumn(Modifier.height(150.dp)) { items(parentLiveRequests, key = { it.optString("id") }) { request ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { Column(Modifier.padding(8.dp)) {
                                    Text("${request.optString("guardian_name", request.optString("guardian_username"))} يطلب ${if (request.optString("media_mode") == "audio_video") "الكاميرا والمايك" else "المايك فقط"}")
                                    Text("لا يبدأ البث عند القبول وحده؛ سيظهر طلب أذونات Android أولًا، ولا يبدأ إلا بعد منحها.", style = MaterialTheme.typography.bodySmall)
                                    Row {
                                        TextButton(onClick = {
                                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                                                notice = "البث المباشر يتطلب Android 12 أو أحدث لإظهار مؤشرات الخصوصية الأصلية للكاميرا والمايك."
                                            } else scope.launch { try {
                                                container.api.call("POST", "/v1/parent-live/${request.optString("id")}/respond", JSONObject().put("action", "accept"))
                                                pendingChildLiveSession = request
                                                val permissions = if (request.optString("media_mode") == "audio_video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
                                                parentLivePermissionLauncher.launch(permissions)
                                                loadParentLiveData()
                                            } catch (e: Exception) { notice = userFacingError(e) } }
                                        }) { Text("موافقة وطلب أذونات Android") }
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("POST", "/v1/parent-live/${request.optString("id")}/respond", JSONObject().put("action", "reject"))
                                            loadParentLiveData()
                                            notice = "تم رفض طلب الإشراف."
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("رفض") }
                                    }
                                } }
                            } }
                        }
                        Text("الجلسات الحالية", style = MaterialTheme.typography.titleSmall)
                        LazyColumn(Modifier.height(150.dp)) { items(parentLiveSessions, key = { it.optString("id") }) { session ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text("${session.optString("guardian_username")} ← ${session.optString("child_username")} · ${session.optString("media_mode")}")
                                if (session.optString("status") == "live") {
                                    TextButton(onClick = { scope.launch {
                                        val id = session.optString("id")
                                        try {
                                            val activeEngine = parentLiveCallEngine
                                            if (activeEngine != null && parentLiveCallSessionId == id) activeEngine.end()
                                            else container.api.call("POST", "/v1/parent-live/$id/end", JSONObject())
                                            parentLiveCallEngine = null
                                            parentLiveCallSessionId = ""
                                            loadParentLiveData()
                                            notice = "تم إنهاء جلسة الإشراف."
                                        } catch (e: Exception) { notice = userFacingError(e) }
                                    } }) { Text("إنهاء الجلسة") }
                                }
                                if (session.optString("status") == "live" && session.optString("guardian_username") == container.prefs.username && parentLiveCallSessionId != session.optString("id")) {
                                    TextButton(onClick = { scope.launch {
                                        var engine: ParentLiveRtcEngine? = null
                                        try {
                                            engine = ParentLiveRtcEngine(context, container.api, session.optString("id"), childSide = false, audioVideo = session.optString("media_mode") == "audio_video")
                                            parentLiveCallSessionId = session.optString("id")
                                            parentLiveCallChildSide = false
                                            parentLiveCallVideo = session.optString("media_mode") == "audio_video"
                                            engine.start()
                                            parentLiveCallEngine = engine
                                            notice = "اتصلت بجلسة الإشراف. يظل الإيقاف متاحًا من الجهازين."
                                        } catch (e: Exception) {
                                            engine?.closeLocalResources()
                                            parentLiveCallEngine = null
                                            parentLiveCallSessionId = ""
                                            notice = "تعذر بدء الجلسة حاليًا. حاول مرة أخرى لاحقًا."
                                        }
                                    } }) { Text("فتح البث المباشر") }
                                }
                            }
                            HorizontalDivider()
                        } }
                    }
                    HorizontalDivider()
                    Text("روابط الإشراف المسجلة", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.height(110.dp)) { items(parentLinks, key = { it.optString("id") }) { link ->
                        Text("${link.optString("guardian_username")} ← ${link.optString("child_username")} · ${link.optString("status")}")
                    } }
                    if (selectedParentChildId.isNotBlank()) {
                        HorizontalDivider()
                        Text("نشاط الحساب المرتبط", style = MaterialTheme.typography.titleMedium)
                        Text(parentalResult, style = MaterialTheme.typography.bodySmall)
                        Text("المحادثات الفردية")
                        LazyColumn(Modifier.height(140.dp)) { items(parentalConversations, key = { it.optString("id") }) { item ->
                            TextButton(onClick = { scope.launch { try { loadParentConversationMessages(item.optString("id")) } catch (e: Exception) { notice = userFacingError(e) } } }) {
                                Text("@${item.optString("peer_username")} · ${item.optString("last_message", "")}")
                            }
                        } }
                        Text("المجموعات")
                        LazyColumn(Modifier.height(120.dp)) { items(parentalGroups, key = { it.optString("id") }) { item ->
                            TextButton(onClick = { scope.launch { try { loadParentGroupMessages(item.optString("id")) } catch (e: Exception) { notice = userFacingError(e) } } }) {
                                Text("${item.optString("name")} · ${item.optInt("member_count")} أعضاء")
                            }
                        } }
                        Text(selectedParentScope)
                        LazyColumn(Modifier.height(180.dp)) { items(parentalMessages, key = { it.optString("id") }) { item ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text("${item.optString("sender_id")} · ${item.optString("body")}")
                                if (!item.isNull("media_id")) Text("مرفق: ${item.optString("media_id")}", style = MaterialTheme.typography.bodySmall)
                            }
                        } }
                    }
                }
                "admin" -> {
                    when (role) {
                        "super_admin", "admin" -> {
                            Text("لوحة الإدارة", style = MaterialTheme.typography.titleMedium)
                            adminStats?.let { Text("المستخدمون: ${it.optInt("users")} · المجموعات: ${it.optInt("groups")} · البلاغات المفتوحة: ${it.optInt("open_reports")}") }
                            if (canReviewReports) {
                                Text("البلاغات المفتوحة", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.weight(1f, fill = false)) { items(reports, key = { it.optString("id") }) { report ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Column(Modifier.padding(10.dp)) {
                                    Text("${report.optString("reason")} · ${report.optString("target_username")}")
                                    Text(report.optString("details"))
                                    Row {
                                        TextButton(onClick = { scope.launch { try {
                                            reportContext = container.api.call("GET", "/v1/admin/reports/${report.optString("id")}/context?reason=" + java.net.URLEncoder.encode("Reviewing this submitted report for moderation.", "UTF-8"))
                                            reportContextForId = report.optString("id")
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("معاينة المحتوى") }
                                        TextButton(onClick = { scope.launch { try { container.api.call("POST", "/v1/admin/reports/${report.optString("id")}/resolve", JSONObject().put("status", "resolved").put("resolution", "تمت المراجعة")); loadAdmin() } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("حل البلاغ") }
                                        TextButton(onClick = { scope.launch { try { container.api.call("POST", "/v1/admin/reports/${report.optString("id")}/resolve", JSONObject().put("status", "dismissed").put("resolution", "غير مخالف")); loadAdmin() } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("رفض البلاغ") }
                                    }
                                    if (reportContextForId == report.optString("id")) {
                                        val contextItem = reportContext?.optJSONObject("context")
                                        Text("مقدم البلاغ: ${report.optString("reporter")} · المستهدف: ${report.optString("target_username")}", style = MaterialTheme.typography.bodySmall)
                                        Text(contextItem?.let { "${it.optString("sender_username")} · ${it.optString("body").ifBlank { if (it.optString("media_id").isNotBlank()) "مرفق: ${it.optString("media_id")}" else "رسالة بدون نص" }}" } ?: "لا توجد رسالة محددة مرتبطة بالبلاغ", style = MaterialTheme.typography.bodySmall)
                                        val evidenceMediaId = contextItem?.optString("media_id").orEmpty()
                                        if (evidenceMediaId.isNotBlank()) TextButton(onClick = { scope.launch { try {
                                            container.online.downloadAttachment(context, evidenceMediaId, report.optString("id"))
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("فتح المرفق المبلّغ عنه") }
                                    }
                                } }
                                } }
                            } else Text("هذا الحساب لا يملك صلاحية مراجعة البلاغات.", style = MaterialTheme.typography.bodySmall)
                            if (role == "admin" && canManageUsers) {
                                HorizontalDivider(); Text("إدارة حالة الحسابات", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(180.dp)) { items(adminUsers, key = { it.optString("id") }) { user ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("@${user.optString("username")} · ${user.optString("account_status")}")
                                        if (user.optString("role") == "user") TextButton(onClick = { scope.launch { try {
                                            val next = if (user.optString("account_status") == "suspended") "active" else "suspended"
                                            container.api.call("PUT", "/v1/admin/users/${user.optString("id")}/status", JSONObject().put("status", next)); loadAdmin()
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text(if (user.optString("account_status") == "suspended") "تفعيل" else "إيقاف") }
                                    }
                                } }
                            }
                            if (role == "admin" && canManageGroups) {
                                HorizontalDivider(); Text("إدارة المجموعات", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(180.dp)) { items(adminGroups, key = { it.optString("id") }) { group ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${group.optString("name")} · ${group.optInt("member_count")} أعضاء")
                                        TextButton(onClick = { scope.launch { try {
                                            container.api.call("DELETE", "/v1/admin/groups/${group.optString("id")}"); loadAdmin()
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("حذف") }
                                    }
                                } }
                            }
                            if (role == "super_admin") {
                                SuperAdminTools(container)
                                HorizontalDivider(); Text("إنشاء Admin عادي", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(newAdminUsername, { newAdminUsername = it }, label = { Text("اسم المستخدم") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(newAdminEmail, { newAdminEmail = it }, label = { Text("البريد الإلكتروني للأدمن") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Text("سيتم إرسال دعوة عبر البريد. لن يتفعّل دور الأدمن إلا بعد تأكيد البريد.", style = MaterialTheme.typography.bodySmall)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(newAdminCanReviewReports, { newAdminCanReviewReports = it }); Text("مراجعة البلاغات")
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(newAdminCanManageUsers, { newAdminCanManageUsers = it }); Text("إدارة حالة الحسابات")
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(newAdminCanManageGroups, { newAdminCanManageGroups = it }); Text("صلاحية إدارة المجموعات")
                                }
                                Button(onClick = { scope.launch { try {
                                    val selectedCaps = buildList {
                                        if (newAdminCanReviewReports) add("review_reports")
                                        if (newAdminCanManageUsers) add("manage_users")
                                        if (newAdminCanManageGroups) add("manage_groups")
                                    }
                                    container.api.call("POST", "/v1/admins", JSONObject().put("username", newAdminUsername).put("email", newAdminEmail.trim()).put("display_name", newAdminUsername).put("capabilities", JSONArray(selectedCaps)))
                                    newAdminUsername = ""; newAdminEmail = ""; notice = "تم إرسال دعوة الأدمن عبر البريد"; loadAdmin()
                                } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = newAdminUsername.isNotBlank() && newAdminEmail.contains("@")) { Text("إرسال دعوة الأدمن") }
                                Text("إدارة الأدمنز العاديين", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(150.dp)) { items(adminAccounts, key = { it.optString("id") }) { admin ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Text("@${admin.optString("username")} · ${if (admin.optInt("active") == 1) "نشط" else "موقوف"}")
                                        Row {
                                            TextButton(onClick = { scope.launch { try {
                                                container.api.call("PUT", "/v1/admins/${admin.optString("id")}", JSONObject().put("active", admin.optInt("active") != 1).put("capabilities", JSONArray(admin.optJSONArray("capabilities")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList<String>())))
                                                loadAdmin()
                                            } catch (e: Exception) { notice = userFacingError(e) } } }) { Text(if (admin.optInt("active") == 1) "إيقاف" else "تفعيل") }
                                            TextButton(onClick = { scope.launch { try {
                                                container.api.call("DELETE", "/v1/admins/${admin.optString("id")}")
                                                loadAdmin()
                                            } catch (e: Exception) { notice = userFacingError(e) } } }) { Text("إزالة دور الأدمن") }
                                        }
                                    }
                                } }
                                Text("كل المجموعات", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(160.dp)) { items(adminGroups, key = { it.optString("id") }) { group ->
                                    TextButton(onClick = { adminGroupId = group.optString("id") }) {
                                        Text("${group.optString("name")} · ${group.optInt("member_count")} أعضاء · ${group.optString("id")}")
                                    }
                                } }
                                Text("مراجعة رسائل مجموعة", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(adminGroupId, { adminGroupId = it }, label = { Text("Group ID") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { scope.launch { try {
                                    val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                    adminGroupResult = container.api.call("GET", "/v1/admin/groups/$adminGroupId/messages?reason=" + reason).toString(2)
                                } catch (e: Exception) { adminGroupResult = userFacingError(e) } } }, enabled = adminGroupId.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("عرض رسائل المجموعة") }
                                Button(onClick = { scope.launch { try {
                                    val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                    adminGroupMembersResult = container.api.call("GET", "/v1/admin/groups/$adminGroupId/members?reason=" + reason).toString(2)
                                } catch (e: Exception) { adminGroupMembersResult = userFacingError(e) } } }, enabled = adminGroupId.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("عرض أعضاء المجموعة") }
                                Text(adminGroupMembersResult, style = MaterialTheme.typography.bodySmall)
                                Text(adminGroupResult, style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(mediaIdForAdmin, { mediaIdForAdmin = it }, label = { Text("Media ID للاطلاع على مرفق") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { scope.launch { try {
                                    container.online.downloadAttachment(context, mediaIdForAdmin, adminReason = sensitiveReason)
                                } catch (e: Exception) { sensitiveResult = userFacingError(e) } } }, enabled = mediaIdForAdmin.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("فتح المرفق") }
                                Text("مراجعة روابط أولياء الأمور", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(120.dp)) { items(parentAdminLinks, key = { it.optString("id") }) { link ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${link.optString("guardian_username")} ← ${link.optString("child_username")} · ${link.optString("status")}")
                                        if (link.optString("status") == "active" && link.isNull("guardian_verified_at")) {
                                            TextButton(onClick = { scope.launch { try {
                                                container.api.call("POST", "/v1/admin/parent-links/${link.optString("id")}/verify", JSONObject().put("verified", true))
                                                loadAdmin()
                                                notice = "تم توثيق صفة ولي الأمر. لا تضغط إلا بعد مراجعة مستندات الهوية والصلة."
                                            } catch (e: Exception) { notice = userFacingError(e) } } }) {
                                                Text("تأكيد بعد مراجعة مستندات الهوية")
                                            }
                                        } else if (!link.isNull("guardian_verified_at")) {
                                            Text("تم التحقق من صفة ولي الأمر.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                } }
                                Text("حسابات المستخدمين", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    sensitiveReason,
                                    { sensitiveReason = it },
                                    label = { Text("سبب مراجعة الحساب أو المحادثة (8 أحرف على الأقل)") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                LazyColumn(Modifier.height(180.dp)) { items(adminUsers, key = { it.optString("id") }) { user ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Text("@${user.optString("username")} · ${user.optString("role")} · ${user.optString("account_status")}", modifier = Modifier.weight(1f))
                                        if (role == "super_admin") TextButton(onClick = { 
                                            sensitiveUserId = user.optString("id")
                                            scope.launch { try {
                                                val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                                val result = container.api.call("GET", "/v1/admin/users/${user.optString("id")}?reason=" + reason)
                                                sensitiveResult = result.toString(2)
                                                sensitiveConversations.clear()
                                                conversationResult = ""
                                            } catch (e: Exception) { sensitiveResult = userFacingError(e) } }
                                        }, enabled = sensitiveReason.trim().length >= 8) { Text("تفاصيل") }
                                        if (user.optString("role") != "super_admin") TextButton(onClick = { scope.launch { try {
                                            val next = if (user.optString("account_status") == "suspended") "active" else "suspended"
                                            container.api.call("PUT", "/v1/admin/users/${user.optString("id")}/status", JSONObject().put("status", next))
                                            val refreshed = container.api.call("GET", "/v1/admin/users")
                                            adminUsers.clear(); val refreshedArray = refreshed.optJSONArray("users") ?: JSONArray()
                                            for (i in 0 until refreshedArray.length()) adminUsers.add(refreshedArray.getJSONObject(i))
                                        } catch (e: Exception) { notice = userFacingError(e) } } }) { Text(if (user.optString("account_status") == "suspended") "تفعيل" else "إيقاف") }
                                    }
                                } }
                                Text("سجل تدقيق Super Admin", style = MaterialTheme.typography.titleSmall)
                                LazyColumn(Modifier.height(160.dp)) { items(adminAuditEvents) { ev ->
                                    Text("${ev.optString("action")} · ${ev.optString("entity_type")}/${ev.optString("entity_id")}", style = MaterialTheme.typography.bodySmall)
                                } }
                                OutlinedTextField(sensitiveUserId, { sensitiveUserId = it }, label = { Text("User ID لمراجعة سجل الحساب الحساس") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { scope.launch { try {
                                    val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                    val result = container.api.call("GET", "/v1/admin/users/$sensitiveUserId?reason=" + reason)
                                    sensitiveResult = result.toString(2)
                                } catch (e: Exception) { sensitiveResult = userFacingError(e) } } }, enabled = sensitiveUserId.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("مراجعة بيانات الحساب") }
                                Text(sensitiveResult, style = MaterialTheme.typography.bodySmall)
                                Button(onClick = { scope.launch { try {
                                    val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                    val result = container.api.call("GET", "/v1/admin/users/$sensitiveUserId/conversations?reason=" + reason)
                                    sensitiveConversations.clear(); val ca = result.optJSONArray("conversations") ?: JSONArray()
                                    for (i in 0 until ca.length()) sensitiveConversations.add(ca.getJSONObject(i))
                                } catch (e: Exception) { sensitiveResult = userFacingError(e) } } }, enabled = sensitiveUserId.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("عرض محادثات الحساب") }
                                LazyColumn(Modifier.height(180.dp)) { items(sensitiveConversations, key = { it.optString("id") }) { conversation ->
                                    Column(Modifier.fillMaxWidth().clickable {
                                        conversationId = conversation.optString("id")
                                    }.padding(4.dp)) {
                                        Text("${conversation.optString("peer_username")} · ${conversation.optString("status")}")
                                        Text(conversation.optString("last_message"), style = MaterialTheme.typography.bodySmall)
                                    }
                                    HorizontalDivider()
                                } }
                                OutlinedTextField(conversationId, { conversationId = it }, label = { Text("Conversation ID لمراجعة المحادثة") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { scope.launch { try {
                                    val reason = java.net.URLEncoder.encode(sensitiveReason, "UTF-8")
                                    val result = container.api.call("GET", "/v1/admin/conversations/$conversationId/messages?reason=" + reason)
                                    conversationResult = result.toString(2)
                                } catch (e: Exception) { conversationResult = userFacingError(e) } } }, enabled = conversationId.isNotBlank() && sensitiveReason.trim().length >= 8) { Text("الاطلاع على المحادثة") }
                                Text(conversationResult, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        else -> {
                            Text("لا توجد صلاحية إدارية لهذا الحساب.")
                            Text("تهيئة أول Super Admin: استخدم السر الذي أعددته في Cloudflare مرة واحدة فقط.", style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(bootstrapSecret, { bootstrapSecret = it }, label = { Text("Super Admin bootstrap secret") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = { scope.launch { try {
                                container.api.call("POST", "/v1/admin/bootstrap", JSONObject(), extraHeaders = mapOf("X-Nyx-Bootstrap-Secret" to bootstrapSecret))
                                bootstrapSecret = ""; loadAdmin(); notice = "تمت تهيئة Super Admin"
                            } catch (e: Exception) { notice = userFacingError(e) } } }, enabled = bootstrapSecret.length >= 24) { Text("تهيئة Super Admin") }
                        }
                    }
                }
            }
        }
    }
    if (adminReauthDialog) {
        AlertDialog(
            onDismissRequest = {
                adminReauthDialog = false
                adminReauthPassword = ""
                tab = "groups"
            },
            title = { Text("تأكيد هوية الإدارة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أدخل كلمة مرور حساب الإدارة. صلاحية التأكيد عشر دقائق وعلى هذه الجلسة فقط.")
                    OutlinedTextField(
                        value = adminReauthPassword,
                        onValueChange = { adminReauthPassword = it },
                        label = { Text("كلمة المرور الحالية") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = adminReauthPassword.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                val response = container.api.call(
                                    "POST",
                                    "/v1/admin/reauth",
                                    JSONObject().put("password", adminReauthPassword),
                                )
                                adminReauthExpiresAt = response.optLong("reauth_expires_at")
                                adminReauthPassword = ""
                                adminReauthDialog = false
                                if (adminReauthExpiresAt <= System.currentTimeMillis()) {
                                    throw IllegalStateException("server returned an invalid reauthentication expiry")
                                }
                                loadAdmin()
                                notice = "تم تأكيد الهوية الإدارية."
                            } catch (e: Exception) {
                                notice = userFacingError(e)
                            }
                        }
                    },
                ) { Text("تأكيد") }
            },
            dismissButton = {
                TextButton(onClick = {
                    adminReauthDialog = false
                    adminReauthPassword = ""
                    tab = "groups"
                }) { Text("إلغاء") }
            },
        )
    }

    if (groupStickerPickerOpen) {
        StickerPickerDialog(
            prefs = container.prefs,
            onDismiss = { groupStickerPickerOpen = false },
            onSelected = { sticker ->
                groupStickerPickerOpen = false
                scope.launch {
                    try {
                        container.api.call("POST", "/v1/groups/$selectedGroup/messages",
                            JSONObject().put("client_id", java.util.UUID.randomUUID().toString()).put("body", StickerCatalog.payload(sticker)))
                        loadGroupMessages(selectedGroup)
                    } catch (e: Exception) { notice = userFacingError(e) }
                }
            },
        )
    }

    groupActionsFor?.let { group ->
        val groupId = group.optString("id")
        val pinned = container.prefs.scopeFlag("group", groupId, "pinned")
        val favorite = container.prefs.scopeFlag("group", groupId, "favorite")
        val vip = container.prefs.scopeFlag("group", groupId, "vip")
        AlertDialog(
            onDismissRequest = { groupActionsFor = null },
            title = { Text(group.optString("name")) },
            text = {
                Column {
                    TextButton(onClick = {
                        selectedGroup = groupId
                        selectedGroupName = group.optString("name")
                        groupEditName = selectedGroupName
                        groupEditDescription = group.optString("description")
                        groupActionsFor = null
                    }) { Text("فتح المجموعة") }
                    TextButton(onClick = {
                        container.prefs.setScopeFlag("group", groupId, "pinned", !pinned)
                        groupPreferenceRefresh++
                        groupActionsFor = null
                    }) { Text(if (pinned) "إلغاء التثبيت" else "تثبيت المجموعة") }
                    TextButton(onClick = {
                        container.prefs.setScopeFlag("group", groupId, "favorite", !favorite)
                        groupPreferenceRefresh++
                        groupActionsFor = null
                    }) { Text(if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة") }
                    TextButton(onClick = {
                        container.prefs.setScopeFlag("group", groupId, "vip", !vip)
                        groupPreferenceRefresh++
                        groupActionsFor = null
                    }) { Text(if (vip) "إلغاء أولوية VIP" else "جعل إشعارات المجموعة VIP") }
                    TextButton(onClick = {
                        groupMuteFor = group
                        groupActionsFor = null
                    }) { Text("كتم الإشعارات") }
                    TextButton(onClick = { scope.launch {
                        try {
                            container.api.call("POST", "/v1/reports", JSONObject()
                                .put("reason", "بلاغ عن مجموعة")
                                .put("details", "بلاغ عن المجموعة: ${group.optString("name")}")
                                .put("group_id", groupId))
                            notice = "تم إرسال بلاغ المجموعة للمراجعة"
                        } catch (e: Exception) { notice = userFacingError(e) }
                        groupActionsFor = null
                    } }) { Text("الإبلاغ عن المجموعة") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { groupActionsFor = null }) { Text("إغلاق") } },
        )
    }

    groupMuteFor?.let { group ->
        val groupId = group.optString("id")
        AlertDialog(
            onDismissRequest = { groupMuteFor = null },
            title = { Text("كتم إشعارات ${group.optString("name")}") },
            text = {
                Column {
                    val options = listOf(
                        "ساعة واحدة" to 3_600_000L,
                        "8 ساعات" to 8L * 3_600_000L,
                        "24 ساعة" to 24L * 3_600_000L,
                        "أسبوع" to 7L * 24L * 3_600_000L,
                        "دائمًا" to Long.MAX_VALUE,
                        "إلغاء الكتم" to 0L,
                    )
                    options.forEach { (label, duration) ->
                        TextButton(onClick = {
                            val until = when {
                                duration == 0L -> 0L
                                duration == Long.MAX_VALUE -> Long.MAX_VALUE
                                else -> System.currentTimeMillis() + duration
                            }
                            container.prefs.setScopeMutedUntil("group", groupId, until)
                            groupPreferenceRefresh++
                            groupMuteFor = null
                        }) { Text(label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { groupMuteFor = null }) { Text("إلغاء") } },
        )
    }

}


@Composable
private fun LiveVideoPreview(engine: ParentLiveRtcEngine, childSide: Boolean) {
    val context = LocalContext.current
    val track by (if (childSide) engine.localVideo else engine.remoteVideo).collectAsState()
    val renderer = remember(engine) {
        SurfaceViewRenderer(context).apply {
            engine.eglContext()?.let { init(it, null) }
            setMirror(childSide)
            setEnableHardwareScaler(true)
            setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        }
    }
    DisposableEffect(renderer, track) {
        track?.addSink(renderer)
        onDispose { track?.removeSink(renderer) }
    }
    DisposableEffect(renderer) { onDispose { renderer.release() } }
    AndroidView(factory = { renderer }, modifier = Modifier.fillMaxWidth().height(220.dp))
}


@Composable
private fun SuperAdminTools(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val sessions = remember { mutableStateListOf<JSONObject>() }
    var overview by remember { mutableStateOf<JSONObject?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var targetUserId by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    suspend fun refresh() {
        try {
            overview = container.api.call("GET", "/v1/admin/overview")
            val query = if (search.isBlank()) "" else "?q=" + java.net.URLEncoder.encode(search, "UTF-8")
            val response = container.api.call("GET", "/v1/admin/sessions" + query)
            sessions.clear()
            val rows = response.optJSONArray("sessions") ?: JSONArray()
            for (i in 0 until rows.length()) sessions.add(rows.getJSONObject(i))
            notice = ""
        } catch (e: Exception) { notice = userFacingError(e) }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مركز تحكم Super Admin", style = MaterialTheme.typography.titleLarge)
        Text("أدوات إدارة النظام والجلسات على مستوى جميع الحسابات. كل عملية إدارية حساسة تُسجل في سجل التدقيق.", style = MaterialTheme.typography.bodySmall)
        overview?.let { o ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("مؤشرات النظام", style = MaterialTheme.typography.titleMedium)
                    Text("المستخدمون: " + o.optInt("users") + " · النشطون: " + o.optInt("active_users") + " · الموقوفون: " + o.optInt("suspended_users"))
                    Text("المجموعات: " + o.optInt("groups") + " · الرسائل: " + o.optInt("messages") + " · البلاغات المفتوحة: " + o.optInt("open_reports"))
                    Text("الأدمنز: " + o.optInt("admins") + " · الجلسات النشطة: " + o.optInt("active_sessions") + " · أجهزة Push: " + o.optInt("registered_push_devices"))
                    Text("حسابات جديدة خلال 24 ساعة: " + o.optInt("new_users_24h") + " · محاولات دخول: " + o.optInt("login_attempts_24h"))
                }
            }
        }
        Text("الجلسات النشطة على المنصة", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(search, { search = it }, label = { Text("بحث باسم المستخدم أو الجهاز") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { scope.launch { refresh() } }) { Text("بحث / تحديث") }
            TextButton(onClick = { search = ""; scope.launch { refresh() } }) { Text("مسح") }
        }
        LazyColumn(Modifier.height(230.dp)) {
            items(sessions, key = { it.optString("session_id") }) { session ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("@" + session.optString("username") + " · " + session.optString("device_name") + " (" + session.optString("platform") + ")")
                    Text("آخر نشاط: " + formatDateTime(session.optLong("last_seen_at")), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { scope.launch {
                        try {
                            container.api.call("DELETE", "/v1/admin/sessions/" + session.optString("session_id"))
                            notice = "تم إنهاء جلسة الجهاز."
                            refresh()
                        } catch (e: Exception) { notice = userFacingError(e) }
                    } }) { Text("إنهاء الجلسة") }
                    HorizontalDivider()
                }
            }
        }
        Text("إجراءات حساب متقدمة", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(targetUserId, { targetUserId = it.trim() }, label = { Text("معرّف الحساب") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { scope.launch {
                try {
                    val result = container.api.call("DELETE", "/v1/admin/users/" + targetUserId + "/sessions")
                    notice = "تم إنهاء " + result.optInt("revoked") + " جلسة للحساب."
                    refresh()
                } catch (e: Exception) { notice = userFacingError(e) }
            } }, enabled = targetUserId.isNotBlank()) { Text("إنهاء كل الجلسات") }
            TextButton(onClick = { scope.launch {
                try {
                    container.api.call("DELETE", "/v1/admin/users/" + targetUserId + "/recovery")
                    notice = "تم إلغاء مفتاح الاسترداد الحالي."
                } catch (e: Exception) { notice = userFacingError(e) }
            } }, enabled = targetUserId.isNotBlank()) { Text("إلغاء مفتاح الاسترداد") }
        }
        if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error)
    }
}
