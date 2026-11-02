package com.nyx.app.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nyx.app.AppContainer
import com.nyx.app.domain.Rules
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Entry gates in order: terms -> profile -> app lock -> main screens. */
@Composable
fun NyxApp(container: AppContainer) {
    val prefs = container.prefs
    val unlocked by container.session.unlocked.collectAsState()
    var accountPage by rememberSaveable { mutableStateOf<String?>(null) }

    when {
        !prefs.termsAccepted -> TermsScreen(onAccept = { prefs.acceptTerms(Rules.TERMS_VERSION) })
        accountPage != null -> AccountAccessScreen(
            container = container,
            initialPage = accountPage ?: "login",
            onBack = { accountPage = null },
            onComplete = { accountPage = null },
        )
        !prefs.hasProfile -> OnboardingScreen(
            onDone = { name, username, bio -> prefs.createProfile(name, username, bio) },
            onOpenAccount = { page, name, username, bio ->
                if (Rules.isValidDisplayName(name) && Rules.isValidUsername(username)) {
                    prefs.createProfile(name, username, bio)
                }
                accountPage = page
            },
        )
        prefs.lockEnabled && !unlocked -> LockScreen(
            prefs = prefs,
            onUnlocked = { container.session.unlock() },
        )
        else -> MainFlow(container)
    }
}

/** Tiny back stack kept as one string ("home|chat/ID|settings") so it survives rotation. */
@Composable
private fun MainFlow(container: AppContainer) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var stack by rememberSaveable { mutableStateOf("home") }
    val screens = stack.split("|")
    val current = screens.last()
    val notificationRoute by container.notificationRoute.collectAsState()

    LaunchedEffect(notificationRoute) {
        val route = notificationRoute ?: return@LaunchedEffect
        stack = "home|$route"
        container.consumeNotificationRoute()
    }

    LaunchedEffect(container.prefs.localChatScope) { container.chats.ensureSavedMessages() }

    // While the app is on screen: sync with the server every few seconds (does nothing if not connected).
    LaunchedEffect(Unit) {
        container.foreground.collectLatest { visible ->
            if (visible) {
                while (true) {
                    container.sync.syncOnce()
                    container.refreshPushRegistration()
                    delay(4000)
                }
            }
        }
    }

    BackHandler(enabled = screens.size > 1) {
        stack = screens.dropLast(1).joinToString("|")
    }

    when {
        current == "features" || current == "features/groups" || current.startsWith("features/group/") || current == "features/admin" || current == "features/parent" -> FeatureCenterScreen(
            container = container,
            initialGroupId = current.takeIf { it.startsWith("features/group/") }?.removePrefix("features/group/"),
            initialTab = when {
                current == "features" || current == "features/groups" -> "groups"
                current.startsWith("features/") -> current.removePrefix("features/")
                else -> null
            },
            onBack = { stack = screens.dropLast(1).joinToString("|") },
            onNavigateMain = { destination ->
                stack = when {
                    destination == "chats" -> "home"
                    destination == "groups" -> "features/groups"
                    destination == "nearby" -> stack + "|nearby"
                    destination == "security" -> stack + "|security"
                    destination.startsWith("account/") -> stack + "|" + destination
                    else -> "settings"
                }
            },
        )
        current == "nearby" -> NearbyScreen(
            container = container,
            onBack = { stack = screens.dropLast(1).joinToString("|") },
        )
        current == "security" -> SecurityCenterScreen(
            container = container,
            onBack = { stack = screens.dropLast(1).joinToString("|") },
        )
        current.startsWith("account/") -> AccountAccessScreen(
            container = container,
            initialPage = current.removePrefix("account/"),
            onBack = { stack = screens.dropLast(1).joinToString("|") },
            onComplete = { stack = "home" },
        )
        current == "settings" -> SettingsScreen(
            container = container,
            onBack = { stack = screens.dropLast(1).joinToString("|") },
            onNavigateMain = { destination ->
                stack = when {
                    destination == "chats" -> "home"
                    destination == "groups" -> "features/groups"
                    destination == "nearby" -> "nearby"
                    destination == "security" -> "security"
                    destination.startsWith("account/") -> stack + "|" + destination
                    else -> "settings"
                }
            },
        )
        current.startsWith("chat/") -> ChatScreen(
            container = container,
            conversationId = current.removePrefix("chat/"),
            onBack = { stack = screens.dropLast(1).joinToString("|") },
        )
        else -> ChatListScreen(
            container = container,
            onOpenChat = { id -> stack = stack + "|chat/" + id },
            onOpenSettings = { stack = stack + "|settings" },
            onOpenFeatures = { stack = "features/groups" },
        )
    }
}
