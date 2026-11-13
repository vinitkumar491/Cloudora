package com.cloudora.domain.repository

import com.cloudora.domain.model.BackupPreferences
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun getBackupPreferencesFlow(): Flow<BackupPreferences>
    suspend fun getBackupPreferences(): BackupPreferences
    suspend fun updateAutoBackup(enabled: Boolean)
    suspend fun updateBackupPhotos(enabled: Boolean)
    suspend fun updateBackupVideos(enabled: Boolean)
    suspend fun updateWifiOnly(enabled: Boolean)
    suspend fun updateChargingOnly(enabled: Boolean)
    suspend fun updateIncludeExisting(enabled: Boolean)
}

