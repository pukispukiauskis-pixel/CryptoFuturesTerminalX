package com.cftx.terminal.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.ui.components.BybitApiKeysDialog
import com.cftx.terminal.ui.components.TerminalBottomBar
import com.cftx.terminal.ui.components.TerminalTab
import com.cftx.terminal.ui.components.TerminalTopBar
import com.cftx.terminal.ui.screens.history.HistoryScreen
import com.cftx.terminal.ui.screens.history.HistoryViewModel
import com.cftx.terminal.ui.screens.positions.PositionsScreen
import com.cftx.terminal.ui.screens.positions.PositionsViewModel
import com.cftx.terminal.ui.screens.settings.SettingsScreen
import com.cftx.terminal.ui.screens.settings.SettingsViewModel
import com.cftx.terminal.ui.screens.signals.SignalsScreen
import com.cftx.terminal.ui.screens.signals.SignalsViewModel
import com.cftx.terminal.ui.theme.CftxColors
import com.cftx.terminal.domain.engine.ApiKeyStatus

@Composable
fun MainTerminalScreen(
    viewModel: MainTerminalViewModel,
    onSignedOut: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val marketStreamState by viewModel.marketStreamState.collectAsStateWithLifecycle()

    val hasUpdateDot = updateState is UpdateState.UpdateAvailable ||
        updateState is UpdateState.ReadyToInstall

    Scaffold(
        containerColor = CftxColors.Background,
        topBar = {
            TerminalTopBar(
                hasNotificationDot = hasUpdateDot,
                onNotificationClick = { viewModel.openNotificationsDialog() },
                wsStatus = marketStreamState.status,
                latencyMs = marketStreamState.latencyMs
            )
        },
        bottomBar = {
            TerminalBottomBar(
                selectedTab = uiState.selectedTab,
                onSelectTab = viewModel::selectTab
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CftxColors.Background)
                .padding(innerPadding)
        ) {
            when (uiState.selectedTab) {
                TerminalTab.SIGNALS -> {
                    val signalsViewModel: SignalsViewModel = viewModel(
                        factory = SignalsViewModel.Factory(
                            bybitPublicWebSocket = viewModel.bybitPublicWebSocket,
                            bybitMarketClient = viewModel.bybitMarketClient,
                            bybitPrivateApiClient = viewModel.bybitPrivateApiClient,
                            strategyEngine = viewModel.strategyEngine,
                            tradeJournalDao = viewModel.tradeJournalDao,
                            riskSettingsStore = viewModel.riskSettingsStore,
                            watchlistStore = viewModel.watchlistStore
                        )
                    )
                    SignalsScreen(viewModel = signalsViewModel)
                }
                TerminalTab.POSITIONS -> {
                    val positionsViewModel: PositionsViewModel = viewModel(
                        factory = PositionsViewModel.Factory(
                            bybitPublicWebSocket = viewModel.bybitPublicWebSocket,
                            bybitMarketClient = viewModel.bybitMarketClient,
                            bybitPrivateApiClient = viewModel.bybitPrivateApiClient,
                            tradeJournalDao = viewModel.tradeJournalDao
                        )
                    )
                    PositionsScreen(
                        viewModel = positionsViewModel,
                        onNavigateToSignals = { viewModel.selectTab(TerminalTab.SIGNALS) }
                    )
                }
                TerminalTab.HISTORY -> {
                    val historyViewModel: HistoryViewModel = viewModel(
                        factory = HistoryViewModel.Factory(
                            tradeJournalDao = viewModel.tradeJournalDao
                        )
                    )
                    HistoryScreen(viewModel = historyViewModel)
                }
                TerminalTab.SETTINGS -> {
                    val settingsViewModel: SettingsViewModel = viewModel(
                        factory = SettingsViewModel.Factory(
                            secureVault = viewModel.secureVault,
                            riskSettingsStore = viewModel.riskSettingsStore,
                            signalAlertStore = viewModel.signalAlertStore,
                            signalNotificationManager = viewModel.signalNotificationManager,
                            tradeJournalDao = viewModel.tradeJournalDao,
                            bybitApiClient = viewModel.bybitApiClient,
                            updateChecker = viewModel.updateChecker,
                            apkInstaller = viewModel.apkInstaller
                        )
                    )
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onSignOut = { viewModel.signOut(onSignedOut) }
                    )
                }
            }
        }
    }

    if (uiState.showApiKeysDialog) {
        BybitApiKeysDialog(
            initialApiKey = viewModel.getStoredApiKeyForEdit(),
            hasExistingKeys = uiState.session.apiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED,
            onSave = viewModel::saveBybitApiKeys,
            onClear = viewModel::clearBybitApiKeys,
            onDismiss = viewModel::dismissApiKeysDialog
        )
    }

    if (uiState.showNotificationsDialog) {
        val statusSummary = when (val u = updateState) {
            is UpdateState.UpdateAvailable ->
                "Update v${u.manifest.versionName} is ready to download from GitHub Releases. Open Settings to download and verify SHA-256."
            is UpdateState.ReadyToInstall ->
                "Verified update v${u.manifest.versionName} is ready to install in Settings."
            is UpdateState.UpToDate ->
                "Terminal v${u.currentVersionName} is running the latest release. Bybit Mainnet channel active."
            else ->
                "Bybit Mainnet terminal active. Open Settings to check for APK releases or configure API keys."
        }

        AlertDialog(
            onDismissRequest = { viewModel.dismissNotificationsDialog() },
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Terminal Alerts",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = statusSummary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissNotificationsDialog()
                        viewModel.selectTab(TerminalTab.SETTINGS)
                    }
                ) {
                    Text(
                        text = "OPEN SETTINGS",
                        color = CftxColors.AccentPurpleBright,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissNotificationsDialog() }) {
                    Text(
                        text = "CLOSE",
                        color = CftxColors.TextSecondary
                    )
                }
            }
        )
    }
}
