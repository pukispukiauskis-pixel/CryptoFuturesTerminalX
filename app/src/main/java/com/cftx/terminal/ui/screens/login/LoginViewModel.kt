package com.cftx.terminal.ui.screens.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.domain.engine.ApiKeyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
    val maskedApiKey: String? = null,
    val latencyMs: Long? = null,
    val mainnetReachable: Boolean = false,
    val showApiKeysDialog: Boolean = false,
    val showSecurityHelpDialog: Boolean = false,
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

class LoginViewModel(
    private val secureVault: SecureVault,
    private val bybitApiClient: BybitApiClient,
    initialLatencyMs: Long?,
    initialReachable: Boolean
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LoginUiState(
            email = secureVault.getOperatorEmail(),
            apiKeyStatus = if (secureVault.hasBybitCredentials()) {
                ApiKeyStatus.VERIFIED_ENCRYPTED
            } else {
                ApiKeyStatus.NOT_CONFIGURED
            },
            maskedApiKey = secureVault.getMaskedBybitKey(),
            latencyMs = initialLatencyMs,
            mainnetReachable = initialReachable
        )
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        if (initialLatencyMs == null) {
            refreshMainnetLatency()
        }
    }

    fun onEmailChanged(value: String) {
        _uiState.update { it.copy(email = value, errorMessage = null) }
    }

    fun onPasswordChanged(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(passwordVisible = !it.passwordVisible) }
    }

    fun openApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = true, errorMessage = null) }
    }

    fun dismissApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = false) }
    }

    fun openSecurityHelpDialog() {
        _uiState.update { it.copy(showSecurityHelpDialog = true) }
    }

    fun dismissSecurityHelpDialog() {
        _uiState.update { it.copy(showSecurityHelpDialog = false) }
    }

    fun saveBybitApiKeys(apiKey: String, apiSecret: String) {
        secureVault.saveBybitCredentials(apiKey, apiSecret)
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                apiKeyStatus = ApiKeyStatus.VERIFIED_ENCRYPTED,
                maskedApiKey = secureVault.getMaskedBybitKey(),
                statusBanner = "Bybit Mainnet API keys encrypted with AES-256-GCM.",
                errorMessage = null
            )
        }
    }

    fun clearBybitApiKeys() {
        secureVault.clearBybitCredentials()
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                apiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
                maskedApiKey = null,
                statusBanner = "Stored Bybit API keys removed from device vault."
            )
        }
    }

    fun getStoredApiKeyForEdit(): String = secureVault.getBybitApiKey().orEmpty()

    fun attemptCredentialLogin(onAuthenticated: () -> Unit) {
        val current = _uiState.value
        val trimmedEmail = current.email.trim()
        if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
            _uiState.update { it.copy(errorMessage = "Enter a valid terminal account email.") }
            return
        }
        if (current.password.length < 6) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.") }
            return
        }

        secureVault.saveOperatorEmail(trimmedEmail)
        secureVault.setSessionAuthenticated(true)
        onAuthenticated()
    }

    fun onBiometricSuccess(onAuthenticated: () -> Unit) {
        val trimmedEmail = _uiState.value.email.trim()
        if (trimmedEmail.isNotBlank()) {
            secureVault.saveOperatorEmail(trimmedEmail)
        }
        secureVault.setSessionAuthenticated(true)
        onAuthenticated()
    }

    fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, statusBanner = null) }
    }

    private fun refreshMainnetLatency() {
        viewModelScope.launch {
            val health = bybitApiClient.pingMainnet()
            _uiState.update {
                it.copy(
                    latencyMs = health.latencyMs,
                    mainnetReachable = health.reachable
                )
            }
        }
    }

    class Factory(
        private val secureVault: SecureVault,
        private val bybitApiClient: BybitApiClient,
        private val initialLatencyMs: Long?,
        private val initialReachable: Boolean
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LoginViewModel(
                secureVault = secureVault,
                bybitApiClient = bybitApiClient,
                initialLatencyMs = initialLatencyMs,
                initialReachable = initialReachable
            ) as T
        }
    }
}
