package com.cftx.terminal.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.local.BackupCodec
import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.notifications.BackgroundScannerScheduler
import com.cftx.terminal.data.notifications.SignalNotificationManager
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.ReleaseManifest
import com.cftx.terminal.data.update.UpdateChecker
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
    val maskedApiKey: String? = null,
    val biometricEnabled: Boolean = true,
    val mainnetReachable: Boolean = false,
    val latencyMs: Long? = null,
    val riskSettings: RiskSettings = RiskSettings(),
    val backgroundAlertsEnabled: Boolean = false,
    val alertFeedback: String? = null,
    val alertFeedbackIsError: Boolean = false,
    val showApiKeysDialog: Boolean = false,
    val showDeleteKeysConfirm: Boolean = false,
    val backupFeedback: String? = null,
    val backupIsError: Boolean = false,
    val installFeedback: String? = null
)

class SettingsViewModel(
    private val secureVault: SecureVault,
    private val riskSettingsStore: RiskSettingsStore,
    private val signalAlertStore: SignalAlertStore,
    private val signalNotificationManager: SignalNotificationManager,
    private val tradeJournalDao: TradeJournalDao,
    private val bybitApiClient: BybitApiClient,
    private val updateChecker: UpdateChecker,
    private val apkInstaller: ApkInstaller
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            apiKeyStatus = if (secureVault.hasBybitCredentials()) {
                ApiKeyStatus.VERIFIED_ENCRYPTED
            } else {
                ApiKeyStatus.NOT_CONFIGURED
            },
            maskedApiKey = secureVault.getMaskedBybitKey(),
            biometricEnabled = secureVault.isBiometricEnabled(),
            riskSettings = riskSettingsStore.settings.value,
            backgroundAlertsEnabled = signalAlertStore.backgroundAlertsEnabled.value
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val updateState: StateFlow<UpdateState> = updateChecker.state

    init {
        observeRiskSettings()
        pingMainnet()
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

    fun openApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = true) }
    }

    fun dismissApiKeysDialog() {
        _uiState.update { it.copy(showApiKeysDialog = false) }
    }

    fun requestDeleteApiKeys() {
        _uiState.update { it.copy(showDeleteKeysConfirm = true) }
    }

    fun dismissDeleteApiKeys() {
        _uiState.update { it.copy(showDeleteKeysConfirm = false) }
    }

    fun getStoredApiKeyForEdit(): String = secureVault.getBybitApiKey().orEmpty()

    fun saveApiKeys(apiKey: String, apiSecret: String) {
        secureVault.saveBybitCredentials(apiKey, apiSecret)
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                apiKeyStatus = ApiKeyStatus.VERIFIED_ENCRYPTED,
                maskedApiKey = secureVault.getMaskedBybitKey()
            )
        }
    }

    fun deleteApiKeys() {
        secureVault.clearBybitCredentials()
        _uiState.update {
            it.copy(
                showApiKeysDialog = false,
                showDeleteKeysConfirm = false,
                apiKeyStatus = ApiKeyStatus.NOT_CONFIGURED,
                maskedApiKey = null
            )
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
