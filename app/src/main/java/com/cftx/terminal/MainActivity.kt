package com.cftx.terminal

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cftx.terminal.data.notifications.SignalNotificationManager
import com.cftx.terminal.ui.components.TerminalTab
import com.cftx.terminal.ui.screens.login.LoginScreen
import com.cftx.terminal.ui.screens.login.LoginViewModel
import com.cftx.terminal.ui.screens.main.MainTerminalScreen
import com.cftx.terminal.ui.screens.main.MainTerminalViewModel
import com.cftx.terminal.ui.screens.splash.SplashScreen
import com.cftx.terminal.ui.screens.splash.SplashViewModel
import com.cftx.terminal.ui.theme.CftxTheme

class MainActivity : FragmentActivity() {

    private var openSignalsEventNonce by mutableIntStateOf(0)
    private var pendingSignalSymbol by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val launchedFromSignalAlert = isSignalNotificationIntent(intent)
        if (launchedFromSignalAlert) {
            pendingSignalSymbol = extractSignalSymbol(intent)
            openSignalsEventNonce++
        }

        val app = application as CftxApplication

        setContent {
            CftxTheme {
                CftxRootNav(
                    app = app,
                    openSignalsNonce = openSignalsEventNonce,
                    pendingSignalSymbol = pendingSignalSymbol
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isSignalNotificationIntent(intent)) {
            pendingSignalSymbol = extractSignalSymbol(intent)
            openSignalsEventNonce++
        }
    }

    private fun isSignalNotificationIntent(intent: Intent?): Boolean {
        return intent?.getStringExtra(SignalNotificationManager.EXTRA_OPEN_TAB) ==
            SignalNotificationManager.TAB_SIGNALS
    }

    private fun extractSignalSymbol(intent: Intent?): String? {
        return intent?.getStringExtra(SignalNotificationManager.EXTRA_SIGNAL_SYMBOL)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
}

private enum class RootDestination {
    SPLASH,
    LOGIN,
    MAIN_TERMINAL
}

@Composable
private fun CftxRootNav(
    app: CftxApplication,
    openSignalsNonce: Int,
    pendingSignalSymbol: String?
) {
    val startDirectSignals = openSignalsNonce > 0 && app.secureVault.isSessionAuthenticated()
    var destination by remember {
        mutableStateOf(if (startDirectSignals) RootDestination.MAIN_TERMINAL else RootDestination.SPLASH)
    }
    var bootLatencyMs by remember { mutableStateOf<Long?>(null) }
    var bootMainnetReachable by remember { mutableStateOf(false) }

    LaunchedEffect(openSignalsNonce) {
        if (openSignalsNonce > 0 && app.secureVault.isSessionAuthenticated()) {
            destination = RootDestination.MAIN_TERMINAL
        }
    }

    when (destination) {
        RootDestination.SPLASH -> {
            val splashViewModel: SplashViewModel = viewModel(
                factory = SplashViewModel.Factory(app.bybitApiClient)
            )
            SplashScreen(
                viewModel = splashViewModel,
                onBootComplete = { latencyMs, reachable ->
                    bootLatencyMs = latencyMs
                    bootMainnetReachable = reachable
                    destination = if (openSignalsNonce > 0 && app.secureVault.isSessionAuthenticated()) {
                        RootDestination.MAIN_TERMINAL
                    } else {
                        RootDestination.LOGIN
                    }
                }
            )
        }

        RootDestination.LOGIN -> {
            val loginViewModel: LoginViewModel = viewModel(
                factory = LoginViewModel.Factory(
                    secureVault = app.secureVault,
                    bybitApiClient = app.bybitApiClient,
                    initialLatencyMs = bootLatencyMs,
                    initialReachable = bootMainnetReachable
                )
            )
            LoginScreen(
                viewModel = loginViewModel,
                onAuthenticated = {
                    destination = RootDestination.MAIN_TERMINAL
                }
            )
        }

        RootDestination.MAIN_TERMINAL -> {
            val mainViewModel: MainTerminalViewModel = viewModel(
                factory = MainTerminalViewModel.Factory(
                    secureVault = app.secureVault,
                    tradingModeStore = app.tradingModeStore,
                    riskSettingsStore = app.riskSettingsStore,
                    watchlistStore = app.watchlistStore,
                    signalAlertStore = app.signalAlertStore,
                    signalInboxStore = app.signalInboxStore,
                    pendingLimitOrderStore = app.pendingLimitOrderStore,
                    signalNotificationManager = app.signalNotificationManager,
                    bybitApiClient = app.bybitApiClient,
                    bybitPrivateApiClient = app.bybitPrivateApiClient,
                    bybitMarketClient = app.bybitMarketClient,
                    bybitPublicWebSocket = app.bybitPublicWebSocket,
                    strategyEngine = app.strategyEngine,
                    tradeJournalDao = app.database.tradeJournalDao(),
                    updateChecker = app.updateChecker,
                    apkInstaller = app.apkInstaller
                )
            )
            LaunchedEffect(openSignalsNonce, pendingSignalSymbol) {
                if (openSignalsNonce > 0) {
                    mainViewModel.openSignalFromNotification(pendingSignalSymbol)
                }
            }
            MainTerminalScreen(
                viewModel = mainViewModel,
                onSignedOut = {
                    destination = RootDestination.LOGIN
                }
            )
        }
    }
}
