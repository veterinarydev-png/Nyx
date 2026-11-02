package com.nyx.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nyx.app.R
import com.nyx.app.net.ApiException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONException
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NyxTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            }
        },
        actions = actions,
    )
}

@Composable
fun Avatar(label: String, size: Dp = 44.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** A full-width text button, used for the rows inside action dialogs. */
@Composable
fun ActionRow(textRes: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(textRes),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Start,
        )
    }
}

/** Dialog with a list of choices; each option is (label resource, value). */
@Composable
fun OptionsDialog(
    title: String,
    options: List<Pair<Int, Long>>,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { option ->
                    ActionRow(option.first) { onPick(option.second) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Time for today's items, short date otherwise. */
fun formatStamp(ts: Long, now: Long): String {
    if (ts <= 0L) return ""
    val a = Calendar.getInstance().apply { timeInMillis = ts }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ts))
    } else {
        DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ts))
    }
}

fun formatDateTime(ts: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts))

/** Converts internal request failures into short, user-safe feedback. */
fun userFacingError(error: Throwable): String = when (error) {
    is ApiException -> when (error.code) {
        401 -> "انتهت جلسة الدخول. سجّل الدخول مرة أخرى."
        403 -> "ليس لديك صلاحية لتنفيذ هذا الإجراء."
        404 -> "العنصر المطلوب غير متاح."
        409 -> "لا يمكن تنفيذ التغيير بهذه الحالة الحالية."
        413 -> "حجم الملف أكبر من المسموح."
        429 -> "وصلت إلى الحد المؤقت للمحاولات. جرّب بعد قليل."
        503 -> "إرسال رسائل استعادة كلمة المرور غير مُعدّ على الخادم بعد. يمكنك استخدام مفتاح الاسترداد الاحتياطي من صفحة الأمان."
        else -> "تعذّر إكمال الطلب. حاول مرة أخرى."
    }
    is IOException -> "تحقق من اتصال الإنترنت ثم حاول مرة أخرى."
    else -> "حدثت مشكلة غير متوقعة. حاول مرة أخرى."
}

/** Runs an online action without exposing implementation or infrastructure messages. */
fun CoroutineScope.launchOnline(
    context: Context,
    onDone: () -> Unit = {},
    block: suspend () -> Unit,
) {
    launch {
        try {
            block()
            onDone()
        } catch (e: ApiException) {
            Toast.makeText(context, userFacingError(e), Toast.LENGTH_SHORT).show()
        } catch (e: IOException) {
            Toast.makeText(context, userFacingError(e), Toast.LENGTH_SHORT).show()
        } catch (e: JSONException) {
            Toast.makeText(context, R.string.server_reply_invalid, Toast.LENGTH_SHORT).show()
        }
    }
}


/** Main destinations only: Stories live inside Chats and incomplete features get no tab. */
@Composable
fun NyxBottomBar(selected: String, onNavigate: (String) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
    ) {
        NavigationBarItem(
            selected = selected == "chats",
            onClick = { onNavigate("chats") },
            icon = { Text("◉", style = MaterialTheme.typography.titleMedium) },
            label = { Text("الدردشات") },
        )
        NavigationBarItem(
            selected = selected == "groups",
            onClick = { onNavigate("groups") },
            icon = { Text("▦", style = MaterialTheme.typography.titleMedium) },
            label = { Text("المجموعات") },
        )
        NavigationBarItem(
            selected = selected == "settings",
            onClick = { onNavigate("settings") },
            icon = { Text("⚙", style = MaterialTheme.typography.titleMedium) },
            label = { Text("الإعدادات") },
        )
    }
}
