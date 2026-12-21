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
        assertTrue("4h ADX should be > 20, was ${result.adx4h}", result.adx4h > 20.0)
        assertTrue("1h RSI should be in 40..50, was ${result.rsi14_1h}", result.rsi14_1h in 40.0..50.0)

        val signal = result.signal
        assertNotNull("Expected valid LONG signal, statusNote=${result.statusNote}", signal)
        signal!!
        assertEquals(TradeDirection.LONG, signal.direction)

        val expectedSlDist = 1.5 * signal.atr14
        assertEquals(signal.entryPrice - expectedSlDist, signal.stopLossPrice, 0.01)
        assertEquals(signal.entryPrice + expectedSlDist * 1.5, signal.tp1Price, 0.01)
        assertEquals(signal.entryPrice + expectedSlDist * 2.5, signal.tp2Price, 0.01)
        assertEquals(signal.entryPrice + expectedSlDist * 4.0, signal.tp3Price, 0.01)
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
        assertTrue("4h ADX should be > 20, was ${result.adx4h}", result.adx4h > 20.0)
        assertTrue("1h RSI should be in 50..60, was ${result.rsi14_1h}", result.rsi14_1h in 50.0..60.0)

        val signal = result.signal
        assertNotNull("Expected valid SHORT signal, statusNote=${result.statusNote}", signal)
        signal!!
        assertEquals(TradeDirection.SHORT, signal.direction)

        val expectedSlDist = 1.5 * signal.atr14
        assertEquals(signal.entryPrice + expectedSlDist, signal.stopLossPrice, 0.01)
        assertEquals(signal.entryPrice - expectedSlDist * 1.5, signal.tp1Price, 0.01)
        assertEquals(signal.entryPrice - expectedSlDist * 2.5, signal.tp2Price, 0.01)
        assertEquals(signal.entryPrice - expectedSlDist * 4.0, signal.tp3Price, 0.01)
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
}
