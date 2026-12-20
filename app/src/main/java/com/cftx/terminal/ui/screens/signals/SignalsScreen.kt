package com.cftx.terminal.ui.screens.signals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.domain.engine.IsolatedFuturesCalculation
import com.cftx.terminal.domain.engine.LiquidationSafety
import com.cftx.terminal.domain.engine.TradeDirection
import com.cftx.terminal.ui.theme.CftxColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val LEVERAGE_PRESETS = listOf(1, 5, 10, 20, 50)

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
        BalanceOverviewCard(balance = uiState.balance)

        // 2. Section Heading matching signals_sniper.jpg
        Text(
            text = "“Sniper” Single-Focus View",
            color = CftxColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        )

        // 3. Sniper Signal & Isolated Risk Card
        SniperSignalCard(
            signal = uiState.activeSignal,
            remainingSeconds = uiState.remainingSeconds,
            leverage = uiState.leverage,
            riskPercent = uiState.riskPercent,
            calculation = uiState.calculation,
            onLeverageChange = viewModel::onLeverageChanged,
            onCycleRiskPercent = viewModel::cycleRiskPercent,
            onReject = viewModel::rejectCurrentSignal,
            onConfirm = viewModel::confirmCurrentSignal
        )

        // Interactive status feedback banner when user clicks Confirm / Reject / One-Tap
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
}

@Composable
private fun BalanceOverviewCard(
    balance: AccountBalanceSummary
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CftxColors.Card)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        CftxColors.AccentPurple.copy(alpha = 0.40f),
                        CftxColors.Border
                    )
                ),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(16.dp)
    ) {
        Text(
            text = "TOTAL EQUITY (USDT)",
            color = CftxColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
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
    remainingSeconds: Int,
    leverage: Int,
    riskPercent: Double,
    calculation: IsolatedFuturesCalculation,
    onLeverageChange: (Int) -> Unit,
    onCycleRiskPercent: () -> Unit,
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
                Text(
                    text = signal.symbol,
                    color = CftxColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp
                )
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
                        text = signal.marginMode,
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Strategy + Live Expiration Countdown
        val timerColor = if (remainingSeconds <= 60) CftxColors.LiqOrange else CftxColors.TextSecondary
        Text(
            text = "${signal.strategyName}  •  Expires: ${formatCountdown(remainingSeconds)}",
            color = timerColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(12.dp))

        // 4 Numeric Blocks: ENTRY | STOP-LOSS | TAKE-PROFIT | RISK / REWARD
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            // ENTRY
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ENTRY",
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formatPrice(signal.entryPrice),
                    color = CftxColors.TextPrimary,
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

            // STOP-LOSS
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

            // TAKE-PROFIT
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

            // RISK / REWARD (Violet Bordered Box)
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

        Spacer(modifier = Modifier.height(14.dp))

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

        // Leverage Controls: Header + Presets (1X, 5X, 10X, 20X, 50X) + Live Slider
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

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                            .padding(horizontal = 8.dp, vertical = 4.dp),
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
            // RISK PER TRADE (tappable to cycle 0.5% / 1.0% / 1.5% / 2.0%)
            Column(
                modifier = Modifier
                    .weight(0.88f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCycleRiskPercent)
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
                Text(
                    text = "${"%.1f".format(Locale.US, riskPercent)}%",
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

            // EST. POSITION (quantity + nominal + required isolated margin)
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

            // LIQUIDATION PRICE + SAFE / UNSAFE Badge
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

        Spacer(modifier = Modifier.height(16.dp))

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
                    text = "REJECT",
                    color = CftxColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            }

            Button(
                onClick = onConfirm,
                enabled = calculation.canConfirm,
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
                Text(
                    text = "CONFIRM ${signal.direction.name} (${leverage}X)",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp,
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
                color = CftxColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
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

            // Base dark track
            drawRoundRect(
                color = CftxColors.InputSurface,
                topLeft = Offset(0f, topY),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight)
            )

            // Left Stop-Loss red gradient segment up to Entry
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

            // Right Take-Profit green gradient segment from Entry to right edge
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        CftxColors.LongGreen.copy(alpha = 0.22f),
                        CftxColors.LongGreen
                    ),
                    startX = entryX,
                    endX = size.width
                ),
                topLeft = Offset(entryX, topY),
                size = Size(size.width - entryX, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight)
            )

            // Crisp white Entry marker vertical bar
            drawLine(
                color = CftxColors.TextPrimary,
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
