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

enum class GalleryZoomLevel {
    YEARS,
    MONTHS,
    DAYS,
    ALL_PHOTOS
}

data class GalleryGroup(
    val title: String,
    val subtitle: String = "",
    val location: String = "Device storage",
    val items: List<MediaItem>
)

data class GalleryUiState(
    val allMedia: List<MediaItem> = emptyList(),
    val filteredGroups: List<GalleryGroup> = emptyList(),
    val filteredCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val selectedFilter: GalleryFilter = GalleryFilter.ALL,
    val sortOrder: GallerySortOrder = GallerySortOrder.NEWEST_FIRST,
    val zoomLevel: GalleryZoomLevel = GalleryZoomLevel.ALL_PHOTOS,
    val selectedAccountEmail: String? = null,
    val availableAccounts: List<String> = emptyList(),
    val primaryAccount: com.cloudora.domain.model.GoogleAccount? = null,
    val searchQuery: String = "",
    val selectedMediaItem: MediaItem? = null,
    val isScanning: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedItemIds: Set<String> = emptySet(),
    val isPerformingBatchAction: Boolean = false,
    val isBackingUp: Boolean = false,
    val statusMessage: String? = null
)

class GalleryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(GalleryFilter.ALL)
    val selectedFilter = _selectedFilter.asStateFlow()

    private val _sortOrder = MutableStateFlow(GallerySortOrder.NEWEST_FIRST)
    val sortOrder = _sortOrder.asStateFlow()

    private val _zoomLevel = MutableStateFlow(GalleryZoomLevel.ALL_PHOTOS)
    val zoomLevel = _zoomLevel.asStateFlow()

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

    // Memoization cache to avoid recalculating 50,000 items on selection or upload progress updates
    private var lastMediaList: List<MediaItem>? = null
    private var lastFilter: GalleryFilter? = null
    private var lastSort: GallerySortOrder? = null
    private var lastZoom: GalleryZoomLevel? = null
    private var lastAccountFilter: String? = null
    private var lastQuery: String? = null
    private var cachedGroups: List<GalleryGroup> = emptyList()
    private var cachedFilteredCount: Int = 0
    private var cachedTotalBytes: Long = 0L
    private var cachedAccounts: List<String> = emptyList()

    val uiState: StateFlow<GalleryUiState> = combine(
        container.mediaRepository.getAllMediaFlow(),
        container.accountRepository.getAccountsFlow(),
        container.backupRepository.getActiveUploadsFlow(),
        _selectedFilter,
        _sortOrder,
        _zoomLevel,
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
            val accountsList = params[1] as List<com.cloudora.domain.model.GoogleAccount>
            val activeUploads = params[2] as List<com.cloudora.domain.model.UploadQueueItem>
            val filter = params[3] as GalleryFilter
            val sort = params[4] as GallerySortOrder
            val zoom = params[5] as GalleryZoomLevel
            val accountFilter = params[6] as String?
            val query = params[7] as String
            val selectedItem = params[8] as MediaItem?
            val scanning = params[9] as Boolean
            val selectionMode = params[10] as Boolean
            val selectedIds = params[11] as Set<String>
            val batchAction = params[12] as Boolean
            val message = params[13] as String?

            val primaryAcc = accountsList.firstOrNull { it.isPrimary } ?: accountsList.firstOrNull()

            val needsRecalculation = mediaList !== lastMediaList ||
                filter != lastFilter ||
                sort != lastSort ||
                zoom != lastZoom ||
                accountFilter != lastAccountFilter ||
                query != lastQuery

            if (needsRecalculation) {
                // Extract list of accounts present in media
                val accounts = (accountsList.map { it.email } + mediaList.mapNotNull { it.driveAccountEmail?.trim() })
                    .filter { it.isNotBlank() }
                    .distinct()
                    .sorted()

                // 1. Filtering
                val filtered = mediaList.filter { item ->
                    val matchesFilter = when (filter) {
                        GalleryFilter.ALL -> true
                        GalleryFilter.PHOTOS -> item.mediaType == MediaType.IMAGE
                        GalleryFilter.VIDEOS -> item.mediaType == MediaType.VIDEO
                        GalleryFilter.BACKED_UP -> item.backupStatus == BackupStatus.BACKED_UP
                        GalleryFilter.LOCAL_ONLY -> item.backupStatus == BackupStatus.LOCAL_ONLY
                    }

                    val matchesAccount = if (accountFilter.isNullOrBlank()) {
                        true
                    } else {
                        item.driveAccountEmail.equals(accountFilter, ignoreCase = true)
                    }

                    val matchesQuery = if (query.isBlank()) {
                        true
                    } else {
                        item.fileName.contains(query, ignoreCase = true) ||
                            (item.driveAccountEmail?.contains(query, ignoreCase = true) == true)
                    }

                    matchesFilter && matchesAccount && matchesQuery
                }

                // 2. Sorting
                val sorted = when (sort) {
                    GallerySortOrder.NEWEST_FIRST -> filtered
                    GallerySortOrder.OLDEST_FIRST -> filtered.sortedBy { it.createdAt }
                    GallerySortOrder.LARGEST_FIRST -> filtered.sortedByDescending { it.fileSize }
                    GallerySortOrder.SMALLEST_FIRST -> filtered.sortedBy { it.fileSize }
                    GallerySortOrder.NAME_A_TO_Z -> filtered.sortedBy { it.fileName.lowercase() }
                }

                // 3. Timeline Grouping based on Zoom View
                val groups = when (zoom) {
                    GalleryZoomLevel.YEARS -> {
                        sorted.groupBy { DateTimeUtils.formatYear(it.createdAt) }
                            .map { (year, items) ->
                                GalleryGroup(title = year, subtitle = "${items.size} photos", items = items)
                            }
                    }
                    GalleryZoomLevel.MONTHS -> {
                        sorted.groupBy { DateTimeUtils.formatMonthYear(it.createdAt) }
                            .map { (monthYear, items) ->
                                GalleryGroup(title = monthYear, subtitle = "${items.size} items", items = items)
                            }
                    }
                    GalleryZoomLevel.DAYS, GalleryZoomLevel.ALL_PHOTOS -> {
                        sorted.groupBy { DateTimeUtils.formatDayTitle(it.createdAt) }
                            .map { (dayTitle, items) ->
                                val sample = items.firstOrNull()?.createdAt ?: System.currentTimeMillis()
                                GalleryGroup(
                                    title = dayTitle,
                                    subtitle = DateTimeUtils.formatDaySubtext(sample),
                                    location = items.firstOrNull()?.driveAccountEmail?.substringBefore("@") ?: "Device",
                                    items = items
                                )
                            }
                    }
                }

                val totalBytes = filtered.sumOf { it.fileSize }

                lastMediaList = mediaList
                lastFilter = filter
                lastSort = sort
                lastZoom = zoom
                lastAccountFilter = accountFilter
                lastQuery = query
                cachedGroups = groups
                cachedFilteredCount = filtered.size
                cachedTotalBytes = totalBytes
                cachedAccounts = accounts
            }

            GalleryUiState(
                allMedia = mediaList,
                filteredGroups = cachedGroups,
                filteredCount = cachedFilteredCount,
                totalSizeBytes = cachedTotalBytes,
                selectedFilter = filter,
                sortOrder = sort,
                zoomLevel = zoom,
                selectedAccountEmail = accountFilter,
                availableAccounts = cachedAccounts,
                primaryAccount = primaryAcc,
                searchQuery = query,
                selectedMediaItem = selectedItem,
                isScanning = scanning,
                isSelectionMode = selectionMode,
                selectedItemIds = selectedIds,
                isPerformingBatchAction = batchAction,
                isBackingUp = activeUploads.isNotEmpty(),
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

    fun setZoomLevel(level: GalleryZoomLevel) {
        _zoomLevel.value = level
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
