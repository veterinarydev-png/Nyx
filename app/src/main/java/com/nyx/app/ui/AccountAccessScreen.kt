package com.nyx.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import com.nyx.app.BuildConfig
import com.nyx.app.domain.Rules
import com.nyx.app.net.ApiException
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Full-page account entry: registration, login and password reset. */
@Composable
fun AccountAccessScreen(
    container: AppContainer,
    initialPage: String,
    onBack: () -> Unit,
    onComplete: () -> Unit,
) {
    var page by rememberSaveable(initialPage) {
        mutableStateOf(initialPage.takeIf { it in setOf("login", "register", "reset") } ?: "login")
    }
    var displayName by rememberSaveable { mutableStateOf(container.prefs.displayName) }
    var username by rememberSaveable { mutableStateOf(container.prefs.accountUsername.ifBlank { container.prefs.username }) }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var birthDate by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var resetCode by rememberSaveable { mutableStateOf("") }
    var resetRequested by rememberSaveable { mutableStateOf(false) }
    var signupVerificationPending by rememberSaveable { mutableStateOf(false) }
    var signupCode by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var feedbackSuccess by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val endpoint = BuildConfig.DEFAULT_SERVER_URL
    val serverReady = Rules.isValidServerUrl(endpoint)

    fun showError(error: Throwable) {
        val apiError = error as? ApiException
        feedback = if (page == "reset" && apiError?.code == 503) {
            "استعادة كلمة المرور بالبريد غير مفعّلة على الخادم حاليًا. اطلب من مسؤول الخادم تفعيل خدمة البريد، أو استخدم مفتاح الاسترداد الاحتياطي."
        } else {
            userFacingError(error)
        }
        feedbackSuccess = false
    }

    Scaffold(
        topBar = {
            NyxTopBar(
                title = when (page) {
                    "register" -> "إنشاء حساب Nyx"
                    "reset" -> "استعادة كلمة المرور"
                    else -> "تسجيل الدخول"
                },
                onBack = onBack,
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Nyx", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = when (page) {
                    "register" -> "أنشئ حسابًا لتتمكن من استخدام Nyx على أجهزتك."
                    "reset" -> "أدخل بريد حسابك الموثّق، ثم رمز التحقق وكلمة المرور الجديدة."
                    else -> "سجّل الدخول إلى حسابك للمتابعة إلى محادثاتك."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!serverReady) {
                Text(
                    "عنوان خادم Nyx الافتراضي غير مضبوط في نسخة التطبيق.",
                    color = MaterialTheme.colorScheme.error,
                )
            }

            when (page) {
                "register" -> {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(50); feedback = "" },
                        label = { Text("الاسم الظاهر") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(20); feedback = "" },
                        label = { Text("اسم المستخدم (3–20 حرفًا أو رقمًا أو _)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it.trim().take(254)
                            signupCode = ""
                            signupVerificationPending = false
                            feedback = ""
                        },
                        label = { Text("البريد الإلكتروني") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' }.take(16); feedback = "" },
                        label = { Text("رقم الهاتف الدولي مثل +2010…") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = birthDate,
                        onValueChange = { birthDate = it.filter { c -> c.isDigit() || c == '-' }.take(10); feedback = "" },
                        label = { Text("تاريخ الميلاد YYYY-MM-DD") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(128); feedback = "" },
                        label = { Text("كلمة المرور (8 أحرف على الأقل)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it.take(128); feedback = "" },
                        label = { Text("تأكيد كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (signupVerificationPending) {
                        Text(
                            "أرسلنا رمز تأكيد إلى $email. أدخل الرمز لإكمال إنشاء الحساب.",
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedTextField(
                            value = signupCode,
                            onValueChange = { signupCode = it.filter(Char::isDigit).take(6); feedback = "" },
                            label = { Text("رمز تأكيد البريد — 6 أرقام") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Button(
                        enabled = !busy && serverReady,
                        onClick = {
                            if (signupVerificationPending) {
                                if (signupCode.length != 6) {
                                    feedback = "أدخل رمز التأكيد المكوّن من 6 أرقام."
                                    feedbackSuccess = false
                                } else {
                                    busy = true
                                    feedback = ""
                                    scope.launch {
                                        try {
                                            container.online.confirmSignupEmail(endpoint, email, signupCode, username)
                                            container.prefs.createProfile(displayName.trim(), username.trim(), container.prefs.bio)
                                            onComplete()
                                        } catch (e: Exception) {
                                            showError(e)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            } else {
                                val parsedDate = runCatching { LocalDate.parse(birthDate) }.getOrNull()
                                val valid = Rules.isValidDisplayName(displayName) &&
                                    Rules.isValidUsername(username) &&
                                    Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email) &&
                                    Regex("^\\+[1-9][0-9]{7,14}$").matches(phone) &&
                                    parsedDate != null &&
                                    !parsedDate.isAfter(LocalDate.now()) &&
                                    !parsedDate.isBefore(LocalDate.now().minusYears(120)) &&
                                    Rules.isValidPassword(password) &&
                                    password == confirmPassword
                                if (!valid) {
                                    feedback = "راجع الاسم واسم المستخدم والبريد والهاتف وتاريخ الميلاد وكلمتي المرور."
                                    feedbackSuccess = false
                                } else {
                                    busy = true
                                    feedback = ""
                                    scope.launch {
                                        try {
                                            val authenticated = container.online.register(
                                                endpoint, username, displayName, password, email, phone, birthDate,
                                            )
                                            if (authenticated) {
                                                container.prefs.createProfile(displayName.trim(), username.trim(), container.prefs.bio)
                                                onComplete()
                                            } else {
                                                signupVerificationPending = true
                                                signupCode = ""
                                                feedback = "أرسلنا رمزًا إلى بريدك. أدخله هنا لإكمال إنشاء الحساب."
                                                feedbackSuccess = true
                                            }
                                        } catch (e: Exception) {
                                            showError(e)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "جارٍ إنشاء الحساب…" else if (signupVerificationPending) "تأكيد البريد وإنشاء الحساب" else "إنشاء الحساب") }
                    TextButton(
                        onClick = {
                            page = "login"; feedback = ""; password = ""; confirmPassword = ""
                            signupVerificationPending = false; signupCode = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("عندك حساب؟ سجّل الدخول") }
                }

                "reset" -> {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim().take(254); feedback = "" },
                        label = { Text("البريد الإلكتروني المرتبط بالحساب") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (resetRequested) {
                        OutlinedTextField(
                            value = resetCode,
                            onValueChange = { resetCode = it.filter(Char::isDigit).take(6); feedback = "" },
                            label = { Text("رمز التحقق — 6 أرقام") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it.take(128); feedback = "" },
                            label = { Text("كلمة المرور الجديدة (12 حرفًا على الأقل)") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it.take(128); feedback = "" },
                            label = { Text("تأكيد كلمة المرور الجديدة") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (!resetRequested) {
                        Button(
                            enabled = !busy && serverReady && Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email),
                            onClick = {
                                busy = true
                                feedback = ""
                                scope.launch {
                                    try {
                                        container.online.requestPasswordReset(endpoint, email)
                                        resetRequested = true
                                        feedback = "إذا كان البريد موثّقًا وميزة البريد مفعّلة، فسيصلك رمز صالح لمدة 15 دقيقة."
                                        feedbackSuccess = true
                                    } catch (e: Exception) {
                                        showError(e)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (busy) "جارٍ إرسال الرمز…" else "إرسال رمز الاستعادة") }
                    } else {
                        Button(
                            enabled = !busy && serverReady && resetCode.length == 6 && password.length >= 12 && password == confirmPassword,
                            onClick = {
                                busy = true
                                feedback = ""
                                scope.launch {
                                    try {
                                        container.online.resetPassword(endpoint, email, resetCode, password)
                                        resetRequested = false
                                        resetCode = ""
                                        password = ""
                                        confirmPassword = ""
                                        page = "login"
                                        feedback = "تم تغيير كلمة المرور. سجّل الدخول بكلمتك الجديدة."
                                        feedbackSuccess = true
                                    } catch (e: Exception) {
                                        showError(e)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (busy) "جارٍ تغيير كلمة المرور…" else "تغيير كلمة المرور") }
                    }
                    TextButton(
                        onClick = { page = "login"; resetRequested = false; feedback = ""; resetCode = ""; password = ""; confirmPassword = "" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("العودة إلى تسجيل الدخول") }
                }

                else -> {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it.trim().take(20); feedback = "" },
                        label = { Text("اسم المستخدم") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(128); feedback = "" },
                        label = { Text("كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !busy && serverReady && username.isNotBlank() && password.isNotBlank(),
                        onClick = {
                            busy = true
                            feedback = ""
                            scope.launch {
                                try {
                                    try {
                                        container.online.login(endpoint, username.trim(), password)
                                    } catch (e: Exception) {
                                        if (!container.prefs.loggedIn || !container.prefs.accountUsername.equals(username.trim(), ignoreCase = true)) throw e
                                    }
                                    val me = container.api.call("GET", "/v1/me")
                                    val accountName = me.optString("username").ifBlank { username.trim() }
                                    val display = me.optString("display_name").ifBlank { accountName }
                                    container.prefs.createProfile(display, accountName, container.prefs.bio)
                                    onComplete()
                                } catch (e: Exception) {
                                    showError(e)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "جارٍ تسجيل الدخول…" else "تسجيل الدخول") }
                    TextButton(
                        onClick = { page = "reset"; resetRequested = false; feedback = ""; resetCode = "" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("نسيت كلمة المرور؟") }
                    TextButton(
                        onClick = { page = "register"; feedback = "" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("إنشاء حساب جديد") }
                }
            }

            if (feedback.isNotBlank()) {
                Text(
                    text = feedback,
                    color = if (feedbackSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (page == "reset") {
                Text(
                    "لن يُرسل الرمز إلا إلى بريد إلكتروني موثّق على الحساب. بعد تغيير كلمة المرور سيتم إنهاء الجلسات الأخرى.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
