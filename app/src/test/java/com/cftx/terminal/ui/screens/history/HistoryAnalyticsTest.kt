package com.cftx.terminal.ui.screens.history

import com.cftx.terminal.data.local.BackupCodec
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.TradeJournalEntity
import com.cftx.terminal.domain.engine.EntryOrderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryAnalyticsTest {

    @Test
    fun computeSummary_mixedWinsAndLosses_exactWinRateProfitFactorAndTotalPnl() {
        val trades = listOf(
            closedTrade(id = "t1", symbol = "BTCUSDT", direction = "LONG", pnl = 400.0, closedAt = 1_000L),
            closedTrade(id = "t2", symbol = "ETHUSDT", direction = "SHORT", pnl = -150.0, closedAt = 2_000L),
            closedTrade(id = "t3", symbol = "SOLUSDT", direction = "LONG", pnl = 200.0, closedAt = 3_000L),
            closedTrade(id = "t4", symbol = "BTCUSDT", direction = "SHORT", pnl = -50.0, closedAt = 4_000L)
        )

        val summary = HistoryAnalytics.computeSummary(trades, startingEquityUsdt = 10_000.0)

        // Total PnL = 400 - 150 + 200 - 50 = +400.0 USDT (+4.0%)
        assertEquals(400.0, summary.totalRealizedPnlUsdt, 0.001)
        assertEquals(4.0, summary.totalRealizedPnlPercent, 0.001)
        assertEquals(4, summary.totalTrades)
        assertEquals(2, summary.winCount)
        assertEquals(2, summary.lossCount)
        // Win Rate = 2/4 = 50.0%
        assertEquals(50.0, summary.winRatePercent, 0.001)
        // Gross Profit = 600, Gross Loss = 200 -> Profit Factor = 3.0
        assertEquals(3.0, summary.profitFactor, 0.001)
        // Equity curve: 10000 -> 10400 -> 10250 -> 10450 -> 10400
        assertEquals(5, summary.equityCurve.size)
        assertEquals(10_400.0, summary.equityCurve.last(), 0.001)
        assertTrue("Expected positive drawdown from peak 10400 -> 10250", summary.maxDrawdownPercent > 1.4)
    }

    @Test
    fun computeSummary_allWinningTrades_profitFactorIsInfinite() {
        val trades = listOf(
            closedTrade(id = "w1", symbol = "BTCUSDT", direction = "LONG", pnl = 320.0, closedAt = 1_000L),
            closedTrade(id = "w2", symbol = "ETHUSDT", direction = "LONG", pnl = 180.0, closedAt = 2_000L)
        )

        val summary = HistoryAnalytics.computeSummary(trades, startingEquityUsdt = 10_000.0)

        assertEquals(500.0, summary.totalRealizedPnlUsdt, 0.001)
        assertEquals(100.0, summary.winRatePercent, 0.001)
        assertTrue(summary.profitFactor.isInfinite())
    }

    @Test
    fun computeSummary_emptyTrades_returnsZeroDefaults() {
        val summary = HistoryAnalytics.computeSummary(emptyList(), startingEquityUsdt = 10_000.0)
        assertEquals(0, summary.totalTrades)
        assertEquals(0.0, summary.totalRealizedPnlUsdt, 0.001)
        assertEquals(0.0, summary.winRatePercent, 0.001)
        assertEquals(0.0, summary.profitFactor, 0.001)
    }

    @Test
    fun filterTrades_filtersByOutcomeDirectionAndSymbolQuery() {
        val trades = listOf(
            closedTrade(id = "1", symbol = "BTCUSDT", direction = "LONG", pnl = 120.0, closedAt = 10_000L),
            closedTrade(id = "2", symbol = "ETHUSDT", direction = "SHORT", pnl = -45.0, closedAt = 20_000L),
            closedTrade(id = "3", symbol = "SOLUSDT", direction = "SHORT", pnl = 90.0, closedAt = 30_000L)
        )

        assertEquals(2, HistoryAnalytics.filterTrades(trades, HistoryFilter.WINS, "", HistoryPeriod.ALL).size)
        assertEquals(1, HistoryAnalytics.filterTrades(trades, HistoryFilter.LOSSES, "", HistoryPeriod.ALL).size)
        assertEquals(1, HistoryAnalytics.filterTrades(trades, HistoryFilter.LONG, "", HistoryPeriod.ALL).size)
        assertEquals(2, HistoryAnalytics.filterTrades(trades, HistoryFilter.SHORT, "", HistoryPeriod.ALL).size)
        assertEquals(1, HistoryAnalytics.filterTrades(trades, HistoryFilter.ALL, "eth", HistoryPeriod.ALL).size)
    }

    @Test
    fun backupCodec_csvAndJsonRoundTrip_excludesApiSecrets() {
        val trade = closedTrade(
            id = "bk1",
            symbol = "BTCUSDT",
            direction = "LONG",
            pnl = 412.80,
            closedAt = 1_700_050_000_000L
        ).copy(
            closeReason = "Target Met (TP2)",
            journalTagsCsv = "Trend Pullback|High Momentum",
            journalNote = "Clean 1h EMA50 bounce"
        )
        val journal = TradeJournalEntity(
            positionKey = "bk1",
            symbol = "BTCUSDT",
            selectedTagsCsv = "Trend Pullback",
            note = "Clean 1h EMA50 bounce",
            updatedAtMs = 1_700_050_000_000L
        )
        val riskSettings = RiskSettings(
            defaultRiskPercent = 1.5,
            maxLeverage = 15,
            blockUnsafeLiquidation = true
        )

        val csv = BackupCodec.encodeHistoryCsv(listOf(trade))
        assertTrue(csv.contains("BTCUSDT"))
        assertTrue(csv.contains("412.80"))
        assertTrue(csv.contains("Trend Pullback"))

        val json = BackupCodec.encodeJsonBackup(listOf(trade), listOf(journal), riskSettings)
        assertFalse(json.contains("apiKey", ignoreCase = true))
        assertFalse(json.contains("apiSecret", ignoreCase = true))

        val decoded = BackupCodec.decodeJsonBackup(json).getOrThrow()
        assertEquals(1.5, decoded.riskSettings.defaultRiskPercent, 0.001)
        assertEquals(15, decoded.riskSettings.maxLeverage)
        assertTrue(decoded.riskSettings.blockUnsafeLiquidation)
        assertEquals(1, decoded.positions.size)
        assertEquals("bk1", decoded.positions.first().id)
        assertEquals(1, decoded.journals.size)

        // Legacy backup JSON without entryOrderType field decodes cleanly with LIMIT_MAKER default
        val legacyJson = """
            {
              "app": "Crypto Futures Terminal X",
              "schemaVersion": 1,
              "exportedAtMs": 1700000000000,
              "riskSettings": {
                "defaultRiskPercent": 1.0,
                "defaultLeverage": 5,
                "maxLeverage": 20,
                "marginMode": "Isolated",
                "blockUnsafeLiquidation": true,
                "strategyMode": "STRICT"
              },
              "positions": [],
              "journals": []
            }
        """.trimIndent()
        val legacyDecoded = BackupCodec.decodeJsonBackup(legacyJson).getOrThrow()
        assertEquals(EntryOrderType.LIMIT_MAKER, legacyDecoded.riskSettings.entryOrderType)
    }

    private fun closedTrade(
        id: String,
        symbol: String,
        direction: String,
        pnl: Double,
        closedAt: Long
    ): PositionEntity {
        return PositionEntity(
            id = id,
            symbol = symbol,
            baseAsset = symbol.removeSuffix("USDT"),
            direction = direction,
            leverage = 10,
            entryPrice = 90_000.0,
            sizeBase = 0.1,
            marginUsdt = 900.0,
            stopLossPrice = 88_500.0,
            tp1Price = 92_000.0,
            tp2Price = 94_000.0,
            tp3Price = 96_000.0,
            liquidationPrice = 81_500.0,
            riskPercent = 1.0,
            riskAmountUsdt = 100.0,
            riskRewardRatio = 2.5,
            isOpen = false,
            openedAtMs = closedAt - 3_600_000L,
            closedAtMs = closedAt,
            exitPrice = 91_000.0,
            realizedPnlUsdt = pnl,
            realizedPnlPercent = (pnl / 900.0) * 100.0,
            feeUsdt = 1.12,
            closeReason = "TP2"
        )
    }
}
