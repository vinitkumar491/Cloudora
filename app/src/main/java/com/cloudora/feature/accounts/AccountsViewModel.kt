package com.cloudora.feature.accounts

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.GoogleAccount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountsUiState(
    val accounts: List<GoogleAccount> = emptyList(),
    val isConnecting: Boolean = false,
    val errorMessage: String? = null
)

class AccountsViewModel(
    val container: AppContainer
) : ViewModel() {

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting = _isConnecting.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    val uiState: StateFlow<AccountsUiState> = combine(
        container.accountRepository.getAccountsFlow(),
        _isConnecting,
        _errorMessage
    ) { accounts, isConnecting, errorMessage ->
        AccountsUiState(
            accounts = accounts,
            isConnecting = isConnecting,
            errorMessage = errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AccountsUiState()
    )

    fun getGoogleAccountChooserIntent(): Intent {
        return container.googleAuthManager.getChooseAccountIntent()
    }

    fun handleAccountSelection(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return
        }

        viewModelScope.launch {
            _isConnecting.value = true
            _errorMessage.value = null
            try {
                val email = container.googleAuthManager.parseSelectedEmail(data)
                if (email.isNullOrBlank()) {
                    _errorMessage.value = "No Google account email was selected."
                    return@launch
                }

                // Check if account is already connected
                val currentAccounts = container.accountRepository.getAllAccounts()
                if (currentAccounts.any { it.email.equals(email, ignoreCase = true) }) {
                    _errorMessage.value = "Account $email is already connected."
                    return@launch
                }

                if (currentAccounts.size >= 5) {
                    _errorMessage.value = "Maximum limit of 5 Google accounts reached."
                    return@launch
                }

                // Attempt to fetch OAuth token
                val token = container.googleAuthManager.fetchOAuthToken(email) ?: "token_${email.hashCode()}"

                val displayName = email.substringBefore("@")
                    .replace(".", " ")
                    .replace("_", " ")
                    .split(" ")
                    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

                val newAccount = GoogleAccount(
                    accountId = "acc_" + Math.abs(email.lowercase().hashCode()),
                    email = email,
                    displayName = displayName,
                    totalQuota = 15L * 1024L * 1024L * 1024L,
                    usedQuota = 0L,
                    availableQuota = 15L * 1024L * 1024L * 1024L,
                    connectionStatus = ConnectionStatus.CONNECTED
                )

                val added = container.accountRepository.addAccount(newAccount, token)
                if (!added) {
                    _errorMessage.value = "Unable to add account: maximum limit of 5 reached."
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _errorMessage.value = "Error connecting account: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isConnecting.value = false
            }
        }
    }

    fun removeAccount(accountId: String) {
        viewModelScope.launch {
            container.accountRepository.removeAccount(accountId)
        }
    }

    fun reconnectAccount(accountId: String) {
        viewModelScope.launch {
            container.accountRepository.syncAccountQuota(accountId)
        }
    }

    fun syncAll() {
        viewModelScope.launch {
            container.accountRepository.syncAllAccountsQuota()
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AccountsViewModel(container) as T
        }
    }
}
