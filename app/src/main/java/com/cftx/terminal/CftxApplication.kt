package com.cftx.terminal

import android.app.Application
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.SecureVaultCredentialsProvider
import com.cftx.terminal.data.local.CftxDatabase
import com.cftx.terminal.data.local.PendingLimitOrderStore
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.SignalInboxStore
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.data.local.WatchlistStore
import com.cftx.terminal.data.notifications.BackgroundScannerScheduler
import com.cftx.terminal.data.notifications.SignalNotificationManager
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.UpdateChecker
import com.cftx.terminal.domain.engine.StrategyEngine

class CftxApplication : Application() {

    lateinit var secureVault: SecureVault
        private set

    lateinit var tradingModeStore: TradingModeStore
        private set

    lateinit var riskSettingsStore: RiskSettingsStore
        private set

    lateinit var watchlistStore: WatchlistStore
        private set

    lateinit var signalAlertStore: SignalAlertStore
        private set

    lateinit var signalInboxStore: SignalInboxStore
        private set

    lateinit var pendingLimitOrderStore: PendingLimitOrderStore
        private set

    lateinit var signalNotificationManager: SignalNotificationManager
        private set

    lateinit var database: CftxDatabase
        private set

    lateinit var bybitApiClient: BybitApiClient
        private set

    lateinit var bybitPrivateApiClient: BybitPrivateApiClient
        private set

    lateinit var bybitMarketClient: BybitMarketClient
        private set

    lateinit var bybitPublicWebSocket: BybitPublicWebSocket
        private set

    lateinit var strategyEngine: StrategyEngine
        private set

    lateinit var updateChecker: UpdateChecker
        private set

    lateinit var apkInstaller: ApkInstaller
        private set

    override fun onCreate() {
        super.onCreate()
        secureVault = SecureVault(this)
        tradingModeStore = TradingModeStore(this)
        riskSettingsStore = RiskSettingsStore(this)
        watchlistStore = WatchlistStore(this)
        signalAlertStore = SignalAlertStore(this)
        signalInboxStore = SignalInboxStore(this)
        pendingLimitOrderStore = PendingLimitOrderStore(this)
        signalNotificationManager = SignalNotificationManager(this)
        signalNotificationManager.ensureChannel()
        if (signalAlertStore.backgroundAlertsEnabled.value) {
            BackgroundScannerScheduler.schedulePeriodicScan(this)
        }
        database = CftxDatabase.getInstance(this)
        bybitApiClient = BybitApiClient()
        bybitPrivateApiClient = BybitPrivateApiClient(
            credentialsProvider = SecureVaultCredentialsProvider(
                secureVault = secureVault,
                tradingModeProvider = { tradingModeStore.currentMode() }
            ),
            riskSettingsProvider = { riskSettingsStore.settings.value },
            tradingModeProvider = { tradingModeStore.currentMode() },
            baseUrlProvider = { tradingModeStore.currentMode().baseUrl }
        )
        bybitMarketClient = BybitMarketClient()
        bybitPublicWebSocket = BybitPublicWebSocket(
            initialSymbols = watchlistStore.currentSymbols()
        )
        strategyEngine = StrategyEngine()
        updateChecker = UpdateChecker(this)
        apkInstaller = ApkInstaller(this)
    }
}
