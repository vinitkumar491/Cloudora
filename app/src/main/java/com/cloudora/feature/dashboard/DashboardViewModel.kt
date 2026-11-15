package com.cloudora.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.StorageSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val storageSummary: StorageSummary = StorageSummary(),
    val accounts: List<GoogleAccount> = emptyList(),
    val recentMedia: List<MediaItem> = emptyList(),
    val cleanupEligibility: CleanupEligibility = CleanupEligibility(),
    val activeUploadsCount: Int = 0,
    val isRefreshing: Boolean = false
)

class DashboardViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    val uiState: StateFlow<DashboardUiState> = combine(
        container.calculateStorageSummaryUseCase(),
        container.accountRepository.getAccountsFlow(),
        container.mediaRepository.getRecentMediaFlow(limit = 8),
        container.mediaRepository.getEligibleForCleanupFlow(),
        container.backupRepository.getPendingUploadsCountFlow()
    ) { storage, accounts, recentMedia, cleanup, pendingUploads ->
        DashboardUiState(
            storageSummary = storage,
            accounts = accounts,
            recentMedia = recentMedia,
            cleanupEligibility = cleanup,
            activeUploadsCount = pendingUploads,
            isRefreshing = _isRefreshing.value
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState()
    )

    fun refreshQuotas() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                container.accountRepository.syncAllAccountsQuota()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(container) as T
        }
    }
}

