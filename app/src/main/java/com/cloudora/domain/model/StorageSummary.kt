package com.cloudora.domain.model

data class StorageSummary(
    val totalCombinedQuota: Long = 0L,
    val totalUsedQuota: Long = 0L,
    val totalAvailableQuota: Long = 0L,
    val accountCount: Int = 0,
    val maxAccounts: Int = 5
) {
    val usagePercentage: Float
        get() = if (totalCombinedQuota > 0L) {
            (totalUsedQuota.toFloat() / totalCombinedQuota.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val availablePercentage: Float
        get() = (1f - usagePercentage).coerceIn(0f, 1f)
}

data class CleanupEligibility(
    val eligibleFilesCount: Int = 0,
    val eligiblePhotosCount: Int = 0,
    val eligibleVideosCount: Int = 0,
    val totalBytesToFree: Long = 0L,
    val verifiedItems: List<MediaItem> = emptyList()
)

data class BackupPreferences(
    val isAutoBackupEnabled: Boolean = true,
    val backupPhotos: Boolean = true,
    val backupVideos: Boolean = true,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val includeExistingMedia: Boolean = true
)

