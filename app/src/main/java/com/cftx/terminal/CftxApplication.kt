package com.cftx.terminal

import android.app.Application
import com.cftx.terminal.data.api.BybitApiClient
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.update.ApkInstaller
import com.cftx.terminal.data.update.UpdateChecker

class CftxApplication : Application() {

    lateinit var secureVault: SecureVault
        private set

    lateinit var bybitApiClient: BybitApiClient
        private set

    lateinit var updateChecker: UpdateChecker
        private set

    lateinit var apkInstaller: ApkInstaller
        private set

    override fun onCreate() {
        super.onCreate()
        secureVault = SecureVault(this)
        bybitApiClient = BybitApiClient()
        updateChecker = UpdateChecker(this)
        apkInstaller = ApkInstaller(this)
    }
}
