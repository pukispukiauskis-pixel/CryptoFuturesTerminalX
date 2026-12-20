package com.cftx.terminal.ui.screens.history

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.ui.theme.CftxColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val csv = viewModel.buildCsvPayload()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open output stream.")
        }.onSuccess {
            viewModel.onCsvExportResult(
                success = true,
                message = "Exported ${uiState.allClosedTrades.size} closed trades to CSV."
            )
        }.onFailure { err ->
            viewModel.onCsvExportResult(
                success = false,
                message = "CSV export failed: ${err.message}"
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header: PERFORMANCE & ANALYTICS + Period Chips (7D, 30D, 90D, ALL)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "PERFORMANCE & ANALYTICS",
                color = CftxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                HistoryPeriod.entries.forEach { period ->
                    val selected = period == uiState.selectedPeriod
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                if (selected) CftxColors.AccentPurple.copy(alpha = 0.22f)
                                else CftxColors.Card
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { viewModel.selectPeriod(period) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = period.label,
                            color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 2. Performance Summary Card (TOTAL REALIZED PNL, WIN RATE, PROFIT FACTOR, TOTAL TRADES)
        PerformanceSummaryCard(summary = uiState.summary)

        // 3. Equity Curve Visualization Card (matching history.jpg)
        EquityCurveCard(summary = uiState.summary)

        // 4. Filter Strip (ALL, WINS, LOSSES, LONG, SHORT) + Pair Search + EXPORT CSV
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "CLOSED TRADES",
                color = CftxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp
            )

            OutlinedButton(
                onClick = {
                    val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                    csvExportLauncher.launch("cftx_trade_history_$dateStamp.csv")
                },
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, CftxColors.AccentPurple.copy(alpha = 0.7f)),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    tint = CftxColors.AccentPurpleBright,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "EXPORT CSV",
                    color = CftxColors.TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        if (uiState.exportFeedback != null) {
            val accent = if (uiState.exportIsError) CftxColors.ShortRed else CftxColors.LongGreen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = uiState.exportFeedback!!,
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Filter Chips Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            HistoryFilter.entries.forEach { filter ->
                val selected = filter == uiState.selectedFilter
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) CftxColors.AccentPurple.copy(alpha = 0.24f)
                            else CftxColors.Card
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { viewModel.selectFilter(filter) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = filter.label,
                        color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Pair Search Field
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CftxColors.Card)
                .border(1.dp, CftxColors.Border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = CftxColors.TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = uiState.symbolQuery,
                    onValueChange = viewModel::onSymbolQueryChanged,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = CftxColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(CftxColors.AccentPurple),
                    decorationBox = { inner ->
                        if (uiState.symbolQuery.isEmpty()) {
                            Text(
                                text = "Search by pair (e.g. BTCUSDT, ETHUSDT, SOLUSDT)…",
                                color = CftxColors.TextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                        inner()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (uiState.symbolQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Clear Search",
                    tint = CftxColors.TextSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { viewModel.onSymbolQueryChanged("") }
                )
            }
        }

        // 5. Closed Trades List or Clean Empty State
        if (uiState.filteredTrades.isEmpty()) {
            EmptyHistoryCard(hasUnfilteredTrades = uiState.allClosedTrades.isNotEmpty())
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                uiState.filteredTrades.forEach { trade ->
                    ClosedTradeCard(
                        trade = trade,
                        isExpanded = uiState.expandedTradeId == trade.id,
                        onToggleExpand = { viewModel.toggleTradeExpanded(trade.id) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun PerformanceSummaryCard(summary: HistoryPerformanceSummary) {
    val isPositive = summary.totalRealizedPnlUsdt >= 0.0
    val accentColor = if (isPositive) CftxColors.LongGreen else CftxColors.ShortRed

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.14f),
                        CftxColors.Card
                    )
                )
            )
            .border(1.2.dp, accentColor.copy(alpha = 0.50f), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Text(
            text = "TOTAL REALIZED PNL",
            color = CftxColors.TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val sign = if (isPositive) "+" else "-"
            Text(
                text = "$sign$${formatPrice(abs(summary.totalRealizedPnlUsdt))} USDT",
                color = accentColor,
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isPositive) Icons.AutoMirrored.Outlined.TrendingUp else Icons.AutoMirrored.Outlined.TrendingDown,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$sign${"%.2f".format(Locale.US, abs(summary.totalRealizedPnlPercent))}%",
                    color = accentColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = CftxColors.Border)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SummaryMetricColumn(
                label = "WIN RATE",
                value = "${"%.1f".format(Locale.US, summary.winRatePercent)}%",
                valueColor = CftxColors.TextPrimary,
                modifier = Modifier.weight(0.95f)
            )
            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )
            val pfDisplay = when {
                summary.profitFactor.isInfinite() -> "∞"
                summary.profitFactor <= 0.0 -> "0.00"
                else -> String.format(Locale.US, "%.2f", summary.profitFactor)
            }
            SummaryMetricColumn(
                label = "PROFIT FACTOR",
                value = pfDisplay,
                valueColor = CftxColors.TextPrimary,
                modifier = Modifier.weight(1.05f)
            )
            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )
            SummaryMetricColumn(
                label = "TOTAL TRADES",
                value = "${summary.totalTrades} (${summary.winCount}W/${summary.lossCount}L)",
                valueColor = CftxColors.TextPrimary,
                modifier = Modifier.weight(1.25f)
            )
            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 6.dp),
                thickness = 1.dp,
                color = CftxColors.Border
            )
            SummaryMetricColumn(
                label = "MAX DD",
                value = "-${"%.1f".format(Locale.US, summary.maxDrawdownPercent)}%",
                valueColor = if (summary.maxDrawdownPercent > 0.0) CftxColors.ShortRed else CftxColors.TextSecondary,
                modifier = Modifier.weight(0.85f)
            )
        }
    }
}

@Composable
private fun SummaryMetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            color = CftxColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EquityCurveCard(summary: HistoryPerformanceSummary) {
    val points = summary.equityCurve
    val startVal = points.firstOrNull() ?: 10_482.50
    val currentVal = points.lastOrNull() ?: startVal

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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "EQUITY CURVE",
                color = CftxColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "Avg Risk: ${"%.2f".format(Locale.US, summary.avgRiskPercent)}%",
                color = CftxColors.TextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            val gridColor = CftxColors.BorderSubtle
            for (i in 0..3) {
                val y = size.height * (i / 3f)
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }

            if (points.size >= 2) {
                val minY = points.min()
                val maxY = points.max()
                val range = (maxY - minY).takeIf { it > 0.0 } ?: 1.0
                val padTop = 10.dp.toPx()
                val padBottom = 10.dp.toPx()
                val usableH = size.height - padTop - padBottom

                val coords = points.mapIndexed { idx, v ->
                    val x = (idx.toFloat() / (points.size - 1).toFloat()) * size.width
                    val norm = ((v - minY) / range).toFloat()
                    val y = padTop + (1f - norm) * usableH
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(coords.last().x, size.height)
                    lineTo(coords.first().x, size.height)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            CftxColors.AccentPurple.copy(alpha = 0.28f),
                            CftxColors.LongGreen.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )

                drawPath(
                    path = linePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(CftxColors.AccentPurple, CftxColors.LongGreen)
                    ),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )

                drawCircle(
                    color = CftxColors.AccentPurple,
                    radius = 4.dp.toPx(),
                    center = coords.first()
                )
                drawCircle(
                    color = if (currentVal >= startVal) CftxColors.LongGreen else CftxColors.ShortRed,
                    radius = 4.5.dp.toPx(),
                    center = coords.last()
                )
            } else {
                val midY = size.height / 2f
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(CftxColors.AccentPurple, CftxColors.LongGreen)
                    ),
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CftxColors.AccentPurple)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Start: $${formatPrice(startVal)}",
                    color = CftxColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
            Text(
                text = "Current: $${formatPrice(currentVal)} USDT",
                color = CftxColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ClosedTradeCard(
    trade: PositionEntity,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val isLong = trade.direction.equals("LONG", ignoreCase = true)
    val pnl = trade.realizedPnlUsdt ?: 0.0
    val pnlPct = trade.realizedPnlPercent ?: 0.0
    val pnlPositive = pnl >= 0.0
    val pnlColor = if (pnlPositive) CftxColors.LongGreen else CftxColors.ShortRed
    val reasonBadge = HistoryAnalytics.normalizeCloseReasonBadge(trade.closeReason)
    val tags = trade.journalTagsCsv
        .split("|")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(
                width = 1.dp,
                color = if (isExpanded) CftxColors.AccentPurple.copy(alpha = 0.7f) else CftxColors.Border,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onToggleExpand)
            .padding(14.dp)
    ) {
        // Row 1: Symbol + Direction/Leverage + Close Reason + Net PnL
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = trade.symbol,
                    color = CftxColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isLong) CftxColors.LongGreenSurface else CftxColors.ShortRedSurface)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${trade.direction} ${trade.leverage}x",
                        color = if (isLong) CftxColors.LongGreen else CftxColors.ShortRed,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(CftxColors.InputSurface)
                        .border(1.dp, CftxColors.Border, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = reasonBadge,
                        color = CftxColors.TextSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                val sign = if (pnlPositive) "+" else "-"
                Text(
                    text = "$sign$${formatPrice(abs(pnl))} ($sign${"%.1f".format(Locale.US, abs(pnlPct))}%)",
                    color = pnlColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = CftxColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: Entry -> Exit | Duration | Fee
        val exitStr = trade.exitPrice?.let { "$${formatPrice(it)}" } ?: "--"
        val duration = HistoryAnalytics.formatDuration(trade.openedAtMs, trade.closedAtMs)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Entry: $${formatPrice(trade.entryPrice)} → Exit: $exitStr • $duration",
                color = CftxColors.TextSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Fee: -$${formatPrice(trade.feeUsdt)}",
                color = CftxColors.TextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatTimestamp(trade.closedAtMs ?: trade.openedAtMs),
            color = CftxColors.TextMuted,
            fontSize = 10.5.sp
        )

        // Journal Tags Chips
        if (tags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CftxColors.InputSurface)
                            .border(1.dp, CftxColors.BorderSubtle, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = tag,
                            color = CftxColors.AccentPurpleBright,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Expandable full trade breakdown + journal note
        AnimatedVisibility(visible = isExpanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Size: ${"%.4f".format(Locale.US, trade.sizeBase)} ${trade.baseAsset}",
                        color = CftxColors.TextPrimary,
                        fontSize = 11.5.sp
                    )
                    Text(
                        text = "Margin: $${formatPrice(trade.marginUsdt)} (${trade.marginMode})",
                        color = CftxColors.TextPrimary,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "SL: $${formatPrice(trade.stopLossPrice)}",
                        color = CftxColors.ShortRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "TP1: $${formatPrice(trade.tp1Price)}",
                        color = CftxColors.LongGreen,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "TP2: $${formatPrice(trade.tp2Price)}",
                        color = CftxColors.LongGreen,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "TP3: $${formatPrice(trade.tp3Price)}",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Risk: ${"%.1f".format(Locale.US, trade.riskPercent)}% ($${formatPrice(trade.riskAmountUsdt)})  •  R:R 1:${"%.1f".format(Locale.US, trade.riskRewardRatio)}  •  Reason: ${trade.closeReason ?: "Manual"}",
                    color = CftxColors.TextSecondary,
                    fontSize = 11.sp
                )

                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CftxColors.InputSurface)
                        .border(1.dp, CftxColors.BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = if (trade.journalNote.isNotBlank()) {
                            "Journal Note: ${trade.journalNote}"
                        } else {
                            "Journal Note: No execution note recorded for this trade."
                        },
                        color = if (trade.journalNote.isNotBlank()) CftxColors.TextPrimary else CftxColors.TextMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHistoryCard(hasUnfilteredTrades: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(14.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.History,
            contentDescription = null,
            tint = CftxColors.AccentPurpleBright,
            modifier = Modifier.size(32.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (hasUnfilteredTrades) "No Matching Trades" else "No Closed Trades Yet",
            color = CftxColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (hasUnfilteredTrades) {
                "Try clearing your pair search or switching the filter/period above."
            } else {
                "Closed Bybit Mainnet positions will automatically appear here with live Win Rate, Profit Factor, Equity Curve, Journal Tags, and CSV export."
            },
            color = CftxColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

private fun formatPrice(value: Double): String {
    val symbols = DecimalFormatSymbols(Locale.US)
    val pattern = if (value >= 100.0 || value == 0.0) "#,##0.00" else "#,##0.000"
    return DecimalFormat(pattern, symbols).format(value)
}

private fun formatTimestamp(epochMs: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))
}
