package com.cloudora.core.security

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GoogleAuthManager(private val context: Context) {

    private val driveScope = "oauth2:https://www.googleapis.com/auth/drive.file"

    fun getChooseAccountIntent(): Intent {
        // Use system AccountManager chooser which always returns real device Google accounts without requiring SHA-1 registration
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

        // 1. First check AccountManager return
        val accountName = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (!accountName.isNullOrBlank()) {
            return accountName
        }

        // 2. Fallback check for GoogleSignIn
        return try {
            val task: Task<GoogleSignInAccount> = GoogleSignIn.getSignedInAccountFromIntent(data)
            task.getResult(ApiException::class.java)?.email
        } catch (e: Exception) {
            null
        }
    }

    suspend fun fetchOAuthToken(email: String): String? = withContext(Dispatchers.IO) {
        try {
            val account = Account(email, "com.google")
            GoogleAuthUtil.getToken(context, account, driveScope)
        } catch (e: UserRecoverableAuthException) {
            e.printStackTrace()
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
