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
import com.nyx.app.security.NyxGoogleAuth
import java.time.LocalDate
import java.time.Period
import com.nyx.app.security.PinHasher
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onNavigateMain: (String) -> Unit = {},
) {
    val prefs = container.prefs
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val syncStatus by container.sync.status.collectAsState()
    val accountEndpoint = BuildConfig.DEFAULT_SERVER_URL
    var authMode by remember { mutableStateOf<String?>(null) }

    var editProfile by remember { mutableStateOf(false) }
    var pinSetup by remember { mutableStateOf(false) }
    var pinDisable by remember { mutableStateOf(false) }
    var wipeConfirm by remember { mutableStateOf(false) }
    var passwordResetOpen by remember { mutableStateOf(false) }
    var recoveryCodeOpen by remember { mutableStateOf(false) }
    var googleProfileOpen by remember { mutableStateOf(false) }
    var googlePendingToken by remember { mutableStateOf("") }
    var myEmail by remember { mutableStateOf("") }
    var myPhone by remember { mutableStateOf("") }
    var myBirthDate by remember { mutableStateOf("") }
    var accountDetailsOpen by remember { mutableStateOf(false) }
    var emailVerified by remember { mutableStateOf(false) }
    var emailCode by remember { mutableStateOf("") }
    var emailVerifyOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { NyxTopBar(title = stringResource(R.string.settings), onBack = onBack) },
        bottomBar = { NyxBottomBar("settings", onNavigateMain) },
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
            HorizontalDivider()

            // ---- notifications ----
            SectionTitle(R.string.notifications)
            SwitchRow(R.string.hide_notification_content, prefs.hideNotificationContent) {
                prefs.setHideNotificationContent(it)
            }
            Text(
                text = "لتحديد محادثة أو مجموعة كـ VIP أو كتم إشعاراتها، اضغط عليها ضغطة مطوّلة أو افتح قائمة ⋮. الأولوية والكتم يخصّان حسابك على هذا الجهاز فقط.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

            // ---- account ----
            SectionTitle(R.string.account)
            if (prefs.loggedIn) {
                Text(text = stringResource(R.string.connected_as, prefs.accountUsername))
                androidx.compose.runtime.LaunchedEffect(prefs.loggedIn) {
                    if (prefs.loggedIn) runCatching {
                        val me = container.api.call("GET", "/v1/me")
                        myEmail = me.optString("email")
                        myPhone = me.optString("phone_e164")
                        myBirthDate = me.optString("birth_date")
                        emailVerified = me.optBoolean("email_verified")
                    }
                }
                TextButton(onClick = { accountDetailsOpen = true }) { Text("تعديل بيانات الحساب") }
                if (myEmail.isNotBlank()) {
                    Text("البريد: " + myEmail + if (emailVerified) " · موثّق" else " · غير موثّق")
                    if (!emailVerified) TextButton(onClick = { emailVerifyOpen = true }) { Text("تأكيد البريد الإلكتروني") }
                }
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { scope.launch { container.sync.syncOnce() } }) {
                        Text(stringResource(R.string.sync_now))
                    }
                    TextButton(onClick = { scope.launch { container.online.logout(container.currentPushToken) } }) {
                        Text(stringResource(R.string.log_out))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onNavigateMain("security") }) { Text("الأجهزة والاسترداد") }
                    TextButton(onClick = { onNavigateMain("nearby") }) { Text("Nearby") }
                }
            } else {
                Text(
                    text = stringResource(R.string.account_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    Button(onClick = { onNavigateMain("account/register") }) {
                        Text(stringResource(R.string.create_account))
                    }
                    TextButton(onClick = { onNavigateMain("account/login") }) {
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

    if (accountDetailsOpen) {
        AccountDetailsDialog(
            initialEmail = myEmail,
            initialPhone = myPhone,
            initialBirthDate = myBirthDate,
            onDismiss = { accountDetailsOpen = false },
            onSave = { email, phone, birth ->
                myEmail = email.trim().lowercase()
                myPhone = phone.trim()
                myBirthDate = birth.trim()
                emailVerified = container.online.updateAccountProfile(email, phone, birth)
                if (!emailVerified) {
                    emailVerifyOpen = true
                    runCatching { container.online.requestEmailVerification() }
                }
            },
        )
    }

    if (emailVerifyOpen) {
        AlertDialog(
            onDismissRequest = { emailVerifyOpen = false; emailCode = "" },
            title = { Text("تأكيد البريد الإلكتروني") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أرسل رمزًا إلى بريدك ثم أدخله لتأكيد العنوان وإتاحة استعادة كلمة المرور.")
                    OutlinedTextField(emailCode, { emailCode = it.filter(Char::isDigit).take(6) }, label = { Text("رمز التحقق") }, singleLine = true)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        scope.launchOnline(context) { container.online.requestEmailVerification() }
                    }) { Text("إرسال رمز جديد") }
                    TextButton(enabled = emailCode.length == 6, onClick = {
                        scope.launchOnline(context, onDone = { emailVerifyOpen = false; emailCode = ""; emailVerified = true }) {
                            container.online.confirmEmailVerification(emailCode)
                        }
                    }) { Text("تأكيد") }
                }
            },
            dismissButton = { TextButton(onClick = { emailVerifyOpen = false; emailCode = "" }) { Text("إلغاء") } },
        )
    }
    if (passwordResetOpen) {
        PasswordResetDialog(
            onDismiss = { passwordResetOpen = false },
            requestCode = { email -> container.online.requestPasswordReset(accountEndpoint, email) },
            resetPassword = { email, code, password -> container.online.resetPassword(accountEndpoint, email, code, password) },
        )
    }

    if (googleProfileOpen) {
        GoogleProfileDialog(
            onDismiss = { googleProfileOpen = false; googlePendingToken = "" },
            onSubmit = { username, phone, birthDate ->
                scope.launchOnline(context, onDone = { googleProfileOpen = false; googlePendingToken = "" }) {
                    container.online.googleSignIn(accountEndpoint, googlePendingToken, username, phone, birthDate, prefs.displayName)
                }
            },
        )
    }
    authMode?.let { mode ->
        AuthDialog(
            register = mode == "register",
            displayName = prefs.displayName,
            username = prefs.username,
            googleEnabled = BuildConfig.GOOGLE_SERVER_CLIENT_ID.isNotBlank(),
            onSubmit = { password, email, phone, birthDate ->
                scope.launchOnline(context, onDone = { authMode = null }) {
                    if (mode == "register") {
                        container.online.register(accountEndpoint, prefs.username, prefs.displayName, password, email, phone, birthDate)
                        runCatching { container.online.requestEmailVerification() }
                    } else {
                        container.online.login(accountEndpoint, prefs.username, password)
                    }
                }
            },
            onForgotPassword = { passwordResetOpen = true; authMode = null },
            onRecoveryCode = { recoveryCodeOpen = true; authMode = null },
            onGoogle = {
                scope.launch {
                    try {
                        val token = NyxGoogleAuth.getIdToken(context, BuildConfig.GOOGLE_SERVER_CLIENT_ID)
                        try {
                            container.online.googleSignIn(accountEndpoint, token)
                            authMode = null
                            Toast.makeText(context, "تم تسجيل الدخول باستخدام Google", Toast.LENGTH_SHORT).show()
                        } catch (e: com.nyx.app.net.ApiException) {
                            if (e.code == 409) { googlePendingToken = token; googleProfileOpen = true } else throw e
                        }
                    } catch (e: Exception) { Toast.makeText(context, userFacingError(e), Toast.LENGTH_LONG).show() }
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
private fun AuthDialog(
    register: Boolean,
    displayName: String,
    username: String,
    googleEnabled: Boolean,
    onSubmit: (password: String, email: String, phone: String, birthDate: String) -> Unit,
    onForgotPassword: () -> Unit,
    onRecoveryCode: () -> Unit,
    onGoogle: () -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var birthDate by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val age = remember(birthDate) {
        runCatching { Period.between(LocalDate.parse(birthDate), LocalDate.now()).years }.getOrNull()
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (register) R.string.create_account else R.string.log_in)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (register) {
                    Text("الاسم: " + displayName + " · @" + username, style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(email, { email = it.trim().take(254); error = false }, label = { Text("البريد الإلكتروني") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' }.take(16); error = false }, label = { Text("رقم الهاتف مع مفتاح الدولة مثل +2010…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(birthDate, { birthDate = it.take(10); error = false }, label = { Text("تاريخ الميلاد YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("العمر: " + (age?.takeIf { it in 0..120 }?.toString() ?: "يُحسب من تاريخ الميلاد"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = false },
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
                        onValueChange = { confirm = it; error = false },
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
                        text = if (register) "راجع البريد والهاتف وتاريخ الميلاد وكلمة المرور." else stringResource(R.string.password_invalid),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!register) {
                    TextButton(onClick = onForgotPassword) { Text("نسيت كلمة المرور؟") }
                    TextButton(onClick = onRecoveryCode) { Text("استعادة بمفتاح احتياطي") }
                }
                TextButton(onClick = onGoogle, enabled = googleEnabled) {
                    Text(if (googleEnabled) "المتابعة باستخدام Google" else "Google — يحتاج إعداد OAuth")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val validDate = runCatching {
                    val date = LocalDate.parse(birthDate)
                    !date.isAfter(LocalDate.now()) && Period.between(date, LocalDate.now()).years <= 120
                }.getOrDefault(false)
                val validProfile = !register || (
                    email.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) &&
                    phone.matches(Regex("^\\+[1-9][0-9]{7,14}$")) && validDate
                )
                val valid = Rules.isValidPassword(password) && (!register || password == confirm) && validProfile
                if (valid) onSubmit(password, email, phone, birthDate) else error = true
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun GoogleProfileDialog(
    onDismiss: () -> Unit,
    onSubmit: (username: String, phone: String, birthDate: String) -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var birthDate by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text("استكمال حساب Google") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("نحتاج اسم مستخدم ورقم هاتف وتاريخ ميلاد لإكمال إنشاء حساب Nyx.")
                OutlinedTextField(username, { username = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(20) }, label = { Text("اسم المستخدم") }, singleLine = true)
                OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' }.take(16) }, label = { Text("رقم الهاتف الدولي") }, singleLine = true)
                OutlinedTextField(birthDate, { birthDate = it.take(10) }, label = { Text("تاريخ الميلاد YYYY-MM-DD") }, singleLine = true)
                if (invalid) Text("تحقق من البيانات. اسم المستخدم من 3 إلى 20 حرفًا والهاتف يبدأ بعلامة +.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val validDate = runCatching {
                    val date = LocalDate.parse(birthDate)
                    !date.isAfter(LocalDate.now()) && Period.between(date, LocalDate.now()).years <= 120
                }.getOrDefault(false)
                if (username.matches(Regex("^[A-Za-z0-9_]{3,20}$")) && phone.matches(Regex("^\\+[1-9][0-9]{7,14}$")) && validDate) {
                    onSubmit(username, phone, birthDate)
                } else invalid = true
            }) { Text("إكمال الحساب") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun RecoveryCodeResetDialog(
    onDismiss: () -> Unit,
    onRecover: suspend (username: String, code: String, password: String) -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("استعادة الحساب بمفتاح احتياطي") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("أدخل اسم المستخدم ومفتاح الاسترداد المكوّن من 32 رقمًا/حرفًا، ثم كلمة مرور جديدة.")
                OutlinedTextField(username, { username = it.take(20) }, label = { Text("اسم المستخدم") }, singleLine = true)
                OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() }.take(32) }, label = { Text("مفتاح الاسترداد") }, singleLine = true)
                OutlinedTextField(password, { password = it.take(128) }, label = { Text("كلمة المرور الجديدة (12 حرفًا على الأقل)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && username.isNotBlank() && code.length == 32 && password.length >= 12, onClick = {
                busy = true
                scope.launch {
                    try { onRecover(username,code,password); onDismiss() }
                    catch (e: Exception) { error = userFacingError(e) }
                    finally { busy = false }
                }
            }) { Text(if (busy) "جارٍ الاسترداد…" else "استعادة الحساب") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("إلغاء") } },
    )
}
