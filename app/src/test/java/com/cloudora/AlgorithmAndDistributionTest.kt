package com.cloudora

import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.repository.AccountRepository
import com.cloudora.domain.usecase.CalculateStorageSummaryUseCase
import com.cloudora.domain.usecase.SelectBestAccountForUploadUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MockAccountRepository(
    private val accounts: List<GoogleAccount>
) : AccountRepository {
    override fun getAccountsFlow(): Flow<List<GoogleAccount>> = flowOf(accounts)
    override suspend fun getAllAccounts(): List<GoogleAccount> = accounts
    override suspend fun getAccountById(accountId: String): GoogleAccount? = accounts.find { it.accountId == accountId }
    override suspend fun addAccount(account: GoogleAccount, authToken: String): Boolean = true
    override suspend fun removeAccount(accountId: String): Boolean = true
    override suspend fun syncAccountQuota(accountId: String): GoogleAccount? = getAccountById(accountId)
    override suspend fun syncAllAccountsQuota(): List<GoogleAccount> = accounts
    override suspend fun getBestAccountForUpload(fileSize: Long): GoogleAccount? = accounts.maxByOrNull { it.availableQuota }
    override suspend fun getAccountCount(): Int = accounts.size
}

class AlgorithmAndDistributionTest {

    @Test
    fun testSelectAccountWithMostAvailableStorage() = runBlocking {
        // 3 accounts with varying available storage
        val acc1 = GoogleAccount(
            accountId = "1",
            email = "user1@gmail.com",
            totalQuota = 15L * 1024L * 1024L * 1024L,
            usedQuota = 10L * 1024L * 1024L * 1024L,
            availableQuota = 5L * 1024L * 1024L * 1024L, // 5 GB free
            connectionStatus = ConnectionStatus.CONNECTED
        )
        val acc2 = GoogleAccount(
            accountId = "2",
            email = "user2@gmail.com",
            totalQuota = 15L * 1024L * 1024L * 1024L,
            usedQuota = 3L * 1024L * 1024L * 1024L,
            availableQuota = 12L * 1024L * 1024L * 1024L, // 12 GB free (most free)
            connectionStatus = ConnectionStatus.CONNECTED
        )
        val acc3 = GoogleAccount(
            accountId = "3",
            email = "user3@gmail.com",
            totalQuota = 15L * 1024L * 1024L * 1024L,
            usedQuota = 8L * 1024L * 1024L * 1024L,
            availableQuota = 7L * 1024L * 1024L * 1024L, // 7 GB free
            connectionStatus = ConnectionStatus.CONNECTED
        )

        val repo = MockAccountRepository(listOf(acc1, acc2, acc3))
        val useCase = SelectBestAccountForUploadUseCase(repo)

        val bestAccount = useCase(fileSize = 10L * 1024L * 1024L) // 10 MB file
        assertNotNull(bestAccount)
        assertEquals("user2@gmail.com", bestAccount?.email)
    }

    @Test
    fun testExcludeDisconnectedAccounts() = runBlocking {
        // acc1 has 14 GB free but is EXPIRED; acc2 has 4 GB free and CONNECTED
        val acc1 = GoogleAccount(
            accountId = "1",
            email = "disconnected@gmail.com",
            availableQuota = 14L * 1024L * 1024L * 1024L,
            connectionStatus = ConnectionStatus.EXPIRED
        )
        val acc2 = GoogleAccount(
            accountId = "2",
            email = "connected@gmail.com",
            availableQuota = 4L * 1024L * 1024L * 1024L,
            connectionStatus = ConnectionStatus.CONNECTED
        )

        val repo = MockAccountRepository(listOf(acc1, acc2))
        val useCase = SelectBestAccountForUploadUseCase(repo)

        val bestAccount = useCase(fileSize = 50L * 1024L * 1024L)
        assertNotNull(bestAccount)
        assertEquals("connected@gmail.com", bestAccount?.email)
    }

    @Test
    fun testInsufficientQuotaReturnsNull() = runBlocking {
        val acc1 = GoogleAccount(
            accountId = "1",
            email = "full@gmail.com",
            availableQuota = 10L * 1024L * 1024L, // Only 10 MB available
            connectionStatus = ConnectionStatus.CONNECTED
        )

        val repo = MockAccountRepository(listOf(acc1))
        val useCase = SelectBestAccountForUploadUseCase(repo)

        // Try uploading 100 MB file
        val bestAccount = useCase(fileSize = 100L * 1024L * 1024L)
        assertNull(bestAccount)
    }

    @Test
    fun testKeep100MbFreeSafetyBuffer() = runBlocking {
        // Account has 105 MB free
        val acc1 = GoogleAccount(
            accountId = "1",
            email = "nearly_full@gmail.com",
            availableQuota = 105L * 1024L * 1024L,
            connectionStatus = ConnectionStatus.CONNECTED
        )
        val repo = MockAccountRepository(listOf(acc1))
        val useCase = SelectBestAccountForUploadUseCase(repo)

        // Uploading 10 MB would leave 95 MB free (< 100 MB safety buffer), must be rejected
        val rejected = useCase(fileSize = 10L * 1024L * 1024L)
        assertNull(rejected)

        // Uploading 2 MB leaves 103 MB free (>= 100 MB safety buffer), allowed
        val accepted = useCase(fileSize = 2L * 1024L * 1024L)
        assertNotNull(accepted)
        assertEquals("nearly_full@gmail.com", accepted?.email)
    }

    @Test
    fun testUnifiedStoragePoolCalculation() = runBlocking {
        val acc1 = GoogleAccount(
            accountId = "1",
            email = "acc1@gmail.com",
            totalQuota = 15L * 1024L * 1024L * 1024L,
            usedQuota = 5L * 1024L * 1024L * 1024L,
            availableQuota = 10L * 1024L * 1024L * 1024L
        )
        val acc2 = GoogleAccount(
            accountId = "2",
            email = "acc2@gmail.com",
            totalQuota = 15L * 1024L * 1024L * 1024L,
            usedQuota = 8L * 1024L * 1024L * 1024L,
            availableQuota = 7L * 1024L * 1024L * 1024L
        )

        val repo = MockAccountRepository(listOf(acc1, acc2))
        val useCase = CalculateStorageSummaryUseCase(repo)

        val summary = useCase.execute()
        assertEquals(30L * 1024L * 1024L * 1024L, summary.totalCombinedQuota) // 30 GB total
        assertEquals(13L * 1024L * 1024L * 1024L, summary.totalUsedQuota) // 13 GB used
        assertEquals(17L * 1024L * 1024L * 1024L, summary.totalAvailableQuota) // 17 GB free
        assertEquals(2, summary.accountCount)
    }
}

