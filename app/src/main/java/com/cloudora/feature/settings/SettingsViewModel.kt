package com.cloudora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.BackupPreferences
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val container: AppContainer
) : ViewModel() {

    val preferences: StateFlow<BackupPreferences> = container.settingsRepository.getBackupPreferencesFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = BackupPreferences()
        )

    fun toggleAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateAutoBackup(enabled)
        }
    }

    fun toggleBackupPhotos(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateBackupPhotos(enabled)
        }
    }

    fun toggleBackupVideos(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateBackupVideos(enabled)
        }
    }

    fun toggleWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateWifiOnly(enabled)
        }
    }

    fun toggleChargingOnly(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateChargingOnly(enabled)
        }
    }

    fun toggleIncludeExisting(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateIncludeExisting(enabled)
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(container) as T
        }
    }
}

