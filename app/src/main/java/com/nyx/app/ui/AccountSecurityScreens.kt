package com.nyx.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nyx.app.AppContainer
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SecurityCenterScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessions = remember { mutableStateListOf<JSONObject>() }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var promptRecovery by remember { mutableStateOf(false) }
    var recoveryCode by remember { mutableStateOf("") }
    var recoveryDialog by remember { mutableStateOf(false) }

    suspend fun loadSessions() {
        loading = true
        try {
            val response = container.api.call("GET", "/v1/sessions")
            val rows = response.optJSONArray("sessions") ?: JSONArray()
            sessions.clear()
            for (i in 0 until rows.length()) sessions.add(rows.getJSONObject(i))
            message = ""
        } catch (e: Exception) { message = userFacingError(e) }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { loadSessions() }

    Scaffold(topBar = { NyxTopBar(title = "الأجهزة والأمان", onBack = onBack) }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("الأجهزة والجلسات", style = MaterialTheme.typography.titleLarge)
            Text("كل جلسة تمثل تسجيل دخول مستقلًا. يمكنك إنهاء جهاز بعينه أو كل الجلسات الأخرى.", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { scope.launch {
                    try {
                        val result = container.api.call("POST", "/v1/sessions/revoke-others", JSONObject())
                        message = "تم إنهاء " + result.optInt("revoked") + " جلسة أخرى."
                        loadSessions()
                    } catch (e: Exception) { message = userFacingError(e) }
                } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("إنهاء كل الجلسات الأخرى") }
            if (loading) Text("جارٍ تحميل الأجهزة…")
            sessions.forEach { session ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(session.optString("device_name", "جهاز غير معروف"), style = MaterialTheme.typography.titleMedium)
                        Text(session.optString("platform") + " · " + if (session.optInt("current") == 1) "هذا الجهاز" else "جهاز آخر")
                        Text("آخر نشاط: " + stamp(session.optLong("last_seen_at")), style = MaterialTheme.typography.bodySmall)
                        Text("تاريخ الدخول: " + stamp(session.optLong("created_at")) + " · الانتهاء: " + stamp(session.optLong("expires_at")), style = MaterialTheme.typography.bodySmall)
                        if (session.optInt("current") != 1) {
                            TextButton(onClick = { scope.launch {
                                try {
                                    container.api.call("DELETE", "/v1/sessions/" + session.optString("session_id"))
                                    loadSessions()
                                } catch (e: Exception) { message = userFacingError(e) }
                            } }) { Text("إنهاء هذه الجلسة") }
                        }
                    }
                }
            }
            HorizontalDivider()
            Text("مفتاح استعادة الحساب", style = MaterialTheme.typography.titleLarge)
            Text("أنشئ مفتاحًا احتياطيًا واحفظه خارج الهاتف. لا يُخزّن المفتاح بصورته المقروءة ولا يمكن عرضه مرة ثانية. إنشاء مفتاح جديد يلغي القديم.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { promptRecovery = true }, modifier = Modifier.fillMaxWidth()) { Text("إنشاء مفتاح استرداد") }
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
        }
    }

    if (promptRecovery) {
        AlertDialog(
            onDismissRequest = { promptRecovery = false; password = "" },
            title = { Text("تأكيد كلمة المرور") },
            text = {
                Column {
                    Text("أدخل كلمة مرور حسابك الحالية لإصدار مفتاح استرداد جديد.")
                    OutlinedTextField(
                        password, { password = it.take(128) },
                        label = { Text("كلمة المرور الحالية") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = password.isNotBlank(), onClick = { scope.launch {
                    try {
                        val result = container.api.call("POST", "/v1/recovery-code", JSONObject().put("current_password", password))
                        recoveryCode = result.getString("recovery_code")
                        password = ""
                        promptRecovery = false
                        recoveryDialog = true
                    } catch (e: Exception) { message = userFacingError(e) }
                } }) { Text("إنشاء") }
            },
            dismissButton = { TextButton(onClick = { promptRecovery = false; password = "" }) { Text("إلغاء") } },
        )
    }

    if (recoveryDialog) {
        AlertDialog(
            onDismissRequest = { recoveryDialog = false; recoveryCode = "" },
            title = { Text("احفظ مفتاح الاسترداد الآن") },
            text = {
                Column {
                    Text("المفتاح يظهر مرة واحدة فقط. أي شخص يمتلكه يستطيع إعادة تعيين كلمة مرور الحساب.")
                    Text(recoveryCode, style = MaterialTheme.typography.titleMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Nyx recovery code", recoveryCode))
                    recoveryDialog = false
                    recoveryCode = ""
                    message = "تم نسخ المفتاح. احفظه في مكان آمن خارج الهاتف."
                }) { Text("نسخ وحفظ") }
            },
            dismissButton = { TextButton(onClick = { recoveryDialog = false; recoveryCode = "" }) { Text("إغلاق") } },
        )
    }
}

@Composable
fun PasswordResetDialog(
    initialEmail: String = "",
    onDismiss: () -> Unit,
    requestCode: suspend (String) -> Unit,
    resetPassword: suspend (String, String, String) -> Unit,
) {
    var email by remember { mutableStateOf(initialEmail) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("نسيت كلمة المرور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("سيُرسل رمز مؤقت إلى البريد الإلكتروني الموثّق المرتبط بالحساب.")
                OutlinedTextField(email, { email = it.trim().take(254) }, label = { Text("البريد الإلكتروني") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (sent) {
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("رمز التحقق المكوّن من 6 أرقام") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it.take(128) }, label = { Text("كلمة المرور الجديدة (12 حرفًا على الأقل)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = !busy && email.contains("@"), onClick = { busy = true; scope.launch {
                    try { requestCode(email); sent = true; feedback = "راجع بريدك الإلكتروني." }
                    catch (e: Exception) { feedback = userFacingError(e) }
                    finally { busy = false }
                } }) { Text("إرسال الرمز") }
                if (sent) TextButton(enabled = !busy && code.length == 6 && password.length >= 12, onClick = { busy = true; scope.launch {
                    try { resetPassword(email,code,password); feedback = "تم تغيير كلمة المرور. سجّل الدخول من جديد."; onDismiss() }
                    catch (e: Exception) { feedback = userFacingError(e) }
                    finally { busy = false }
                } }) { Text("تغيير كلمة المرور") }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("إغلاق") } },
    )
}

private fun stamp(value: Long): String =
    if (value <= 0L) "—" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(value))

@Composable
fun AccountDetailsDialog(
    initialEmail: String,
    initialPhone: String,
    initialBirthDate: String,
    onDismiss: () -> Unit,
    onSave: suspend (email: String, phone: String, birthDate: String) -> Unit,
) {
    var email by remember { mutableStateOf(initialEmail) }
    var phone by remember { mutableStateOf(initialPhone) }
    var birthDate by remember { mutableStateOf(initialBirthDate) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val age = remember(birthDate) {
        runCatching { java.time.Period.between(java.time.LocalDate.parse(birthDate), java.time.LocalDate.now()).years }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("بيانات الحساب") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(email, { email = it.trim().take(254) }, label = { Text("البريد الإلكتروني") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' }.take(16) }, label = { Text("رقم الهاتف الدولي مثل +2010…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(birthDate, { birthDate = it.take(10) }, label = { Text("تاريخ الميلاد YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("العمر المحسوب: " + (age?.takeIf { it in 0..120 }?.toString() ?: "—"), style = MaterialTheme.typography.bodySmall)
                Text("تغيير البريد يتطلب تأكيد العنوان من رسالة التحقق.", style = MaterialTheme.typography.bodySmall)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { onSave(email, phone, birthDate); onDismiss() }
                    catch (e: Exception) { error = userFacingError(e) }
                    finally { busy = false }
                }
            }) { Text(if (busy) "جارٍ الحفظ…" else "حفظ البيانات") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("إلغاء") } },
    )
}
