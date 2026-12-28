package com.cftx.terminal.ui.screens.positions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.ui.components.LightweightChartWebView
import com.cftx.terminal.ui.theme.CftxColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

@Composable
fun PositionsScreen(
    viewModel: PositionsViewModel,
    onNavigateToSignals: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(viewModel) {
        viewModel.setScreenActive(true)
        onDispose {
            viewModel.setScreenActive(false)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Compact Equity / Available / Margin Summary + Funding Rate Tracker + Manual Sync Button
        DeskAccountAndFundingCard(
            uiState = uiState,
            onSyncNow = viewModel::forceSyncNow
        )

        // 2. TradingView Lightweight Charts 1h Live Candlestick Chart
        LiveCandlestickChartCard(
            uiState = uiState,
            onRefresh = viewModel::refreshChart
        )

        // 3. JOURNAL TAGS + Local Room Note Persistence
        JournalTagsCard(
            selectedTags = uiState.selectedJournalTags,
            note = uiState.journalNote,
            isSaved = uiState.journalSavedIndicator,
            onToggleTag = viewModel::toggleJournalTag,
            onNoteChange = viewModel::onJournalNoteChanged
        )

        // Status Feedback Banner
        if (uiState.statusBanner != null) {
            val accent = if (uiState.statusBannerIsError) CftxColors.ShortRed else CftxColors.LongGreen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = uiState.statusBanner!!,
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 4. Pending Limit (Maker) Entry Orders with 1-tap Cancel
        if (uiState.pendingLimitOrders.isNotEmpty()) {
            PendingLimitOrdersCard(
                orders = uiState.pendingLimitOrders,
                cancellingOrderId = uiState.cancellingOrderId,
                onCancelOrder = viewModel::cancelPendingLimitOrder
            )
        }

        // 5. Active Position Details & Actions OR Clean Empty Position Card
        val position = uiState.activePosition
        if (position != null) {
            ActivePositionControlCard(
                position = position,
                livePrice = uiState.livePrice,
                unrealizedPnlUsdt = uiState.unrealizedPnlUsdt,
                isMutating = uiState.isMutatingPosition,
                onMoveSlToBreakeven = viewModel::moveSlToBreakeven,
                onPartialCloseOrEdit = viewModel::openPartialEditDialog,
                onClosePosition100 = viewModel::requestClosePosition100
            )
        } else if (uiState.pendingLimitOrders.isEmpty()) {
            EmptyPositionCard(onNavigateToSignals = onNavigateToSignals)
        }

        Spacer(modifier = Modifier.height(6.dp))
    }

    // Partial Close (25% / 50% / 75%) & Edit SL/TP Modal Dialog
    val activePos = uiState.activePosition
    if (uiState.showPartialEditDialog && activePos != null) {
        PartialCloseAndEditDialog(
            position = activePos,
            onPartialClose = viewModel::executePartialClose,
            onSaveLevels = viewModel::updateSlAndTpLevels,
            onDismiss = viewModel::dismissPartialEditDialog
        )
    }

    // Confirmation Dialog for CLOSE POSITION (100%)
    if (uiState.showCloseConfirmDialog && activePos != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissCloseConfirmDialog,
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Confirm Close Position (100%)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                val exitPrice = uiState.livePrice ?: activePos.entryPrice
                Text(
                    text = "Close 100% of ${activePos.symbol} ${activePos.direction} ${activePos.leverage}x (${formatBaseQty(activePos.sizeBase)} ${activePos.baseAsset}) at market (~$${formatPrice(exitPrice)})? This trade and your journal tags will be archived to History.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmClosePosition100,
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.ShortRed),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "CLOSE 100%",
                        color = CftxColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCloseConfirmDialog) {
                    Text(
                        text = "CANCEL",
                        color = CftxColors.TextSecondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun DeskAccountAndFundingCard(
    uiState: PositionsUiState,
    onSyncNow: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            // Left: TOTAL EQUITY + Today % (NO Reset button)
            Column(modifier = Modifier.weight(1.35f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (uiState.tradingMode.isDemo && uiState.isDemoCapActive) "DEMO CAP" else "TOTAL EQUITY",
                        color = if (uiState.tradingMode.isDemo) CftxColors.LiqOrange else CftxColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp
                    )
                    if (uiState.tradingMode.isDemo && uiState.isDemoCapActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(CftxColors.LiqOrange.copy(alpha = 0.18f))
                                .border(1.dp, CftxColors.LiqOrange.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "Cap $${formatPrice(uiState.demoStartingBalanceUsdt)}",
                                color = CftxColors.LiqOrange,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "$${formatPrice(uiState.totalEquityUsdt)}",
                        color = CftxColors.TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "USDT",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                val todayPos = uiState.todayPnlPercent >= 0.0
                Text(
                    text = "${if (todayPos) "+" else ""}${"%.2f".format(Locale.US, uiState.todayPnlPercent)}% Today",
                    color = if (todayPos) CftxColors.LongGreen else CftxColors.ShortRed,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )

            // Middle: AVAILABLE
            Column(modifier = Modifier.weight(0.85f)) {
                Text(
                    text = "AVAILABLE",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "$${formatPrice(uiState.availableUsdt)}",
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Right: MARGIN + leverage/mode badge
            Column(modifier = Modifier.weight(0.92f)) {
                Text(
                    text = "MARGIN",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "$${formatPrice(uiState.marginUsdt)}",
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val pos = uiState.activePosition
                Text(
                    text = if (pos != null) "${pos.leverage}x ${pos.marginMode}" else "Isolated",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
        Spacer(modifier = Modifier.height(8.dp))

        // FUNDING RATE TRACKER with live 8h countdown + Bybit Sync button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FUNDING RATE TRACKER",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Funding: ",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    val ratePct = (uiState.fundingRate ?: 0.0) * 100.0
                    val rateColor = if (ratePct >= 0.0) CftxColors.LongGreen else CftxColors.ShortRed
                    val rateStr = if (uiState.fundingRate != null) {
                        "${if (ratePct >= 0.0) "+" else ""}${"%.4f".format(Locale.US, ratePct)}%"
                    } else {
                        "--"
                    }
                    Text(
                        text = rateStr,
                        color = rateColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "  (in ${uiState.fundingCountdown})",
                        color = CftxColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(CftxColors.AccentPurple.copy(alpha = 0.16f))
                    .border(1.dp, CftxColors.AccentPurple.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .clickable(enabled = !uiState.isSyncingPositions, onClick = onSyncNow)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (uiState.isSyncingPositions) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = CftxColors.AccentPurpleBright
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Sync Positions with Bybit",
                        tint = CftxColors.AccentPurpleBright,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = if (uiState.isSyncingPositions) "SYNCING" else "SYNC",
                    color = CftxColors.TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
private fun LiveCandlestickChartCard(
    uiState: PositionsUiState,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Background)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
    ) {
        // Chart top bar: BTCUSDT • 1h + live price + refresh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CftxColors.Card)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${uiState.chartSymbol} • 1h",
                    color = CftxColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                if (uiState.livePrice != null) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CftxColors.ChartCurrentPrice)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$${formatPrice(uiState.livePrice)}",
                            color = CftxColors.ChartBadgeDarkText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !uiState.isLoadingChart, onClick = onRefresh)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isLoadingChart) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.6.dp,
                        color = CftxColors.AccentPurple
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Reload Chart",
                        tint = CftxColors.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .background(CftxColors.Background)
        ) {
            LightweightChartWebView(
                candles = uiState.candles1h,
                latestCandle = uiState.liveUpdatedLastCandle,
                priceLines = uiState.chartPriceLines,
                modifier = Modifier.fillMaxSize()
            )

            if (uiState.chartError != null && uiState.candles1h.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CftxColors.Background.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.chartError,
                        color = CftxColors.ShortRed,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun JournalTagsCard(
    selectedTags: Set<String>,
    note: String,
    isSaved: Boolean,
    onToggleTag: (String) -> Unit,
    onNoteChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "JOURNAL TAGS",
                color = CftxColors.TextSecondary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            if (isSaved) {
                Text(
                    text = "Saved locally",
                    color = CftxColors.LongGreen,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PositionsCalculations.AVAILABLE_JOURNAL_TAGS.forEach { tag ->
                val selected = tag in selectedTags
                val (icon, tint) = when (tag) {
                    "Trend Pullback" -> Icons.Outlined.Star to CftxColors.LiqOrange
                    "High Momentum" -> Icons.Outlined.Bolt to CftxColors.LiqOrange
                    "Key Support" -> Icons.Outlined.Check to CftxColors.LongGreen
                    else -> Icons.Outlined.Info to CftxColors.BiometricCyan
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) CftxColors.AccentPurple.copy(alpha = 0.22f)
                            else CftxColors.InputSurface
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onToggleTag(tag) }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) CftxColors.AccentPurpleBright else tint,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = tag,
                        color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(CftxColors.InputSurface)
                .border(1.dp, CftxColors.BorderSubtle, RoundedCornerShape(8.dp))
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) {
            BasicTextField(
                value = note,
                onValueChange = onNoteChange,
                textStyle = TextStyle(
                    color = CftxColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(CftxColors.AccentPurple),
                singleLine = false,
                maxLines = 2,
                decorationBox = { inner ->
                    if (note.isEmpty()) {
                        Text(
                            text = "Add trade execution note (e.g. 1h EMA 50 pullback. Trailing SL after TP1.)",
                            color = CftxColors.TextMuted,
                            fontSize = 12.sp
                        )
                    }
                    inner()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ActivePositionControlCard(
    position: PositionEntity,
    livePrice: Double?,
    unrealizedPnlUsdt: Double,
    isMutating: Boolean,
    onMoveSlToBreakeven: () -> Unit,
    onPartialCloseOrEdit: () -> Unit,
    onClosePosition100: () -> Unit
) {
    val isLong = position.direction.equals("LONG", ignoreCase = true)
    val dirColor = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed
    val notional = position.sizeBase * (livePrice ?: position.entryPrice)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        // Position Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "POSITION: ",
                    color = CftxColors.TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${position.symbol} ",
                    color = CftxColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${position.direction} ${position.leverage}x",
                    color = dirColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            val pnlPositive = unrealizedPnlUsdt >= 0.0
            Text(
                text = "${if (pnlPositive) "+" else "-"}$${formatPrice(abs(unrealizedPnlUsdt))} USDT",
                color = if (pnlPositive) CftxColors.LongGreen else CftxColors.ShortRed,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // SIZE | MARGIN row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SIZE: ${formatBaseQty(position.sizeBase)} ${position.baseAsset} (~$${formatPrice(notional)})",
                color = CftxColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "MARGIN: $${formatPrice(position.marginUsdt)} USDT",
                color = CftxColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
        Spacer(modifier = Modifier.height(10.dp))

        // TP Plan Header + Auto TP Active Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "TAKE-PROFIT PLAN",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            if (position.autoMultiTpActive) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CftxColors.LongGreenSurface)
                        .border(1.dp, CftxColors.LongGreenBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "AUTO TP ACTIVE",
                        color = CftxColors.LongGreen,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(7.dp))

        // TP1 / TP2 / TP3 Plan (50% / 30% / 20%)
        TpPlanRow(
            label = "TP1: 50% at $${formatPrice(position.tp1Price)}",
            percentMove = PositionsCalculations.calculatePercentMove(position.entryPrice, position.tp1Price),
            suffix = "— Move SL to Breakeven",
            accentColor = CftxColors.ChartTp1Mint
        )
        Spacer(modifier = Modifier.height(5.dp))
        TpPlanRow(
            label = "TP2: 30% at $${formatPrice(position.tp2Price)}",
            percentMove = PositionsCalculations.calculatePercentMove(position.entryPrice, position.tp2Price),
            suffix = "",
            accentColor = CftxColors.ChartTp2Emerald
        )
        Spacer(modifier = Modifier.height(5.dp))
        TpPlanRow(
            label = "TP3: 20% at $${formatPrice(position.tp3Price)}",
            percentMove = PositionsCalculations.calculatePercentMove(position.entryPrice, position.tp3Price),
            suffix = if (position.trailingActive) "— Trailing active" else "— Trail after TP1",
            accentColor = CftxColors.ChartTp3Gold
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
        Spacer(modifier = Modifier.height(8.dp))

        // Risk & R:R line
        Text(
            text = "Risk: ${"%.1f".format(Locale.US, position.riskPercent)}% ($${formatPrice(position.riskAmountUsdt)})   |   R:R 1:${"%.1f".format(Locale.US, position.riskRewardRatio)}",
            color = CftxColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Row: SL -> BREAKEVEN  |  PARTIAL CLOSE / EDIT
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onMoveSlToBreakeven,
                enabled = !isMutating,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CftxColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = CftxColors.InputSurface)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bolt,
                    contentDescription = null,
                    tint = CftxColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "SL → BREAKEVEN",
                    color = CftxColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }

            Button(
                onClick = onPartialCloseOrEdit,
                enabled = !isMutating,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
            ) {
                Text(
                    text = "PARTIAL CLOSE / EDIT",
                    color = CftxColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Full-width Red CLOSE POSITION (100%) Button
        Button(
            onClick = onClosePosition100,
            enabled = !isMutating,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CftxColors.ShortRed)
        ) {
            Text(
                text = if (isMutating) "PROCESSING..." else "CLOSE POSITION (100%)",
                color = CftxColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun TpPlanRow(
    label: String,
    percentMove: Double,
    suffix: String,
    accentColor: Color = CftxColors.ChartTp2Emerald
) {
    val pctSign = if (percentMove >= 0.0) "+" else ""
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label ",
            color = CftxColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "($pctSign${"%.1f".format(Locale.US, percentMove)}%)",
            color = accentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        if (suffix.isNotEmpty()) {
            Text(
                text = " $suffix",
                color = CftxColors.TextSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PendingLimitOrdersCard(
    orders: List<PendingLimitOrderUi>,
    cancellingOrderId: String?,
    onCancelOrder: (symbol: String, orderId: String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.ChartEntryCyan.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "PENDING LIMIT ORDERS (${orders.size})",
                color = CftxColors.ChartEntryCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CftxColors.ChartEntryCyan.copy(alpha = 0.16f))
                    .border(1.dp, CftxColors.ChartEntryCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "MAKER POST-ONLY",
                    color = CftxColors.ChartEntryCyan,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp
                )
            }
        }

        orders.forEachIndexed { index, order ->
            if (index > 0) {
                HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            }
            val isLong = order.direction.equals("LONG", ignoreCase = true)
            val dirColor = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed
            val isCancelling = cancellingOrderId == order.orderId

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CftxColors.InputSurface)
                    .border(1.dp, CftxColors.Border, RoundedCornerShape(10.dp))
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            text = order.symbol,
                            color = CftxColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = buildString {
                                append(order.direction)
                                order.leverage?.let { append(" ${it}x") }
                            },
                            color = dirColor,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    OutlinedButton(
                        onClick = { onCancelOrder(order.symbol, order.orderId) },
                        enabled = !isCancelling,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CftxColors.ShortRed.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CftxColors.ShortRedSurface
                        )
                    ) {
                        if (isCancelling) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = CftxColors.ShortRed
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = if (isCancelling) "CANCELLING…" else "CANCEL ORDER",
                            color = CftxColors.ShortRed,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "LIMIT: $${formatPrice(order.limitPrice)}",
                        color = CftxColors.ChartEntryCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "QTY: ${formatBaseQty(order.qtyBase)} ${order.baseAsset}",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (order.stopLossPrice > 0.0) {
                        Text(
                            text = "SL: $${formatPrice(order.stopLossPrice)}",
                            color = CftxColors.ShortRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (order.hasDeferredMultiTp && order.tp1Price > 0.0) {
                        Text(
                            text = "Auto Multi-TP laukia užsipildymo",
                            color = CftxColors.ChartTp1Mint,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPositionCard(
    onNavigateToSignals: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.Layers,
            contentDescription = null,
            tint = CftxColors.AccentPurpleBright,
            modifier = Modifier.size(30.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "No Open Bybit Mainnet Positions",
            color = CftxColors.TextPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Live BTCUSDT 1h market structure and funding telemetry are active above. Confirm a verified Trend + Pullback setup in Signals to manage TP1/TP2/TP3 and Stop-Loss levels here.",
            color = CftxColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onNavigateToSignals,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
        ) {
            Text(
                text = "OPEN SIGNALS SCANNER",
                color = CftxColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = CftxColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun PartialCloseAndEditDialog(
    position: PositionEntity,
    onPartialClose: (Int) -> Unit,
    onSaveLevels: (sl: Double, tp1: Double, tp2: Double, tp3: Double) -> Unit,
    onDismiss: () -> Unit
) {
    var slText by remember { mutableStateOf(String.format(Locale.US, "%.2f", position.stopLossPrice)) }
    var tp1Text by remember { mutableStateOf(String.format(Locale.US, "%.2f", position.tp1Price)) }
    var tp2Text by remember { mutableStateOf(String.format(Locale.US, "%.2f", position.tp2Price)) }
    var tp3Text by remember { mutableStateOf(String.format(Locale.US, "%.2f", position.tp3Price)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CftxColors.Card)
                .border(1.dp, CftxColors.Border, RoundedCornerShape(16.dp))
                .padding(18.dp)
        ) {
            Text(
                text = "PARTIAL CLOSE / EDIT LEVELS",
                color = CftxColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${position.symbol} ${position.direction} ${position.leverage}x • Entry $${formatPrice(position.entryPrice)}",
                color = CftxColors.TextSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "QUICK PARTIAL CLOSE (MARKET)",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(25, 50, 75).forEach { pct ->
                    OutlinedButton(
                        onClick = { onPartialClose(pct) },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CftxColors.AccentPurple),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CftxColors.AccentPurple.copy(alpha = 0.14f)
                        )
                    ) {
                        Text(
                            text = "$pct%",
                            color = CftxColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "MODIFY STOP-LOSS & TAKE-PROFIT",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PriceEditField(
                    label = "STOP-LOSS",
                    value = slText,
                    onValueChange = { slText = it; errorMsg = null },
                    accent = CftxColors.ShortRed,
                    modifier = Modifier.weight(1f)
                )
                PriceEditField(
                    label = "TP1 (50%)",
                    value = tp1Text,
                    onValueChange = { tp1Text = it; errorMsg = null },
                    accent = CftxColors.LongGreen,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PriceEditField(
                    label = "TP2 (30%)",
                    value = tp2Text,
                    onValueChange = { tp2Text = it; errorMsg = null },
                    accent = CftxColors.LongGreen,
                    modifier = Modifier.weight(1f)
                )
                PriceEditField(
                    label = "TP3 (20%)",
                    value = tp3Text,
                    onValueChange = { tp3Text = it; errorMsg = null },
                    accent = CftxColors.AccentPurpleBright,
                    modifier = Modifier.weight(1f)
                )
            }

            if (errorMsg != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMsg!!,
                    color = CftxColors.ShortRed,
                    fontSize = 11.5.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CftxColors.Border)
                ) {
                    Text(
                        text = "CANCEL",
                        color = CftxColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Button(
                    onClick = {
                        val sl = slText.toDoubleOrNull()
                        val tp1 = tp1Text.toDoubleOrNull()
                        val tp2 = tp2Text.toDoubleOrNull()
                        val tp3 = tp3Text.toDoubleOrNull()
                        if (sl == null || tp1 == null || tp2 == null || tp3 == null) {
                            errorMsg = "Enter valid numeric prices for SL and TP levels."
                        } else {
                            onSaveLevels(sl, tp1, tp2, tp3)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
                ) {
                    Text(
                        text = "SAVE LEVELS",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun PriceEditField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 10.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accent,
            unfocusedBorderColor = CftxColors.Border,
            focusedContainerColor = CftxColors.InputSurface,
            unfocusedContainerColor = CftxColors.InputSurface,
            focusedTextColor = CftxColors.TextPrimary,
            unfocusedTextColor = CftxColors.TextPrimary,
            focusedLabelColor = accent,
            unfocusedLabelColor = CftxColors.TextSecondary,
            cursorColor = accent
        ),
        modifier = modifier
    )
}

private fun formatPrice(value: Double): String {
    val symbols = DecimalFormatSymbols(Locale.US)
    val pattern = if (value >= 100.0 || value == 0.0) "#,##0.00" else "#,##0.000"
    return DecimalFormat(pattern, symbols).format(value)
}

private fun formatBaseQty(value: Double): String {
    return when {
        value <= 0.0 -> "0.000"
        value < 1.0 -> String.format(Locale.US, "%.4f", value)
        value < 100.0 -> String.format(Locale.US, "%.3f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
}
