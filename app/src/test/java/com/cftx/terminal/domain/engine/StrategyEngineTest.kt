package com.cftx.terminal.domain.engine

import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.local.StrategyFilterMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyEngineTest {

    private val engine = StrategyEngine()

    @Test
    fun calculateEma_exactSeedAndSmoothing() {
        val values = listOf(10.0, 20.0, 30.0, 40.0, 50.0)
        val ema3 = StrategyEngine.calculateEma(values, period = 3)

        assertTrue(ema3[0].isNaN())
        assertTrue(ema3[1].isNaN())
        // SMA(10, 20, 30) = 20.0
        assertEquals(20.0, ema3[2], 0.0001)
        // k = 2/(3+1) = 0.5 -> (40 - 20)*0.5 + 20 = 30.0
        assertEquals(30.0, ema3[3], 0.0001)
        // (50 - 30)*0.5 + 30 = 40.0
        assertEquals(40.0, ema3[4], 0.0001)
    }

    @Test
    fun calculateRsi_uptrendHigh_downtrendLow() {
        val rising = List(30) { i -> 100.0 + i * 2.0 }
        val rsiRising = StrategyEngine.calculateRsi(rising, 14)
        assertEquals(100.0, rsiRising.last(), 0.001)

        val falling = List(30) { i -> 200.0 - i * 2.0 }
        val rsiFalling = StrategyEngine.calculateRsi(falling, 14)
        assertEquals(0.0, rsiFalling.last(), 0.001)
    }

    @Test
    fun calculateAtr_constantRangeCandles_equalsRange() {
        val candles = List(30) { i ->
            Candle(
                openTimeMs = i * 3_600_000L,
                open = 100.0,
                high = 105.0,
                low = 95.0,
                close = 100.0,
                volume = 1000.0
            )
        }
        val atr = StrategyEngine.calculateAtr(candles, 14)
        assertEquals(10.0, atr.last(), 0.001)
    }

    @Test
    fun calculateAdx_strongTrendHigh_flatMarketLow() {
        val strongUptrend = buildTrendingCandles(count = 60, startPrice = 100.0, step = 2.5)
        val adxTrend = StrategyEngine.calculateAdx(strongUptrend, 14).last()
        assertTrue("Expected ADX > 25 on strong trend, got $adxTrend", adxTrend > 25.0)

        val flat = List(60) { i ->
            val drift = if (i % 2 == 0) 0.2 else -0.2
            Candle(
                openTimeMs = i * 3_600_000L,
                open = 100.0,
                high = 101.0 + drift,
                low = 99.0 + drift,
                close = 100.0 + drift,
                volume = 1000.0
            )
        }
        val adxFlat = StrategyEngine.calculateAdx(flat, 14).last()
        assertTrue("Expected ADX < 20 on flat range, got $adxFlat", adxFlat < 20.0)
    }

    @Test
    fun evaluatePair_validLongPullback_generatesLongSignalWithMultiTp() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 60_000.0, step = 140.0)
        val candles1h = buildLongPullback1hSeries()

        val result = engine.evaluatePair(
            symbol = "BTCUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 10
        )

        assertEquals(TrendBias.BULLISH, result.trend4h)
        assertTrue("4h ADX should be > 18, was ${result.adx4h}", result.adx4h > 18.0)
        assertTrue("1h bounce RSI should be < 62, was ${result.rsi14_1h}", result.rsi14_1h < 62.0)

        val signal = result.signal
        assertNotNull("Expected valid LONG signal, statusNote=${result.statusNote}", signal)
        signal!!
        assertEquals(TradeDirection.LONG, signal.direction)

        val actualSlDist = signal.entryPrice - signal.stopLossPrice
        val expectedMinSl = maxOf(1.5 * signal.atr14, signal.entryPrice * StrategyEngine.MIN_SL_FLOOR_MAJOR_RATIO)
        assertTrue("SL distance should be >= max(1.5*ATR, 1.2% floor)", actualSlDist >= expectedMinSl - 0.01)
        assertEquals(signal.entryPrice + actualSlDist * 1.5, signal.tp1Price, 0.01)
        assertEquals(signal.entryPrice + actualSlDist * 2.5, signal.tp2Price, 0.01)
        assertEquals(signal.entryPrice + actualSlDist * 4.0, signal.tp3Price, 0.01)
        assertEquals(2.5, signal.primaryRiskReward, 0.01)
    }

    @Test
    fun evaluatePair_validShortPullback_generatesShortSignalWithMultiTp() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 6_000.0, step = -12.0)
        val candles1h = buildShortPullback1hSeries()

        val result = engine.evaluatePair(
            symbol = "ETHUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 10
        )

        assertEquals(TrendBias.BEARISH, result.trend4h)
        assertTrue("4h ADX should be > 18, was ${result.adx4h}", result.adx4h > 18.0)
        assertTrue("1h bounce RSI should be > 38, was ${result.rsi14_1h}", result.rsi14_1h > 38.0)

        val signal = result.signal
        assertNotNull("Expected valid SHORT signal, statusNote=${result.statusNote}", signal)
        signal!!
        assertEquals(TradeDirection.SHORT, signal.direction)

        val actualSlDist = signal.stopLossPrice - signal.entryPrice
        val expectedMinSl = maxOf(1.5 * signal.atr14, signal.entryPrice * StrategyEngine.MIN_SL_FLOOR_MAJOR_RATIO)
        assertTrue("SL distance should be >= max(1.5*ATR, 1.2% floor)", actualSlDist >= expectedMinSl - 0.01)
        assertEquals(signal.entryPrice - actualSlDist * 1.5, signal.tp1Price, 0.01)
        assertEquals(signal.entryPrice - actualSlDist * 2.5, signal.tp2Price, 0.01)
        assertEquals(signal.entryPrice - actualSlDist * 4.0, signal.tp3Price, 0.01)
    }

    @Test
    fun evaluatePair_lowAdxRanging4h_rejectsSignal() {
        val flat4h = List(230) { i ->
            val offset = if (i % 2 == 0) 20.0 else -20.0
            Candle(
                openTimeMs = i * 14_400_000L,
                open = 90_000.0,
                high = 90_100.0 + offset,
                low = 89_900.0 + offset,
                close = 90_000.0 + offset,
                volume = 500.0
            )
        }
        val candles1h = buildLongPullback1hSeries()

        val result = engine.evaluatePair(
            symbol = "BTCUSDT",
            candles1h = candles1h,
            candles4h = flat4h,
            leverage = 10
        )

        assertEquals(TrendBias.NEUTRAL, result.trend4h)
        assertNull(result.signal)
    }

    @Test
    fun evaluatePair_strictV2_longBounceRsiBetween50And62AfterCooldownAnd3BarTouch_generatesSignal() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 60_000.0, step = 140.0)
        val candles1h = buildStrictV2Long3BarConsolidationSeries()

        val rsiSeries = StrategyEngine.calculateRsi(candles1h.map { it.close }, 14)
        val prevRsi = rsiSeries[rsiSeries.lastIndex - 1]
        val prev2Rsi = rsiSeries[rsiSeries.lastIndex - 2]
        val bounceRsi = rsiSeries.last()

        assertTrue(
            "Expected pullback cooldown (prev=$prevRsi or prev2=$prev2Rsi <= 52)",
            prevRsi <= 52.0 || prev2Rsi <= 52.0
        )
        assertTrue(
            "Expected realistic bounce RSI in (50..62), was $bounceRsi",
            bounceRsi > 50.0 && bounceRsi < 62.0
        )

        val result = engine.evaluatePair(
            symbol = "BTCUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 5
        )

        assertNotNull("Strict v2 should trigger on healthy bounce with RSI=$bounceRsi, note=${result.statusNote}", result.signal)
        assertEquals(TradeDirection.LONG, result.signal!!.direction)
    }

    @Test
    fun evaluatePair_strictV2_overboughtBounceAbove62_rejectsLongSignal() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 60_000.0, step = 140.0)
        val baseSeries = buildLongPullback1hSeries().dropLast(1).toMutableList()
        val last = baseSeries.last()
        val ema50 = StrategyEngine.calculateEma(baseSeries.map { it.close }, 50).last()
        // Huge spike candle pushing RSI well above 62 -> must be rejected as overbought
        baseSeries.add(
            Candle(
                openTimeMs = last.openTimeMs + 3_600_000L,
                open = ema50,
                high = ema50 + 4_500.0,
                low = ema50 - 20.0,
                close = ema50 + 4_200.0,
                volume = 5_000.0
            )
        )

        val result = engine.evaluatePair(
            symbol = "BTCUSDT",
            candles1h = baseSeries,
            candles4h = candles4h,
            leverage = 5
        )

        assertTrue("Expected bounce RSI >= 62, got ${result.rsi14_1h}", result.rsi14_1h >= 62.0)
        assertNull("Overbought bounce candle must be rejected", result.signal)
    }

    @Test
    fun evaluatePair_strictV2_shortBounceRsiBetween38And50AfterWarmup_generatesSignal() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 6_000.0, step = -12.0)
        val candles1h = buildStrictV2ShortSeries()

        val rsiSeries = StrategyEngine.calculateRsi(candles1h.map { it.close }, 14)
        val prevRsi = rsiSeries[rsiSeries.lastIndex - 1]
        val prev2Rsi = rsiSeries[rsiSeries.lastIndex - 2]
        val bounceRsi = rsiSeries.last()

        assertTrue(
            "Expected SHORT pullback warmup (prev=$prevRsi or prev2=$prev2Rsi >= 48)",
            prevRsi >= 48.0 || prev2Rsi >= 48.0
        )
        assertTrue(
            "Expected realistic bearish rejection RSI in (38..50), was $bounceRsi",
            bounceRsi > 38.0 && bounceRsi < 50.0
        )

        val result = engine.evaluatePair(
            symbol = "ETHUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 5
        )

        assertNotNull("Strict v2 should trigger on healthy SHORT rejection with RSI=$bounceRsi, note=${result.statusNote}", result.signal)
        assertEquals(TradeDirection.SHORT, result.signal!!.direction)
    }

    @Test
    fun candleQuality_closeLocationAndAntiChasing_rejectWeakWickAndOverextendedEntry() {
        // Close Location: top 40% required for LONG
        val strongLong = Candle(0L, open = 100.0, high = 110.0, low = 98.0, close = 107.0, volume = 100.0)
        val weakUpperWickLong = Candle(0L, open = 100.0, high = 112.0, low = 99.0, close = 101.0, volume = 100.0)
        assertTrue(StrategyEngine.passesCloseLocationFilter(strongLong, TradeDirection.LONG))
        assertTrue(!StrategyEngine.passesCloseLocationFilter(weakUpperWickLong, TradeDirection.LONG))

        // Close Location: bottom 40% required for SHORT
        val strongShort = Candle(0L, open = 108.0, high = 110.0, low = 98.0, close = 101.0, volume = 100.0)
        val weakLowerWickShort = Candle(0L, open = 108.0, high = 110.0, low = 95.0, close = 106.0, volume = 100.0)
        assertTrue(StrategyEngine.passesCloseLocationFilter(strongShort, TradeDirection.SHORT))
        assertTrue(!StrategyEngine.passesCloseLocationFilter(weakLowerWickShort, TradeDirection.SHORT))

        // Anti-chasing: max 1.2 * ATR away from EMA
        assertTrue(StrategyEngine.passesAntiChasingFilter(closePrice = 111.5, entryEma = 100.0, entryAtr = 10.0, direction = TradeDirection.LONG))
        assertTrue(!StrategyEngine.passesAntiChasingFilter(closePrice = 113.0, entryEma = 100.0, entryAtr = 10.0, direction = TradeDirection.LONG))
        assertTrue(StrategyEngine.passesAntiChasingFilter(closePrice = 88.5, entryEma = 100.0, entryAtr = 10.0, direction = TradeDirection.SHORT))
        assertTrue(!StrategyEngine.passesAntiChasingFilter(closePrice = 87.0, entryEma = 100.0, entryAtr = 10.0, direction = TradeDirection.SHORT))
    }

    @Test
    fun structuralSl_expandsBehindPullbackWickAndCapsAt2_2Atr() {
        val atr = 10.0
        val entry = 100.0

        // Shallow pullback (low = 92): structural dist = (100 - (92 - 2.5)) = 10.5 < 1.5*ATR (15) -> uses 1.5*ATR = 15.0
        val shallowCandles = listOf(Candle(0L, 98.0, 101.0, 92.0, 100.0, 100.0))
        assertEquals(15.0, StrategyEngine.calculateStructuralSlDistance(entry, TradeDirection.LONG, atr, shallowCandles), 0.001)

        // Deeper pullback wick (low = 83): structural dist = (100 - (83 - 2.5)) = 19.5 (between 15 and 22) -> uses 19.5
        val deepCandles = listOf(Candle(0L, 95.0, 101.0, 83.0, 100.0, 100.0))
        assertEquals(19.5, StrategyEngine.calculateStructuralSlDistance(entry, TradeDirection.LONG, atr, deepCandles), 0.001)

        // Flash wick (low = 70): structural dist = 32.5 > 2.2*ATR (22) -> capped at 22.0
        val extremeCandles = listOf(Candle(0L, 95.0, 101.0, 70.0, 100.0, 100.0))
        assertEquals(22.0, StrategyEngine.calculateStructuralSlDistance(entry, TradeDirection.LONG, atr, extremeCandles), 0.001)
    }

    @Test
    fun slFloor_enforces1_2PercentForBtcEthAnd1_5PercentForAltcoinsAndRecomputesTpAndSize() {
        // Quiet-market BTCUSDT ($100,000, ATR = $250 -> 1.5*ATR = $375 = 0.375%) -> floored to 1.2% ($1,200)
        val quietBtcCandles = listOf(Candle(0L, 99_950.0, 100_050.0, 99_800.0, 100_000.0, 100.0))
        val btcSlDist = StrategyEngine.calculateEffectiveSlDistance(
            symbol = "BTCUSDT",
            entryPrice = 100_000.0,
            direction = TradeDirection.LONG,
            entryAtr = 250.0,
            pullbackCandles = quietBtcCandles
        )
        assertEquals(1_200.0, btcSlDist, 0.01)

        // Quiet-market ETHUSDT ($3,000, ATR = $8 -> 1.5*ATR = $12 = 0.4%) -> floored to 1.2% ($36)
        val quietEthCandles = listOf(Candle(0L, 3_002.0, 3_008.0, 2_996.0, 3_000.0, 100.0))
        val ethSlDist = StrategyEngine.calculateEffectiveSlDistance(
            symbol = "ETHUSDT",
            entryPrice = 3_000.0,
            direction = TradeDirection.SHORT,
            entryAtr = 8.0,
            pullbackCandles = quietEthCandles
        )
        assertEquals(36.0, ethSlDist, 0.01)

        // Quiet-market Altcoin SOLUSDT ($200, ATR = $0.50 -> 1.5*ATR = $0.75 = 0.375%) -> floored to 1.5% ($3.00)
        val quietSolCandles = listOf(Candle(0L, 199.8, 200.2, 199.5, 200.0, 100.0))
        val solSlDist = StrategyEngine.calculateEffectiveSlDistance(
            symbol = "SOLUSDT",
            entryPrice = 200.0,
            direction = TradeDirection.LONG,
            entryAtr = 0.50,
            pullbackCandles = quietSolCandles
        )
        assertEquals(3.0, solSlDist, 0.001)

        // Verify position sizing & TP recomputation with 1.5% floored SL vs narrow 0.375% SL:
        // $1,000 equity, 1% risk ($10): floored SL ($3.00) -> qty = 3.333 SOL (not 13.333 SOL!)
        val flooredSlPrice = 200.0 - solSlDist
        val flooredTp2 = 200.0 + solSlDist * 2.5
        val riskEval = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 1_000.0,
                availableBalanceUsdt = 1_000.0,
                riskPercent = 1.0,
                entryPrice = 200.0,
                stopLossPrice = flooredSlPrice,
                takeProfitPrice = flooredTp2,
                leverage = 5,
                direction = TradeDirection.LONG,
                symbol = "SOLUSDT",
                entryOrderType = EntryOrderType.LIMIT_MAKER
            )
        )
        assertEquals(10.0 / 3.0, riskEval.positionSizeBase, 0.001)
        assertEquals(2.5, riskEval.riskRewardRatio, 0.001)
        assertTrue(riskEval.isFeeAcceptable)
        assertTrue(riskEval.canConfirm)

        // Full engine run on altcoin (SOLUSDT) confirms signal SL >= 1.5% and TP1/TP2/TP3 scale off floored SL
        val candles1hTrend = buildTrendingCandles(count = 130, startPrice = 150.0, step = 0.6)
        val candles15mEntry = buildBalancedLongPullback15mSeries()
        val scan = engine.evaluatePairWithMode(
            symbol = "SOLUSDT",
            entryCandles = candles15mEntry,
            trendCandles = candles1hTrend,
            mode = StrategyFilterMode.BALANCED,
            leverage = 5
        )
        assertNotNull(scan.signal)
        val sig = scan.signal!!
        val actualAltSl = sig.entryPrice - sig.stopLossPrice
        assertTrue("Altcoin SL must be >= 1.5% of entry", actualAltSl >= sig.entryPrice * 0.015 - 0.0001)
        assertEquals(sig.entryPrice + actualAltSl * 1.5, sig.tp1Price, 0.001)
        assertEquals(sig.entryPrice + actualAltSl * 2.0, sig.tp2Price, 0.001)
        assertEquals(sig.entryPrice + actualAltSl * 3.0, sig.tp3Price, 0.001)
    }

    @Test
    fun btcTrendAlignment_blocksOpposingAltcoinDirectionButAllowsAlignedAndBtcSelf() {
        assertTrue(!StrategyEngine.isAlignedWithBtc("ETHUSDT", TradeDirection.LONG, TrendBias.BEARISH))
        assertTrue(StrategyEngine.isAlignedWithBtc("ETHUSDT", TradeDirection.LONG, TrendBias.BULLISH))
        assertTrue(StrategyEngine.isAlignedWithBtc("ETHUSDT", TradeDirection.LONG, TrendBias.NEUTRAL))
        assertTrue(!StrategyEngine.isAlignedWithBtc("SOLUSDT", TradeDirection.SHORT, TrendBias.BULLISH))
        assertTrue(StrategyEngine.isAlignedWithBtc("SOLUSDT", TradeDirection.SHORT, TrendBias.BEARISH))
        // BTCUSDT itself is never blocked
        assertTrue(StrategyEngine.isAlignedWithBtc("BTCUSDT", TradeDirection.LONG, TrendBias.BEARISH))

        // Full engine integration: ETHUSDT LONG blocked when BTC is BEARISH and alignment enabled
        val candles4h = buildTrendingCandles(count = 230, startPrice = 60_000.0, step = 140.0)
        val candles1h = buildLongPullback1hSeries()
        val blocked = engine.evaluatePair(
            symbol = "ETHUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 5,
            btcTrendBias = TrendBias.BEARISH,
            enforceBtcAlignment = true
        )
        assertNull(blocked.signal)
        assertTrue(blocked.statusNote.contains("Blocked by BTC alignment", ignoreCase = true))

        // When BTC data fails to load (btcTrendBias == null), never crash or falsely block
        val fallbackAllowed = engine.evaluatePair(
            symbol = "ETHUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 5,
            btcTrendBias = null,
            enforceBtcAlignment = true
        )
        assertNotNull("Null BTC trend bias must safely allow signal without crashing", fallbackAllowed.signal)

        // Division-by-zero protection on flat high==low candle
        val flatCandle = Candle(0L, open = 100.0, high = 100.0, low = 100.0, close = 100.0, volume = 0.0)
        assertTrue(!StrategyEngine.passesCloseLocationFilter(flatCandle, TradeDirection.LONG))
        assertTrue(!StrategyEngine.passesCloseLocationFilter(flatCandle, TradeDirection.SHORT))
    }

    @Test
    fun evaluatePair_unsafeHighLeverageLiquidation_rejectsSignal() {
        val candles4h = buildTrendingCandles(count = 230, startPrice = 60_000.0, step = 140.0)
        val candles1h = buildLongPullback1hSeries()

        // At 100x leverage, isolated liq (~0.5% below entry) is much closer than 1.5*ATR SL -> rejected!
        val result = engine.evaluatePair(
            symbol = "BTCUSDT",
            candles1h = candles1h,
            candles4h = candles4h,
            leverage = 100
        )

        assertNull(result.signal)
        assertTrue(result.statusNote.contains("unsafe isolated liquidation", ignoreCase = true))
    }

    @Test
    fun evaluatePairWithMode_balancedMode_triggersOn1hTrendAnd15mEma21Pullback() {
        val candles1hTrend = buildTrendingCandles(count = 130, startPrice = 150.0, step = 0.6)
        val candles15mEntry = buildBalancedLongPullback15mSeries()

        val result = engine.evaluatePairWithMode(
            symbol = "SOLUSDT",
            entryCandles = candles15mEntry,
            trendCandles = candles1hTrend,
            mode = StrategyFilterMode.BALANCED,
            leverage = 5
        )

        assertEquals(StrategyFilterMode.BALANCED, result.filterMode)
        assertEquals(TrendBias.BULLISH, result.trend4h)
        assertTrue("1h ADX should be > 15, was ${result.adx4h}", result.adx4h > 15.0)
        assertTrue("15m RSI should be in 35..65, was ${result.rsi14_1h}", result.rsi14_1h in 35.0..65.0)

        val signal = result.signal
        assertNotNull("Expected valid BALANCED LONG signal, statusNote=${result.statusNote}", signal)
        signal!!
        assertEquals(TradeDirection.LONG, signal.direction)
        assertTrue(signal.primaryRiskReward >= 1.5)
    }

    @Test
    fun buildManualTradeLevels_computesAtrAndFixedSlAndTpRatios() {
        val atrLong = StrategyEngine.buildManualTradeLevels(
            entryPrice = 90_000.0,
            direction = TradeDirection.LONG,
            atr14 = 1_000.0,
            slBasis = ManualSlBasis.ATR,
            targetRr = 2.0
        )
        // SL = 90,000 - 1.5 * 1,000 = 88,500
        assertEquals(88_500.0, atrLong.stopLossPrice, 0.01)
        // TP1 = 90,000 + 1,500 * 1.5 = 92,250; TP2 = 90,000 + 1,500 * 2.0 = 93,000
        assertEquals(92_250.0, atrLong.tp1Price, 0.01)
        assertEquals(93_000.0, atrLong.tp2Price, 0.01)

        val fixedShort = StrategyEngine.buildManualTradeLevels(
            entryPrice = 3_000.0,
            direction = TradeDirection.SHORT,
            atr14 = null,
            slBasis = ManualSlBasis.FIXED_2_0,
            targetRr = 1.5
        )
        // SL = 3,000 + 2% (60) = 3,060; TP2 (1:1.5) = 3,000 - 90 = 2,910
        assertEquals(3_060.0, fixedShort.stopLossPrice, 0.01)
        assertEquals(2_910.0, fixedShort.tp2Price, 0.01)

        // Manual ATR on quiet altcoin (SOLUSDT $200, ATR $0.40 -> 1.5*ATR = $0.60 = 0.3%)
        // expands to 1.5% SL floor ($3.00) and flags slFloorApplied = true for transparent UI display
        val manualFloored = StrategyEngine.buildManualTradeLevels(
            entryPrice = 200.0,
            direction = TradeDirection.LONG,
            atr14 = 0.40,
            slBasis = ManualSlBasis.ATR,
            targetRr = 2.0,
            symbol = "SOLUSDT"
        )
        assertEquals(197.0, manualFloored.stopLossPrice, 0.01)
        assertTrue(manualFloored.slFloorApplied)
        assertEquals(1.5, manualFloored.appliedFloorPercent ?: 0.0, 0.01)
    }

    private fun buildBalancedLongPullback15mSeries(): List<Candle> {
        val list = mutableListOf<Candle>()
        var price = 200.0
        var time = 1_700_000_000_000L

        for (i in 0 until 45) {
            val open = price
            val delta = if (i % 3 == 0) -0.4 else 0.7
            val close = open + delta
            val high = maxOf(open, close) + 0.5
            val low = minOf(open, close) - 0.5
            list.add(Candle(time, open, high, low, close, 5_000.0))
            price = close
            time += 900_000L
        }

        for (i in 0 until 6) {
            val open = price
            val close = open - 0.6
            val high = open + 0.3
            val low = close - 0.4
            list.add(Candle(time, open, high, low, close, 4_500.0))
            price = close
            time += 900_000L
        }

        val currentEma21 = StrategyEngine.calculateEma(list.map { it.close }, 21).last()
        val bounceOpen = currentEma21 - 0.1
        val bounceLow = currentEma21 - 0.5
        val bounceClose = currentEma21 + 0.8
        val bounceHigh = bounceClose + 0.4
        list.add(Candle(time, bounceOpen, bounceHigh, bounceLow, bounceClose, 7_000.0))
        return list
    }

    private fun buildTrendingCandles(count: Int, startPrice: Double, step: Double): List<Candle> {
        return List(count) { i ->
            val open = startPrice + i * step
            val close = open + step * 0.85
            val high = maxOf(open, close) + kotlin.math.abs(step) * 0.45
            val low = minOf(open, close) - kotlin.math.abs(step) * 0.35
            Candle(
                openTimeMs = i * 14_400_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1_500.0
            )
        }
    }

    /**
     * Constructs a realistic 1h series: uptrend followed by a controlled pullback into EMA(50)
     * cooling RSI(14) into 40..50, finishing with a bullish bounce candle closing above EMA(50).
     */
    private fun buildLongPullback1hSeries(): List<Candle> {
        val list = mutableListOf<Candle>()
        var price = 88_000.0
        var time = 1_700_000_000_000L

        // 80 candles of gradual uptrend
        for (i in 0 until 80) {
            val open = price
            val delta = if (i % 3 == 0) -120.0 else 190.0
            val close = open + delta
            val high = maxOf(open, close) + 180.0
            val low = minOf(open, close) - 180.0
            list.add(Candle(time, open, high, low, close, 1_200.0))
            price = close
            time += 3_600_000L
        }

        // 12 pullback candles easing down toward EMA(50) to cool RSI(14) into 40-50
        for (i in 0 until 12) {
            val open = price
            val delta = if (i % 4 == 3) 90.0 else -240.0
            val close = open + delta
            val high = maxOf(open, close) + 150.0
            val low = minOf(open, close) - 170.0
            list.add(Candle(time, open, high, low, close, 1_100.0))
            price = close
            time += 3_600_000L
        }

        // Compute current EMA(50) so final bounce candle cleanly tests EMA(50) touch & bullish close
        val currentEma50 = StrategyEngine.calculateEma(list.map { it.close }, 50).last()
        val bounceOpen = currentEma50 - 30.0
        val bounceLow = currentEma50 - 140.0
        val bounceClose = currentEma50 + 210.0
        val bounceHigh = bounceClose + 120.0
        list.add(Candle(time, bounceOpen, bounceHigh, bounceLow, bounceClose, 1_800.0))
        return list
    }

    /**
     * Constructs a realistic 1h series: downtrend followed by a controlled rally into EMA(50)
     * warming RSI(14) into 50..60, finishing with a bearish rejection candle closing below EMA(50).
     */
    private fun buildShortPullback1hSeries(): List<Candle> {
        val list = mutableListOf<Candle>()
        var price = 3_900.0
        var time = 1_700_000_000_000L

        // 80 candles of gradual downtrend
        for (i in 0 until 80) {
            val open = price
            val delta = if (i % 3 == 0) 8.0 else -12.0
            val close = open + delta
            val high = maxOf(open, close) + 11.0
            val low = minOf(open, close) - 11.0
            list.add(Candle(time, open, high, low, close, 2_000.0))
            price = close
            time += 3_600_000L
        }

        // 12 pullback rally candles easing up toward EMA(50) to put RSI(14) into 50-60
        for (i in 0 until 12) {
            val open = price
            val delta = if (i % 4 == 3) -6.0 else 15.0
            val close = open + delta
            val high = maxOf(open, close) + 10.0
            val low = minOf(open, close) - 10.0
            list.add(Candle(time, open, high, low, close, 1_900.0))
            price = close
            time += 3_600_000L
        }

        val currentEma50 = StrategyEngine.calculateEma(list.map { it.close }, 50).last()
        val rejectOpen = currentEma50 + 2.0
        val rejectHigh = currentEma50 + 9.0
        val rejectClose = currentEma50 - 12.0
        val rejectLow = rejectClose - 7.0
        list.add(Candle(time, rejectOpen, rejectHigh, rejectLow, rejectClose, 2_400.0))
        return list
    }

    /**
     * Strict v2 scenario: prev2 touches EMA(50) within +0.8*ATR and cools RSI <= 52,
     * prev prints a small consolidation bar above EMA(50), and curr prints a strong bullish bounce
     * pushing RSI into 50..62 (which old Strict rejected, while Strict v2 accepts).
     */
    private fun buildStrictV2Long3BarConsolidationSeries(): List<Candle> {
        val list = buildLongPullback1hSeries().dropLast(1).toMutableList()
        val ema50 = StrategyEngine.calculateEma(list.map { it.close }, 50).last()
        val atr14 = StrategyEngine.calculateAtr(list, 14).last()
        var time = list.last().openTimeMs + 3_600_000L

        // prev2: touches upper pullback band (ema50 + 0.65 * ATR, inside +0.8 * ATR) with RSI <= 52
        val touchClose = ema50 + 0.70 * atr14
        list.add(
            Candle(
                openTimeMs = time,
                open = touchClose + 60.0,
                high = touchClose + 110.0,
                low = ema50 + 0.65 * atr14,
                close = touchClose,
                volume = 1_300.0
            )
        )
        time += 3_600_000L

        // prev: inside/consolidation bar NOT touching EMA(50) band
        val consOpen = ema50 + 0.35 * atr14
        val consClose = ema50 + 0.45 * atr14
        list.add(
            Candle(
                openTimeMs = time,
                open = consOpen,
                high = consClose + 60.0,
                low = ema50 + 0.85 * atr14, // outside +0.8*ATR so only prev2 touched!
                close = consClose,
                volume = 1_100.0
            )
        )
        time += 3_600_000L

        // curr: strong bullish bounce closing above EMA(50) within 1.2*ATR, top 40% close, pushing RSI into ~51..59
        val bounceOpen = consClose
        val bounceClose = ema50 + 1.05 * atr14
        list.add(
            Candle(
                openTimeMs = time,
                open = bounceOpen,
                high = bounceClose + 45.0,
                low = ema50 + 0.85 * atr14,
                close = bounceClose,
                volume = 2_100.0
            )
        )
        return list
    }

    /**
     * Strict v2 SHORT scenario: rally warms RSI >= 48 near EMA(50), followed by a crisp
     * bearish rejection closing below EMA(50) with bounce RSI in (38..50).
     */
    private fun buildStrictV2ShortSeries(): List<Candle> {
        val list = buildShortPullback1hSeries().dropLast(1).toMutableList()
        val ema50 = StrategyEngine.calculateEma(list.map { it.close }, 50).last()
        val atr14 = StrategyEngine.calculateAtr(list, 14).last()
        var time = list.last().openTimeMs + 3_600_000L
        // prev: tags EMA50 zone and starts turning down (keeps prevRsi >= 48)
        list.add(Candle(time, ema50 + 2.0, ema50 + 6.0, ema50 - 9.0, ema50 - 7.0, 1_900.0))
        time += 3_600_000L
        // curr: strong bearish rejection within 1.2*ATR of EMA50 and bottom 40% close, pushing RSI into (38..50)
        val rejectOpen = ema50 - 7.0
        val rejectHigh = ema50 - 3.0
        val rejectClose = ema50 - (1.05 * atr14)
        val rejectLow = rejectClose - 3.0
        list.add(Candle(time, rejectOpen, rejectHigh, rejectLow, rejectClose, 2_600.0))
        return list
    }
}
