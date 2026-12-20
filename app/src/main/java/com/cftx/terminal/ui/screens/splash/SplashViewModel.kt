package com.cftx.terminal.ui.screens.splash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SplashUiState(
    val progress: Float = 0.08f,
    val statusText: String = "INITIALIZING TERMINAL • CONNECTING TO BYBIT...",
    val latencyMs: Long? = null,
    val mainnetReachable: Boolean = false,
    val isReady: Boolean = false
)

class SplashViewModel(
    private val bybitApiClient: BybitApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(SplashUiState())
    val uiState: StateFlow<SplashUiState> = _uiState.asStateFlow()

    init {
        startBootSequence()
    }

    private fun startBootSequence() {
        viewModelScope.launch {
            val healthDeferred = async { bybitApiClient.pingMainnet() }

            delay(320)
            _uiState.update {
                it.copy(
                    progress = 0.38f,
                    statusText = "INITIALIZING TERMINAL • CONNECTING TO BYBIT..."
                )
            }

            delay(480)
            val health = healthDeferred.await()
            _uiState.update {
                it.copy(
                    progress = 0.78f,
                    latencyMs = health.latencyMs,
                    mainnetReachable = health.reachable,
                    statusText = if (health.reachable) {
                        "BYBIT MAINNET CONNECTED • ${health.latencyMs ?: 0}ms"
                    } else {
                        "INITIALIZING SECURE VAULT • READY FOR AUTH"
                    }
                )
            }

            delay(450)
            _uiState.update {
                it.copy(
                    progress = 1.0f,
                    isReady = true
                )
            }
        }
    }

    class Factory(private val bybitApiClient: BybitApiClient) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SplashViewModel(bybitApiClient) as T
        }
    }
}
