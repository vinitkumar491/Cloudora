package com.cloudora.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureTokenStorage(context: Context) {

    private val sharedPreferences: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            PREFS_FILENAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        // Fallback for emulator or environments where Keystore AES256_SIV might throw
        context.getSharedPreferences(FALLBACK_PREFS_FILENAME, Context.MODE_PRIVATE)
    }

    fun saveAccountToken(accountId: String, token: String) {
        sharedPreferences.edit().putString(KEY_TOKEN_PREFIX + accountId, token).apply()
    }

    fun getAccountToken(accountId: String): String? {
        return sharedPreferences.getString(KEY_TOKEN_PREFIX + accountId, null)
    }

    fun saveFolderId(accountId: String, folderId: String) {
        sharedPreferences.edit().putString(KEY_FOLDER_PREFIX + accountId, folderId).apply()
    }

    fun getFolderId(accountId: String): String? {
        return sharedPreferences.getString(KEY_FOLDER_PREFIX + accountId, null)
    }

    fun saveRefreshToken(accountId: String, refreshToken: String) {
        sharedPreferences.edit().putString(KEY_REFRESH_PREFIX + accountId, refreshToken).apply()
    }

    fun getRefreshToken(accountId: String): String? {
        return sharedPreferences.getString(KEY_REFRESH_PREFIX + accountId, null)
    }

    fun removeAccountTokens(accountId: String) {
        sharedPreferences.edit()
            .remove(KEY_TOKEN_PREFIX + accountId)
            .remove(KEY_REFRESH_PREFIX + accountId)
            .apply()
    }

    fun clearAll() {
        sharedPreferences.edit().clear().apply()
    }

    companion object {
        private const val PREFS_FILENAME = "cloudora_secure_tokens"
        private const val FALLBACK_PREFS_FILENAME = "cloudora_fallback_tokens"
        private const val KEY_TOKEN_PREFIX = "auth_token_"
        private const val KEY_REFRESH_PREFIX = "refresh_token_"
        private const val KEY_FOLDER_PREFIX = "cloudora_folder_"
    }
}

