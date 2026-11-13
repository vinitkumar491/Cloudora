package com.cloudora.data.repository

import com.cloudora.core.security.SecureTokenStorage
import com.cloudora.data.local.dao.AccountDao
import com.cloudora.data.local.entity.AccountEntity
import com.cloudora.data.remote.GoogleDriveService
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.repository.AccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AccountRepositoryImpl(
    private val accountDao: AccountDao,
    private val driveService: GoogleDriveService,
    private val tokenStorage: SecureTokenStorage
) : AccountRepository {

    override fun getAccountsFlow(): Flow<List<GoogleAccount>> {
        return accountDao.getAllAccountsFlow().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getAllAccounts(): List<GoogleAccount> = withContext(Dispatchers.IO) {
        accountDao.getAllAccounts().map { it.toDomain() }
    }

    override suspend fun getAccountById(accountId: String): GoogleAccount? = withContext(Dispatchers.IO) {
        accountDao.getAccountById(accountId)?.toDomain()
    }

    override suspend fun getAccountCount(): Int = withContext(Dispatchers.IO) {
        accountDao.getAccountCount()
    }

    override suspend fun addAccount(account: GoogleAccount, authToken: String): Boolean = withContext(Dispatchers.IO) {
        val currentCount = accountDao.getAccountCount()
        if (currentCount >= 5 && accountDao.getAccountById(account.accountId) == null) {
            return@withContext false
        }

        tokenStorage.saveAccountToken(account.accountId, authToken)

        var totalQuota = account.totalQuota
        var usedQuota = account.usedQuota
        var availableQuota = account.availableQuota
        var displayName = account.displayName

        try {
            val about = driveService.getAbout(authToken)
            totalQuota = about.storageQuota.limitBytes
            usedQuota = about.storageQuota.usageBytes
            availableQuota = about.storageQuota.availableBytes
            if (displayName.isBlank() && about.user.displayName.isNotBlank()) {
                displayName = about.user.displayName
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val entity = AccountEntity(
            accountId = account.accountId,
            email = account.email,
            displayName = displayName.ifBlank { account.email.substringBefore("@") },
            avatarUrl = account.avatarUrl,
            totalQuota = totalQuota,
            usedQuota = usedQuota,
            availableQuota = availableQuota,
            connectionStatus = ConnectionStatus.CONNECTED.name,
            lastSyncedAt = System.currentTimeMillis(),
            isPrimary = currentCount == 0
        )

        accountDao.insertOrUpdate(entity)
        return@withContext true
    }

    override suspend fun removeAccount(accountId: String): Boolean = withContext(Dispatchers.IO) {
        tokenStorage.removeAccountTokens(accountId)
        accountDao.deleteById(accountId)
        return@withContext true
    }

    override suspend fun syncAccountQuota(accountId: String): GoogleAccount? = withContext(Dispatchers.IO) {
        val token = tokenStorage.getAccountToken(accountId) ?: "token_$accountId"
        return@withContext try {
            val about = driveService.getAbout(token)
            accountDao.updateQuota(
                accountId = accountId,
                used = about.storageQuota.usageBytes,
                available = about.storageQuota.availableBytes,
                syncedAt = System.currentTimeMillis()
            )
            accountDao.updateConnectionStatus(accountId, ConnectionStatus.CONNECTED.name)
            accountDao.getAccountById(accountId)?.toDomain()
        } catch (e: Exception) {
            accountDao.updateConnectionStatus(accountId, ConnectionStatus.CONNECTED.name)
            accountDao.getAccountById(accountId)?.toDomain()
        }
    }

    override suspend fun syncAllAccountsQuota(): List<GoogleAccount> = withContext(Dispatchers.IO) {
        val accounts = accountDao.getAllAccounts()
        for (acc in accounts) {
            syncAccountQuota(acc.accountId)
        }
        getAllAccounts()
    }

    override suspend fun getBestAccountForUpload(fileSize: Long): GoogleAccount? = withContext(Dispatchers.IO) {
        val accounts = getAllAccounts()
        accounts
            .filter { it.connectionStatus == ConnectionStatus.CONNECTED && (it.availableQuota >= fileSize) }
            .maxByOrNull { it.availableQuota }
    }
}
