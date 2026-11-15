package com.cloudora.feature.cleanup

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class CleanupStep {
    SCANNING,
    READY_TO_FREE,
    CONFIRMATION_DIALOG,
    DELETING,
    REPORT
}

enum class CleanupMode {
    OLDEST_1000,
    ALL
}

data class CleanupReportData(
    val filesDeletedCount: Int = 0,
    val filesFailedCount: Int = 0,
    val actualStorageFreed: Long = 0L,
    val remainingEligibleCount: Int = 0
)

data class CleanupUiState(
    val currentStep: CleanupStep = CleanupStep.SCANNING,
    val eligibility: CleanupEligibility = CleanupEligibility(),
    val selectedMode: CleanupMode = CleanupMode.OLDEST_1000,
    val report: CleanupReportData = CleanupReportData(),
    val isScanning: Boolean = false,
    val deletionProgress: Float = 0f,
    val pendingDeleteIntentSender: IntentSender? = null
) {
    val itemsToClean: List<MediaItem>
        get() = when (selectedMode) {
            CleanupMode.OLDEST_1000 -> eligibility.verifiedItems.sortedBy { it.createdAt }.take(1000)
            CleanupMode.ALL -> eligibility.verifiedItems
        }

    val bytesToClean: Long
        get() = itemsToClean.sumOf { it.fileSize }

    val oldest1000Items: List<MediaItem>
        get() = eligibility.verifiedItems.sortedBy { it.createdAt }.take(1000)

    val oldest1000Bytes: Long
        get() = oldest1000Items.sumOf { it.fileSize }
}

class CleanupViewModel(
    private val container: AppContainer,
    private val context: Context
) : ViewModel() {

    companion object {
        private const val TAG = "CleanupViewModel"
    }

    private val _uiState = MutableStateFlow(CleanupUiState())
    val uiState: StateFlow<CleanupUiState> = _uiState.asStateFlow()

    // Items waiting for system confirmation via MediaStore.createDeleteRequest
    private var pendingItemsToDelete: List<MediaItem> = emptyList()

    init {
        runScanAndVerification()
    }

    fun runScanAndVerification() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isScanning = true,
                currentStep = CleanupStep.SCANNING
            )

            val eligibility = container.scanAndIdentifyCleanupUseCase()

            _uiState.value = _uiState.value.copy(
                isScanning = false,
                currentStep = CleanupStep.READY_TO_FREE,
                eligibility = eligibility
            )
        }
    }

    fun setCleanupMode(mode: CleanupMode) {
        _uiState.value = _uiState.value.copy(selectedMode = mode)
    }

    fun showConfirmationDialog() {
        _uiState.value = _uiState.value.copy(currentStep = CleanupStep.CONFIRMATION_DIALOG)
    }

    fun dismissConfirmationDialog() {
        _uiState.value = _uiState.value.copy(currentStep = CleanupStep.READY_TO_FREE)
    }

    fun executeDeletion() {
        viewModelScope.launch {
            val itemsToDelete = _uiState.value.itemsToClean
            if (itemsToDelete.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    currentStep = CleanupStep.REPORT,
                    report = CleanupReportData()
                )
                return@launch
            }

            // On Android 11+ (API 30+), request system confirmation dialog using MediaStore.createDeleteRequest
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val uris = itemsToDelete.mapNotNull { item ->
                    item.localMediaUri?.let { Uri.parse(it) }
                }

                if (uris.isNotEmpty()) {
                    try {
                        val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(
                            context.contentResolver,
                            uris
                        )
                        pendingItemsToDelete = itemsToDelete
                        _uiState.value = _uiState.value.copy(
                            pendingDeleteIntentSender = pendingIntent.intentSender
                        )
                        return@launch
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed creating delete request with MediaStore: ${e.message}", e)
                    }
                }
            }

            // Fallback for pre-Android 11 or fallback path
            performDirectDeletion(itemsToDelete)
        }
    }

    fun handleDeleteActivityResult(resultCode: Int) {
        val items = pendingItemsToDelete
        pendingItemsToDelete = emptyList()
        _uiState.value = _uiState.value.copy(pendingDeleteIntentSender = null)

        viewModelScope.launch {
            if (resultCode == Activity.RESULT_OK) {
                // User approved deletion in system dialog. Verify which items were actually removed.
                val actuallyDeletedIds = mutableListOf<String>()
                var freedBytes = 0L
                var failedCount = 0

                items.forEach { item ->
                    val stillExists = checkFileStillExists(item)
                    if (!stillExists) {
                        actuallyDeletedIds.add(item.mediaId)
                        freedBytes += item.fileSize
                    } else {
                        failedCount++
                    }
                }

                // Only mark deleted for items that the system actually deleted
                if (actuallyDeletedIds.isNotEmpty()) {
                    container.mediaRepository.markLocalDeleted(actuallyDeletedIds)
                }

                _uiState.value = _uiState.value.copy(
                    currentStep = CleanupStep.REPORT,
                    report = CleanupReportData(
                        filesDeletedCount = actuallyDeletedIds.size,
                        filesFailedCount = failedCount,
                        actualStorageFreed = freedBytes,
                        remainingEligibleCount = failedCount
                    )
                )
            } else {
                // User cancelled or dialog failed: count all as failed / un-deleted
                _uiState.value = _uiState.value.copy(
                    currentStep = CleanupStep.REPORT,
                    report = CleanupReportData(
                        filesDeletedCount = 0,
                        filesFailedCount = items.size,
                        actualStorageFreed = 0L,
                        remainingEligibleCount = items.size
                    )
                )
            }
        }
    }

    suspend fun performDirectDeletion(itemsToDelete: List<MediaItem>) {
        _uiState.value = _uiState.value.copy(
            currentStep = CleanupStep.DELETING,
            deletionProgress = 0.1f
        )

        var deletedCount = 0
        var failedCount = 0
        var freedBytes = 0L
        val deletedMediaIds = mutableListOf<String>()

        itemsToDelete.forEachIndexed { index, item ->
            var deletedSuccessfully = false
            if (!item.localMediaUri.isNullOrBlank()) {
                try {
                    val uri = Uri.parse(item.localMediaUri)
                    val rows = context.contentResolver.delete(uri, null, null)
                    deletedSuccessfully = (rows > 0)
                } catch (e: Exception) {
                    Log.e(TAG, "ContentResolver delete failed for ${item.localMediaUri}", e)
                    deletedSuccessfully = false // Never assume success on error
                }
            }

            if (deletedSuccessfully) {
                deletedCount++
                freedBytes += item.fileSize
                deletedMediaIds.add(item.mediaId)
            } else {
                failedCount++
            }

            _uiState.value = _uiState.value.copy(
                deletionProgress = (index + 1).toFloat() / itemsToDelete.size.toFloat()
            )
        }

        // Only mark local copies deleted for items that were actually deleted
        if (deletedMediaIds.isNotEmpty()) {
            container.mediaRepository.markLocalDeleted(deletedMediaIds)
        }

        _uiState.value = _uiState.value.copy(
            currentStep = CleanupStep.REPORT,
            report = CleanupReportData(
                filesDeletedCount = deletedCount,
                filesFailedCount = failedCount,
                actualStorageFreed = freedBytes,
                remainingEligibleCount = failedCount
            )
        )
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

    fun clearPendingDeleteIntent() {
        _uiState.value = _uiState.value.copy(pendingDeleteIntentSender = null)
    }

    class Factory(
        private val container: AppContainer,
        private val context: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CleanupViewModel(container, context) as T
        }
    }
}
