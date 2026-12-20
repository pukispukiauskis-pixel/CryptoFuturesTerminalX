package com.cftx.terminal

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cftx.terminal.ui.screens.login.LoginScreen
import com.cftx.terminal.ui.screens.login.LoginViewModel
import com.cftx.terminal.ui.screens.main.MainTerminalScreen
import com.cftx.terminal.ui.screens.main.MainTerminalViewModel
import com.cftx.terminal.ui.screens.splash.SplashScreen
import com.cftx.terminal.ui.screens.splash.SplashViewModel
import com.cftx.terminal.ui.theme.CftxTheme

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val app = application as CftxApplication

        setContent {
            CftxTheme {
                CftxRootNav(app = app)
            }
        }
    }
}

private enum class RootDestination {
    SPLASH,
    LOGIN,
    MAIN_TERMINAL
}

@Composable
private fun CftxRootNav(app: CftxApplication) {
    var destination by remember { mutableStateOf(RootDestination.SPLASH) }
    var bootLatencyMs by remember { mutableStateOf<Long?>(null) }
    var bootMainnetReachable by remember { mutableStateOf(false) }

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
                    destination = RootDestination.LOGIN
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
                    riskSettingsStore = app.riskSettingsStore,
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
            MainTerminalScreen(
                viewModel = mainViewModel,
                onSignedOut = {
                    destination = RootDestination.LOGIN
                }
            )
        }
    }
}
