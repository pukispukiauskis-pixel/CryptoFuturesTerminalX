package com.cftx.terminal.ui.screens.history

import com.cftx.terminal.data.local.PositionEntity
import kotlin.math.abs
import kotlin.math.max

enum class HistoryFilter(val label: String) {
    ALL("ALL"),
    WINS("WINS"),
    LOSSES("LOSSES"),
    LONG("LONG"),
    SHORT("SHORT")
}

enum class HistoryPeriod(val label: String, val days: Int?) {
    D7("7D", 7),
    D30("30D", 30),
    D90("90D", 90),
    ALL("ALL", null)
}

data class LeverageSlice(
    val leverage: Int,
    val count: Int,
    val percentage: Double
)

data class HistoryPerformanceSummary(
    val totalRealizedPnlUsdt: Double,
    val totalRealizedPnlPercent: Double,
    val totalTrades: Int,
    val winCount: Int,
    val lossCount: Int,
    val winRatePercent: Double,
    val profitFactor: Double,
    val maxDrawdownPercent: Double,
    val avgRiskPercent: Double,
    val equityCurve: List<Double>,
    val leverageDistribution: List<LeverageSlice>
)

/**
 * Pure analytics engine for closed futures trades stored in Room DB.
 */
object HistoryAnalytics {

    fun computeSummary(
        closedTrades: List<PositionEntity>,
        startingEquityUsdt: Double = 10_482.50
    ): HistoryPerformanceSummary {
        if (closedTrades.isEmpty()) {
            return HistoryPerformanceSummary(
                totalRealizedPnlUsdt = 0.0,
                totalRealizedPnlPercent = 0.0,
                totalTrades = 0,
                winCount = 0,
                lossCount = 0,
                winRatePercent = 0.0,
                profitFactor = 0.0,
                maxDrawdownPercent = 0.0,
                avgRiskPercent = 0.0,
                equityCurve = listOf(startingEquityUsdt),
                leverageDistribution = emptyList()
            )
        }

        val chronological = closedTrades.sortedBy { it.closedAtMs ?: it.openedAtMs }

        var totalPnl = 0.0
        var grossProfit = 0.0
        var grossLoss = 0.0
        var wins = 0
        var losses = 0
        var riskSum = 0.0

        val curve = ArrayList<Double>(chronological.size + 1)
        var equity = startingEquityUsdt
        var peakEquity = startingEquityUsdt
        var maxDrawdownPct = 0.0
        curve.add(equity)

        for (trade in chronological) {
            val pnl = trade.realizedPnlUsdt ?: 0.0
            totalPnl += pnl
            riskSum += trade.riskPercent

            when {
                pnl > 0.0 -> {
                    wins++
                    grossProfit += pnl
                }
                pnl < 0.0 -> {
                    losses++
                    grossLoss += abs(pnl)
                }
            }

            equity += pnl
            curve.add(equity)
            if (equity > peakEquity) {
                peakEquity = equity
            } else if (peakEquity > 0.0) {
                val dd = ((peakEquity - equity) / peakEquity) * 100.0
                maxDrawdownPct = max(maxDrawdownPct, dd)
            }
        }

        val totalTrades = closedTrades.size
        val winRate = (wins.toDouble() / totalTrades.toDouble()) * 100.0
        val profitFactor = when {
            grossLoss > 0.0 -> grossProfit / grossLoss
            grossProfit > 0.0 -> Double.POSITIVE_INFINITY
            else -> 0.0
        }
        val totalPnlPct = if (startingEquityUsdt > 0.0) {
            (totalPnl / startingEquityUsdt) * 100.0
        } else {
            0.0
        }
        val avgRisk = riskSum / totalTrades.toDouble()

        val leverageGroups = closedTrades
            .groupBy { it.leverage }
            .entries
            .map { (lev, list) ->
                LeverageSlice(
                    leverage = lev,
                    count = list.size,
                    percentage = (list.size.toDouble() / totalTrades.toDouble()) * 100.0
                )
            }
            .sortedByDescending { it.count }

        return HistoryPerformanceSummary(
            totalRealizedPnlUsdt = totalPnl,
            totalRealizedPnlPercent = totalPnlPct,
            totalTrades = totalTrades,
            winCount = wins,
            lossCount = losses,
            winRatePercent = winRate,
            profitFactor = profitFactor,
            maxDrawdownPercent = maxDrawdownPct,
            avgRiskPercent = avgRisk,
            equityCurve = curve,
            leverageDistribution = leverageGroups
        )
    }

    fun filterTrades(
        trades: List<PositionEntity>,
        filter: HistoryFilter,
        symbolQuery: String,
        period: HistoryPeriod,
        nowMs: Long = System.currentTimeMillis()
    ): List<PositionEntity> {
        val cutoffMs = period.days?.let { days ->
            nowMs - days.toLong() * 24L * 60L * 60L * 1_000L
        }
        val normalizedQuery = symbolQuery.trim().uppercase()

        return trades.filter { trade ->
            val timestamp = trade.closedAtMs ?: trade.openedAtMs
            val matchesPeriod = cutoffMs == null || timestamp >= cutoffMs
            val matchesSymbol = normalizedQuery.isEmpty() ||
                trade.symbol.uppercase().contains(normalizedQuery)
            val pnl = trade.realizedPnlUsdt ?: 0.0
            val matchesFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.WINS -> pnl > 0.0
                HistoryFilter.LOSSES -> pnl < 0.0
                HistoryFilter.LONG -> trade.direction.equals("LONG", ignoreCase = true)
                HistoryFilter.SHORT -> trade.direction.equals("SHORT", ignoreCase = true)
            }
            matchesPeriod && matchesSymbol && matchesFilter
        }
    }

    fun normalizeCloseReasonBadge(rawReason: String?): String {
        val text = rawReason?.trim().orEmpty()
        if (text.isEmpty()) return "MANUAL"
        val upper = text.uppercase()
        return when {
            upper.contains("TP3") -> "TP3"
            upper.contains("TP2") -> "TP2"
            upper.contains("TP1") -> "TP1"
            upper.contains("BREAKEVEN") || upper.contains("(BE)") -> "BREAKEVEN"
            upper.contains("SL") || upper.contains("STOP") -> "SL"
            else -> "MANUAL"
        }
    }

    fun formatDuration(openedAtMs: Long, closedAtMs: Long?): String {
        if (closedAtMs == null || closedAtMs <= openedAtMs) return "<1m"
        val totalMinutes = (closedAtMs - openedAtMs) / 60_000L
        if (totalMinutes < 1L) return "<1m"
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
    }
}
