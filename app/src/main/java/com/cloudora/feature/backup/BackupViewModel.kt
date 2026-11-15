package com.cloudora.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.UploadQueueItem
import com.cloudora.domain.model.UploadStatus
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BackupUiState(
    val activeUploads: List<UploadQueueItem> = emptyList(),
    val queuedUploads: List<UploadQueueItem> = emptyList(),
    val completedUploads: List<UploadQueueItem> = emptyList(),
    val failedUploads: List<UploadQueueItem> = emptyList(),
    val isPaused: Boolean = false,
    /** Real total of queued + in-progress uploads (the lists above are capped for memory). */
    val pendingCount: Int = 0
)

class BackupViewModel(
    private val container: AppContainer
) : ViewModel() {

    // sample(): while uploading, rows change many times a second. Refresh the UI at most
    // every 500 ms instead of re-querying and recomposing on every single change.
    @OptIn(FlowPreview::class)
    val uiState: StateFlow<BackupUiState> = combine(
        container.backupRepository.getAllUploadsFlow().sample(500),
        container.backupRepository.getPendingUploadsCountFlow().sample(500),
        container.settingsRepository.getBackupPreferencesFlow()
    ) { uploads, pendingCount, _ ->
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
                isPaused = isPaused,
                pendingCount = pendingCount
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

