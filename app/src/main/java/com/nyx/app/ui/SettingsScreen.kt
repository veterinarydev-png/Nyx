package com.nyx.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import com.nyx.app.BuildConfig
import com.nyx.app.R
import com.nyx.app.domain.Rules
import com.nyx.app.net.SyncStatus
import com.nyx.app.security.BiometricAuth
import com.nyx.app.security.PinHasher
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val prefs = container.prefs
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val syncStatus by container.sync.status.collectAsState()
    var urlInput by remember { mutableStateOf(prefs.serverUrl.ifBlank { BuildConfig.DEFAULT_SERVER_URL }) }
    var authMode by remember { mutableStateOf<String?>(null) }

    var editProfile by remember { mutableStateOf(false) }
    var pinSetup by remember { mutableStateOf(false) }
    var pinDisable by remember { mutableStateOf(false) }
    var wipeConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { NyxTopBar(title = stringResource(R.string.settings), onBack = onBack) },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // ---- profile ----
            SectionTitle(R.string.profile)
            Text(text = prefs.displayName, style = MaterialTheme.typography.titleLarge)
            Text(
                text = "@" + prefs.username,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (prefs.bio.isNotEmpty()) Text(text = prefs.bio)
            TextButton(onClick = { editProfile = true }) {
                Text(stringResource(R.string.edit_profile))
            }
            HorizontalDivider()

            // ---- appearance ----
            SectionTitle(R.string.appearance)
            ThemeOption(R.string.theme_system, 0, prefs.themeMode) { prefs.setThemeMode(0) }
            ThemeOption(R.string.theme_light, 1, prefs.themeMode) { prefs.setThemeMode(1) }
            ThemeOption(R.string.theme_dark, 2, prefs.themeMode) { prefs.setThemeMode(2) }
            HorizontalDivider()

            // ---- privacy ----
            SectionTitle(R.string.privacy)
            Text(
                text = stringResource(R.string.privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow(R.string.show_last_seen, prefs.showLastSeen) { prefs.setShowLastSeen(it) }
            SwitchRow(R.string.show_online, prefs.showOnline) { prefs.setShowOnline(it) }
            SwitchRow(R.string.read_receipts, prefs.readReceipts) { prefs.setReadReceipts(it) }
            SwitchRow(R.string.ghost_mode, prefs.ghostMode) { prefs.setGhostMode(it) }
            SwitchRow(R.string.hide_notification_content, prefs.hideNotificationContent) {
                prefs.setHideNotificationContent(it)
            }
            HorizontalDivider()

            // ---- security ----
            SectionTitle(R.string.security)
            Text(
                text = stringResource(R.string.screen_protection_always_on),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.screen_protection_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!prefs.lockEnabled) {
                Button(onClick = { pinSetup = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.set_pin))
                }
            } else {
                Text(text = stringResource(R.string.app_lock_on))
                Row {
                    TextButton(onClick = { pinSetup = true }) {
                        Text(stringResource(R.string.change_pin))
                    }
                    TextButton(onClick = { pinDisable = true }) {
                        Text(stringResource(R.string.turn_off_lock))
                    }
                }
                if (BiometricAuth.isSupported()) {
                    SwitchRow(R.string.use_biometrics, prefs.biometricEnabled) {
                        prefs.setBiometricEnabled(it)
                    }
                }
            }
            HorizontalDivider()

            // ---- server ----
            SectionTitle(R.string.server)
            if (prefs.loggedIn) {
                Text(text = stringResource(R.string.connected_as, prefs.accountUsername))
                Text(
                    text = prefs.serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        when (syncStatus) {
                            SyncStatus.OK -> R.string.sync_ok
                            SyncStatus.OFFLINE -> R.string.sync_offline
                            SyncStatus.ERROR -> R.string.sync_error
                            SyncStatus.IDLE -> R.string.sync_idle
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row {
                    TextButton(onClick = { scope.launch { container.sync.syncOnce() } }) {
                        Text(stringResource(R.string.sync_now))
                    }
                    TextButton(onClick = { scope.launch { container.online.logout(container.currentPushToken) } }) {
                        Text(stringResource(R.string.disconnect))
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.server_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it.trim() },
                    label = { Text(stringResource(R.string.server_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    Button(onClick = {
                        if (Rules.isValidServerUrl(urlInput)) {
                            authMode = "register"
                        } else {
                            Toast.makeText(context, R.string.server_url_invalid, Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text(stringResource(R.string.create_account))
                    }
                    TextButton(onClick = {
                        if (Rules.isValidServerUrl(urlInput)) {
                            authMode = "login"
                        } else {
                            Toast.makeText(context, R.string.server_url_invalid, Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text(stringResource(R.string.log_in))
                    }
                }
            }
            HorizontalDivider()

            // ---- emergency ----
            SectionTitle(R.string.emergency)
            Text(
                text = stringResource(R.string.emergency_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { wipeConfirm = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.emergency_button))
            }
            HorizontalDivider()

            // ---- about ----
            SectionTitle(R.string.about)
            Text(text = stringResource(R.string.version_label, BuildConfig.APP_VERSION))
            if (prefs.termsAcceptedAt > 0L) {
                Text(
                    text = stringResource(
                        R.string.terms_accepted_info,
                        prefs.termsVersion,
                        formatDateTime(prefs.termsAcceptedAt),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    authMode?.let { mode ->
        AuthDialog(
            register = mode == "register",
            onSubmit = { password ->
                scope.launchOnline(context, onDone = { authMode = null }) {
                    if (mode == "register") {
                        container.online.register(urlInput, prefs.username, prefs.displayName, password)
                    } else {
                        container.online.login(urlInput, prefs.username, password)
                    }
                }
            },
            onDismiss = { authMode = null },
        )
    }

    if (editProfile) {
        EditProfileDialog(
            initialName = prefs.displayName,
            initialBio = prefs.bio,
            onSave = { name, bio ->
                prefs.updateProfile(name, bio)
                editProfile = false
            },
            onDismiss = { editProfile = false },
        )
    }

    if (pinSetup) {
        PinSetupDialog(
            onSave = { pin ->
                val salt = PinHasher.newSalt()
                val hash = PinHasher.hash(pin, salt)
                prefs.enableLock(PinHasher.encode(salt), PinHasher.encode(hash))
                pinSetup = false
            },
            onDismiss = { pinSetup = false },
        )
    }

    if (pinDisable) {
        PinDisableDialog(
            verify = { pin ->
                val salt = prefs.pinSalt
                val hash = prefs.pinHash
                salt != null && hash != null && PinHasher.verify(pin, salt, hash)
            },
            onVerified = {
                prefs.disableLock()
                container.session.reset()
                pinDisable = false
            },
            onDismiss = { pinDisable = false },
        )
    }

    if (wipeConfirm) {
        AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { wipeConfirm = false },
            title = { Text(stringResource(R.string.emergency_button)) },
            text = { Text(stringResource(R.string.emergency_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    wipeConfirm = false
                    scope.launch { container.emergencyWipe() }
                }) {
                    Text(
                        text = stringResource(R.string.wipe_now),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { wipeConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SwitchRow(labelRes: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(labelRes), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ThemeOption(labelRes: Int, mode: Int, selectedMode: Int, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onSelect() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selectedMode == mode, onClick = onSelect)
        Text(text = stringResource(labelRes))
    }
}

@Composable
private fun PinField(value: String, labelRes: Int, isError: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 8 && it.all { ch -> ch in '0'..'9' }) onChange(it) },
        label = { Text(stringResource(labelRes)) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun EditProfileDialog(
    initialName: String,
    initialBio: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var bio by remember { mutableStateOf(initialBio) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_profile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 140) bio = it },
                    label = { Text(stringResource(R.string.bio_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (Rules.isValidDisplayName(name)) onSave(name.trim(), bio.trim())
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun PinSetupDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinField(pin, R.string.new_pin, error) {
                    pin = it
                    error = false
                }
                PinField(confirm, R.string.confirm_pin, error) {
                    confirm = it
                    error = false
                }
                if (error) {
                    Text(
                        text = stringResource(R.string.pin_invalid_or_mismatch),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (Rules.isValidPin(pin) && pin == confirm) onSave(pin) else error = true
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun PinDisableDialog(
    verify: (String) -> Boolean,
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.turn_off_lock)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinField(pin, R.string.pin, error) {
                    pin = it
                    error = false
                }
                if (error) {
                    Text(
                        text = stringResource(R.string.wrong_pin),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (verify(pin)) onVerified() else error = true
            }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun AuthDialog(register: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (register) R.string.create_account else R.string.log_in)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = false
                    },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    isError = error,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (register) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = {
                            confirm = it
                            error = false
                        },
                        label = { Text(stringResource(R.string.confirm_password)) },
                        singleLine = true,
                        isError = error,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error) {
                    Text(
                        text = stringResource(R.string.password_invalid),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val valid = Rules.isValidPassword(password) && (!register || password == confirm)
                if (valid) onSubmit(password) else error = true
            }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
