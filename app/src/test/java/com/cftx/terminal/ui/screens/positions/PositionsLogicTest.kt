package com.cftx.terminal.ui.screens.positions

import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.TradeJournalEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionsLogicTest {

    @Test
    fun fundingCountdown_alignsToBybit8hUtcBoundaries() {
        // 06:00:00 UTC -> 2 hours (02:00:00) remaining until 08:00:00 UTC
        val sixHoursMs = 6L * 3_600_000L
        val remaining = PositionsCalculations.millisecondsUntilNextBybitFunding(sixHoursMs)
        assertEquals("02:00:00", PositionsCalculations.formatFundingCountdown(remaining))

        // 15:45:30 UTC -> 00:14:30 remaining until 16:00:00 UTC
        val fifteenFortyFiveThirtyMs = (15L * 3600L + 45L * 60L + 30L) * 1000L
        val rem2 = PositionsCalculations.millisecondsUntilNextBybitFunding(fifteenFortyFiveThirtyMs)
        assertEquals("00:14:30", PositionsCalculations.formatFundingCountdown(rem2))
    }

    @Test
    fun unrealizedPnl_calculatesLongAndShortCorrectly() {
        val longPnl = PositionsCalculations.calculateUnrealizedPnl(
            direction = "LONG",
            entryPrice = 90_450.0,
            markPrice = 91_280.5,
            sizeBase = 0.55
        )
        assertEquals(456.775, longPnl, 0.01)

        val shortPnl = PositionsCalculations.calculateUnrealizedPnl(
            direction = "SHORT",
            entryPrice = 3_240.0,
            markPrice = 3_190.0,
            sizeBase = 2.0
        )
        assertEquals(100.0, shortPnl, 0.01)
    }

    @Test
    fun buildChartPriceLines_generatesAllSixStyledLines() {
        val pos = PositionEntity(
            id = "pos_1",
            symbol = "BTCUSDT",
            baseAsset = "BTC",
            direction = "LONG",
            leverage = 20,
            entryPrice = 90_450.0,
            sizeBase = 0.55,
            marginUsdt = 2_487.35,
            stopLossPrice = 88_640.0,
            tp1Price = 92_500.0,
            tp2Price = 94_070.0,
            tp3Price = 95_200.0,
            liquidationPrice = 86_100.0,
            riskPercent = 1.0,
            riskAmountUsdt = 104.82,
            riskRewardRatio = 3.2,
            openedAtMs = 1_700_000_000_000L
        )

        val lines = PositionsCalculations.buildChartPriceLines(pos)
        assertEquals(6, lines.size)
        assertEquals("#FBBF24", lines[0].hexColor) // TP3 gold
        assertEquals("#0F172A", lines[0].axisLabelTextColor)
        assertEquals("#10B981", lines[1].hexColor) // TP2 emerald
        assertEquals("#0F172A", lines[1].axisLabelTextColor)
        assertEquals("#6EE7B7", lines[2].hexColor) // TP1 mint
        assertEquals("#0F172A", lines[2].axisLabelTextColor)
        assertEquals("#38BDF8", lines[3].hexColor) // ENTRY cyan
        assertEquals("#0F172A", lines[3].axisLabelTextColor)
        assertEquals("#EF4444", lines[4].hexColor) // SL red
        assertEquals("#FFFFFF", lines[4].axisLabelTextColor)
        assertEquals("#F97316", lines[5].hexColor) // LIQ orange
        assertEquals("#0F172A", lines[5].axisLabelTextColor)
    }

    @Test
    fun journalTags_encodeAndDecodeRoundTrip() {
        val tags = setOf("Trend Pullback", "Key Support", "Entry Confirmed")
        val encoded = TradeJournalEntity.encodeTags(tags)
        val entity = TradeJournalEntity(
            positionKey = "pos_1",
            symbol = "BTCUSDT",
            selectedTagsCsv = encoded,
            note = "1h EMA 50 pullback",
            updatedAtMs = 1_700_000_000_000L
        )
        assertEquals(tags, entity.tagSet())
        assertTrue(entity.note.contains("EMA 50"))
    }
}
