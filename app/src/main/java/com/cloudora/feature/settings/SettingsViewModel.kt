package com.cloudora.feature.settings

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.BackupPreferences
import com.cloudora.domain.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YearCleanupInfo(
    val year: Int,
    val fileCount: Int,
    val totalBytes: Long,
    val isDeleting: Boolean = false
)

data class YearCleanupState(
    val yearSummaries: Map<Int, YearCleanupInfo> = emptyMap(),
    val isLoading: Boolean = false,
    val deletingYear: Int? = null,
    val deletionProgress: Float = 0f,
    val statusMessage: String? = null,
    val pendingDeleteIntentSender: IntentSender? = null
)

class SettingsViewModel(
    private val container: AppContainer,
    private val context: Context = container.context
) : ViewModel() {

    val supportedYears = listOf(2021, 2022, 2023, 2024)

    private val _yearCleanupState = MutableStateFlow(YearCleanupState())
    val yearCleanupState: StateFlow<YearCleanupState> = _yearCleanupState.asStateFlow()

    private var pendingItemsToDelete: List<MediaItem> = emptyList()
    private var pendingDeletingYear: Int? = null

    init {
        loadYearSummaries()
    }

    val preferences: StateFlow<BackupPreferences> = container.settingsRepository.getBackupPreferencesFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = BackupPreferences()
        )

    fun loadYearSummaries() {
        viewModelScope.launch(Dispatchers.IO) {
            _yearCleanupState.update { it.copy(isLoading = true) }
            val summaries = mutableMapOf<Int, YearCleanupInfo>()
            for (year in supportedYears) {
                val items = container.mediaRepository.getBackedUpMediaForYear(year)
                summaries[year] = YearCleanupInfo(
                    year = year,
                    fileCount = items.size,
                    totalBytes = items.sumOf { it.fileSize }
                )
            }
            _yearCleanupState.update {
                it.copy(
                    yearSummaries = summaries,
                    isLoading = false
                )
            }
        }
    }

    fun deleteYearMedia(year: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val itemsToDelete = container.mediaRepository.getBackedUpMediaForYear(year)
            if (itemsToDelete.isEmpty()) {
                _yearCleanupState.update {
                    it.copy(statusMessage = "No $year files found on device storage to delete.")
                }
                return@launch
            }

            _yearCleanupState.update {
                it.copy(
                    deletingYear = year,
                    deletionProgress = 0.05f,
                    statusMessage = "Preparing to delete $year files..."
                )
            }

            pendingItemsToDelete = itemsToDelete
            pendingDeletingYear = year

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val uris = itemsToDelete.mapNotNull {
                    if (!it.localMediaUri.isNullOrBlank()) Uri.parse(it.localMediaUri) else null
                }
                if (uris.isNotEmpty()) {
                    try {
                        val batchUris = uris.take(1000)
                        val pendingIntent = MediaStore.createDeleteRequest(
                            context.contentResolver,
                            batchUris
                        )
                        _yearCleanupState.update {
                            it.copy(
                                pendingDeleteIntentSender = pendingIntent.intentSender,
                                statusMessage = "Confirm deletion in the system dialog to free up storage..."
                            )
                        }
                        return@launch
                    } catch (e: Exception) {
                        Log.e("SettingsViewModel", "Failed creating MediaStore delete request: ${e.message}", e)
                    }
                }
            }

            // Fallback for pre-Android 11 or direct deletion
            executeDirectDeletion(itemsToDelete, year)
        }
    }

    fun handleDeleteActivityResult(resultCode: Int) {
        _yearCleanupState.update { it.copy(pendingDeleteIntentSender = null) }
        val items = pendingItemsToDelete
        val year = pendingDeletingYear ?: return

        viewModelScope.launch(Dispatchers.IO) {
            if (resultCode == Activity.RESULT_OK) {
                val actuallyDeletedIds = mutableListOf<String>()
                var freedBytes = 0L

                items.forEach { item ->
                    val stillExists = checkFileStillExists(item)
                    if (!stillExists) {
                        actuallyDeletedIds.add(item.mediaId)
                        freedBytes += item.fileSize
                    }
                }

                if (actuallyDeletedIds.isNotEmpty()) {
                    container.mediaRepository.markLocalDeleted(actuallyDeletedIds)
                }

                val remaining = items.filter { it.mediaId !in actuallyDeletedIds }
                if (remaining.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pendingItemsToDelete = remaining
                    try {
                        val nextBatchUris = remaining.mapNotNull {
                            if (!it.localMediaUri.isNullOrBlank()) Uri.parse(it.localMediaUri) else null
                        }.take(1000)
                        val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, nextBatchUris)
                        _yearCleanupState.update {
                            it.copy(pendingDeleteIntentSender = pendingIntent.intentSender)
                        }
                        return@launch
                    } catch (e: Exception) {
                        Log.e("SettingsViewModel", "Error in next batch delete: ${e.message}")
                    }
                }

                val freedFormatted = Formatter.formatFileSize(context, freedBytes)
                _yearCleanupState.update {
                    it.copy(
                        deletingYear = null,
                        deletionProgress = 1.0f,
                        statusMessage = "Successfully deleted ${actuallyDeletedIds.size} files from $year ($freedFormatted freed)."
                    )
                }
                loadYearSummaries()
            } else {
                _yearCleanupState.update {
                    it.copy(
                        deletingYear = null,
                        statusMessage = "Deletion of $year files was cancelled."
                    )
                }
            }
        }
    }

    private suspend fun executeDirectDeletion(items: List<MediaItem>, year: Int) {
        var deletedCount = 0
        var freedBytes = 0L
        val deletedIds = mutableListOf<String>()

        items.forEachIndexed { index, item ->
            var success = false
            if (!item.localMediaUri.isNullOrBlank()) {
                try {
                    val uri = Uri.parse(item.localMediaUri)
                    val rows = context.contentResolver.delete(uri, null, null)
                    success = (rows > 0)
                } catch (e: Exception) {
                    success = false
                }
            }
            if (success) {
                deletedCount++
                freedBytes += item.fileSize
                deletedIds.add(item.mediaId)
            }
            val progress = (index + 1).toFloat() / items.size.toFloat()
            _yearCleanupState.update { it.copy(deletionProgress = progress) }
        }

        if (deletedIds.isNotEmpty()) {
            container.mediaRepository.markLocalDeleted(deletedIds)
        }

        val freedFormatted = Formatter.formatFileSize(context, freedBytes)
        _yearCleanupState.update {
            it.copy(
                deletingYear = null,
                deletionProgress = 1f,
                statusMessage = "Successfully deleted $deletedCount files from $year ($freedFormatted freed)."
            )
        }
        loadYearSummaries()
    }

    private fun checkFileStillExists(item: MediaItem): Boolean {
        if (item.localMediaUri.isNullOrBlank()) return false
        return try {
            context.contentResolver.openFileDescriptor(Uri.parse(item.localMediaUri), "r")?.use {
                true
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun clearStatusMessage() {
        _yearCleanupState.update { it.copy(statusMessage = null) }
    }

    fun clearPendingDeleteIntent() {
        _yearCleanupState.update { it.copy(pendingDeleteIntentSender = null) }
    }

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

    class Factory(
        private val container: AppContainer,
        private val context: Context = container.context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(container, context) as T
        }
    }
}

