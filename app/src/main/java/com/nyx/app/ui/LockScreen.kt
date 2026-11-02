package com.nyx.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.nyx.app.R
import com.nyx.app.data.Prefs
import com.nyx.app.security.BiometricAuth
import com.nyx.app.security.PinHasher
import kotlinx.coroutines.delay

@Composable
fun LockScreen(prefs: Prefs, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    val title = stringResource(R.string.unlock_title)
    val cancelText = stringResource(R.string.cancel)

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    LaunchedEffect(Unit) {
        if (prefs.biometricEnabled && BiometricAuth.isSupported()) {
            BiometricAuth.prompt(context, title, cancelText, onUnlocked)
        }
    }

    val remaining = ((prefs.lockoutUntil - now) / 1000L).coerceAtLeast(0L)

    fun tryUnlock() {
        if (remaining > 0L) return
        val salt = prefs.pinSalt
        val hash = prefs.pinHash
        val ok = salt != null && hash != null && PinHasher.verify(pin, salt, hash)
        if (ok) {
            prefs.resetAttempts()
            onUnlocked()
        } else {
            prefs.registerFailure(System.currentTimeMillis())
            wrong = true
            pin = ""
        }
    }

    Scaffold { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = "Nyx", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = pin,
                onValueChange = {
                    wrong = false
                    if (it.length <= 8 && it.all { ch -> ch in '0'..'9' }) pin = it
                },
                label = { Text(stringResource(R.string.pin)) },
                singleLine = true,
                isError = wrong,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            if (remaining > 0L) {
                Text(
                    text = stringResource(R.string.try_again_in, remaining.toInt()),
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (wrong) {
                Text(text = stringResource(R.string.wrong_pin), color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = { tryUnlock() },
                enabled = pin.length >= 4 && remaining == 0L,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.unlock))
            }
            if (prefs.biometricEnabled && BiometricAuth.isSupported()) {
                TextButton(onClick = { BiometricAuth.prompt(context, title, cancelText, onUnlocked) }) {
                    Text(stringResource(R.string.use_biometrics))
                }
            }
        }
    }
}
