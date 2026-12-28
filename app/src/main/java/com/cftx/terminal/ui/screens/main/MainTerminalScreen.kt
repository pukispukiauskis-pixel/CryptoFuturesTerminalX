package com.cftx.terminal.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cftx.terminal.data.local.SignalHistoryRecord
import com.cftx.terminal.data.local.SignalRecordStatus
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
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
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MainTerminalScreen(
    viewModel: MainTerminalViewModel,
    onSignedOut: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val marketStreamState by viewModel.marketStreamState.collectAsStateWithLifecycle()
    val signals24h by viewModel.signals24h.collectAsStateWithLifecycle()
    val signalSelectionRequest by viewModel.signalSelectionRequest.collectAsStateWithLifecycle()
    val tradingMode by viewModel.tradingMode.collectAsStateWithLifecycle()

    val nowMs = System.currentTimeMillis()
    val hasActiveSignals = signals24h.any { it.isCurrentlyActive(nowMs) }
    val hasUpdateDot = hasActiveSignals ||
        updateState is UpdateState.UpdateAvailable ||
        updateState is UpdateState.ReadyToInstall

    Scaffold(
        containerColor = CftxColors.Background,
        topBar = {
            TerminalTopBar(
                hasNotificationDot = hasUpdateDot,
                onNotificationClick = { viewModel.openNotificationsDialog() },
                wsStatus = marketStreamState.status,
                latencyMs = marketStreamState.latencyMs,
                tradingMode = tradingMode,
                onToggleTradingMode = { viewModel.requestToggleTradingMode() }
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
                            watchlistStore = viewModel.watchlistStore,
                            signalInboxStore = viewModel.signalInboxStore,
                            pendingLimitOrderStore = viewModel.pendingLimitOrderStore,
                            tradingModeStore = viewModel.tradingModeStore
                        )
                    )
                    LaunchedEffect(signalSelectionRequest?.nonce) {
                        val req = signalSelectionRequest ?: return@LaunchedEffect
                        signalsViewModel.handleSelectionRequest(req)
                    }
                    SignalsScreen(viewModel = signalsViewModel)
                }
                TerminalTab.POSITIONS -> {
                    val positionsViewModel: PositionsViewModel = viewModel(
                        factory = PositionsViewModel.Factory(
                            bybitPublicWebSocket = viewModel.bybitPublicWebSocket,
                            bybitMarketClient = viewModel.bybitMarketClient,
                            bybitPrivateApiClient = viewModel.bybitPrivateApiClient,
                            tradeJournalDao = viewModel.tradeJournalDao,
                            tradingModeStore = viewModel.tradingModeStore,
                            riskSettingsStore = viewModel.riskSettingsStore,
                            pendingLimitOrderStore = viewModel.pendingLimitOrderStore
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
                            tradeJournalDao = viewModel.tradeJournalDao,
                            tradingModeStore = viewModel.tradingModeStore
                        )
                    )
                    HistoryScreen(viewModel = historyViewModel)
                }
                TerminalTab.SETTINGS -> {
                    val settingsViewModel: SettingsViewModel = viewModel(
                        factory = SettingsViewModel.Factory(
                            secureVault = viewModel.secureVault,
                            tradingModeStore = viewModel.tradingModeStore,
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

    if (uiState.showConfirmLiveModeDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissSwitchToLiveDialog() },
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Perjungti į LIVE Mainnet?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Visi nauji orderiai bus vykdomi tikrais pinigais Bybit Mainnet (api.bybit.com). Ar tikrai norite išeiti iš DEMO režimo?",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmSwitchToLiveMode() },
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LongGreen),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "SWITCH TO LIVE",
                        color = CftxColors.Background,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissSwitchToLiveDialog() }) {
                    Text(
                        text = "STAY IN DEMO",
                        color = CftxColors.LiqOrange,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }

    if (uiState.showNotificationsDialog) {
        SignalsHistory24hDialog(
            signals = signals24h,
            updateState = updateState,
            onSelectActiveSignal = { signalId ->
                viewModel.openActiveSignalFromHistory(signalId)
            },
            onOpenSettings = {
                viewModel.dismissNotificationsDialog()
                viewModel.selectTab(TerminalTab.SETTINGS)
            },
            onDismiss = { viewModel.dismissNotificationsDialog() }
        )
    }
}

@Composable
private fun SignalsHistory24hDialog(
    signals: List<SignalHistoryRecord>,
    updateState: UpdateState,
    onSelectActiveSignal: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val nowMs = System.currentTimeMillis()
    val activeCount = signals.count { it.isCurrentlyActive(nowMs) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CftxColors.Card)
                .border(1.dp, CftxColors.Border, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = CftxColors.AccentPurpleBright,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Signals History (24h)",
                            color = CftxColors.TextPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$activeCount Active • ${signals.size} Total in last 24h",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CftxColors.CardElevated)
                        .border(1.dp, CftxColors.Border, RoundedCornerShape(8.dp))
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close",
                        tint = CftxColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (updateState is UpdateState.UpdateAvailable || updateState is UpdateState.ReadyToInstall) {
                val versionLabel = when (updateState) {
                    is UpdateState.UpdateAvailable -> "Update v${updateState.manifest.versionName} available"
                    is UpdateState.ReadyToInstall -> "Verified update v${updateState.manifest.versionName} ready to install"
                    else -> ""
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CftxColors.AccentPurple.copy(alpha = 0.16f))
                        .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = CftxColors.AccentPurpleBright,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = versionLabel,
                            color = CftxColors.TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "SETTINGS →",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
            Spacer(modifier = Modifier.height(10.dp))

            if (signals.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 26.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "No signals in the last 24 hours",
                        color = CftxColors.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Detected Bybit Mainnet setups (both foreground and 15m background alerts) appear here.",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(signals, key = { it.id }) { record ->
                        SignalHistory24hRow(
                            record = record,
                            nowMs = nowMs,
                            onClick = {
                                if (record.isCurrentlyActive(nowMs)) {
                                    onSelectActiveSignal(record.id)
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpenSettings) {
                    Text(
                        text = "ALERTS & UPDATES",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "CLOSE",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun SignalHistory24hRow(
    record: SignalHistoryRecord,
    nowMs: Long,
    onClick: () -> Unit
) {
    val isActive = record.isCurrentlyActive(nowMs)
    val effectiveStatus = if (record.status == SignalRecordStatus.ACTIVE && !isActive) {
        SignalRecordStatus.EXPIRED
    } else {
        record.status
    }
    val isLong = record.direction.equals("LONG", ignoreCase = true)
    val dirColor = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed
    val statusColor = when (effectiveStatus) {
        SignalRecordStatus.ACTIVE -> CftxColors.LongGreen
        SignalRecordStatus.EXECUTED -> CftxColors.AccentPurpleBright
        SignalRecordStatus.EXPIRED -> CftxColors.TextMuted
        SignalRecordStatus.REJECTED -> CftxColors.ShortRed
        SignalRecordStatus.SUPPRESSED_OPEN_POSITION -> CftxColors.LiqOrange
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.CardElevated)
            .border(
                width = 1.dp,
                color = if (isActive) dirColor.copy(alpha = 0.55f) else CftxColors.Border,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(enabled = isActive) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = record.symbol,
                    color = CftxColors.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(dirColor.copy(alpha = 0.16f))
                        .border(1.dp, dirColor.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = record.direction.uppercase(),
                        color = dirColor,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = effectiveStatus.label.uppercase(),
                    color = statusColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Entry $${formatBellPrice(record.entryPrice)} • SL $${formatBellPrice(record.stopLossPrice)} • TP $${formatBellPrice(record.tp2Price)} • R:R 1:${"%.1f".format(Locale.US, record.primaryRiskReward)}",
            color = CftxColors.TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${formatSignalTime(record.generatedAtMs)} • ${record.strategyName}",
                color = CftxColors.TextMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (isActive) {
                val remSec = record.remainingSeconds(nowMs)
                val mm = remSec / 60
                val ss = remSec % 60
                Text(
                    text = "${"%02d:%02d".format(mm, ss)} • OPEN →",
                    color = CftxColors.AccentPurpleBright,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun formatBellPrice(value: Double): String {
    val symbols = DecimalFormatSymbols(Locale.US)
    val pattern = when {
        value >= 100.0 || value == 0.0 -> "#,##0.00"
        value >= 1.0 -> "#,##0.000"
        else -> "#,##0.0000"
    }
    return DecimalFormat(pattern, symbols).format(value)
}

private fun formatSignalTime(timestampMs: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}
