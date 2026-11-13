package com.cloudora.feature.accounts

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cloudora.core.di.AppContainer
import com.cloudora.core.security.AuthAuthorizeOutcome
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
    val errorMessage: String? = null,
    val resolutionPendingIntent: PendingIntent? = null
)

class AccountsViewModel(
    val container: AppContainer
) : ViewModel() {

    companion object {
        private const val TAG = "AccountsViewModel"
    }

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting = _isConnecting.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    private val _resolutionPendingIntent = MutableStateFlow<PendingIntent?>(null)
    val resolutionPendingIntent = _resolutionPendingIntent.asStateFlow()

    private var pendingEmailForAuth: String? = null

    val uiState: StateFlow<AccountsUiState> = combine(
        container.accountRepository.getAccountsFlow(),
        _isConnecting,
        _errorMessage,
        _resolutionPendingIntent
    ) { accounts, isConnecting, errorMessage, resolutionIntent ->
        AccountsUiState(
            accounts = accounts,
            isConnecting = isConnecting,
            errorMessage = errorMessage,
            resolutionPendingIntent = resolutionIntent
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

        val email = container.googleAuthManager.parseSelectedEmail(data)
        if (email.isNullOrBlank()) {
            _errorMessage.value = "No Google account email was selected."
            return
        }

        viewModelScope.launch {
            _isConnecting.value = true
            _errorMessage.value = null

            try {
                // Check if account is already connected
                val currentAccounts = container.accountRepository.getAllAccounts()
                if (currentAccounts.any { it.email.equals(email, ignoreCase = true) }) {
                    _errorMessage.value = "Account $email is already connected."
                    _isConnecting.value = false
                    return@launch
                }

                if (currentAccounts.size >= 5) {
                    _errorMessage.value = "Maximum limit of 5 Google accounts reached."
                    _isConnecting.value = false
                    return@launch
                }

                pendingEmailForAuth = email

                // Request real Google Drive authorization using Identity.getAuthorizationClient
                when (val outcome = container.googleAuthManager.authorizeAccount(email)) {
                    is AuthAuthorizeOutcome.Success -> {
                        _isConnecting.value = false
                        addAccountWithToken(email, outcome.accessToken)
                    }
                    is AuthAuthorizeOutcome.NeedsResolution -> {
                        _isConnecting.value = false
                        _resolutionPendingIntent.value = outcome.pendingIntent
                    }
                    is AuthAuthorizeOutcome.Error -> {
                        _isConnecting.value = false
                        pendingEmailForAuth = null
                        _errorMessage.value = "Drive authorization failed: ${outcome.message}"
                        Log.e(TAG, "Authorization error for $email: ${outcome.message}")
                    }
                }
            } catch (e: Exception) {
                _isConnecting.value = false
                pendingEmailForAuth = null
                Log.e(TAG, "Error in handleAccountSelection for $email", e)
                _errorMessage.value = "Error connecting account: ${e.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    fun handleAuthorizationResult(resultCode: Int, data: Intent?) {
        val email = pendingEmailForAuth
        _resolutionPendingIntent.value = null

        Log.d(TAG, "handleAuthorizationResult: resultCode=$resultCode, data=$data, dataExtras=${data?.extras?.keySet()?.map { "$it=${data.extras?.get(it)}" }}")

        if (resultCode != Activity.RESULT_OK || data == null) {
            _errorMessage.value = "Google Drive authorization was not granted (resultCode=$resultCode)."
            pendingEmailForAuth = null
            _isConnecting.value = false
            return
        }

        if (email.isNullOrBlank()) {
            _errorMessage.value = "Internal state error: account email missing after authorization."
            _isConnecting.value = false
            return
        }

        val accessToken = container.googleAuthManager.getAuthorizationResultFromIntent(data)
        if (accessToken.isNullOrBlank()) {
            _errorMessage.value = "Failed to obtain real Drive authorization token."
            pendingEmailForAuth = null
            _isConnecting.value = false
            return
        }

        addAccountWithToken(email, accessToken)
    }

    private fun addAccountWithToken(email: String, token: String) {
        viewModelScope.launch {
            _isConnecting.value = true
            try {
                val displayName = email.substringBefore("@")
                    .replace(".", " ")
                    .replace("_", " ")
                    .split(" ")
                    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

                val newAccount = GoogleAccount(
                    accountId = "acc_" + Math.abs(email.lowercase().hashCode()),
                    email = email,
                    displayName = displayName,
                    connectionStatus = ConnectionStatus.CONNECTED
                )

                val added = container.accountRepository.addAccount(newAccount, token)
                if (!added) {
                    _errorMessage.value = "Could not authorize Google Drive or quota check failed for $email."
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed adding account with token for $email", e)
                _errorMessage.value = "Failed to add account: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                pendingEmailForAuth = null
                _isConnecting.value = false
            }
        }
    }

    fun clearResolutionPendingIntent() {
        _resolutionPendingIntent.value = null
    }

    fun removeAccount(accountId: String) {
        viewModelScope.launch {
            container.accountRepository.removeAccount(accountId)
        }
    }

    fun reconnectAccount(accountId: String) {
        viewModelScope.launch {
            val account = container.accountRepository.getAccountById(accountId)
            if (account == null) {
                _errorMessage.value = "Account not found"
                return@launch
            }

            pendingEmailForAuth = account.email
            when (val outcome = container.googleAuthManager.authorizeAccount(account.email)) {
                is AuthAuthorizeOutcome.Success -> {
                    container.tokenStorage.saveAccountToken(accountId, outcome.accessToken)
                    container.accountRepository.syncAccountQuota(accountId)
                }
                is AuthAuthorizeOutcome.NeedsResolution -> {
                    _resolutionPendingIntent.value = outcome.pendingIntent
                }
                is AuthAuthorizeOutcome.Error -> {
                    _errorMessage.value = "Re-authorization failed: ${outcome.message}"
                }
            }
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
