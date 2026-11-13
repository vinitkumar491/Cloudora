package com.cloudora.domain.model

enum class ConnectionStatus {
    CONNECTED,
    EXPIRED,
    REVOKED,
    ERROR
}

data class GoogleAccount(
    val accountId: String,
    val email: String,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val totalQuota: Long = 15L * 1024L * 1024L * 1024L, // Default 15 GB
    val usedQuota: Long = 0L,
    val availableQuota: Long = 15L * 1024L * 1024L * 1024L,
    val connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED,
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val isPrimary: Boolean = false
) {
    val usagePercentage: Float
        get() = if (totalQuota > 0) (usedQuota.toFloat() / totalQuota.toFloat()).coerceIn(0f, 1f) else 0f
}

