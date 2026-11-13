package com.cloudora.feature.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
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

data class GalleryGroup(
    val monthYear: String,
    val items: List<MediaItem>
)

data class GalleryUiState(
    val allMedia: List<MediaItem> = emptyList(),
    val filteredGroups: List<GalleryGroup> = emptyList(),
    val selectedFilter: GalleryFilter = GalleryFilter.ALL,
    val searchQuery: String = "",
    val selectedMediaItem: MediaItem? = null,
    val isScanning: Boolean = false
)

class GalleryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(GalleryFilter.ALL)
    val selectedFilter = _selectedFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _selectedMediaItem = MutableStateFlow<MediaItem?>(null)
    val selectedMediaItem = _selectedMediaItem.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    val uiState: StateFlow<GalleryUiState> = combine(
        container.mediaRepository.getAllMediaFlow(),
        _selectedFilter,
        _searchQuery,
        _selectedMediaItem,
        _isScanning
    ) { mediaList, filter, query, selectedItem, scanning ->
        val filtered = mediaList.filter { item ->
            // Filter by media type & backup status
            val matchesFilter = when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.PHOTOS -> item.mediaType == MediaType.IMAGE
                GalleryFilter.VIDEOS -> item.mediaType == MediaType.VIDEO
                GalleryFilter.BACKED_UP -> item.backupStatus == BackupStatus.BACKED_UP
                GalleryFilter.LOCAL_ONLY -> item.backupStatus == BackupStatus.LOCAL_ONLY
            }

            // Filter by search query
            val matchesQuery = if (query.isBlank()) true else item.fileName.contains(query, ignoreCase = true)

            matchesFilter && matchesQuery
        }

        // Group by Month & Year for timeline view
        val groups = filtered
            .groupBy { DateTimeUtils.formatMonthYear(it.createdAt) }
            .map { (monthYear, items) ->
                GalleryGroup(monthYear = monthYear, items = items.sortedByDescending { it.createdAt })
            }

        GalleryUiState(
            allMedia = mediaList,
            filteredGroups = groups,
            selectedFilter = filter,
            searchQuery = query,
            selectedMediaItem = selectedItem,
            isScanning = scanning
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GalleryUiState()
    )

    fun setFilter(filter: GalleryFilter) {
        _selectedFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectMedia(item: MediaItem?) {
        _selectedMediaItem.value = item
    }

    fun scanDevicePhotos() {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                container.mediaRepository.scanDeviceCameraMedia()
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
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GalleryViewModel(container) as T
        }
    }
}

