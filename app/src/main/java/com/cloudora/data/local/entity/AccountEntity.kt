package com.cloudora.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey
    val accountId: String,
    val email: String,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val totalQuota: Long = 15L * 1024L * 1024L * 1024L,
    val usedQuota: Long = 0L,
    val availableQuota: Long = 15L * 1024L * 1024L * 1024L,
    val connectionStatus: String = ConnectionStatus.CONNECTED.name,
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val isPrimary: Boolean = false
) {
    fun toDomain(): GoogleAccount = GoogleAccount(
        accountId = accountId,
        email = email,
        displayName = displayName,
        avatarUrl = avatarUrl,
        totalQuota = totalQuota,
        usedQuota = usedQuota,
        availableQuota = availableQuota,
        connectionStatus = try {
            ConnectionStatus.valueOf(connectionStatus)
        } catch (e: Exception) {
            ConnectionStatus.CONNECTED
        },
        lastSyncedAt = lastSyncedAt,
        isPrimary = isPrimary
    )

    companion object {
        fun fromDomain(account: GoogleAccount): AccountEntity = AccountEntity(
            accountId = account.accountId,
            email = account.email,
            displayName = account.displayName,
            avatarUrl = account.avatarUrl,
            totalQuota = account.totalQuota,
            usedQuota = account.usedQuota,
            availableQuota = account.availableQuota,
            connectionStatus = account.connectionStatus.name,
            lastSyncedAt = account.lastSyncedAt,
            isPrimary = account.isPrimary
        )
    }
}

