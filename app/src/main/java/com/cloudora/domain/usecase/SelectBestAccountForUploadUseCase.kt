package com.cloudora.domain.usecase

import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.repository.AccountRepository

class SelectBestAccountForUploadUseCase(
    private val accountRepository: AccountRepository
) {
    suspend operator fun invoke(fileSize: Long): GoogleAccount? {
        val accounts = accountRepository.getAllAccounts()

        // 1 & 2: Filter connected accounts with sufficient capacity (leaving at least 50MB safety buffer)
        val safetyBuffer = 50L * 1024L * 1024L
        val eligibleAccounts = accounts.filter { account ->
            account.connectionStatus == ConnectionStatus.CONNECTED &&
                    (account.availableQuota - fileSize) >= safetyBuffer
        }

        if (eligibleAccounts.isEmpty()) {
            return null
        }

        // 3: Select account with the most available storage
        return eligibleAccounts.maxByOrNull { it.availableQuota }
    }
}

