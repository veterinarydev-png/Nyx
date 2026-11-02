package com.nyx.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nyx.app.ui.NyxApp
import com.nyx.app.ui.theme.NyxTheme

class MainActivity : ComponentActivity() {
    private val container: AppContainer
        get() = (application as NyxApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The OS uses the window background when it omits the Recents snapshot.
        window.setBackgroundDrawableResource(android.R.color.black)
        applyScreenProtection()
        container.handleNotificationIntent(intent)

        enableEdgeToEdge()
        setContent {
            NyxTheme(themeMode = container.prefs.themeMode) {
                NyxApp(container)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        container.handleNotificationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Re-assert protection whenever Nyx becomes visible, including split-screen resumes.
        applyScreenProtection()
    }

    override fun onStart() {
        super.onStart()
        container.foreground.value = true
    }

    override fun onStop() {
        super.onStop()
        container.foreground.value = false
        // Re-lock whenever the app leaves the screen (but not on rotation).
        if (!isChangingConfigurations) container.session.lock()
    }

    /**
     * Mandatory protection for the whole Nyx window. Android applies this to screenshots,
     * screen recording/casting, and the Nyx portion of multi-window captures. The Recents
     * task preview is separately disabled on Android 13+ so it remains blank/black.
     */
    private fun applyScreenProtection() {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
    }
}
