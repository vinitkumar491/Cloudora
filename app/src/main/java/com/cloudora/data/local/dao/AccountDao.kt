package com.cloudora.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.cloudora.data.local.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY isPrimary DESC, email ASC")
    fun getAllAccountsFlow(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isPrimary DESC, email ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE accountId = :accountId LIMIT 1")
    suspend fun getAccountById(accountId: String): AccountEntity?

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun getAccountCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<AccountEntity>)

    @Update
    suspend fun update(account: AccountEntity)

    @Query("UPDATE accounts SET usedQuota = :used, availableQuota = :available, lastSyncedAt = :syncedAt WHERE accountId = :accountId")
    suspend fun updateQuota(accountId: String, used: Long, available: Long, syncedAt: Long = System.currentTimeMillis())

    @Query("UPDATE accounts SET connectionStatus = :status WHERE accountId = :accountId")
    suspend fun updateConnectionStatus(accountId: String, status: String)

    @Query("DELETE FROM accounts WHERE accountId = :accountId")
    suspend fun deleteById(accountId: String)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

