package com.cloudora.feature.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.core.security.AuthAuthorizeOutcome
import com.cloudora.core.utils.DateTimeUtils
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class GalleryFilter {
    ALL,
    PHOTOS,
    VIDEOS,
    BACKED_UP,
    LOCAL_ONLY
}

enum class GallerySortOrder {
    NEWEST_FIRST,
    OLDEST_FIRST,
    LARGEST_FIRST,
    SMALLEST_FIRST,
    NAME_A_TO_Z
}

data class GalleryGroup(
    val monthYear: String,
    val items: List<MediaItem>
)

data class GalleryUiState(
    val allMedia: List<MediaItem> = emptyList(),
    val filteredGroups: List<GalleryGroup> = emptyList(),
    val filteredCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val selectedFilter: GalleryFilter = GalleryFilter.ALL,
    val sortOrder: GallerySortOrder = GallerySortOrder.NEWEST_FIRST,
    val selectedAccountEmail: String? = null,
    val availableAccounts: List<String> = emptyList(),
    val searchQuery: String = "",
    val selectedMediaItem: MediaItem? = null,
    val isScanning: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedItemIds: Set<String> = emptySet(),
    val isPerformingBatchAction: Boolean = false,
    val statusMessage: String? = null
)

class GalleryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(GalleryFilter.ALL)
    val selectedFilter = _selectedFilter.asStateFlow()

    private val _sortOrder = MutableStateFlow(GallerySortOrder.NEWEST_FIRST)
    val sortOrder = _sortOrder.asStateFlow()

    private val _selectedAccountEmail = MutableStateFlow<String?>(null)
    val selectedAccountEmail = _selectedAccountEmail.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _selectedMediaItem = MutableStateFlow<MediaItem?>(null)
    val selectedMediaItem = _selectedMediaItem.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _isSelectionMode = MutableStateFlow(false)
    val isSelectionMode = _isSelectionMode.asStateFlow()

    private val _selectedItemIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedItemIds = _selectedItemIds.asStateFlow()

    private val _isPerformingBatchAction = MutableStateFlow(false)
    val isPerformingBatchAction = _isPerformingBatchAction.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage = _statusMessage.asStateFlow()

    val uiState: StateFlow<GalleryUiState> = combine(
        container.mediaRepository.getAllMediaFlow(),
        _selectedFilter,
        _sortOrder,
        _selectedAccountEmail,
        _searchQuery,
        _selectedMediaItem,
        _isScanning,
        _isSelectionMode,
        _selectedItemIds,
        _isPerformingBatchAction,
        _statusMessage
    ) { params ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            @Suppress("UNCHECKED_CAST")
            val mediaList = params[0] as List<MediaItem>
            val filter = params[1] as GalleryFilter
            val sort = params[2] as GallerySortOrder
            val accountFilter = params[3] as String?
            val query = params[4] as String
            val selectedItem = params[5] as MediaItem?
            val scanning = params[6] as Boolean
            val selectionMode = params[7] as Boolean
            val selectedIds = params[8] as Set<String>
            val batchAction = params[9] as Boolean
            val message = params[10] as String?

            // Extract list of accounts present in media
            val accounts = mediaList
                .mapNotNull { it.driveAccountEmail?.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()

            // 1. Filtering
            val filtered = mediaList.filter { item ->
                // Filter by media type & backup status
                val matchesFilter = when (filter) {
                    GalleryFilter.ALL -> true
                    GalleryFilter.PHOTOS -> item.mediaType == MediaType.IMAGE
                    GalleryFilter.VIDEOS -> item.mediaType == MediaType.VIDEO
                    GalleryFilter.BACKED_UP -> item.backupStatus == BackupStatus.BACKED_UP
                    GalleryFilter.LOCAL_ONLY -> item.backupStatus == BackupStatus.LOCAL_ONLY
                }

                // Filter by selected drive account
                val matchesAccount = if (accountFilter.isNullOrBlank()) {
                    true
                } else {
                    item.driveAccountEmail.equals(accountFilter, ignoreCase = true)
                }

                // Filter by search query (filename or account)
                val matchesQuery = if (query.isBlank()) {
                    true
                } else {
                    item.fileName.contains(query, ignoreCase = true) ||
                        (item.driveAccountEmail?.contains(query, ignoreCase = true) == true)
                }

                matchesFilter && matchesAccount && matchesQuery
            }

            // 2. Sorting (Room query already orders newest first; bypass redundant re-sort for 200,000 items)
            val sorted = when (sort) {
                GallerySortOrder.NEWEST_FIRST -> filtered
                GallerySortOrder.OLDEST_FIRST -> filtered.sortedBy { it.createdAt }
                GallerySortOrder.LARGEST_FIRST -> filtered.sortedByDescending { it.fileSize }
                GallerySortOrder.SMALLEST_FIRST -> filtered.sortedBy { it.fileSize }
                GallerySortOrder.NAME_A_TO_Z -> filtered.sortedBy { it.fileName.lowercase() }
            }

            // 3. Grouping by Month & Year for timeline
            val groups = sorted
                .groupBy { DateTimeUtils.formatMonthYear(it.createdAt) }
                .map { (monthYear, items) ->
                    GalleryGroup(monthYear = monthYear, items = items)
                }

            val totalBytes = filtered.sumOf { it.fileSize }

            GalleryUiState(
                allMedia = mediaList,
                filteredGroups = groups,
                filteredCount = filtered.size,
                totalSizeBytes = totalBytes,
                selectedFilter = filter,
                sortOrder = sort,
                selectedAccountEmail = accountFilter,
                availableAccounts = accounts,
                searchQuery = query,
                selectedMediaItem = selectedItem,
                isScanning = scanning,
                isSelectionMode = selectionMode,
                selectedItemIds = selectedIds,
                isPerformingBatchAction = batchAction,
                statusMessage = message
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GalleryUiState()
    )

    fun setFilter(filter: GalleryFilter) {
        _selectedFilter.value = filter
    }

    fun setSortOrder(order: GallerySortOrder) {
        _sortOrder.value = order
    }

    fun setAccountFilter(accountEmail: String?) {
        _selectedAccountEmail.value = if (accountEmail.isNullOrBlank()) null else accountEmail
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectMedia(item: MediaItem?) {
        _selectedMediaItem.value = item
    }

    fun toggleSelectionMode(enabled: Boolean) {
        _isSelectionMode.value = enabled
        if (!enabled) {
            _selectedItemIds.value = emptySet()
        }
    }

    fun toggleItemSelection(mediaId: String) {
        val current = _selectedItemIds.value.toMutableSet()
        if (current.contains(mediaId)) {
            current.remove(mediaId)
        } else {
            current.add(mediaId)
        }
        _selectedItemIds.value = current
        if (current.isEmpty()) {
            _isSelectionMode.value = false
        } else {
            _isSelectionMode.value = true
        }
    }

    fun selectAllVisible() {
        val allIds = uiState.value.filteredGroups.flatMap { it.items }.map { it.mediaId }.toSet()
        _selectedItemIds.value = allIds
        _isSelectionMode.value = allIds.isNotEmpty()
    }

    fun clearSelection() {
        _selectedItemIds.value = emptySet()
        _isSelectionMode.value = false
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun scanDevicePhotos() {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val scanned = container.mediaRepository.scanDeviceCameraMedia()
                _statusMessage.value = "Discovered ${scanned.size} device photos/videos"
            } catch (e: Exception) {
                _statusMessage.value = "Scan error: ${e.message}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun triggerBackup(mediaItem: MediaItem) {
        viewModelScope.launch {
            container.backupRepository.queueMediaForUpload(
                mediaId = mediaItem.mediaId,
                fileName = mediaItem.fileName,
                fileSize = mediaItem.fileSize
            )
            _statusMessage.value = "Queued ${mediaItem.fileName} for backup"
        }
    }

    fun batchBackupSelected() {
        viewModelScope.launch {
            val selectedIds = _selectedItemIds.value
            if (selectedIds.isEmpty()) return@launch

            _isPerformingBatchAction.value = true
            try {
                val itemsToBackup = uiState.value.allMedia.filter {
                    selectedIds.contains(it.mediaId) && it.backupStatus != BackupStatus.BACKED_UP
                }
                val queuedCount = container.backupRepository.queueBatchMediaForUpload(itemsToBackup)
                _statusMessage.value = "Queued $queuedCount items for cloud backup (uploading in batches of 100)"
                clearSelection()
            } finally {
                _isPerformingBatchAction.value = false
            }
        }
    }

    fun deleteMediaItem(mediaItem: MediaItem, deleteFromCloud: Boolean = false) {
        viewModelScope.launch {
            try {
                if (deleteFromCloud && !mediaItem.driveFileId.isNullOrBlank() && !mediaItem.driveAccountId.isNullOrBlank()) {
                    val account = container.accountRepository.getAccountById(mediaItem.driveAccountId)
                    if (account != null) {
                        val token = when (val outcome = container.googleAuthManager.authorizeAccount(account.email)) {
                            is AuthAuthorizeOutcome.Success -> outcome.accessToken
                            else -> container.tokenStorage.getAccountToken(account.accountId)
                        }
                        if (!token.isNullOrBlank()) {
                            try {
                                container.driveService.deleteFile(token, mediaItem.driveFileId)
                            } catch (e: Exception) {
                                android.util.Log.w("GalleryViewModel", "Drive file delete skipped: ${e.message}")
                            }
                        }
                        container.accountRepository.syncAccountQuota(account.accountId)
                    }
                }
                container.mediaRepository.deleteMedia(mediaItem.mediaId)
                if (_selectedMediaItem.value?.mediaId == mediaItem.mediaId) {
                    _selectedMediaItem.value = null
                }
                _statusMessage.value = "Removed ${mediaItem.fileName}"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to remove: ${e.message}"
            }
        }
    }

    fun deleteCloudBackupOnly(mediaItem: MediaItem) {
        viewModelScope.launch {
            try {
                if (!mediaItem.driveFileId.isNullOrBlank() && !mediaItem.driveAccountId.isNullOrBlank()) {
                    val account = container.accountRepository.getAccountById(mediaItem.driveAccountId)
                    if (account != null) {
                        val token = when (val outcome = container.googleAuthManager.authorizeAccount(account.email)) {
                            is AuthAuthorizeOutcome.Success -> outcome.accessToken
                            else -> container.tokenStorage.getAccountToken(account.accountId)
                        }
                        if (!token.isNullOrBlank()) {
                            try {
                                container.driveService.deleteFile(token, mediaItem.driveFileId)
                            } catch (e: Exception) {
                                android.util.Log.w("GalleryViewModel", "Drive file delete skipped: ${e.message}")
                            }
                        }
                        container.accountRepository.syncAccountQuota(account.accountId)
                    }
                }
                container.mediaRepository.clearCloudBackup(mediaItem.mediaId)
                if (_selectedMediaItem.value?.mediaId == mediaItem.mediaId) {
                    _selectedMediaItem.value = _selectedMediaItem.value?.copy(
                        backupStatus = BackupStatus.LOCAL_ONLY,
                        verificationStatus = com.cloudora.domain.model.VerificationStatus.UNVERIFIED,
                        driveAccountId = null,
                        driveAccountEmail = null,
                        driveFileId = null
                    )
                }
                _statusMessage.value = "Removed cloud backup for ${mediaItem.fileName}"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to remove cloud backup: ${e.message}"
            }
        }
    }

    fun batchDeleteCloudBackupOnly() {
        viewModelScope.launch {
            val selectedIds = _selectedItemIds.value
            if (selectedIds.isEmpty()) return@launch

            _isPerformingBatchAction.value = true
            try {
                val backedUpItems = uiState.value.allMedia.filter {
                    selectedIds.contains(it.mediaId) &&
                        it.backupStatus == BackupStatus.BACKED_UP &&
                        !it.driveFileId.isNullOrBlank()
                }

                val itemsByAccount = backedUpItems.groupBy { it.driveAccountId }
                val clearedMediaIds = mutableListOf<String>()

                for ((accountId, items) in itemsByAccount) {
                    if (accountId == null) continue
                    val account = container.accountRepository.getAccountById(accountId) ?: continue
                    val token = when (val outcome = container.googleAuthManager.authorizeAccount(account.email)) {
                        is AuthAuthorizeOutcome.Success -> outcome.accessToken
                        else -> container.tokenStorage.getAccountToken(account.accountId)
                    } ?: continue

                    for (item in items) {
                        val fileId = item.driveFileId ?: continue
                        try {
                            container.driveService.deleteFile(token, fileId)
                            clearedMediaIds.add(item.mediaId)
                        } catch (e: Exception) {
                            android.util.Log.w("GalleryViewModel", "Failed to delete remote file $fileId: ${e.message}")
                        }
                    }
                    container.accountRepository.syncAccountQuota(accountId)
                }

                if (clearedMediaIds.isNotEmpty()) {
                    container.mediaRepository.clearMultipleCloudBackup(clearedMediaIds)
                    _statusMessage.value = "Removed cloud backup for ${clearedMediaIds.size} files"
                } else {
                    _statusMessage.value = "No cloud backups found among selected items"
                }
                clearSelection()
            } catch (e: Exception) {
                _statusMessage.value = "Batch cloud deletion failed: ${e.message}"
            } finally {
                _isPerformingBatchAction.value = false
            }
        }
    }

    fun batchDeleteSelected(deleteFromCloud: Boolean = false) {
        viewModelScope.launch {
            val selectedIds = _selectedItemIds.value
            if (selectedIds.isEmpty()) return@launch

            _isPerformingBatchAction.value = true
            try {
                val itemsToDelete = uiState.value.allMedia.filter { selectedIds.contains(it.mediaId) }
                for (item in itemsToDelete) {
                    if (deleteFromCloud && !item.driveFileId.isNullOrBlank() && !item.driveAccountId.isNullOrBlank()) {
                        val account = container.accountRepository.getAccountById(item.driveAccountId)
                        if (account != null) {
                            val token = when (val outcome = container.googleAuthManager.authorizeAccount(account.email)) {
                                is AuthAuthorizeOutcome.Success -> outcome.accessToken
                                else -> container.tokenStorage.getAccountToken(account.accountId)
                            }
                            if (!token.isNullOrBlank()) {
                                try {
                                    container.driveService.deleteFile(token, item.driveFileId)
                                } catch (e: Exception) {
                                    // ignore individual remote delete failure
                                }
                            }
                        }
                    }
                    container.mediaRepository.deleteMedia(item.mediaId)
                }
                _statusMessage.value = "Deleted ${itemsToDelete.size} items"
                clearSelection()
            } catch (e: Exception) {
                _statusMessage.value = "Batch delete failed: ${e.message}"
            } finally {
                _isPerformingBatchAction.value = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GalleryViewModel(container) as T
        }
    }
}
