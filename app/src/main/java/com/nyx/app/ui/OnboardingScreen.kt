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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nyx.app.R
import com.nyx.app.domain.Rules

/**
 * Local profile only. Email/phone verification and the age/gender fields need the backend
 * and the legal decision on minors, so they are intentionally not collected yet.
 */
@Composable
fun OnboardingScreen(
    onDone: (name: String, username: String, bio: String) -> Unit,
    onOpenAccount: (page: String, name: String, username: String, bio: String) -> Unit = { _, _, _, _ -> },
) {
    var name by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var bio by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }

    val nameOk = Rules.isValidDisplayName(name)
    val userOk = Rules.isValidUsername(username)

    Scaffold { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(text = stringResource(R.string.onboarding_subtitle))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.display_name)) },
                singleLine = true,
                isError = submitted && !nameOk,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.trim() },
                label = { Text(stringResource(R.string.username)) },
                singleLine = true,
                isError = submitted && !userOk,
                supportingText = {
                    Text(
                        stringResource(
                            if (submitted && !userOk) R.string.username_invalid else R.string.username_hint,
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { if (it.length <= 140) bio = it },
                label = { Text(stringResource(R.string.bio_optional)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    submitted = true
                    if (nameOk && userOk) onDone(name.trim(), username, bio.trim())
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.create_profile))
            }
            TextButton(
                onClick = { onOpenAccount("login", name.trim(), username.trim(), bio.trim()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("عندي حساب بالفعل — تسجيل الدخول")
            }
            TextButton(
                onClick = { onOpenAccount("register", name.trim(), username.trim(), bio.trim()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("إنشاء حساب Nyx جديد")
            }
        }
    }
}
