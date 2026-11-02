package com.nyx.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelUuid
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import android.content.pm.PackageManager
import com.nyx.app.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private val NYX_BLE_SERVICE_UUID = ParcelUuid(UUID.fromString("a5d3128e-52fc-4fa9-8b8d-5b2c9e9f7c61"))

@SuppressLint("MissingPermission")
private class NearbyRadio(context: Context) {
    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanCallback: ScanCallback? = null
    private var advertiseCallback: AdvertiseCallback? = null

    fun start(radioId: String, onFound: (String) -> Unit, onError: (String) -> Unit) {
        stop()
        val adapter = manager.adapter ?: throw IllegalStateException("هذا الجهاز لا يدعم Bluetooth")
        if (!adapter.isEnabled) throw IllegalStateException("شغّل Bluetooth أولًا")
        scanner = adapter.bluetoothLeScanner ?: throw IllegalStateException("تعذر تشغيل البحث عبر Bluetooth")
        advertiser = adapter.bluetoothLeAdvertiser ?: throw IllegalStateException("هذا الجهاز لا يدعم بث Bluetooth LE")
        require(radioId.matches(Regex("[0-9a-f]{16}"))) { "invalid nearby radio ID" }
        val raw = ByteArray(8)
        for (i in raw.indices) raw[i] = radioId.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val value = result.scanRecord?.getServiceData(NYX_BLE_SERVICE_UUID) ?: return
                if (value.size == 8) {
                    val id = value.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
                    if (id != radioId) onFound(id)
                }
            }
            override fun onScanFailed(errorCode: Int) { onError("تعذر البحث عبر Bluetooth (رمز " + errorCode + ")") }
        }
        advertiseCallback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) { onError("تعذر تشغيل الظهور عبر Bluetooth (رمز " + errorCode + ")") }
        }
        scanner?.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        val data = AdvertiseData.Builder().setIncludeDeviceName(false).addServiceData(NYX_BLE_SERVICE_UUID, raw).build()
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
            .setConnectable(false).setTimeout(0).build()
        advertiser?.startAdvertising(settings, data, advertiseCallback)
    }

    fun stop() {
        try { scanCallback?.let { scanner?.stopScan(it) } } catch (_: SecurityException) {}
        try { advertiseCallback?.let { advertiser?.stopAdvertising(it) } } catch (_: SecurityException) {}
        scanCallback = null; advertiseCallback = null; scanner = null; advertiser = null
    }
}

@Composable
fun NearbyScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appVisible by container.foreground.collectAsState()
    val peers = remember { mutableStateListOf<String>() }
    val seen = remember { mutableSetOf<String>() }
    val radio = remember(context) { NearbyRadio(context.applicationContext) }
    var running by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var presenceId by remember { mutableStateOf("") }
    var radioId by remember { mutableStateOf("") }
    val latestPresenceId by rememberUpdatedState(presenceId)

    val permissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun resolvePresence(id: String) {
        if (!seen.add(id)) return
        scope.launch {
            try {
                val resolved = container.api.call("GET", "/v1/nearby/resolve?radio_id=" + id)
                val username = resolved.optJSONObject("user")?.optString("username").orEmpty()
                if (username.isNotBlank() && peers.none { it == username }) peers.add(username)
            } catch (_: Exception) { /* Stale or out-of-range presence IDs are expected. */ }
        }
    }

    fun beginRadio() {
        scope.launch {
            var newId = ""
            try {
                newId = UUID.randomUUID().toString().replace("-", "")
                val newRadioId = UUID.randomUUID().toString().replace("-", "").take(16)
                container.api.call("POST", "/v1/nearby/presence", JSONObject().put("presence_id", newId).put("radio_id", newRadioId))
                presenceId = newId
                radioId = newRadioId
                radio.start(
                    newRadioId,
                    { id -> resolvePresence(id) },
                    { error ->
                        radio.stop()
                        running = false
                        notice = error
                    },
                )
                running = true
                notice = "أنت ظاهر الآن للأجهزة القريبة. لا يتم بث اسمك أو موقعك عبر Bluetooth."
            } catch (e: Exception) {
                radio.stop()
                running = false
                presenceId = ""
                radioId = ""
                if (newId.isNotBlank()) runCatching {
                    container.api.call("DELETE", "/v1/nearby/presence/" + newId)
                }
                notice = userFacingError(e)
            }
        }
    }

    fun stopNearby() {
        radio.stop()
        running = false
        val id = presenceId
        presenceId = ""
        radioId = ""
        if (id.isNotBlank()) scope.launch {
            runCatching { container.api.call("DELETE", "/v1/nearby/presence/" + id) }
        }
        notice = "تم إيقاف Nearby."
    }

    fun requestBluetooth(bluetoothEnable: androidx.activity.result.ActivityResultLauncher<Intent>) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter?.isEnabled == true) beginRadio()
        else bluetoothEnable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }

    val bluetoothEnable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) beginRadio()
        else notice = "لم يتم تشغيل Bluetooth."
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) requestBluetooth(bluetoothEnable)
        else notice = "يحتاج Nearby إلى أذونات Bluetooth التي اخترتها."
    }

    LaunchedEffect(appVisible, running) {
        if (!appVisible && running) stopNearby()
    }

    LaunchedEffect(running, presenceId, appVisible) {
        if (running && appVisible && presenceId.isNotBlank()) {
            while (true) {
                delay(30_000)
                try {
                    container.api.call("POST", "/v1/nearby/presence", JSONObject().put("presence_id", presenceId).put("radio_id", radioId))
                } catch (_: Exception) {
                    radio.stop()
                    running = false
                    val oldId = presenceId
                    presenceId = ""
                    radioId = ""
                    if (oldId.isNotBlank()) runCatching {
                        container.api.call("DELETE", "/v1/nearby/presence/" + oldId)
                    }
                    notice = "انقطع اتصال Nearby؛ أوقفنا الظهور."
                    break
                }
            }
        }
    }

    DisposableEffect(radio) {
        onDispose {
            radio.stop()
            val id = latestPresenceId
            if (id.isNotBlank()) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching { container.api.call("DELETE", "/v1/nearby/presence/" + id) }
                }
            }
        }
    }

    Scaffold(topBar = { NyxTopBar(title = "Nyx Nearby", onBack = onBack) }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("اعثر على مستخدمي Nyx القريبين باستخدام Bluetooth LE.", style = MaterialTheme.typography.titleLarge)
            Text(
                "لا نستخدم GPS ولا نجمع موقعك. عند تفعيل الظهور يُبث مُعرّف مؤقت عشوائي فقط، ثم يُحلّ إلى اسم الحساب عبر اتصال Nyx المشفر. الظهور يتوقف عند مغادرة هذه الشاشة أو نقل التطبيق للخلفية.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!container.prefs.loggedIn) {
                Text("سجّل الدخول إلى حساب Nyx أولًا لتفعيل Nearby.")
            } else {
                Button(
                    onClick = {
                        if (running) stopNearby()
                        else {
                            val missing = permissions.filter {
                                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                            }
                            if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
                            else requestBluetooth(bluetoothEnable)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (running) "إيقاف الظهور والبحث" else "ابدأ الظهور والبحث") }
            }
            if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
            Text("الحسابات القريبة (" + peers.size + ")", style = MaterialTheme.typography.titleMedium)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(peers, key = { it }) { username ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("@" + username, style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { scope.launch {
                                try {
                                    container.online.requestChat(username)
                                    notice = "تم إرسال طلب محادثة إلى @" + username
                                } catch (e: Exception) { notice = userFacingError(e) }
                            } }) { Text("طلب محادثة") }
                        }
                    }
                }
            }
        }
    }
}

