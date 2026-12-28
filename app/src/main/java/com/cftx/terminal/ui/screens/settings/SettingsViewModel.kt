package com.cftx.terminal.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.local.BackupCodec
import com.cftx.terminal.data.local.DemoBalanceCalculator
import com.cftx.terminal.data.local.DemoBalanceConfig
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.data.notifications.BackgroundScannerScheduler
import com.cftx.terminal.data.notifications.SignalNotificationManager
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.ReleaseManifest
import com.cftx.terminal.data.update.UpdateChecker
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
import com.cftx.terminal.domain.engine.EntryOrderType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val tradingMode: TradingMode = TradingMode.LIVE,
    val demoBalanceConfig: DemoBalanceConfig = DemoBalanceConfig(),
    val demoStartingBalanceInput: String = "100",
    val realizedDemoPnlUsdt: Double = 0.0,
    val virtualDemoBalanceUsdt: Double = DemoBalanceConfig.DEFAULT_DEMO_STARTING_BALANCE_USDT,
    val demoBalanceFeedback: String? = null,
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
    val maskedApiKey: String? = null,
    val demoApiKeyStatus: ApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
    val maskedDemoApiKey: String? = null,
    val biometricEnabled: Boolean = true,
    val mainnetReachable: Boolean = false,
    val latencyMs: Long? = null,
    val riskSettings: RiskSettings = RiskSettings(),
    val backgroundAlertsEnabled: Boolean = false,
    val alertFeedback: String? = null,
    val alertFeedbackIsError: Boolean = false,
    val editingKeysForMode: TradingMode? = null,
    val deletingKeysForMode: TradingMode? = null,
    val showConfirmLiveModeDialog: Boolean = false,
    val backupFeedback: String? = null,
    val backupIsError: Boolean = false,
    val installFeedback: String? = null
)

class SettingsViewModel(
    private val secureVault: SecureVault,
    private val tradingModeStore: TradingModeStore,
    private val riskSettingsStore: RiskSettingsStore,
    private val signalAlertStore: SignalAlertStore,
    private val signalNotificationManager: SignalNotificationManager,
    private val tradeJournalDao: TradeJournalDao,
    private val bybitApiClient: BybitApiClient,
    private val updateChecker: UpdateChecker,
    private val apkInstaller: ApkInstaller
) : ViewModel() {

    private var cachedDemoClosedPositions: List<PositionEntity> = emptyList()

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            tradingMode = tradingModeStore.currentMode(),
            demoBalanceConfig = tradingModeStore.currentDemoBalanceConfig(),
            demoStartingBalanceInput = formatEditableAmount(tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt),
            virtualDemoBalanceUsdt = tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt,
            apiKeyStatus = if (secureVault.hasBybitCredentials()) {
                ApiKeyStatus.VERIFIED_ENCRYPTED
            } else {
                ApiKeyStatus.NOT_CONFIGURED
            },
            maskedApiKey = secureVault.getMaskedBybitKey(),
            demoApiKeyStatus = if (secureVault.hasDemoCredentials()) {
                ApiKeyStatus.VERIFIED_ENCRYPTED
            } else {
                ApiKeyStatus.NOT_CONFIGURED
            },
            maskedDemoApiKey = secureVault.getMaskedDemoKey(),
            biometricEnabled = secureVault.isBiometricEnabled(),
            riskSettings = riskSettingsStore.settings.value,
            backgroundAlertsEnabled = signalAlertStore.backgroundAlertsEnabled.value
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val updateState: StateFlow<UpdateState> = updateChecker.state

    init {
        observeTradingMode()
        observeDemoBalanceState()
        observeRiskSettings()
        pingMainnet()
    }

    private fun observeDemoBalanceState() {
        viewModelScope.launch {
            tradingModeStore.demoBalanceConfig.collect { cfg ->
                updateDemoBalanceMetrics(cfg, cachedDemoClosedPositions)
            }
        }
        viewModelScope.launch {
            tradeJournalDao.observeClosedPositionsByMode(TradingMode.DEMO.storageValue).collect { closed ->
                cachedDemoClosedPositions = closed
                updateDemoBalanceMetrics(tradingModeStore.currentDemoBalanceConfig(), closed)
            }
        }
    }

    private fun updateDemoBalanceMetrics(
        cfg: DemoBalanceConfig,
        closedDemo: List<PositionEntity>
    ) {
        val realized = DemoBalanceCalculator.calculateRealizedDemoPnl(closedDemo, cfg.resetAtMs)
        val virtual = (cfg.startingBalanceUsdt + realized).coerceAtLeast(0.0)
        _uiState.update { state ->
            state.copy(
                demoBalanceConfig = cfg,
                realizedDemoPnlUsdt = realized,
                virtualDemoBalanceUsdt = virtual
            )
        }
    }

    fun setDemoCapEnabled(enabled: Boolean) {
        tradingModeStore.setDemoCapEnabled(enabled)
        _uiState.update {
            it.copy(
                demoBalanceFeedback = if (enabled) {
                    "Demo Virtual Balance Cap įjungtas ($${formatEditableAmount(tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt)} USDT)."
                } else {
                    "Naudojamas tikras Bybit Demo serverio balansas."
                }
            )
        }
    }

    fun onDemoStartingBalanceInputChanged(raw: String) {
        val cleaned = raw.replace(',', '.')
        val sb = StringBuilder()
        var hasDot = false
        for (ch in cleaned) {
            if (ch.isDigit()) {
                sb.append(ch)
            } else if (ch == '.' && !hasDot) {
                hasDot = true
                sb.append(ch)
            }
        }
        val sanitized = sb.toString().take(10)
        _uiState.update { it.copy(demoStartingBalanceInput = sanitized, demoBalanceFeedback = null) }
    }

    fun applyDemoStartingBalanceInput() {
        val parsed = _uiState.value.demoStartingBalanceInput.toDoubleOrNull()
        if (parsed == null || parsed < 1.0) {
            _uiState.update {
                it.copy(demoBalanceFeedback = "Įveskite teigiamą sumą (min. 1 USDT).")
            }
            return
        }
        tradingModeStore.setDemoStartingBalance(parsed)
        _uiState.update {
            it.copy(
                demoStartingBalanceInput = formatEditableAmount(parsed),
                demoBalanceFeedback = "Demo pradinis balansas nustatytas: $${formatEditableAmount(parsed)} USDT."
            )
        }
    }

    fun selectDemoStartingBalancePreset(amountUsdt: Double) {
        tradingModeStore.setDemoStartingBalance(amountUsdt)
        _uiState.update {
            it.copy(
                demoStartingBalanceInput = formatEditableAmount(amountUsdt),
                demoBalanceFeedback = "Demo pradinis balansas nustatytas: $${formatEditableAmount(amountUsdt)} USDT."
            )
        }
    }

    fun resetDemoBalance() {
        val start = tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt
        tradingModeStore.resetDemoBalance()
        _uiState.update {
            it.copy(
                demoBalanceFeedback = "Demo balansas atstatytas į $${formatEditableAmount(start)} USDT (P&L pradėtas nuo 0)."
            )
        }
    }

    private fun formatEditableAmount(value: Double): String {
        return if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(java.util.Locale.US, value)
    }

    private fun observeTradingMode() {
        viewModelScope.launch {
            tradingModeStore.mode.collect { mode ->
                _uiState.update { it.copy(tradingMode = mode) }
            }
        }
    }

    private fun observeRiskSettings() {
        viewModelScope.launch {
            riskSettingsStore.settings.collect { settings ->
                _uiState.update { it.copy(riskSettings = settings) }
            }
        }
    }

    fun pingMainnet() {
        viewModelScope.launch {
            val health = bybitApiClient.pingMainnet()
            _uiState.update {
                it.copy(
                    mainnetReachable = health.reachable,
                    latencyMs = health.latencyMs
                )
            }
        }
    }

    fun requestTradingMode(target: TradingMode) {
        if (target == tradingModeStore.currentMode()) return
        if (target == TradingMode.LIVE) {
            _uiState.update { it.copy(showConfirmLiveModeDialog = true) }
        } else {
            tradingModeStore.setMode(TradingMode.DEMO)
        }
    }

    fun confirmSwitchToLive() {
        _uiState.update { it.copy(showConfirmLiveModeDialog = false) }
        tradingModeStore.setMode(TradingMode.LIVE)
    }

    fun dismissSwitchToLiveDialog() {
        _uiState.update { it.copy(showConfirmLiveModeDialog = false) }
    }

    fun openApiKeysDialog(mode: TradingMode) {
        _uiState.update { it.copy(editingKeysForMode = mode) }
    }

    fun dismissApiKeysDialog() {
        _uiState.update { it.copy(editingKeysForMode = null) }
    }

    fun requestDeleteApiKeys(mode: TradingMode) {
        _uiState.update { it.copy(deletingKeysForMode = mode) }
    }

    fun dismissDeleteApiKeys() {
        _uiState.update { it.copy(deletingKeysForMode = null) }
    }

    fun getStoredApiKeyForEdit(mode: TradingMode): String =
        secureVault.getApiKeyFor(mode).orEmpty()

    fun saveApiKeys(mode: TradingMode, apiKey: String, apiSecret: String) {
        if (mode == TradingMode.DEMO) {
            secureVault.saveDemoCredentials(apiKey, apiSecret)
            _uiState.update {
                it.copy(
                    editingKeysForMode = null,
                    demoApiKeyStatus = ApiKeyStatus.VERIFIED_ENCRYPTED,
                    maskedDemoApiKey = secureVault.getMaskedDemoKey()
                )
            }
        } else {
            secureVault.saveBybitCredentials(apiKey, apiSecret)
            _uiState.update {
                it.copy(
                    editingKeysForMode = null,
                    apiKeyStatus = ApiKeyStatus.VERIFIED_ENCRYPTED,
                    maskedApiKey = secureVault.getMaskedBybitKey()
                )
            }
        }
    }

    fun deleteApiKeys(mode: TradingMode) {
        if (mode == TradingMode.DEMO) {
            secureVault.clearDemoCredentials()
            _uiState.update {
                it.copy(
                    editingKeysForMode = null,
                    deletingKeysForMode = null,
                    demoApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
                    maskedDemoApiKey = null
                )
            }
        } else {
            secureVault.clearBybitCredentials()
            _uiState.update {
                it.copy(
                    editingKeysForMode = null,
                    deletingKeysForMode = null,
                    apiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
                    maskedApiKey = null
                )
            }
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        secureVault.setBiometricEnabled(enabled)
        _uiState.update { it.copy(biometricEnabled = enabled) }
    }

    fun setDefaultRiskPercent(riskPercent: Double) {
        riskSettingsStore.updateRiskPercent(riskPercent)
    }

    fun setDefaultLeverage(defaultLeverage: Int) {
        riskSettingsStore.updateDefaultLeverage(defaultLeverage)
    }

    fun setMaxLeverage(maxLeverage: Int) {
        riskSettingsStore.updateMaxLeverage(maxLeverage)
    }

    fun setBlockUnsafeLiquidation(enabled: Boolean) {
        riskSettingsStore.updateBlockUnsafeLiquidation(enabled)
    }

    fun setStrategyMode(mode: StrategyFilterMode) {
        riskSettingsStore.updateStrategyMode(mode)
    }

    fun setAutoMultiTpEnabled(enabled: Boolean) {
        riskSettingsStore.updateAutoMultiTpEnabled(enabled)
    }

    fun setAutoBreakevenAfterTp1Enabled(enabled: Boolean) {
        riskSettingsStore.updateAutoBreakevenAfterTp1Enabled(enabled)
    }

    fun setBtcTrendAlignmentEnabled(enabled: Boolean) {
        riskSettingsStore.updateBtcTrendAlignmentEnabled(enabled)
    }

    fun setEntryOrderType(orderType: EntryOrderType) {
        riskSettingsStore.updateEntryOrderType(orderType)
    }

    fun setBackgroundAlertsEnabled(context: Context, enabled: Boolean) {
        signalAlertStore.setBackgroundAlertsEnabled(enabled)
        if (enabled) {
            signalNotificationManager.ensureChannel()
            BackgroundScannerScheduler.schedulePeriodicScan(context)
            _uiState.update {
                it.copy(
                    backgroundAlertsEnabled = true,
                    alertFeedback = "Background 15m Watchlist scanner enabled (1h duplicate cooldown).",
                    alertFeedbackIsError = false
                )
            }
        } else {
            BackgroundScannerScheduler.cancelPeriodicScan(context)
            _uiState.update {
                it.copy(
                    backgroundAlertsEnabled = false,
                    alertFeedback = "Background Signal Alerts paused.",
                    alertFeedbackIsError = false
                )
            }
        }
    }

    fun onNotificationPermissionDenied() {
        signalAlertStore.setBackgroundAlertsEnabled(false)
        _uiState.update {
            it.copy(
                backgroundAlertsEnabled = false,
                alertFeedback = "Notification permission denied. Enable POST_NOTIFICATIONS in Android Settings.",
                alertFeedbackIsError = true
            )
        }
    }

    fun sendTestNotification() {
        val posted = signalNotificationManager.showTestNotification()
        _uiState.update {
            it.copy(
                alertFeedback = if (posted) {
                    "Test alert sent. Tap the notification to open Signals."
                } else {
                    "Notification permission required on Android 13+."
                },
                alertFeedbackIsError = !posted
            )
        }
    }

    /**
     * Produces a JSON backup of trade history, journal notes/tags, and risk defaults.
     * Strictly NEVER reads or exports SecureVault / Bybit API keys.
     */
    suspend fun buildJsonBackupPayload(): String {
        val positions = tradeJournalDao.getAllPositionsOnce()
        val journals = tradeJournalDao.getAllJournalsOnce()
        val riskSettings = riskSettingsStore.settings.value
        return BackupCodec.encodeJsonBackup(
            positions = positions,
            journals = journals,
            riskSettings = riskSettings
        )
    }

    fun importJsonBackupPayload(jsonText: String) {
        viewModelScope.launch {
            val decoded = BackupCodec.decodeJsonBackup(jsonText)
            decoded.onSuccess { payload ->
                riskSettingsStore.applyAll(payload.riskSettings)
                if (payload.positions.isNotEmpty()) {
                    tradeJournalDao.upsertPositions(payload.positions)
                }
                if (payload.journals.isNotEmpty()) {
                    tradeJournalDao.upsertJournals(payload.journals)
                }
                _uiState.update {
                    it.copy(
                        backupFeedback = "Restored ${payload.positions.size} trades, ${payload.journals.size} journal entries, and risk defaults.",
                        backupIsError = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        backupFeedback = "Backup import failed: ${err.message}",
                        backupIsError = true
                    )
                }
            }
        }
    }

    fun setBackupFeedback(success: Boolean, message: String) {
        _uiState.update {
            it.copy(
                backupFeedback = message,
                backupIsError = !success
            )
        }
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            _uiState.update { it.copy(installFeedback = null) }
            updateChecker.checkForUpdate()
        }
    }

    fun downloadAndVerifyUpdate(manifest: ReleaseManifest) {
        viewModelScope.launch {
            _uiState.update { it.copy(installFeedback = null) }
            updateChecker.downloadAndVerifyApk(manifest)
        }
    }

    fun installVerifiedUpdate() {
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
                "Enable 'Allow from this source' for CFT X, then tap INSTALL UPDATE again."
            is ApkInstaller.InstallOutcome.Failed ->
                outcome.reason
        }
        _uiState.update { it.copy(installFeedback = message) }
    }

    class Factory(
        private val secureVault: SecureVault,
        private val tradingModeStore: TradingModeStore,
        private val riskSettingsStore: RiskSettingsStore,
        private val signalAlertStore: SignalAlertStore,
        private val signalNotificationManager: SignalNotificationManager,
        private val tradeJournalDao: TradeJournalDao,
        private val bybitApiClient: BybitApiClient,
        private val updateChecker: UpdateChecker,
        private val apkInstaller: ApkInstaller
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                secureVault = secureVault,
                tradingModeStore = tradingModeStore,
                riskSettingsStore = riskSettingsStore,
                signalAlertStore = signalAlertStore,
                signalNotificationManager = signalNotificationManager,
                tradeJournalDao = tradeJournalDao,
                bybitApiClient = bybitApiClient,
                updateChecker = updateChecker,
                apkInstaller = apkInstaller
            ) as T
        }
    }
}
