package com.cftx.terminal.data.local

import com.cftx.terminal.domain.engine.StrategySignal
import com.cftx.terminal.domain.engine.TradeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalInboxTest {

    private fun sampleStrategySignal(
        symbol: String,
        direction: TradeDirection,
        entry: Double,
        sl: Double,
        tp2: Double,
        generatedAtMs: Long
    ): StrategySignal {
        return StrategySignal(
            symbol = symbol,
            baseAsset = symbol.removeSuffix("USDT"),
            direction = direction,
            strategyName = "Trend + Pullback (1h)",
            entryPrice = entry,
            stopLossPrice = sl,
            tp1Price = (entry + tp2) / 2.0,
            tp2Price = tp2,
            tp3Price = tp2 * 1.02,
            atr14 = 15.0,
            rsi14 = 46.0,
            adx4h = 26.5,
            ema50_1h = entry * 0.998,
            ema200_4h = entry * 0.97,
            primaryRiskReward = 2.5,
            generatedAtMs = generatedAtMs
        )
    }

    @Test
    fun notificationIdForSymbol_isUniquePerCoinAndPositive() {
        val ethId = SignalInboxLogic.notificationIdForSymbol("ETHUSDT")
        val solId = SignalInboxLogic.notificationIdForSymbol("SOLUSDT")
        val xrpId = SignalInboxLogic.notificationIdForSymbol("XRPUSDT")

        assertTrue(ethId > 0)
        assertTrue(solId > 0)
        assertTrue(xrpId > 0)
        assertNotEquals(ethId, solId)
        assertNotEquals(solId, xrpId)
        assertNotEquals(ethId, xrpId)
        assertEquals(ethId, SignalInboxLogic.notificationIdForSymbol(" ethusdt "))
    }

    @Test
    fun multiSignalActiveBar_preservesSimultaneousCoinsAndAllowsSwitching() {
        val baseTime = 1_700_000_000_000L
        var records = emptyList<SignalHistoryRecord>()

        val eth = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("ETHUSDT", TradeDirection.SHORT, 3200.0, 3260.0, 3050.0, baseTime),
            nowMs = baseTime
        )
        val sol = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("SOLUSDT", TradeDirection.LONG, 180.0, 174.0, 195.0, baseTime + 60_000L),
            nowMs = baseTime + 60_000L
        )
        val xrp = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("XRPUSDT", TradeDirection.SHORT, 2.40, 2.48, 2.20, baseTime + 120_000L),
            nowMs = baseTime + 120_000L
        )

        records = SignalInboxLogic.upsertSignal(records, eth, baseTime)
        records = SignalInboxLogic.upsertSignal(records, sol, baseTime + 60_000L)
        records = SignalInboxLogic.upsertSignal(records, xrp, baseTime + 120_000L)

        val active = SignalInboxLogic.activeSignals(records, baseTime + 180_000L)
        assertEquals(3, active.size)
        assertEquals(listOf("XRPUSDT", "SOLUSDT", "ETHUSDT"), active.map { it.symbol })

        val selectedEth = active.first { it.symbol == "ETHUSDT" }
        assertEquals("SHORT", selectedEth.direction)
        assertEquals(3200.0, selectedEth.entryPrice, 0.0001)
    }

    @Test
    fun expiredSignals_removedFromActiveBarButKeptIn24hHistoryAsExpired() {
        val t0 = 1_700_000_000_000L
        val ttl = 10 * 60 * 1000L // 10 min

        val eth = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("ETHUSDT", TradeDirection.SHORT, 3200.0, 3260.0, 3050.0, t0),
            nowMs = t0,
            ttlMs = ttl
        )
        val sol = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("SOLUSDT", TradeDirection.LONG, 180.0, 174.0, 195.0, t0 + 8 * 60 * 1000L),
            nowMs = t0 + 8 * 60 * 1000L,
            ttlMs = ttl
        )

        var records = SignalInboxLogic.upsertSignal(emptyList(), eth, t0)
        records = SignalInboxLogic.upsertSignal(records, sol, t0 + 8 * 60 * 1000L)

        // At t0 + 11 minutes: ETH expired, SOL still active
        val checkTime = t0 + 11 * 60 * 1000L
        val refreshed24h = SignalInboxLogic.pruneAndRefresh(records, checkTime)
        val activeOnly = SignalInboxLogic.activeSignals(records, checkTime)

        assertEquals(1, activeOnly.size)
        assertEquals("SOLUSDT", activeOnly.first().symbol)

        assertEquals(2, refreshed24h.size)
        val ethHistory = refreshed24h.first { it.symbol == "ETHUSDT" }
        assertEquals(SignalRecordStatus.EXPIRED, ethHistory.status)
        assertFalse(ethHistory.isCurrentlyActive(checkTime))
        assertEquals(0, ethHistory.remainingSeconds(checkTime))
    }

    @Test
    fun history24h_prunesRecordsOlderThan24Hours() {
        val t0 = 1_700_000_000_000L
        val oldSignal = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("BTCUSDT", TradeDirection.LONG, 90000.0, 88500.0, 93750.0, t0),
            nowMs = t0
        )
        val freshTime = t0 + SignalInboxLogic.RETENTION_24H_MS + 60_000L
        val recentSignal = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("ETHUSDT", TradeDirection.SHORT, 3200.0, 3260.0, 3050.0, freshTime),
            nowMs = freshTime
        )

        val pruned = SignalInboxLogic.pruneAndRefresh(listOf(oldSignal, recentSignal), freshTime)
        assertEquals(1, pruned.size)
        assertEquals("ETHUSDT", pruned.first().symbol)
    }

    @Test
    fun markExecutedAndRejected_updateStatusesWithoutTouchingOtherActiveCoins() {
        val t0 = 1_700_000_000_000L
        val eth = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("ETHUSDT", TradeDirection.SHORT, 3200.0, 3260.0, 3050.0, t0),
            nowMs = t0
        )
        val sol = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("SOLUSDT", TradeDirection.LONG, 180.0, 174.0, 195.0, t0 + 1_000L),
            nowMs = t0 + 1_000L
        )
        val xrp = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("XRPUSDT", TradeDirection.SHORT, 2.40, 2.48, 2.20, t0 + 2_000L),
            nowMs = t0 + 2_000L
        )

        var records = listOf(eth, sol, xrp)
        records = SignalInboxLogic.markExecutedBySymbol(records, "ETHUSDT", "SHORT", t0 + 5_000L)
        records = SignalInboxLogic.markStatusById(records, xrp.id, SignalRecordStatus.REJECTED, t0 + 6_000L)

        val active = SignalInboxLogic.activeSignals(records, t0 + 7_000L)
        assertEquals(1, active.size)
        assertEquals("SOLUSDT", active.first().symbol)

        assertEquals(SignalRecordStatus.EXECUTED, records.first { it.symbol == "ETHUSDT" }.status)
        assertEquals(SignalRecordStatus.REJECTED, records.first { it.symbol == "XRPUSDT" }.status)
        assertEquals(SignalRecordStatus.ACTIVE, records.first { it.symbol == "SOLUSDT" }.status)
    }

    @Test
    fun jsonRoundTrip_preservesAllRecordFields() {
        val t0 = 1_700_000_000_000L
        val rec = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("SOLUSDT", TradeDirection.LONG, 182.5, 176.0, 198.75, t0),
            nowMs = t0
        ).copy(status = SignalRecordStatus.EXECUTED)

        val encoded = SignalInboxLogic.encodeJson(listOf(rec))
        val decoded = SignalInboxLogic.decodeJson(encoded)

        assertEquals(1, decoded.size)
        assertEquals(rec, decoded.first())
    }

    @Test
    fun openPositionFilter_suppressesPushForSameCoinAndLogsSuppressedIn24hHistory() {
        val t0 = 1_700_000_000_000L
        val openSymbols = SignalInboxLogic.extractOpenPositionSymbols(
            listOf(
                "ETHUSDT" to 0.5,
                "BTCUSDT" to 0.0, // closed / zero size must NOT suppress
                "solusdt" to -12.0 // short position non-zero size must suppress
            )
        )

        assertTrue(SignalInboxLogic.shouldSuppressPushForOpenPosition("ETHUSDT", openSymbols))
        assertTrue(SignalInboxLogic.shouldSuppressPushForOpenPosition("SOLUSDT", openSymbols))
        assertFalse(SignalInboxLogic.shouldSuppressPushForOpenPosition("BTCUSDT", openSymbols))
        assertFalse(SignalInboxLogic.shouldSuppressPushForOpenPosition("XRPUSDT", openSymbols))

        val ethSignal = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("ETHUSDT", TradeDirection.SHORT, 3200.0, 3260.0, 3050.0, t0),
            nowMs = t0
        )
        val xrpSignal = SignalInboxLogic.fromStrategySignal(
            sampleStrategySignal("XRPUSDT", TradeDirection.LONG, 2.35, 2.28, 2.52, t0 + 1_000L),
            nowMs = t0 + 1_000L
        )

        var records = emptyList<SignalHistoryRecord>()
        records = SignalInboxLogic.upsertSuppressedSignal(records, ethSignal, t0)
        records = SignalInboxLogic.upsertSignal(records, xrpSignal, t0 + 1_000L)

        // Suppressed ETH signal is NOT in active actionable bar, only XRP is active
        val activeOnly = SignalInboxLogic.activeSignals(records, t0 + 2_000L)
        assertEquals(1, activeOnly.size)
        assertEquals("XRPUSDT", activeOnly.first().symbol)

        // Both appear in 24h bell history, with ETH explicitly labeled Suppressed / Open Position
        assertEquals(2, records.size)
        val ethHistory = records.first { it.symbol == "ETHUSDT" }
        assertEquals(SignalRecordStatus.SUPPRESSED_OPEN_POSITION, ethHistory.status)
        assertEquals("Suppressed / Open Position", ethHistory.status.label)
        assertFalse(ethHistory.isCurrentlyActive(t0 + 2_000L))
    }
}
