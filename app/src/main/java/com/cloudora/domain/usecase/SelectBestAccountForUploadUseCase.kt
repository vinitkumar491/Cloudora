package com.cloudora.domain.usecase

import com.cloudora.core.config.AppConfig
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.repository.AccountRepository

class SelectBestAccountForUploadUseCase(
    private val accountRepository: AccountRepository
) {
    suspend operator fun invoke(fileSize: Long): GoogleAccount? {
        val accounts = accountRepository.getAllAccounts()

        // Filter connected accounts with sufficient capacity (leaving at least 100MB free safety buffer)
        val safetyBuffer = AppConfig.MIN_FREE_STORAGE_BUFFER_BYTES
        val eligibleAccounts = accounts.filter { account ->
            account.connectionStatus == ConnectionStatus.CONNECTED &&
                    (account.availableQuota - fileSize) >= safetyBuffer
        }

        if (eligibleAccounts.isEmpty()) {
            return null
        }

        // Select account with the most available storage
        return eligibleAccounts.maxByOrNull { it.availableQuota }
    }
}
