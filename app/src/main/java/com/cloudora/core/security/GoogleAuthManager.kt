package com.cloudora.core.security

import android.accounts.Account
import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class AuthAuthorizeOutcome {
    data class Success(val accessToken: String) : AuthAuthorizeOutcome()
    data class NeedsResolution(val pendingIntent: PendingIntent) : AuthAuthorizeOutcome()
    data class Error(val message: String) : AuthAuthorizeOutcome()
}

class GoogleAuthManager(private val context: Context) {

    companion object {
        private const val TAG = "GoogleAuthManager"
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    }

    fun getChooseAccountIntent(): Intent {
        return AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf("com.google"),
            null,
            null,
            null,
            null
        )
    }

    fun parseSelectedEmail(data: Intent?): String? {
        if (data == null) return null
        return data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
    }

    suspend fun authorizeAccount(email: String): AuthAuthorizeOutcome = withContext(Dispatchers.IO) {
        try {
            val account = Account(email, "com.google")
            val request = AuthorizationRequest.builder()
                .setAccount(account)
                .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                .build()

            val authClient = Identity.getAuthorizationClient(context)
            val authResult = Tasks.await(authClient.authorize(request))

            if (authResult.hasResolution()) {
                val pendingIntent = authResult.pendingIntent
                if (pendingIntent != null) {
                    AuthAuthorizeOutcome.NeedsResolution(pendingIntent)
                } else {
                    val msg = "Authorization requires resolution but pending intent is missing"
                    Log.e(TAG, msg)
                    AuthAuthorizeOutcome.Error(msg)
                }
            } else {
                val token = authResult.accessToken
                if (!token.isNullOrBlank()) {
                    AuthAuthorizeOutcome.Success(token)
                } else {
                    val msg = "No access token returned from authorization for $email"
                    Log.e(TAG, msg)
                    AuthAuthorizeOutcome.Error(msg)
                }
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Authorization failed"
            Log.e(TAG, "Authorization error for $email: $msg", e)
            AuthAuthorizeOutcome.Error(msg)
        }
    }

    fun getAuthorizationResultFromIntent(intent: Intent): String? {
        return try {
            val authResult = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(intent)
            val token = authResult.accessToken
            if (token.isNullOrBlank()) {
                Log.e(TAG, "getAuthorizationResultFromIntent: accessToken is null or empty")
            }
            token
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract authorization result from intent", e)
            null
        }
    }
}
