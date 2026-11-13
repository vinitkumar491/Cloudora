package com.cloudora.domain.repository

import com.cloudora.domain.model.GoogleAccount
import kotlinx.coroutines.flow.Flow

interface AccountRepository {
    fun getAccountsFlow(): Flow<List<GoogleAccount>>
    suspend fun getAllAccounts(): List<GoogleAccount>
    suspend fun getAccountById(accountId: String): GoogleAccount?
    suspend fun addAccount(account: GoogleAccount, authToken: String): Boolean
    suspend fun removeAccount(accountId: String): Boolean
    suspend fun syncAccountQuota(accountId: String): GoogleAccount?
    suspend fun syncAllAccountsQuota(): List<GoogleAccount>
    suspend fun getBestAccountForUpload(fileSize: Long): GoogleAccount?
    suspend fun getAccountCount(): Int
}

