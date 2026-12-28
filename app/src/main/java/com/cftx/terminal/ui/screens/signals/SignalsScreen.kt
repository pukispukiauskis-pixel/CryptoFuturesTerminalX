package com.cftx.terminal.ui.screens.signals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.data.api.LinearInstrument
import com.cftx.terminal.data.api.LiveTicker
import com.cftx.terminal.data.api.WsConnectionStatus
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.domain.engine.IsolatedFuturesCalculation
import com.cftx.terminal.domain.engine.LiquidationSafety
import com.cftx.terminal.domain.engine.ManualSlBasis
import com.cftx.terminal.domain.engine.PairScanResult
import com.cftx.terminal.domain.engine.PositionSizingMode
import com.cftx.terminal.domain.engine.TradeDirection
import com.cftx.terminal.domain.engine.TrendBias
import com.cftx.terminal.ui.theme.CftxColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val LEVERAGE_PRESETS = listOf(1, 2, 3, 5, 10, 20, 50)
private val MANUAL_RR_PRESETS = listOf(1.5, 2.0, 2.5)
private val RISK_PERCENT_PRESETS = listOf(0.5, 1.0, 1.5, 2.0)
private val FIXED_MARGIN_PRESETS = listOf(5.0, 10.0, 25.0, 50.0)

@Composable
fun SignalsScreen(
    viewModel: SignalsViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Top Total Equity Balance Card (no Reset button)
        BalanceOverviewCard(
            balance = uiState.balance,
            tradingMode = uiState.tradingMode,
            isDemoCapActive = uiState.isDemoCapActive,
            demoStartingBalanceUsdt = uiState.demoStartingBalanceUsdt
        )

        // 2. Section Heading + "+ Coins" Watchlist Trigger + Live Scan Refresh Trigger
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "“Sniper” Single-Focus View",
                color = CftxColors.TextPrimary,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CftxColors.AccentPurple.copy(alpha = 0.16f))
                        .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .clickable { viewModel.openWatchlistDialog() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Manage Watchlist",
                        tint = CftxColors.AccentPurpleBright,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "COINS (${uiState.watchlistSymbols.size})",
                        color = CftxColors.TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CftxColors.Card)
                        .border(1.dp, CftxColors.Border, RoundedCornerShape(8.dp))
                        .clickable(enabled = !uiState.isScanning) { viewModel.rescanNow() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.6.dp,
                            color = CftxColors.AccentPurple
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Rescan Now",
                            tint = CftxColors.AccentPurpleBright,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (uiState.isScanning) "SCAN" else "RESCAN",
                        color = CftxColors.TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }

        // Filter Mode Switcher: Strict (1h/4h) vs Balanced (15m/1h)
        FilterModeToggleRow(
            selectedMode = uiState.strategyMode,
            onSelectMode = viewModel::selectStrategyMode
        )

        // Multi-Signal Horizontal Selector Bar (auto-hides when empty, auto-removes expired)
        if (uiState.activeSignals.isNotEmpty()) {
            ActiveSignalsSelectorBar(
                activeSignals = uiState.activeSignals,
                selectedSignalId = uiState.activeSignal?.id,
                onSelectSignal = viewModel::selectActiveSignalById
            )
        }

        // 3. Either Active Strategy/Manual Signal Card OR Live Mainnet Scanning Telemetry Card
        val activeSignal = uiState.activeSignal
        val calculation = uiState.calculation
        if (activeSignal != null && calculation != null) {
            val livePrice = uiState.liveTickers[activeSignal.symbol]?.lastPrice
            SniperSignalCard(
                signal = activeSignal,
                tradingMode = uiState.tradingMode,
                entryOrderType = uiState.entryOrderType,
                livePrice = livePrice,
                remainingSeconds = uiState.remainingSeconds,
                leverage = uiState.leverage,
                riskPercent = uiState.riskPercent,
                sizingMode = uiState.sizingMode,
                fixedMarginText = uiState.fixedMarginText,
                fixedMarginUsdt = uiState.fixedMarginUsdt,
                manualSlBasis = uiState.manualSlBasis,
                manualTargetRr = uiState.manualTargetRr,
                calculation = calculation,
                isSubmittingOrder = uiState.isSubmittingOrder,
                onLeverageChange = viewModel::onLeverageChanged,
                onCycleRiskPercent = viewModel::cycleRiskPercent,
                onSelectRiskPercent = viewModel::setRiskPercent,
                onSelectSizingMode = viewModel::setSizingMode,
                onSelectFixedMarginPreset = viewModel::selectFixedMarginPreset,
                onFixedMarginTextChange = viewModel::onFixedMarginTextChanged,
                onManualDirectionChange = viewModel::setManualDirection,
                onManualSlBasisChange = viewModel::setManualSlBasis,
                onManualTargetRrChange = viewModel::setManualTargetRr,
                onReject = viewModel::rejectCurrentSignal,
                onConfirm = viewModel::confirmCurrentSignal
            )
        } else {
            ScanningMainnetCard(
                watchlistSymbols = uiState.watchlistSymbols,
                strategyMode = uiState.strategyMode,
                isScanning = uiState.isScanning,
                wsStatus = uiState.wsStatus,
                latencyMs = uiState.latencyMs,
                liveTickers = uiState.liveTickers,
                scanResults = uiState.scanResults,
                lastScanError = uiState.lastScanError,
                onCoinClick = viewModel::openManualTrade,
                onManageWatchlist = viewModel::openWatchlistDialog,
                onRescanNow = viewModel::rescanNow
            )
        }

        // Interactive status feedback banner
        if (uiState.actionBanner != null) {
            val accent = if (uiState.actionBannerIsError) CftxColors.ShortRed else CftxColors.LongGreen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    text = uiState.actionBanner!!,
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 16.sp
                )
            }
        }

        // 4. Bottom ONE-TAP ACTIONS Strip
        OneTapActionsBar(
            onSlToBreakeven = viewModel::onOneTapSlToBreakeven,
            onPartialClose = viewModel::onOneTapPartialClose,
            onCloseAll = viewModel::onOneTapCloseAll
        )

        Spacer(modifier = Modifier.height(4.dp))
    }

    if (uiState.showWatchlistDialog) {
        WatchlistManagerDialog(
            watchlistSymbols = uiState.watchlistSymbols,
            searchQuery = uiState.watchlistSearchQuery,
            availableInstruments = uiState.availableInstruments,
            isLoading = uiState.isLoadingInstruments,
            errorMessage = uiState.instrumentsError,
            onSearchChange = viewModel::onWatchlistSearchChanged,
            onToggleSymbol = viewModel::toggleWatchlistSymbol,
            onResetDefaults = viewModel::resetWatchlistDefaults,
            onRetryLoad = viewModel::loadAllBybitLinearInstruments,
            onDismiss = viewModel::dismissWatchlistDialog
        )
    }
}

@Composable
private fun FilterModeToggleRow(
    selectedMode: StrategyFilterMode,
    onSelectMode: (StrategyFilterMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StrategyFilterMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val subtitle = if (mode == StrategyFilterMode.STRICT) "1h / 4h • R:R ≥ 1:2" else "15m / 1h • R:R ≥ 1:1.5"
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        if (selected) CftxColors.AccentPurple.copy(alpha = 0.24f)
                        else Color.Transparent
                    )
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) CftxColors.AccentPurple else Color.Transparent,
                        shape = RoundedCornerShape(9.dp)
                    )
                    .clickable { onSelectMode(mode) }
                    .padding(vertical = 7.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = mode.displayName.uppercase(),
                    color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
                Text(
                    text = subtitle,
                    color = if (selected) CftxColors.AccentPurpleBright else CftxColors.TextMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun ActiveSignalsSelectorBar(
    activeSignals: List<SniperSignal>,
    selectedSignalId: String?,
    onSelectSignal: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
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
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CftxColors.LongGreen)
                )
                Text(
                    text = "ACTIVE SIGNALS (${activeSignals.size})",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp
                )
            }
            Text(
                text = "Tap chip to switch",
                color = CftxColors.TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            activeSignals.forEach { sig ->
                val isSelected = sig.id == selectedSignalId
                val isLong = sig.direction == TradeDirection.LONG
                val dirColor = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed
                val mm = sig.expiresInSeconds / 60
                val ss = sig.expiresInSeconds % 60
                val timerText = "%02d:%02d".format(mm, ss)

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) dirColor.copy(alpha = 0.22f)
                            else CftxColors.Card
                        )
                        .border(
                            width = if (isSelected) 1.4.dp else 1.dp,
                            color = if (isSelected) dirColor else CftxColors.Border,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectSignal(sig.id) }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = sig.baseAsset,
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = sig.direction.name,
                        color = dirColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
                    )
                    Text(
                        text = timerText,
                        color = if (isSelected) CftxColors.TextPrimary.copy(alpha = 0.85f) else CftxColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanningMainnetCard(
    watchlistSymbols: List<String>,
    strategyMode: StrategyFilterMode,
    isScanning: Boolean,
    wsStatus: WsConnectionStatus,
    latencyMs: Long?,
    liveTickers: Map<String, LiveTicker>,
    scanResults: List<PairScanResult>,
    lastScanError: String?,
    onCoinClick: (String) -> Unit,
    onManageWatchlist: () -> Unit,
    onRescanNow: () -> Unit
) {
    val scanBySymbol = scanResults.associateBy { it.symbol }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CftxColors.Card)
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        CftxColors.AccentPurple.copy(alpha = 0.65f),
                        CftxColors.Border
                    )
                ),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(CftxColors.AccentPurple.copy(alpha = 0.16f))
                        .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CftxColors.AccentPurpleBright
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Radar,
                            contentDescription = null,
                            tint = CftxColors.AccentPurpleBright,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Scanning Bybit Mainnet (${strategyMode.timeframesLabel})...",
                        color = CftxColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val feedSummary = when (wsStatus) {
                        WsConnectionStatus.CONNECTED ->
                            "${strategyMode.displayName} Filter • Live WS ${latencyMs?.let { "${it}ms" } ?: ""} • Tap any coin for Manual Trade".trim()
                        WsConnectionStatus.CONNECTING ->
                            "Connecting to Bybit Linear Public WebSocket…"
                        WsConnectionStatus.DISCONNECTED ->
                            "WebSocket reconnecting (exponential backoff)…"
                    }
                    Text(
                        text = feedSummary,
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(12.dp))

        // Live Dynamic Watchlist Rows (tap any coin to open Manual Trade entry)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            watchlistSymbols.forEach { symbol ->
                val ticker = liveTickers[symbol]
                val scan = scanBySymbol[symbol]
                LiveMarketPairRow(
                    symbol = symbol,
                    strategyMode = strategyMode,
                    ticker = ticker,
                    scanResult = scan,
                    onClick = { onCoinClick(symbol) }
                )
            }
        }

        if (lastScanError != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Kline fetch error: $lastScanError",
                color = CftxColors.ShortRed,
                fontSize = 11.5.sp
            )
        } else {
            Spacer(modifier = Modifier.height(12.dp))
            val filterDescription = if (strategyMode == StrategyFilterMode.STRICT) {
                "Strict filter active: 4h EMA(200) + ADX(14) > 18, 1h EMA(50) pullback (+0.8/-1.5 ATR, 3 bars), 2-step RSI, R:R ≥ 1:2.0. Tap any coin above for Manual Trade."
            } else {
                "Balanced filter active: 1h EMA(100) + ADX(14) > 15, 15m EMA(21) pullback, RSI 35–65, R:R ≥ 1:1.5. Tap any coin above for Manual Trade."
            }
            Text(
                text = filterDescription,
                color = CftxColors.TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onManageWatchlist,
                modifier = Modifier
                    .weight(0.9f)
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CftxColors.AccentPurple.copy(alpha = 0.7f))
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    tint = CftxColors.AccentPurpleBright,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "WATCHLIST",
                    color = CftxColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Button(
                onClick = onRescanNow,
                enabled = !isScanning,
                modifier = Modifier
                    .weight(1.2f)
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CftxColors.AccentPurple,
                    disabledContainerColor = CftxColors.InputSurface
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = CftxColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isScanning) "SCANNING..." else "RESCAN NOW",
                    color = CftxColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }
}

@Composable
private fun LiveMarketPairRow(
    symbol: String,
    strategyMode: StrategyFilterMode,
    ticker: LiveTicker?,
    scanResult: PairScanResult?,
    onClick: () -> Unit
) {
    val baseAsset = symbol.removeSuffix("USDT")
    val displayPrice = ticker?.lastPrice ?: scanResult?.lastClose1h
    val trend = scanResult?.trend4h ?: TrendBias.NEUTRAL
    val trendPrefix = if (strategyMode == StrategyFilterMode.STRICT) "4H" else "1H"
    val entryTf = if (strategyMode == StrategyFilterMode.STRICT) "1h" else "15m"
    val trendTf = if (strategyMode == StrategyFilterMode.STRICT) "4h" else "1h"

    val (trendLabel, trendFg, trendBg) = when (trend) {
        TrendBias.BULLISH -> Triple("$trendPrefix BULLISH", CftxColors.LongGreen, CftxColors.LongGreenSurface)
        TrendBias.BEARISH -> Triple("$trendPrefix BEARISH", CftxColors.ShortRed, CftxColors.ShortRedSurface)
        TrendBias.NEUTRAL -> Triple("$trendPrefix NEUTRAL", CftxColors.TextSecondary, CftxColors.InputSurface)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.InputSurface)
            .border(1.dp, CftxColors.BorderSubtle, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoinIconBadge(baseAsset = baseAsset)
                Spacer(modifier = Modifier.width(9.dp))
                Column {
                    Text(
                        text = symbol,
                        color = CftxColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (ticker != null) {
                        val pcnt = ticker.price24hPcnt * 100.0
                        val pcntSign = if (pcnt >= 0.0) "+" else ""
                        Text(
                            text = "24h: $pcntSign${"%.2f".format(Locale.US, pcnt)}%",
                            color = if (pcnt >= 0.0) CftxColors.LongGreen else CftxColors.ShortRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Text(
                            text = "Awaiting live ticker…",
                            color = CftxColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = displayPrice?.let { "$${formatPrice(it)}" } ?: "--",
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(trendBg)
                        .border(1.dp, trendFg.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = trendLabel,
                        color = trendFg,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        if (scanResult != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ADX($trendTf): ${"%.1f".format(Locale.US, scanResult.adx4h)}  •  RSI($entryTf): ${"%.1f".format(Locale.US, scanResult.rsi14_1h)}",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = scanResult.statusNote,
                    color = CftxColors.TextMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun BalanceOverviewCard(
    balance: AccountBalanceSummary,
    tradingMode: TradingMode,
    isDemoCapActive: Boolean,
    demoStartingBalanceUsdt: Double
) {
    val isDemo = tradingMode.isDemo
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CftxColors.Card)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        if (isDemo) CftxColors.LiqOrange.copy(alpha = 0.65f) else CftxColors.AccentPurple.copy(alpha = 0.40f),
                        CftxColors.Border
                    )
                ),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isDemo && isDemoCapActive) "DEMO VIRTUAL EQUITY (USDT)" else if (isDemo) "DEMO EQUITY (USDT)" else "TOTAL EQUITY (USDT)",
                color = if (isDemo) CftxColors.LiqOrange else CftxColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            if (isDemo) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CftxColors.LiqOrange.copy(alpha = 0.18f))
                        .border(1.dp, CftxColors.LiqOrange, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (isDemoCapActive) "Demo Cap: $${formatPrice(demoStartingBalanceUsdt)}" else "BYBIT DEMO",
                        color = CftxColors.LiqOrange,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "$${formatPrice(balance.totalEquityUsdt)}",
            color = CftxColors.TextPrimary,
            fontSize = 31.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp
        )

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BalanceSubMetric(
                label = "Available:",
                value = "$${formatPrice(balance.availableUsdt)} USDT",
                valueColor = CftxColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 8.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )
            BalanceSubMetric(
                label = "Margin:",
                value = "$${formatPrice(balance.marginUsdt)} USDT",
                valueColor = CftxColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 8.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )
            val isPositive = balance.todayPnlUsdt >= 0.0
            val sign = if (isPositive) "+" else "-"
            BalanceSubMetric(
                label = "Today:",
                value = "$sign$${formatPrice(abs(balance.todayPnlUsdt))} ($sign${"%.2f".format(Locale.US, abs(balance.todayPnlPercent))}%)",
                valueColor = if (isPositive) CftxColors.LongGreen else CftxColors.ShortRed,
                modifier = Modifier.weight(1.15f)
            )
        }
    }
}

@Composable
private fun BalanceSubMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            color = CftxColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SniperSignalCard(
    signal: SniperSignal,
    tradingMode: TradingMode,
    entryOrderType: EntryOrderType,
    livePrice: Double?,
    remainingSeconds: Int,
    leverage: Int,
    riskPercent: Double,
    sizingMode: PositionSizingMode,
    fixedMarginText: String,
    fixedMarginUsdt: Double,
    manualSlBasis: ManualSlBasis,
    manualTargetRr: Double,
    calculation: IsolatedFuturesCalculation,
    isSubmittingOrder: Boolean,
    onLeverageChange: (Int) -> Unit,
    onCycleRiskPercent: () -> Unit,
    onSelectRiskPercent: (Double) -> Unit,
    onSelectSizingMode: (PositionSizingMode) -> Unit,
    onSelectFixedMarginPreset: (Double) -> Unit,
    onFixedMarginTextChange: (String) -> Unit,
    onManualDirectionChange: (TradeDirection) -> Unit,
    onManualSlBasisChange: (ManualSlBasis) -> Unit,
    onManualTargetRrChange: (Double) -> Unit,
    onReject: () -> Unit,
    onConfirm: () -> Unit
) {
    val isLong = signal.direction == TradeDirection.LONG
    val directionColor = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CftxColors.Card)
            .border(
                width = 1.4.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        CftxColors.AccentPurple.copy(alpha = 0.85f),
                        directionColor.copy(alpha = 0.85f)
                    )
                ),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(16.dp)
    ) {
        // Header row: Coin badge + Symbol + LONG/SHORT pill + Isolated pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoinIconBadge(baseAsset = signal.baseAsset)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = signal.symbol,
                        color = CftxColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
                    )
                    if (livePrice != null) {
                        Text(
                            text = "Live: $${formatPrice(livePrice)}",
                            color = CftxColors.LongGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(directionColor)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = signal.direction.name,
                        color = if (isLong) CftxColors.Background else CftxColors.TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(CftxColors.InputSurface)
                        .border(1.dp, CftxColors.Border, RoundedCornerShape(7.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${signal.marginMode} • ${entryOrderType.shortLabel}",
                        color = if (entryOrderType == EntryOrderType.LIMIT_MAKER) CftxColors.LongGreen else CftxColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val timerColor = if (!signal.isManual && remainingSeconds <= 60) CftxColors.LiqOrange else CftxColors.TextSecondary
        Text(
            text = if (signal.isManual) {
                "MANUAL TRADE  •  Isolated Futures Entry"
            } else {
                "${signal.strategyName}  •  Expires: ${formatCountdown(remainingSeconds)}"
            },
            color = if (signal.isManual) CftxColors.AccentPurpleBright else timerColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )

        // Manual Trade Controls: LONG/SHORT + SL Basis (ATR / Fixed %) + R:R (1:1.5 / 1:2.0 / 1:2.5) + Risk %
        if (signal.isManual) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TradeDirection.entries.forEach { dir ->
                    val active = signal.direction == dir
                    val activeBg = if (dir == TradeDirection.LONG) CftxColors.LongGreen else CftxColors.ShortRed
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) activeBg else CftxColors.InputSurface)
                            .border(
                                width = 1.dp,
                                color = if (active) activeBg else CftxColors.Border,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { onManualDirectionChange(dir) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = dir.name,
                            color = when {
                                active && dir == TradeDirection.LONG -> CftxColors.Background
                                active -> CftxColors.TextPrimary
                                else -> CftxColors.TextSecondary
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // SL Basis (ATR 1.5x / 1.5% / 2.0% / 3.0%)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "SL:",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
                ManualSlBasis.entries.forEach { basis ->
                    val sel = manualSlBasis == basis
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) CftxColors.ShortRedSurface else CftxColors.InputSurface)
                            .border(
                                1.dp,
                                if (sel) CftxColors.ShortRed else CftxColors.Border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { onManualSlBasisChange(basis) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = basis.label,
                            color = if (sel) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Position Sizing Mode Toggle: Risk % vs Fixed USDT
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(CftxColors.InputSurface)
                    .border(1.dp, CftxColors.Border, RoundedCornerShape(9.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PositionSizingMode.entries.forEach { mode ->
                    val sel = sizingMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                if (sel) CftxColors.AccentPurple.copy(alpha = 0.28f)
                                else Color.Transparent
                            )
                            .border(
                                width = if (sel) 1.dp else 0.dp,
                                color = if (sel) CftxColors.AccentPurple else Color.Transparent,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { onSelectSizingMode(mode) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label.uppercase(Locale.US),
                            color = if (sel) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (sizingMode == PositionSizingMode.FIXED_USDT) {
                // Fixed USDT Margin Presets ($5, $10, $25, $50) + Custom USDT Input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FIXED_MARGIN_PRESETS.forEach { preset ->
                        val sel = abs(fixedMarginUsdt - preset) < 0.001
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (sel) CftxColors.AccentPurple.copy(alpha = 0.24f)
                                    else CftxColors.InputSurface
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (sel) CftxColors.AccentPurple else CftxColors.Border,
                                    shape = RoundedCornerShape(7.dp)
                                )
                                .clickable { onSelectFixedMarginPreset(preset) }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "\$${preset.toInt()}",
                                color = if (sel) CftxColors.TextPrimary else CftxColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(CftxColors.InputSurface)
                            .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$",
                            color = CftxColors.AccentPurpleBright,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        BasicTextField(
                            value = fixedMarginText,
                            onValueChange = onFixedMarginTextChange,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = TextStyle(
                                color = CftxColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            cursorBrush = SolidColor(CftxColors.AccentPurple),
                            decorationBox = { inner ->
                                if (fixedMarginText.isEmpty()) {
                                    Text(
                                        text = "USDT",
                                        color = CftxColors.TextMuted,
                                        fontSize = 11.5.sp
                                    )
                                }
                                inner()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
            }

            // Target R:R (1:1.5 / 1:2.0 / 1:2.5) + Risk % selector (when Risk % mode is active)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "TP R:R:",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
                MANUAL_RR_PRESETS.forEach { rr ->
                    val sel = abs(manualTargetRr - rr) < 0.05
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) CftxColors.LongGreenSurface else CftxColors.InputSurface)
                            .border(
                                1.dp,
                                if (sel) CftxColors.LongGreen else CftxColors.Border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { onManualTargetRrChange(rr) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "1:${"%.1f".format(Locale.US, rr)}",
                            color = if (sel) CftxColors.LongGreen else CftxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (sizingMode == PositionSizingMode.RISK_PERCENT) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "RISK:",
                        color = CftxColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    RISK_PERCENT_PRESETS.forEach { r ->
                        val sel = abs(riskPercent - r) < 0.05
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) CftxColors.AccentPurple.copy(alpha = 0.24f) else CftxColors.InputSurface)
                                .border(
                                    1.dp,
                                    if (sel) CftxColors.AccentPurple else CftxColors.Border,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { onSelectRiskPercent(r) }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${"%.1f".format(Locale.US, r)}%",
                                color = if (sel) CftxColors.TextPrimary else CftxColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(12.dp))

        // 4 Numeric Blocks: ENTRY | STOP-LOSS | TAKE-PROFIT | RISK / REWARD
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ENTRY",
                    color = CftxColors.ChartEntryCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formatPrice(signal.entryPrice),
                    color = CftxColors.ChartEntryCyan,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(44.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "STOP-LOSS",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = signal.stopLossPrice?.let { formatPrice(it) } ?: "NONE",
                    color = CftxColors.ShortRed,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (calculation.hasValidStopLoss) {
                    val slSign = if (calculation.stopLossPercent >= 0) "+" else ""
                    Text(
                        text = "($slSign${"%.2f".format(Locale.US, calculation.stopLossPercent)}%)",
                        color = CftxColors.ShortRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            VerticalDivider(
                modifier = Modifier
                    .height(44.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "TAKE-PROFIT",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formatPrice(signal.takeProfitPrice),
                    color = CftxColors.LongGreen,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val tpSign = if (calculation.takeProfitPercent >= 0) "+" else ""
                Text(
                    text = "($tpSign${"%.2f".format(Locale.US, calculation.takeProfitPercent)}%)",
                    color = CftxColors.LongGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(44.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            Column(
                modifier = Modifier.weight(0.92f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "RISK / REWARD",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CftxColors.AccentPurple.copy(alpha = 0.14f))
                        .border(1.2.dp, CftxColors.AccentPurple, RoundedCornerShape(8.dp))
                        .padding(vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (calculation.riskRewardRatio > 0.0) {
                            "1 : ${"%.1f".format(Locale.US, calculation.riskRewardRatio)}"
                        } else {
                            "--"
                        },
                        color = CftxColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Multi-TP ladder summary (TP1 1:1.5 | TP2 1:2.5 | TP3 1:4.0)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(CftxColors.InputSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "TP1 (1:1.5): ${formatPrice(signal.tp1Price)}",
                color = CftxColors.ChartTp1Mint,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "TP2 (1:2.5): ${formatPrice(signal.tp2Price)}",
                color = CftxColors.ChartTp2Emerald,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "TP3 (1:4): ${formatPrice(signal.tp3Price)}",
                color = CftxColors.ChartTp3Gold,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Visual Horizontal Bar: Stop-Loss (Red) — Entry Marker — Take-Profit (Green)
        val entryRatio = computeEntryMarkerFraction(
            entry = signal.entryPrice,
            stopLoss = signal.stopLossPrice,
            takeProfit = signal.takeProfitPrice
        )
        PriceRangeVisualizer(entryFraction = entryRatio)

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(12.dp))

        // Leverage Controls: Header + Presets (1X, 2X, 3X, 5X, 10X, 20X, 50X) + Live Slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Shuffle,
                    contentDescription = null,
                    tint = CftxColors.AccentPurple,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "LEVERAGE: ",
                    color = CftxColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
                Text(
                    text = "${leverage}X",
                    color = CftxColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LEVERAGE_PRESETS.forEach { preset ->
                val selected = leverage == preset
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (selected) CftxColors.AccentPurple.copy(alpha = 0.24f)
                            else CftxColors.InputSurface
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable { onLeverageChange(preset) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${preset}X",
                        color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Slider(
            value = leverage.toFloat(),
            onValueChange = { onLeverageChange(it.roundToInt()) },
            valueRange = 1f..50f,
            colors = SliderDefaults.colors(
                thumbColor = CftxColors.TextPrimary,
                activeTrackColor = CftxColors.AccentPurple,
                inactiveTrackColor = CftxColors.Border
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(12.dp))

        // 3-Column Calculations Block: RISK PER TRADE | EST. POSITION | LIQUIDATION PRICE
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier
                    .weight(0.88f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !(signal.isManual && sizingMode == PositionSizingMode.FIXED_USDT), onClick = onCycleRiskPercent)
                    .padding(vertical = 2.dp)
            ) {
                Text(
                    text = "RISK PER TRADE",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                val isFixedUsdt = signal.isManual && sizingMode == PositionSizingMode.FIXED_USDT
                val riskPctText = if (isFixedUsdt) {
                    "${"%.2f".format(Locale.US, calculation.effectiveRiskPercent)}%"
                } else {
                    "${"%.1f".format(Locale.US, calculation.effectiveRiskPercent)}%"
                }
                Text(
                    text = riskPctText,
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "($${formatPrice(calculation.riskAmountUsdt)} USDT)",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            Column(modifier = Modifier.weight(1.08f)) {
                Text(
                    text = "EST. POSITION",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${formatBaseQty(calculation.positionSizeBase)} ${signal.baseAsset}",
                    color = CftxColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "($${formatPrice(calculation.notionalValueUsdt)} nominal)",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Margin: $${formatPrice(calculation.requiredMarginUsdt)}",
                    color = if (calculation.hasSufficientMargin) CftxColors.AccentPurpleBright else CftxColors.ShortRed,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            Column(modifier = Modifier.weight(1.18f)) {
                Text(
                    text = "LIQUIDATION PRICE",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${formatPrice(calculation.liquidationPrice)} USDT",
                    color = if (calculation.isLiquidationSafe) CftxColors.TextPrimary else CftxColors.LiqOrange,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                LiquidationSafetyBadge(safety = calculation.liquidationSafety)
            }
        }

        // Compact Fee Guard Telemetry Row
        if (calculation.hasValidStopLoss && calculation.notionalValueUsdt > 0.0) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(CftxColors.InputSurface)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "EST. FEE (${entryOrderType.shortLabel})",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp
                )
                val feeColor = if (calculation.isFeeAcceptable) CftxColors.LongGreen else CftxColors.ShortRed
                Text(
                    text = "TP ~$${"%.3f".format(Locale.US, calculation.estimatedTpFeeUsdt)}  •  SL ~$${"%.3f".format(Locale.US, calculation.worstCaseSlFeeUsdt)} (${"%.1f".format(Locale.US, calculation.feeToRiskPercent)}% risk)",
                    color = feeColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Inline validation notice when margin exceeds balance, below Bybit minimums, or Fee > 10% of risk
        val guardNotice = when {
            !calculation.hasValidStopLoss -> "Valid Stop-Loss is required to place order."
            !calculation.isLiquidationSafe -> "Liquidation is closer than Stop-Loss. Lower leverage."
            !calculation.hasSufficientMargin -> "Margin ($${formatPrice(calculation.requiredMarginUsdt)} USDT) exceeds available balance."
            !calculation.meetsExchangeMinimums -> calculation.exchangeMinimumWarning
            !calculation.isFeeAcceptable -> calculation.feeWarning ?: "Fee too high relative to risk"
            else -> null
        }
        if (guardNotice != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CftxColors.ShortRedSurface)
                    .border(1.dp, CftxColors.ShortRed.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = guardNotice,
                    color = CftxColors.ShortRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // REJECT & CONFIRM Buttons Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier
                    .weight(0.9f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CftxColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CftxColors.InputSurface
                )
            ) {
                Text(
                    text = if (signal.isManual) "BACK" else "REJECT",
                    color = CftxColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            }

            Button(
                onClick = onConfirm,
                enabled = calculation.canConfirm && !isSubmittingOrder,
                modifier = Modifier
                    .weight(1.25f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = directionColor,
                    contentColor = if (isLong) CftxColors.Background else CftxColors.TextPrimary,
                    disabledContainerColor = CftxColors.InputSurface,
                    disabledContentColor = CftxColors.TextMuted
                )
            ) {
                val demoSuffix = if (tradingMode.isDemo) " (DEMO)" else ""
                val orderTag = if (entryOrderType == EntryOrderType.LIMIT_MAKER) "LIMIT " else ""
                Text(
                    text = if (isSubmittingOrder) "SUBMITTING..." else "CONFIRM $orderTag${signal.direction.name} (${leverage}X)$demoSuffix",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CoinIconBadge(baseAsset: String) {
    val (bgColor, glyph) = when (baseAsset.uppercase()) {
        "BTC" -> Color(0xFFF7931A) to "₿"
        "ETH" -> Color(0xFF627EEA) to "Ξ"
        "SOL" -> Color(0xFF14F195) to "S"
        "XRP" -> Color(0xFF00AAE4) to "X"
        "DOGE" -> Color(0xFFC2A633) to "Ð"
        "SUI" -> Color(0xFF4DA2FF) to "S"
        "LINK" -> Color(0xFF375BD2) to "L"
        "AVAX" -> Color(0xFFE84142) to "A"
        "BNB" -> Color(0xFFF3BA2F) to "B"
        "ADA" -> Color(0xFF0033AD) to "₳"
        else -> CftxColors.AccentPurple to baseAsset.take(1)
    }

    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = glyph,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun PriceRangeVisualizer(
    entryFraction: Float
) {
    val clamped = entryFraction.coerceIn(0.15f, 0.85f)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val labelOffset = (maxWidth * clamped) - 18.dp
            Text(
                text = "Entry",
                color = CftxColors.ChartEntryCyan,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.offset(x = labelOffset.coerceIn(0.dp, maxWidth - 36.dp))
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
        ) {
            val trackHeight = 6.dp.toPx()
            val topY = (size.height - trackHeight) / 2f
            val entryX = size.width * clamped

            drawRoundRect(
                color = CftxColors.InputSurface,
                topLeft = Offset(0f, topY),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight)
            )

            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        CftxColors.ShortRed,
                        CftxColors.ShortRed.copy(alpha = 0.25f)
                    ),
                    startX = 0f,
                    endX = entryX
                ),
                topLeft = Offset(0f, topY),
                size = Size(entryX, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight)
            )

            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        CftxColors.ChartTp1Mint.copy(alpha = 0.35f),
                        CftxColors.ChartTp2Emerald,
                        CftxColors.ChartTp3Gold
                    ),
                    startX = entryX,
                    endX = size.width
                ),
                topLeft = Offset(entryX, topY),
                size = Size(size.width - entryX, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight)
            )

            drawLine(
                color = CftxColors.ChartEntryCyan,
                start = Offset(entryX, 0f),
                end = Offset(entryX, size.height),
                strokeWidth = 2.4.dp.toPx()
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Stop-Loss",
                color = CftxColors.ShortRed,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Take-Profit",
                color = CftxColors.LongGreen,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun LiquidationSafetyBadge(safety: LiquidationSafety) {
    val isSafe = safety == LiquidationSafety.SAFE_BELOW_SL || safety == LiquidationSafety.SAFE_ABOVE_SL
    val fgColor = if (isSafe) CftxColors.LongGreen else CftxColors.ShortRed
    val bgColor = if (isSafe) CftxColors.LongGreenSurface else CftxColors.ShortRedSurface
    val borderColor = if (isSafe) CftxColors.LongGreenBorder else CftxColors.ShortRed.copy(alpha = 0.55f)
    val icon = if (isSafe) Icons.Outlined.VerifiedUser else Icons.Outlined.WarningAmber
    val label = when (safety) {
        LiquidationSafety.SAFE_BELOW_SL -> "SAFE (BELOW SL)"
        LiquidationSafety.SAFE_ABOVE_SL -> "SAFE (ABOVE SL)"
        LiquidationSafety.UNSAFE_LIQ_BEFORE_SL -> "UNSAFE (LIQ < SL)"
        LiquidationSafety.NO_STOP_LOSS -> "NO STOP-LOSS"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(11.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = fgColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OneTapActionsBar(
    onSlToBreakeven: () -> Unit,
    onPartialClose: () -> Unit,
    onCloseAll: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "ONE-TAP ACTIONS",
            color = CftxColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OneTapPillButton(
                icon = Icons.Outlined.Bolt,
                iconTint = CftxColors.LiqOrange,
                label = "SL → BREAKEVEN",
                onClick = onSlToBreakeven,
                modifier = Modifier.weight(1.05f)
            )
            OneTapPillButton(
                icon = Icons.Outlined.ContentCut,
                iconTint = CftxColors.AccentPurpleBright,
                label = "PARTIAL CLOSE (50%)",
                onClick = onPartialClose,
                modifier = Modifier.weight(1.22f)
            )
            OneTapPillButton(
                icon = Icons.Outlined.Close,
                iconTint = CftxColors.ShortRed,
                label = "CLOSE ALL",
                onClick = onCloseAll,
                modifier = Modifier.weight(0.85f)
            )
        }
    }
}

@Composable
private fun OneTapPillButton(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(50))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = CftxColors.TextPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun computeEntryMarkerFraction(
    entry: Double,
    stopLoss: Double?,
    takeProfit: Double
): Float {
    if (stopLoss == null) return 0.35f
    val slDist = abs(entry - stopLoss)
    val tpDist = abs(takeProfit - entry)
    val total = slDist + tpDist
    if (total <= 0.0) return 0.35f
    return (slDist / total).toFloat()
}

private fun formatPrice(value: Double): String {
    val symbols = DecimalFormatSymbols(Locale.US)
    val pattern = if (value >= 100.0 || value == 0.0) "#,##0.00" else "#,##0.000"
    return DecimalFormat(pattern, symbols).format(value)
}

private fun formatBaseQty(value: Double): String {
    return when {
        value <= 0.0 -> "0.0000"
        value < 1.0 -> String.format(Locale.US, "%.4f", value)
        value < 100.0 -> String.format(Locale.US, "%.3f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
}

private fun formatCountdown(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@Composable
private fun WatchlistManagerDialog(
    watchlistSymbols: List<String>,
    searchQuery: String,
    availableInstruments: List<LinearInstrument>,
    isLoading: Boolean,
    errorMessage: String?,
    onSearchChange: (String) -> Unit,
    onToggleSymbol: (String) -> Unit,
    onResetDefaults: () -> Unit,
    onRetryLoad: () -> Unit,
    onDismiss: () -> Unit
) {
    val selectedSet = remember(watchlistSymbols) { watchlistSymbols.toSet() }
    val filteredInstruments = remember(availableInstruments, searchQuery, selectedSet) {
        val q = searchQuery.trim().uppercase()
        val matched = if (q.isEmpty()) {
            availableInstruments
        } else {
            availableInstruments.filter {
                it.symbol.contains(q) || it.baseCoin.contains(q)
            }
        }
        // Keep currently selected watchlist symbols on top for easy toggling
        matched.sortedWith(
            compareByDescending<LinearInstrument> { it.symbol in selectedSet }
                .thenBy { it.symbol }
        )
    }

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
                Column {
                    Text(
                        text = "MANAGE WATCHLIST",
                        color = CftxColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = "${watchlistSymbols.size} Bybit Linear USDT pairs active",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }

                TextButton(onClick = onResetDefaults) {
                    Text(
                        text = "DEFAULTS",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Active Watchlist Removable Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                watchlistSymbols.forEach { sym ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CftxColors.AccentPurple.copy(alpha = 0.20f))
                            .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .clickable(enabled = watchlistSymbols.size > 1) { onToggleSymbol(sym) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sym.removeSuffix("USDT"),
                            color = CftxColors.TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (watchlistSymbols.size > 1) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Remove $sym",
                                tint = CftxColors.TextSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Search Bar across all Bybit Linear USDT Perpetual pairs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CftxColors.InputSurface)
                    .border(1.dp, CftxColors.Border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = CftxColors.TextSecondary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = CftxColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(CftxColors.AccentPurple),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search all Bybit Linear USDT pairs…",
                                    color = CftxColors.TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                            inner()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear",
                        tint = CftxColors.TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onSearchChange("") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.4.dp,
                                color = CftxColors.AccentPurple
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Loading active Bybit Linear USDT pairs…",
                                color = CftxColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                errorMessage != null && availableInstruments.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = errorMessage,
                            color = CftxColors.ShortRed,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onRetryLoad,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, CftxColors.AccentPurple)
                        ) {
                            Text("RETRY", color = CftxColors.TextPrimary, fontSize = 11.5.sp)
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredInstruments, key = { it.symbol }) { inst ->
                            val isAdded = inst.symbol in selectedSet
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CftxColors.InputSurface)
                                    .border(
                                        width = 1.dp,
                                        color = if (isAdded) CftxColors.AccentPurple.copy(alpha = 0.7f) else CftxColors.BorderSubtle,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onToggleSymbol(inst.symbol) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CoinIconBadge(baseAsset = inst.baseCoin)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = inst.symbol,
                                            color = CftxColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Linear Perpetual • Max ${inst.maxLeverage}x",
                                            color = CftxColors.TextMuted,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(
                                            if (isAdded) CftxColors.LongGreenSurface
                                            else CftxColors.AccentPurple.copy(alpha = 0.22f)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isAdded) CftxColors.LongGreenBorder else CftxColors.AccentPurple,
                                            shape = RoundedCornerShape(7.dp)
                                        )
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isAdded) Icons.Outlined.Check else Icons.Outlined.Add,
                                            contentDescription = null,
                                            tint = if (isAdded) CftxColors.LongGreen else CftxColors.AccentPurpleBright,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = if (isAdded) "ADDED" else "ADD",
                                            color = if (isAdded) CftxColors.LongGreen else CftxColors.TextPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
            ) {
                Text(
                    text = "DONE",
                    color = CftxColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp
                )
            }
        }
    }
}
