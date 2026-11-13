package com.cloudora.domain.usecase

import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.model.StorageSummary
import com.cloudora.domain.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CalculateStorageSummaryUseCase(
    private val accountRepository: AccountRepository
) {
    operator fun invoke(): Flow<StorageSummary> {
        return accountRepository.getAccountsFlow().map { accounts ->
            calculateFromList(accounts)
        }
    }

    suspend fun execute(): StorageSummary {
        val accounts = accountRepository.getAllAccounts()
        return calculateFromList(accounts)
    }

    private fun calculateFromList(accounts: List<GoogleAccount>): StorageSummary {
        var total = 0L
        var used = 0L
        var available = 0L

        accounts.forEach { account ->
            total += account.totalQuota
            used += account.usedQuota
            available += account.availableQuota
        }

        return StorageSummary(
            totalCombinedQuota = total,
            totalUsedQuota = used,
            totalAvailableQuota = available,
            accountCount = accounts.size,
            maxAccounts = 5
        )
    }
}

