package com.nyx.app.security

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

object NyxGoogleAuth {
    suspend fun getIdToken(context: Context, serverClientId: String): String {
        require(serverClientId.isNotBlank()) { "تسجيل Google لم يتم إعداده بعد." }
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(serverClientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val result = try {
            CredentialManager.create(context).getCredential(context, request)
        } catch (e: GetCredentialException) {
            throw IllegalStateException("تعذر إكمال تسجيل Google: " + (e.message ?: "أُلغيت العملية"))
        }
        return GoogleIdTokenCredential.createFrom(result.credential.data).idToken
    }
}
