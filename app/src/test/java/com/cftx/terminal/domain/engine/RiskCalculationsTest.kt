package com.cftx.terminal.domain.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskCalculationsTest {

    @Test
    fun longPosition_10x_safeLiquidationAndExactMetrics() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = 88_640.00,
            takeProfitPrice = 94_070.00,
            leverage = 10,
            direction = TradeDirection.LONG,
            maintenanceMarginRate = 0.005
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        // Risk = 1% of 10,482.50 = 104.825 USDT
        assertEquals(104.825, result.riskAmountUsdt, 0.001)
        // Stop distance = 90,450 - 88,640 = 1,810 -> Qty = 104.825 / 1,810 = 0.05791436...
        assertEquals(0.057914, result.positionSizeBase, 0.0001)
        // Notional = 0.05791436 * 90,450 = 5,238.354...
        assertEquals(5_238.35, result.notionalValueUsdt, 0.05)
        // Required margin = notional / 10 = 523.835...
        assertEquals(523.84, result.requiredMarginUsdt, 0.05)
        // Isolated LONG liq = 90,450 * (1 - 0.10 + 0.005) = 81,857.25
        assertEquals(81_857.25, result.liquidationPrice, 0.01)
        // R:R = (94,070 - 90,450) / (90,450 - 88,640) = 3,620 / 1,810 = 2.0
        assertEquals(2.0, result.riskRewardRatio, 0.001)
        assertTrue(result.hasValidStopLoss)
        assertTrue(result.isLiquidationSafe)
        assertTrue(result.hasSufficientMargin)
        assertEquals(LiquidationSafety.SAFE_BELOW_SL, result.liquidationSafety)
        assertTrue(result.canConfirm)
    }

    @Test
    fun longPosition_50x_liquidationAboveStopLoss_disablesConfirm() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = 88_640.00,
            takeProfitPrice = 94_070.00,
            leverage = 50,
            direction = TradeDirection.LONG,
            maintenanceMarginRate = 0.005
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        // Isolated LONG liq at 50x = 90,450 * (1 - 0.02 + 0.005) = 89,093.25 (> SL 88,640)
        assertEquals(89_093.25, result.liquidationPrice, 0.01)
        assertFalse(result.isLiquidationSafe)
        assertEquals(LiquidationSafety.UNSAFE_LIQ_BEFORE_SL, result.liquidationSafety)
        assertFalse(result.canConfirm)
    }

    @Test
    fun shortPosition_10x_safeAboveStopLoss() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 3_240.00,
            stopLossPrice = 3_304.80,
            takeProfitPrice = 3_078.00,
            leverage = 10,
            direction = TradeDirection.SHORT,
            maintenanceMarginRate = 0.005
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        // Isolated SHORT liq at 10x = 3,240 * (1 + 0.10 - 0.005) = 3,547.80 (> SL 3,304.80)
        assertEquals(3_547.80, result.liquidationPrice, 0.01)
        assertTrue(result.isLiquidationSafe)
        assertEquals(LiquidationSafety.SAFE_ABOVE_SL, result.liquidationSafety)
        assertTrue(result.canConfirm)
        // R:R = (3240 - 3078) / (3304.8 - 3240) = 162 / 64.8 = 2.5
        assertEquals(2.5, result.riskRewardRatio, 0.01)
    }

    @Test
    fun shortPosition_50x_liquidationBelowStopLoss_disablesConfirm() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 3_240.00,
            stopLossPrice = 3_304.80,
            takeProfitPrice = 3_078.00,
            leverage = 50,
            direction = TradeDirection.SHORT,
            maintenanceMarginRate = 0.005
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        // Isolated SHORT liq at 50x = 3,240 * (1 + 0.02 - 0.005) = 3,288.60 (< SL 3,304.80)
        assertEquals(3_288.60, result.liquidationPrice, 0.01)
        assertFalse(result.isLiquidationSafe)
        assertEquals(LiquidationSafety.UNSAFE_LIQ_BEFORE_SL, result.liquidationSafety)
        assertFalse(result.canConfirm)
    }

    @Test
    fun missingStopLoss_disablesConfirm() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = null,
            takeProfitPrice = 94_070.00,
            leverage = 10,
            direction = TradeDirection.LONG
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        assertFalse(result.hasValidStopLoss)
        assertEquals(LiquidationSafety.NO_STOP_LOSS, result.liquidationSafety)
        assertFalse(result.canConfirm)
    }

    @Test
    fun invertedStopLoss_forLong_disablesConfirm() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = 91_000.00, // Above entry for LONG -> invalid
            takeProfitPrice = 94_070.00,
            leverage = 10,
            direction = TradeDirection.LONG
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        assertFalse(result.hasValidStopLoss)
        assertFalse(result.canConfirm)
    }

    @Test
    fun insufficientAvailableMargin_atLowLeverage_disablesConfirm() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 2_000.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = 88_640.00,
            takeProfitPrice = 94_070.00,
            leverage = 1, // Required margin = ~5,238.35 > 2,000 available
            direction = TradeDirection.LONG
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        assertTrue(result.isLiquidationSafe)
        assertFalse(result.hasSufficientMargin)
        assertFalse(result.canConfirm)
    }

    @Test
    fun longPosition_1x_noLiquidationAboveZeroAndNeverFalselyBlocked() {
        val input = IsolatedFuturesInput(
            equityUsdt = 10_482.50,
            availableBalanceUsdt = 9_210.00,
            riskPercent = 1.0,
            entryPrice = 90_450.00,
            stopLossPrice = 88_640.00,
            takeProfitPrice = 94_070.00,
            leverage = 1,
            direction = TradeDirection.LONG,
            maintenanceMarginRate = 0.005
        )

        val result = RiskCalculations.evaluateIsolatedTrade(input)

        // 1x LONG: liquidation price is 0.0 (never falsely blocks order)
        assertEquals(0.0, result.liquidationPrice, 0.001)
        // Required margin equals full notional at 1x
        assertEquals(result.notionalValueUsdt, result.requiredMarginUsdt, 0.01)
        assertTrue(result.isLiquidationSafe)
        assertEquals(LiquidationSafety.SAFE_BELOW_SL, result.liquidationSafety)
        assertTrue(result.canConfirm)
    }

    @Test
    fun longAndShortPositions_2x_exactLiquidationAndMarginCalculations() {
        val long2x = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 10_482.50,
                availableBalanceUsdt = 9_210.00,
                riskPercent = 1.0,
                entryPrice = 90_450.00,
                stopLossPrice = 88_640.00,
                takeProfitPrice = 94_070.00,
                leverage = 2,
                direction = TradeDirection.LONG,
                maintenanceMarginRate = 0.005
            )
        )
        // 2x LONG liq = 90,450 * (1 - 0.5 + 0.005) = 45,677.25
        assertEquals(45_677.25, long2x.liquidationPrice, 0.01)
        // Required margin = notional / 2
        assertEquals(long2x.notionalValueUsdt / 2.0, long2x.requiredMarginUsdt, 0.01)
        assertTrue(long2x.isLiquidationSafe)
        assertEquals(LiquidationSafety.SAFE_BELOW_SL, long2x.liquidationSafety)
        assertTrue(long2x.canConfirm)

        val short2x = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 10_482.50,
                availableBalanceUsdt = 9_210.00,
                riskPercent = 1.0,
                entryPrice = 3_240.00,
                stopLossPrice = 3_304.80,
                takeProfitPrice = 3_078.00,
                leverage = 2,
                direction = TradeDirection.SHORT,
                maintenanceMarginRate = 0.005
            )
        )
        // 2x SHORT liq = 3,240 * (1 + 0.5 - 0.005) = 4,843.80
        assertEquals(4_843.80, short2x.liquidationPrice, 0.01)
        assertTrue(short2x.isLiquidationSafe)
        assertEquals(LiquidationSafety.SAFE_ABOVE_SL, short2x.liquidationSafety)
        assertTrue(short2x.canConfirm)

        val short1x = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 10_482.50,
                availableBalanceUsdt = 9_210.00,
                riskPercent = 1.0,
                entryPrice = 3_240.00,
                stopLossPrice = 3_304.80,
                takeProfitPrice = 3_078.00,
                leverage = 1,
                direction = TradeDirection.SHORT,
                maintenanceMarginRate = 0.005
            )
        )
        // 1x SHORT liq = 3,240 * (1 + 1.0 - 0.005) = 6,463.80
        assertEquals(6_463.80, short1x.liquidationPrice, 0.01)
        assertTrue(short1x.isLiquidationSafe)
        assertEquals(LiquidationSafety.SAFE_ABOVE_SL, short1x.liquidationSafety)
        assertTrue(short1x.canConfirm)
    }

    @Test
    fun fixedUsdtMargin_calculatesNominalQtyAndEffectiveRiskToStopLoss() {
        // $25 margin * 5x leverage = $125 nominal on SOLUSDT at $200 -> 0.625 SOL
        // SL at $196 (-2% = $4 distance) -> risk = 0.625 * $4 = $2.50 (0.25% of $1,000 equity)
        val result = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 500.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 196.0,
                takeProfitPrice = 208.0,
                leverage = 5,
                direction = TradeDirection.LONG,
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginUsdt = 25.0,
                symbol = "SOLUSDT"
            )
        )

        assertEquals(25.0, result.requiredMarginUsdt, 0.001)
        assertEquals(125.0, result.notionalValueUsdt, 0.001)
        assertEquals(0.625, result.positionSizeBase, 0.0001)
        assertEquals(2.50, result.riskAmountUsdt, 0.001)
        assertEquals(0.25, result.effectiveRiskPercent, 0.001)
        assertTrue(result.hasSufficientMargin)
        assertTrue(result.meetsExchangeMinimums)
        assertTrue(result.isLiquidationSafe)
        assertTrue(result.canConfirm)
    }

    @Test
    fun fixedUsdtMargin_blocksWhenBelowBybitMinOrderQtyOrMinNotionalOrExceedsBalance() {
        // 1. $10 margin * 5x = $50 notional on BTCUSDT ($90,000) -> 0.000555 BTC < 0.001 BTC minOrderQty
        val belowMinQty = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 500.0,
                riskPercent = 1.0,
                entryPrice = 90_000.0,
                stopLossPrice = 88_200.0,
                takeProfitPrice = 93_600.0,
                leverage = 5,
                direction = TradeDirection.LONG,
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginUsdt = 10.0,
                symbol = "BTCUSDT"
            )
        )
        assertFalse(belowMinQty.meetsExchangeMinimums)
        assertFalse(belowMinQty.canConfirm)

        // 2. $2 margin * 2x = $4 notional < $5 Bybit minNotional
        val belowMinNotional = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 500.0,
                riskPercent = 1.0,
                entryPrice = 2.0,
                stopLossPrice = 1.96,
                takeProfitPrice = 2.08,
                leverage = 2,
                direction = TradeDirection.LONG,
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginUsdt = 2.0,
                symbol = "XRPUSDT"
            )
        )
        assertFalse(belowMinNotional.meetsExchangeMinimums)
        assertFalse(belowMinNotional.canConfirm)

        // 3. $600 margin > $500 available balance -> blocked
        val overBalance = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 500.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 196.0,
                takeProfitPrice = 208.0,
                leverage = 2,
                direction = TradeDirection.LONG,
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginUsdt = 600.0,
                symbol = "SOLUSDT"
            )
        )
        assertFalse(overBalance.hasSufficientMargin)
        assertFalse(overBalance.canConfirm)

        // 4. $25 margin * 50x on 2% SL -> liquidation before SL -> blocked
        val unsafeLiq = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 500.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 196.0,
                takeProfitPrice = 208.0,
                leverage = 50,
                direction = TradeDirection.LONG,
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginUsdt = 25.0,
                symbol = "SOLUSDT"
            )
        )
        assertFalse(unsafeLiq.isLiquidationSafe)
        assertFalse(unsafeLiq.canConfirm)
    }

    @Test
    fun feeGuard_blocksWhenWorstCaseFeesExceed10PercentOfRiskAndDifferentiatesMakerVsMarket() {
        // Case 1: Tight 0.5% SL on $100 equity with 1% risk ($1.00) -> Notional = $200
        // Market worst-case SL fee = $200 * 0.0011 = $0.22 (22% of $1 risk > 10%) -> BLOCKED
        val marketTightSl = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 199.0, // 0.5% SL
                takeProfitPrice = 202.5,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT",
                entryOrderType = EntryOrderType.MARKET
            )
        )
        assertEquals(0.15, marketTightSl.estimatedTpFeeUsdt, 0.0001)   // 200 * (0.00055 + 0.0002)
        assertEquals(0.22, marketTightSl.worstCaseSlFeeUsdt, 0.0001)   // 200 * 0.0011
        assertEquals(22.0, marketTightSl.feeToRiskPercent, 0.01)
        assertFalse(marketTightSl.isFeeAcceptable)
        assertFalse(marketTightSl.canConfirm)
        assertTrue(marketTightSl.feeWarning!!.contains("Fee too high relative to risk"))

        // Case 2: Same tight 0.5% SL with Limit (Maker) -> worst-case SL fee = $200 * 0.00075 = $0.15 (15% > 10%) -> BLOCKED
        val makerTightSl = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 199.0, // 0.5% SL
                takeProfitPrice = 202.5,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT",
                entryOrderType = EntryOrderType.LIMIT_MAKER
            )
        )
        assertEquals(0.08, makerTightSl.estimatedTpFeeUsdt, 0.0001)    // 200 * (0.0002 + 0.0002)
        assertEquals(0.15, makerTightSl.worstCaseSlFeeUsdt, 0.0001)    // 200 * (0.0002 + 0.00055)
        assertEquals(15.0, makerTightSl.feeToRiskPercent, 0.01)
        assertFalse(makerTightSl.isFeeAcceptable)
        assertFalse(makerTightSl.canConfirm)

        // Case 3: 1.0% SL ($100 notional on $1 risk):
        // - Market: $0.11 (11% > 10%) -> BLOCKED
        // - Limit (Maker): $0.075 (7.5% <= 10%) -> ALLOWED!
        val marketOnePctSl = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 198.0, // 1.0% SL
                takeProfitPrice = 205.0,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT",
                entryOrderType = EntryOrderType.MARKET
            )
        )
        assertEquals(11.0, marketOnePctSl.feeToRiskPercent, 0.01)
        assertFalse(marketOnePctSl.isFeeAcceptable)
        assertFalse(marketOnePctSl.canConfirm)

        val makerOnePctSl = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = 198.0, // 1.0% SL
                takeProfitPrice = 205.0,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT",
                entryOrderType = EntryOrderType.LIMIT_MAKER
            )
        )
        assertEquals(7.5, makerOnePctSl.feeToRiskPercent, 0.01)
        assertTrue(makerOnePctSl.isFeeAcceptable)
        assertTrue(makerOnePctSl.canConfirm)
    }

    @Test
    fun feeGuard_usesQtyStepQuantizedOrderQuantityForUsdtFeeAmounts() {
        // XRPUSDT (qtyStep = 1.0): $100 equity, 1% risk ($1.00), entry = $2.40, SL = $2.364 (1.5% -> dist = $0.036)
        // Raw qty = 27.777 XRP -> quantized qtyStep = 27 XRP -> effectiveNotional = 27 * 2.40 = $64.80
        // Maker worst-case SL fee = $64.80 * 0.00075 = $0.0486 (NOT unrounded $66.67 * 0.00075 = $0.0500)
        val eval = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 2.40,
                stopLossPrice = 2.364,
                takeProfitPrice = 2.49,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "XRPUSDT",
                entryOrderType = EntryOrderType.LIMIT_MAKER
            )
        )
        assertEquals(64.80 * 0.0004, eval.estimatedTpFeeUsdt, 0.00001)
        assertEquals(64.80 * 0.00075, eval.worstCaseSlFeeUsdt, 0.00001)
        assertEquals(5.0, eval.feeToRiskPercent, 0.01)
        assertTrue(eval.isFeeAcceptable)
        assertTrue(eval.canConfirm)
    }
}
