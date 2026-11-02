package com.nyx.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.nyx.app.AppContainer
import com.nyx.app.net.ServerApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

private suspend fun nyxCurrentLocation(context: Context): android.location.Location {
    val client = LocationServices.getFusedLocationProviderClient(context)
    val token = CancellationTokenSource()
    return client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, token.token).await()
        ?: throw IllegalStateException("تعذر تحديد الموقع. تأكد من تشغيل خدمات الموقع.")
}

@Composable
fun LocationShareControls(
    container: AppContainer,
    scopeType: String,
    scopeId: String,
    sendOneShot: suspend (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appVisible by container.foreground.collectAsState()
    val shares = remember { mutableStateListOf<JSONObject>() }
    var menuOpen by remember { mutableStateOf(false) }
    var activeShareId by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val activeIdForDispose by rememberUpdatedState(activeShareId)

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun openMap(lat: Double, lon: Double) {
        val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { notice = "تعذر فتح تطبيق الخرائط." }
    }

    suspend fun loadShares() {
        val result = container.api.call("GET", "/v1/location-shares?scope_type=" + scopeType + "&scope_id=" + scopeId)
        val rows = result.optJSONArray("shares") ?: JSONArray()
        shares.clear()
        for (i in 0 until rows.length()) shares.add(rows.getJSONObject(i))
    }

    suspend fun performLocationAction(action: String) {
        busy = true
        try {
            val location = nyxCurrentLocation(context)
            if (action == "once") {
                val marker = "NYX_LOCATION:" + JSONObject()
                    .put("lat", location.latitude)
                    .put("lon", location.longitude)
                    .put("accuracy", location.accuracy.toDouble())
                    .put("sent_at", System.currentTimeMillis())
                    .toString()
                sendOneShot(marker)
                notice = "تم إرسال موقعك الحالي داخل المحادثة."
            } else if (action == "live") {
                val result = container.api.call(
                    "POST", "/v1/location-shares",
                    JSONObject().put("scope_type", scopeType).put("scope_id", scopeId)
                        .put("latitude", location.latitude).put("longitude", location.longitude)
                        .put("accuracy_m", location.accuracy.toDouble()).put("duration_minutes", 15),
                )
                activeShareId = result.getString("id")
                notice = "بدأت مشاركة موقعك المباشر لمدة 15 دقيقة. أوقفها من الزر الظاهر هنا."
                loadShares()
            }
        } catch (e: Exception) {
            notice = userFacingError(e)
        } finally {
            busy = false
            pendingAction = ""
            menuOpen = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            val action = pendingAction
            scope.launch { performLocationAction(action) }
        } else {
            pendingAction = ""
            notice = "لم يتم منح إذن الموقع؛ لم تتم مشاركة أي بيانات."
        }
    }

    fun requestLocation(action: String) {
        pendingAction = action
        if (hasLocationPermission()) {
            scope.launch { performLocationAction(action) }
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    fun stopLiveShare() {
        val id = activeShareId
        activeShareId = ""
        if (id.isNotBlank()) scope.launch {
            try {
                container.api.call("DELETE", "/v1/location-shares/" + id)
                notice = "تم إيقاف مشاركة الموقع المباشر."
                loadShares()
            } catch (e: Exception) { notice = userFacingError(e) }
        }
    }

    LaunchedEffect(scopeType, scopeId, appVisible) {
        if (appVisible) {
            while (true) {
                try { loadShares() } catch (_: Exception) { }
                delay(8000)
            }
        }
    }

    LaunchedEffect(activeShareId, appVisible) {
        if (activeShareId.isNotBlank() && !appVisible) {
            val id = activeShareId
            activeShareId = ""
            runCatching { container.api.call("DELETE", "/v1/location-shares/" + id) }
        } else if (activeShareId.isNotBlank()) {
            while (activeShareId.isNotBlank() && appVisible) {
                delay(15000)
                val id = activeShareId
                if (id.isBlank()) break
                try {
                    val location = nyxCurrentLocation(context)
                    container.api.call(
                        "PUT", "/v1/location-shares/" + id,
                        JSONObject().put("latitude", location.latitude).put("longitude", location.longitude)
                            .put("accuracy_m", location.accuracy.toDouble()),
                    )
                } catch (e: Exception) {
                    activeShareId = ""
                    notice = "انتهت مشاركة الموقع أو تعذر تحديثها."
                    break
                }
            }
        }
    }

    DisposableEffect(scopeType, scopeId) {
        onDispose {
            val id = activeIdForDispose
            if (id.isNotBlank()) CoroutineScope(Dispatchers.IO).launch {
                runCatching { container.api.call("DELETE", "/v1/location-shares/" + id) }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { menuOpen = true }, enabled = !busy && activeShareId.isBlank()) { Text("الموقع") }
            if (activeShareId.isNotBlank()) {
                Button(onClick = { stopLiveShare() }) { Text("إيقاف اللايف لوكيشن") }
            }
        }
        if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        shares.filter { it.optString("username") != container.prefs.accountUsername }.take(3).forEach { share ->
            val lat = share.optDouble("latitude", Double.NaN)
            val lon = share.optDouble("longitude", Double.NaN)
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(share.optString("display_name", share.optString("username")) + " يشارك موقعه المباشر", style = MaterialTheme.typography.bodySmall)
                        Text("ينتهي: " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(share.optLong("expires_at"))), style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { if (lat.isFinite() && lon.isFinite()) openMap(lat,lon) }) { Text("فتح الخريطة") }
                }
            }
        }
    }

    if (menuOpen) {
        AlertDialog(
            onDismissRequest = { menuOpen = false },
            title = { Text("مشاركة الموقع") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اختر إرسال نقطة موقع واحدة، أو مشاركة موقعك المباشر لمدة 15 دقيقة. يمكن للطرف الآخر فتحها في الخرائط.")
                    TextButton(enabled = !busy, onClick = { requestLocation("once") }) { Text("إرسال موقعي الحالي") }
                    TextButton(enabled = !busy, onClick = { requestLocation("live") }) { Text("مشاركة الموقع المباشر · 15 دقيقة") }
                }
            },
            confirmButton = { TextButton(onClick = { menuOpen = false }) { Text("إلغاء") } },
        )
    }
}
