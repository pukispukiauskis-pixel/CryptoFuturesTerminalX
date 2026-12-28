package com.cftx.terminal.ui.screens.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.api.BybitApiPositionRemoteSource
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.MarketStreamState
import com.cftx.terminal.data.api.PositionSyncEngine
import com.cftx.terminal.data.api.RoomLocalPositionStore
import com.cftx.terminal.data.local.PendingLimitOrderStore
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.SignalHistoryRecord
import com.cftx.terminal.data.local.SignalInboxStore
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.data.local.WatchlistStore
import com.cftx.terminal.data.notifications.SignalNotificationManager
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.ReleaseManifest
import com.cftx.terminal.data.update.UpdateChecker
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
import com.cftx.terminal.domain.engine.StrategyEngine
import com.cftx.terminal.domain.engine.TerminalSessionState
import com.cftx.terminal.ui.components.TerminalTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SignalSelectionRequest(
    val nonce: Int,
    val signalId: String? = null,
    val symbol: String? = null
)

data class MainTerminalUiState(
    val selectedTab: TerminalTab = TerminalTab.SIGNALS,
    val session: TerminalSessionState = TerminalSessionState(),
    val biometricEnabled: Boolean = true,
    val showApiKeysDialog: Boolean = false,
    val showNotificationsDialog: Boolean = false,
    val showConfirmLiveModeDialog: Boolean = false,
    val installFeedback: String? = null
)

class MainTerminalViewModel(
    val secureVault: SecureVault,
    val tradingModeStore: TradingModeStore,
    val riskSettingsStore: RiskSettingsStore,
    val watchlistStore: WatchlistStore,
    val signalAlertStore: SignalAlertStore,
    val signalInboxStore: SignalInboxStore,
    val pendingLimitOrderStore: PendingLimitOrderStore,
    val signalNotificationManager: SignalNotificationManager,
    val bybitApiClient: BybitApiClient,
    val bybitPrivateApiClient: BybitPrivateApiClient,
    val bybitMarketClient: BybitMarketClient,
    val bybitPublicWebSocket: BybitPublicWebSocket,
    val strategyEngine: StrategyEngine,
    val tradeJournalDao: TradeJournalDao,
    val updateChecker: UpdateChecker,
    val apkInstaller: ApkInstaller
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MainTerminalUiState(
            session = TerminalSessionState(
                operatorEmail = secureVault.getOperatorEmail(),
                apiKeyStatus = if (secureVault.hasBybitCredentials()) {
                    ApiKeyStatus.VERIFIED_ENCRYPTED
                } else {
                    ApiKeyStatus.NOT_CONFIGURED
                },
                maskedApiKey = secureVault.getMaskedBybitKey()
            ),
            biometricEnabled = secureVault.isBiometricEnabled()
        )
    )
    val uiState: StateFlow<MainTerminalUiState> = _uiState.asStateFlow()

    val updateState: StateFlow<UpdateState> = updateChecker.state
    val marketStreamState: StateFlow<MarketStreamState> = bybitPublicWebSocket.streamState
    val signals24h: StateFlow<List<SignalHistoryRecord>> = signalInboxStore.signals24h
    val tradingMode: StateFlow<TradingMode> = tradingModeStore.mode

    private var selectionNonceCounter = 0
    private val _signalSelectionRequest = MutableStateFlow<SignalSelectionRequest?>(null)
    val signalSelectionRequest: StateFlow<SignalSelectionRequest?> = _signalSelectionRequest.asStateFlow()

    private val startupPositionSyncEngine = PositionSyncEngine(
        remoteSource = BybitApiPositionRemoteSource(bybitPrivateApiClient),
        localStore = RoomLocalPositionStore(tradeJournalDao),
        pendingPlanStore = pendingLimitOrderStore
    )

    init {
        bybitPublicWebSocket.connect()
        refreshConnectionHealth()
        checkForAppUpdateSilently()
        syncPositionsOnStartup()
    }

    private fun syncPositionsOnStartup() {
        viewModelScope.launch {
            if (bybitPrivateApiClient.hasCredentials()) {
                startupPositionSyncEngine.syncWithExchange(
                    tradingMode = tradingModeStore.currentMode(),
                    autoBreakevenAfterTp1Enabled = riskSettingsStore.settings.value.autoBreakevenAfterTp1Enabled
                )
            }
        }
    }

    fun requestToggleTradingMode() {
        val current = tradingModeStore.currentMode()
        if (current == TradingMode.LIVE) {
            applyTradingMode(TradingMode.DEMO)
        } else {
            _uiState.update { it.copy(showConfirmLiveModeDialog = true) }
        }
    }

    fun confirmSwitchToLiveMode() {
        _uiState.update { it.copy(showConfirmLiveModeDialog = false) }
        applyTradingMode(TradingMode.LIVE)
    }

    fun dismissSwitchToLiveDialog() {
        _uiState.update { it.copy(showConfirmLiveModeDialog = false) }
    }

    private fun applyTradingMode(mode: TradingMode) {
        tradingModeStore.setMode(mode)
        syncPositionsOnStartup()
    }

    fun selectTab(tab: TerminalTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == TerminalTab.HISTORY || tab == TerminalTab.POSITIONS) {
            syncPositionsOnStartup()
        }
    }

    fun openApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = true) }
    }

    fun dismissApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = false) }
    }

    fun openNotificationsDialog() {
        signalInboxStore.refresh()
        _uiState.update { it.copy(showNotificationsDialog = true) }
    }

    fun dismissNotificationsDialog() {
        _uiState.update { it.copy(showNotificationsDialog = false) }
    }

    fun openSignalFromNotification(symbol: String?) {
        signalInboxStore.refresh()
        _uiState.update { it.copy(selectedTab = TerminalTab.SIGNALS) }
        if (!symbol.isNullOrBlank()) {
            selectionNonceCounter++
            _signalSelectionRequest.value = SignalSelectionRequest(
                nonce = selectionNonceCounter,
                symbol = symbol
            )
        }
    }

    fun openActiveSignalFromHistory(signalId: String) {
        signalInboxStore.refresh()
        _uiState.update {
            it.copy(
                showNotificationsDialog = false,
                selectedTab = TerminalTab.SIGNALS
            )
        }
        selectionNonceCounter++
        _signalSelectionRequest.value = SignalSelectionRequest(
            nonce = selectionNonceCounter,
            signalId = signalId
        )
    }

    fun getStoredApiKeyForEdit(): String = secureVault.getBybitApiKey().orEmpty()

    fun saveBybitApiKeys(apiKey: String, apiSecret: String) {
        secureVault.saveBybitCredentials(apiKey, apiSecret)
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                session = it.session.copy(
                    apiKeyStatus = ApiKeyStatus.VERIFIED_ENCRYPTED,
                    maskedApiKey = secureVault.getMaskedBybitKey()
                )
            )
        }
    }

    fun clearBybitApiKeys() {
        secureVault.clearBybitCredentials()
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                session = it.session.copy(
                    apiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
                    maskedApiKey = null
                )
            )
        }
    }

    fun toggleBiometricPreference(enabled: Boolean) {
        secureVault.setBiometricEnabled(enabled)
        _uiState.update { it.copy(biometricEnabled = enabled) }
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            _uiState.update { it.copy(installFeedback = null) }
            updateChecker.checkForUpdate()
        }
    }

    fun downloadUpdate(manifest: ReleaseManifest) {
        viewModelScope.launch {
            _uiState.update { it.copy(installFeedback = null) }
            updateChecker.downloadAndVerifyApk(manifest)
        }
    }

    fun installVerifiedApk() {
        val current = updateState.value
        if (current !is UpdateState.ReadyToInstall) return

        val outcome = apkInstaller.installVerifiedApk(
            apkFile = current.apkFile,
            expectedSha256 = current.manifest.sha256
        )
        val message = when (outcome) {
            ApkInstaller.InstallOutcome.LaunchedInstaller ->
                "SHA-256 verified. Android package installer launched."
            ApkInstaller.InstallOutcome.PermissionSettingsOpened ->
                "Enable 'Allow from this source' for CFT X, then tap Install again."
            is ApkInstaller.InstallOutcome.Failed ->
                outcome.reason
        }
        _uiState.update { it.copy(installFeedback = message) }
    }

    fun refreshConnectionHealth() {
        viewModelScope.launch {
            val health = bybitApiClient.pingMainnet()
            _uiState.update {
                it.copy(
                    session = it.session.copy(
                        mainnetReachable = health.reachable,
                        latencyMs = health.latencyMs
                    )
                )
            }
        }
    }

    fun signOut(onSignedOut: () -> Unit) {
        bybitPublicWebSocket.disconnect()
        secureVault.setSessionAuthenticated(false)
        onSignedOut()
    }

    private fun checkForAppUpdateSilently() {
        viewModelScope.launch {
            if (updateState.value is UpdateState.Idle) {
                updateChecker.checkForUpdate()
            }
        }
    }

    class Factory(
        private val secureVault: SecureVault,
        private val tradingModeStore: TradingModeStore,
        private val riskSettingsStore: RiskSettingsStore,
        private val watchlistStore: WatchlistStore,
        private val signalAlertStore: SignalAlertStore,
        private val signalInboxStore: SignalInboxStore,
        private val pendingLimitOrderStore: PendingLimitOrderStore,
        private val signalNotificationManager: SignalNotificationManager,
        private val bybitApiClient: BybitApiClient,
        private val bybitPrivateApiClient: BybitPrivateApiClient,
        private val bybitMarketClient: BybitMarketClient,
        private val bybitPublicWebSocket: BybitPublicWebSocket,
        private val strategyEngine: StrategyEngine,
        private val tradeJournalDao: TradeJournalDao,
        private val updateChecker: UpdateChecker,
        private val apkInstaller: ApkInstaller
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainTerminalViewModel(
                secureVault = secureVault,
                tradingModeStore = tradingModeStore,
                riskSettingsStore = riskSettingsStore,
                watchlistStore = watchlistStore,
                signalAlertStore = signalAlertStore,
                signalInboxStore = signalInboxStore,
                pendingLimitOrderStore = pendingLimitOrderStore,
                signalNotificationManager = signalNotificationManager,
                bybitApiClient = bybitApiClient,
                bybitPrivateApiClient = bybitPrivateApiClient,
                bybitMarketClient = bybitMarketClient,
                bybitPublicWebSocket = bybitPublicWebSocket,
                strategyEngine = strategyEngine,
                tradeJournalDao = tradeJournalDao,
                updateChecker = updateChecker,
                apkInstaller = apkInstaller
            ) as T
        }
    }
}
