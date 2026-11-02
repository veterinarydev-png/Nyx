package com.nyx.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.nyx.app.data.ChatRepository
import com.nyx.app.data.LocalChatRepository
import com.nyx.app.data.NyxDb
import com.nyx.app.data.Prefs
import com.nyx.app.net.OnlineService
import com.nyx.app.net.ServerApi
import com.nyx.app.net.SyncManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class NyxApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("nyx_messages", "Nyx messages", NotificationManager.IMPORTANCE_HIGH),
            )
        }
        initializeFirebase()
    }

    private fun initializeFirebase() {
        val configured = BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
            BuildConfig.FIREBASE_SENDER_ID.isNotBlank()
        if (!configured) return
        try {
            val options = FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(this, options)
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                container.registerPushToken(token)
            }
        } catch (_: Exception) { /* Firebase remains optional until project config is supplied. */ }
    }
}

/** Whether the app lock is currently open. Re-locks when the app goes to the background. */
class SessionState(private val prefs: Prefs) {
    private val isOpen = MutableStateFlow(!prefs.lockEnabled)
    val unlocked: StateFlow<Boolean> = isOpen

    fun unlock() {
        isOpen.value = true
    }

    fun lock() {
        if (prefs.lockEnabled) isOpen.value = false
    }

    fun reset() {
        isOpen.value = true
    }
}

/** Manual dependency container (Hilt can replace this later). */
class AppContainer(app: Context) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastRegisteredPushToken: String? = null
    @Volatile var currentPushToken: String? = null
        private set
    val prefs = Prefs(app)
    private val local = LocalChatRepository(app, NyxDb(app)) { prefs.localChatScope }
    val chats: ChatRepository = local
    val session = SessionState(prefs)

    /** True while the app is on screen; the sync loop only runs then. */
    val foreground = MutableStateFlow(false)
    val notificationRoute = MutableStateFlow<String?>(null)

    fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val conversationId = intent.getStringExtra("conversation_id").orEmpty()
        val groupId = intent.getStringExtra("group_id").orEmpty()
        val type = intent.getStringExtra("notification_type").orEmpty()
        notificationRoute.value = when {
            conversationId.matches(Regex("[0-9a-fA-F-]{36}")) -> "chat/$conversationId"
            groupId.matches(Regex("[0-9a-fA-F-]{36}")) -> "features/group/$groupId"
            type == "new_report" -> "features/admin"
            type.startsWith("parent_link_") || type.startsWith("parent_live_") -> "features/parent"
            else -> "features"
        }
    }

    fun consumeNotificationRoute() {
        notificationRoute.value = null
    }

    val api = ServerApi(prefs)
    val sync = SyncManager(prefs, api, local)
    val online = OnlineService(prefs, api, sync)

    fun refreshPushRegistration() {
        if (!prefs.loggedIn) return
        try { FirebaseMessaging.getInstance().token.addOnSuccessListener { registerPushToken(it) } }
        catch (_: Exception) { /* Firebase is optional until configured. */ }
    }

    fun registerPushToken(token: String) {
        if (token.isBlank()) return
        currentPushToken = token
        if (!prefs.loggedIn || token == lastRegisteredPushToken) return
        ioScope.launch {
            try {
                api.call("POST", "/v1/devices/register", JSONObject().put("token", token).put("platform", "android"))
                lastRegisteredPushToken = token
            } catch (_: Exception) { /* Retry the registration on the next app start/token refresh. */ }
        }
    }

    /** Emergency button: wipes messages, profile, PIN and settings, then returns to the first screen. */
    suspend fun emergencyWipe() {
        sync.withSessionChange {
            try {
                val token = prefs.authToken
                if (token != null) {
                    api.call(
                        "POST",
                        "/v1/logout",
                        JSONObject().put("device_token", currentPushToken.orEmpty()),
                    )
                }
            } catch (_: Exception) {
                // The local emergency wipe must still complete while offline.
            } finally {
                try {
                    chats.wipe()
                } finally {
                    prefs.clearAll()
                    currentPushToken = null
                    lastRegisteredPushToken = null
                    session.reset()
                }
            }
        }
    }
}
