package com.cloudora.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.cloudora.domain.model.BackupPreferences
import com.cloudora.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "cloudora_settings")

class SettingsRepositoryImpl(
    private val context: Context
) : SettingsRepository {

    private object PreferencesKeys {
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup")
        val BACKUP_PHOTOS = booleanPreferencesKey("backup_photos")
        val BACKUP_VIDEOS = booleanPreferencesKey("backup_videos")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        val INCLUDE_EXISTING = booleanPreferencesKey("include_existing")
    }

    override fun getBackupPreferencesFlow(): Flow<BackupPreferences> {
        return context.dataStore.data.map { prefs ->
            BackupPreferences(
                isAutoBackupEnabled = prefs[PreferencesKeys.AUTO_BACKUP] ?: true,
                backupPhotos = prefs[PreferencesKeys.BACKUP_PHOTOS] ?: true,
                backupVideos = prefs[PreferencesKeys.BACKUP_VIDEOS] ?: true,
                wifiOnly = prefs[PreferencesKeys.WIFI_ONLY] ?: true,
                chargingOnly = prefs[PreferencesKeys.CHARGING_ONLY] ?: false,
                includeExistingMedia = prefs[PreferencesKeys.INCLUDE_EXISTING] ?: true
            )
        }
    }

    override suspend fun getBackupPreferences(): BackupPreferences {
        return getBackupPreferencesFlow().first()
    }

    override suspend fun updateAutoBackup(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.AUTO_BACKUP] = enabled }
    }

    override suspend fun updateBackupPhotos(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.BACKUP_PHOTOS] = enabled }
    }

    override suspend fun updateBackupVideos(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.BACKUP_VIDEOS] = enabled }
    }

    override suspend fun updateWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.WIFI_ONLY] = enabled }
    }

    override suspend fun updateChargingOnly(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.CHARGING_ONLY] = enabled }
    }

    override suspend fun updateIncludeExisting(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.INCLUDE_EXISTING] = enabled }
    }
}

