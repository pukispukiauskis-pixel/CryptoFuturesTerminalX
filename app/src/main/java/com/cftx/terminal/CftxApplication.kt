package com.cftx.terminal

import android.app.Application
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.SecureVaultCredentialsProvider
import com.cftx.terminal.data.local.CftxDatabase
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.UpdateChecker
import com.cftx.terminal.domain.engine.StrategyEngine

class CftxApplication : Application() {

    lateinit var secureVault: SecureVault
        private set

    lateinit var riskSettingsStore: RiskSettingsStore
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
        riskSettingsStore = RiskSettingsStore(this)
        database = CftxDatabase.getInstance(this)
        bybitApiClient = BybitApiClient()
        bybitPrivateApiClient = BybitPrivateApiClient(
            credentialsProvider = SecureVaultCredentialsProvider(secureVault),
            riskSettingsProvider = { riskSettingsStore.settings.value }
        )
        bybitMarketClient = BybitMarketClient()
        bybitPublicWebSocket = BybitPublicWebSocket()
        strategyEngine = StrategyEngine()
        updateChecker = UpdateChecker(this)
        apkInstaller = ApkInstaller(this)
    }
}
