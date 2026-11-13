package com.cloudora.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.UploadQueueItem
import com.cloudora.domain.model.UploadStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BackupUiState(
    val activeUploads: List<UploadQueueItem> = emptyList(),
    val queuedUploads: List<UploadQueueItem> = emptyList(),
    val completedUploads: List<UploadQueueItem> = emptyList(),
    val failedUploads: List<UploadQueueItem> = emptyList(),
    val isPaused: Boolean = false
)

class BackupViewModel(
    private val container: AppContainer
) : ViewModel() {

    val uiState: StateFlow<BackupUiState> = container.backupRepository.getAllUploadsFlow()
        .combine(container.settingsRepository.getBackupPreferencesFlow()) { uploads, prefs ->
            val active = uploads.filter { it.uploadStatus == UploadStatus.IN_PROGRESS }
            val queued = uploads.filter { it.uploadStatus == UploadStatus.QUEUED }
            val completed = uploads.filter { it.uploadStatus == UploadStatus.COMPLETED }
            val failed = uploads.filter { it.uploadStatus == UploadStatus.FAILED }
            val isPaused = uploads.any { it.uploadStatus == UploadStatus.PAUSED }

            BackupUiState(
                activeUploads = active,
                queuedUploads = queued,
                completedUploads = completed,
                failedUploads = failed,
                isPaused = isPaused
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = BackupUiState()
        )

    fun retryUpload(uploadId: String) {
        viewModelScope.launch {
            container.backupRepository.retryUpload(uploadId)
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch {
            container.backupRepository.retryAllFailed()
        }
    }

    fun pauseBackup() {
        viewModelScope.launch {
            container.backupRepository.pauseAllUploads()
        }
    }

    fun resumeBackup() {
        viewModelScope.launch {
            container.backupRepository.resumeAllUploads()
        }
    }

    fun clearCompleted() {
        viewModelScope.launch {
            container.backupRepository.clearCompletedUploads()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackupViewModel(container) as T
        }
    }
}

