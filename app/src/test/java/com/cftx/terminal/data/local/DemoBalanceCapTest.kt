package com.cftx.terminal.data.local

import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.TradeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBalanceCapTest {

    private fun sampleClosedTrade(
        id: String,
        pnlUsdt: Double,
        closedAtMs: Long,
        mode: TradingMode
    ): PositionEntity {
        return PositionEntity(
            id = id,
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = "LONG",
            leverage = 5,
            entryPrice = 3200.0,
            sizeBase = 0.05,
            marginUsdt = 32.0,
            stopLossPrice = 3150.0,
            tp1Price = 3275.0,
            tp2Price = 3325.0,
            tp3Price = 3400.0,
            liquidationPrice = 2600.0,
            riskPercent = 1.0,
            riskAmountUsdt = 1.0,
            riskRewardRatio = 2.5,
            isOpen = false,
            openedAtMs = closedAtMs - 60_000L,
            closedAtMs = closedAtMs,
            exitPrice = 3250.0,
            realizedPnlUsdt = pnlUsdt,
            realizedPnlPercent = 5.0,
            tradingMode = mode.storageValue
        )
    }

    @Test
    fun demoModeWith100Cap_uses1DollarRiskAt1PercentInsteadOf146000BybitDemoBalance() {
        val bybitDemoServerWallet = RawWalletSnapshot(
            totalEquityUsdt = 146_000.0,
            availableUsdt = 146_000.0,
            marginUsdt = 0.0,
            unrealizedPnlUsdt = 0.0,
            todayPnlPercent = 0.0
        )
        val capConfig = DemoBalanceConfig(
            enabled = true,
            startingBalanceUsdt = 100.0,
            resetAtMs = 0L
        )

        val effective = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.DEMO,
            config = capConfig,
            rawWallet = bybitDemoServerWallet,
            demoClosedPositions = emptyList(),
            demoOpenPositions = emptyList()
        )

        assertTrue(effective.isDemoCapActive)
        assertEquals(100.0, effective.totalEquityUsdt, 0.0001)
        assertEquals(100.0, effective.availableUsdt, 0.0001)

        // RiskCalculations with 1% risk must risk $1.00 (NOT $1,460.00!)
        val riskEval = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = effective.totalEquityUsdt,
                availableBalanceUsdt = effective.availableUsdt,
                riskPercent = 1.0,
                entryPrice = 100.0,
                stopLossPrice = 98.0,
                takeProfitPrice = 105.0,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT"
            )
        )

        assertEquals(1.0, riskEval.riskAmountUsdt, 0.0001)
        assertEquals(0.5, riskEval.positionSizeBase, 0.0001) // $1 risk / $2 SL distance = 0.5 SOL ($50 nominal)
        assertEquals(10.0, riskEval.requiredMarginUsdt, 0.0001) // $50 / 5x = $10 margin
        assertTrue(riskEval.hasSufficientMargin)
    }

    @Test
    fun virtualDemoBalance_tracksRealizedDemoPnlAndResetsCleanly() {
        val t1 = 1_700_000_100_000L
        val t2 = 1_700_000_200_000L
        val resetTime = 1_700_000_300_000L
        val t3AfterReset = 1_700_000_400_000L

        val closedTrades = listOf(
            sampleClosedTrade("demo_1", pnlUsdt = 14.50, closedAtMs = t1, mode = TradingMode.DEMO),
            sampleClosedTrade("demo_2", pnlUsdt = -4.50, closedAtMs = t2, mode = TradingMode.DEMO),
            sampleClosedTrade("live_1", pnlUsdt = 500.00, closedAtMs = t2, mode = TradingMode.LIVE)
        )
        val rawWallet = RawWalletSnapshot(totalEquityUsdt = 146_000.0, availableUsdt = 146_000.0)

        // Before reset: $100 + $14.50 - $4.50 = $110.00 (LIVE +$500 trade is completely ignored)
        val beforeReset = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.DEMO,
            config = DemoBalanceConfig(enabled = true, startingBalanceUsdt = 100.0, resetAtMs = 0L),
            rawWallet = rawWallet,
            demoClosedPositions = closedTrades,
            demoOpenPositions = emptyList()
        )
        assertEquals(110.0, beforeReset.totalEquityUsdt, 0.0001)
        assertEquals(10.0, beforeReset.realizedDemoPnlUsdt, 0.0001)

        // Right after Reset Demo Balance: balance returns to $100.00 and P&L starts from 0
        val afterReset = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.DEMO,
            config = DemoBalanceConfig(enabled = true, startingBalanceUsdt = 100.0, resetAtMs = resetTime),
            rawWallet = rawWallet,
            demoClosedPositions = closedTrades,
            demoOpenPositions = emptyList()
        )
        assertEquals(100.0, afterReset.totalEquityUsdt, 0.0001)
        assertEquals(0.0, afterReset.realizedDemoPnlUsdt, 0.0001)

        // New DEMO trade after reset adds on top of $100.00
        val withNewTrade = closedTrades + sampleClosedTrade("demo_3", pnlUsdt = 3.25, closedAtMs = t3AfterReset, mode = TradingMode.DEMO)
        val postTrade = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.DEMO,
            config = DemoBalanceConfig(enabled = true, startingBalanceUsdt = 100.0, resetAtMs = resetTime),
            rawWallet = rawWallet,
            demoClosedPositions = withNewTrade,
            demoOpenPositions = emptyList()
        )
        assertEquals(103.25, postTrade.totalEquityUsdt, 0.0001)
        assertEquals(3.25, postTrade.realizedDemoPnlUsdt, 0.0001)
    }

    @Test
    fun liveModeOrDisabledCap_alwaysUsesRealExchangeBalance() {
        val rawLiveWallet = RawWalletSnapshot(
            totalEquityUsdt = 5_420.0,
            availableUsdt = 4_900.0,
            marginUsdt = 520.0
        )
        val capConfig = DemoBalanceConfig(enabled = true, startingBalanceUsdt = 100.0)

        // LIVE mode completely ignores Demo cap
        val liveResolved = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.LIVE,
            config = capConfig,
            rawWallet = rawLiveWallet,
            demoClosedPositions = emptyList(),
            demoOpenPositions = emptyList()
        )
        assertFalse(liveResolved.isDemoCapActive)
        assertEquals(5_420.0, liveResolved.totalEquityUsdt, 0.0001)
        assertEquals(4_900.0, liveResolved.availableUsdt, 0.0001)

        // DEMO mode with cap disabled uses real Bybit Demo wallet ($146,000)
        val demoDisabled = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = TradingMode.DEMO,
            config = DemoBalanceConfig(enabled = false, startingBalanceUsdt = 100.0),
            rawWallet = RawWalletSnapshot(totalEquityUsdt = 146_000.0, availableUsdt = 146_000.0),
            demoClosedPositions = emptyList(),
            demoOpenPositions = emptyList()
        )
        assertFalse(demoDisabled.isDemoCapActive)
        assertEquals(146_000.0, demoDisabled.totalEquityUsdt, 0.0001)
    }
}
