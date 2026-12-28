package com.cftx.terminal.domain.engine

import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.local.StrategyFilterMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class TrendBias {
    BULLISH,
    BEARISH,
    NEUTRAL
}

enum class ManualSlBasis(val label: String, val fixedPercent: Double?) {
    ATR("ATR 1.5x", null),
    FIXED_1_5("1.5%", 1.5),
    FIXED_2_0("2.0%", 2.0),
    FIXED_3_0("3.0%", 3.0)
}

data class StrategySignal(
    val symbol: String,
    val baseAsset: String,
    val direction: TradeDirection,
    val strategyName: String,
    val entryPrice: Double,
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val atr14: Double,
    val rsi14: Double,
    val adx4h: Double,
    val ema50_1h: Double,
    val ema200_4h: Double,
    val primaryRiskReward: Double,
    val generatedAtMs: Long
)

data class PairScanResult(
    val symbol: String,
    val baseAsset: String,
    val lastClose1h: Double,
    val trend4h: TrendBias,
    val adx4h: Double,
    val ema200_4h: Double,
    val ema50_1h: Double,
    val rsi14_1h: Double,
    val atr14_1h: Double,
    val signal: StrategySignal?,
    val statusNote: String,
    val filterMode: StrategyFilterMode = StrategyFilterMode.STRICT
)

/**
 * Internal "Trend + Pullback" Strategy Engine operating on Bybit V5 linear klines.
 * Supports two modes:
 * - STRICT (v2): 4h EMA(200) + ADX(14) > 18, 1h EMA(50) pullback (+0.8/-1.5 ATR over last 3 candles),
 *                2-step RSI(14) cooldown (prev/prev2 <= 52 LONG / >= 48 SHORT & bounce < 62 / > 38), R:R >= 1:2.0
 * - BALANCED:    1h EMA(100) + ADX(14) > 15, 15m EMA(21) pullback, RSI 35-65, R:R >= 1:1.5
 */
class StrategyEngine {

    /**
     * Evaluates a pair using the default STRICT (1h / 4h) filter rules.
     */
    fun evaluatePair(
        symbol: String,
        candles1h: List<Candle>,
        candles4h: List<Candle>,
        equityUsdt: Double = 10_482.50,
        availableBalanceUsdt: Double = 9_210.00,
        riskPercent: Double = 1.0,
        leverage: Int = 10,
        minRiskReward: Double = MIN_PRIMARY_RR,
        btcTrendBias: TrendBias? = null,
        enforceBtcAlignment: Boolean = false,
        entryOrderType: EntryOrderType = EntryOrderType.LIMIT_MAKER,
        nowMs: Long = System.currentTimeMillis()
    ): PairScanResult {
        return evaluatePairWithMode(
            symbol = symbol,
            entryCandles = candles1h,
            trendCandles = candles4h,
            mode = StrategyFilterMode.STRICT,
            equityUsdt = equityUsdt,
            availableBalanceUsdt = availableBalanceUsdt,
            riskPercent = riskPercent,
            leverage = leverage,
            minRiskRewardOverride = minRiskReward,
            btcTrendBias = btcTrendBias,
            enforceBtcAlignment = enforceBtcAlignment,
            entryOrderType = entryOrderType,
            nowMs = nowMs
        )
    }

    /**
     * Evaluates a pair under either STRICT (1h entry / 4h trend) or BALANCED (15m entry / 1h trend).
     */
    fun evaluatePairWithMode(
        symbol: String,
        entryCandles: List<Candle>,
        trendCandles: List<Candle>,
        mode: StrategyFilterMode,
        equityUsdt: Double = 10_482.50,
        availableBalanceUsdt: Double = 9_210.00,
        riskPercent: Double = 1.0,
        leverage: Int = 10,
        minRiskRewardOverride: Double? = null,
        btcTrendBias: TrendBias? = null,
        enforceBtcAlignment: Boolean = false,
        entryOrderType: EntryOrderType = EntryOrderType.LIMIT_MAKER,
        nowMs: Long = System.currentTimeMillis()
    ): PairScanResult {
        val baseAsset = symbol.removeSuffix("USDT")

        val trendEmaPeriod = when (mode) {
            StrategyFilterMode.STRICT -> EMA_4H_PERIOD
            StrategyFilterMode.BALANCED -> BALANCED_TREND_EMA_PERIOD
        }
        val entryEmaPeriod = when (mode) {
            StrategyFilterMode.STRICT -> EMA_1H_PERIOD
            StrategyFilterMode.BALANCED -> BALANCED_ENTRY_EMA_PERIOD
        }
        val minEntryCandles = when (mode) {
            StrategyFilterMode.STRICT -> MIN_1H_CANDLES
            StrategyFilterMode.BALANCED -> BALANCED_MIN_ENTRY_CANDLES
        }
        val minAdx = when (mode) {
            StrategyFilterMode.STRICT -> MIN_ADX_TREND
            StrategyFilterMode.BALANCED -> BALANCED_MIN_ADX_TREND
        }
        val minRr = minRiskRewardOverride ?: when (mode) {
            StrategyFilterMode.STRICT -> MIN_PRIMARY_RR
            StrategyFilterMode.BALANCED -> BALANCED_MIN_RR
        }
        val trendTfLabel = if (mode == StrategyFilterMode.STRICT) "4h" else "1h"
        val entryTfLabel = if (mode == StrategyFilterMode.STRICT) "1h" else "15m"

        if (trendCandles.size < trendEmaPeriod || entryCandles.size < minEntryCandles) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = entryCandles.lastOrNull()?.close ?: 0.0,
                trend4h = TrendBias.NEUTRAL,
                adx4h = 0.0,
                ema200_4h = 0.0,
                ema50_1h = 0.0,
                rsi14_1h = 0.0,
                atr14_1h = 0.0,
                signal = null,
                statusNote = "Insufficient candle history (need ${trendEmaPeriod}x $trendTfLabel, ${minEntryCandles}x $entryTfLabel)",
                filterMode = mode
            )
        }

        // Trend Filter: EMA(200)+ADX>20 on 4h (STRICT) OR EMA(100)+ADX>15 on 1h (BALANCED)
        val trendCloses = trendCandles.map { it.close }
        val trendEmaSeries = calculateEma(trendCloses, trendEmaPeriod)
        val trendAdxSeries = calculateAdx(trendCandles, INDICATOR_PERIOD)

        val lastTrendClose = trendCloses.last()
        val trendEma = trendEmaSeries.last()
        val trendAdx = trendAdxSeries.last()

        val trendBias = when {
            trendEma.isNaN() || trendAdx.isNaN() -> TrendBias.NEUTRAL
            trendAdx > minAdx && lastTrendClose > trendEma -> TrendBias.BULLISH
            trendAdx > minAdx && lastTrendClose < trendEma -> TrendBias.BEARISH
            else -> TrendBias.NEUTRAL
        }

        // Entry Indicators: EMA(50)/EMA(21), RSI(14), ATR(14)
        val entryCloses = entryCandles.map { it.close }
        val entryEmaSeries = calculateEma(entryCloses, entryEmaPeriod)
        val entryRsiSeries = calculateRsi(entryCloses, INDICATOR_PERIOD)
        val entryAtrSeries = calculateAtr(entryCandles, INDICATOR_PERIOD)

        val signalCandle = entryCandles.last()
        val prevCandle = entryCandles[entryCandles.lastIndex - 1]
        val prev2Candle = entryCandles[entryCandles.lastIndex - 2]
        val entryEma = entryEmaSeries.last()
        val entryRsi = entryRsiSeries.last()
        val prevRsi = entryRsiSeries[entryRsiSeries.lastIndex - 1]
        val prev2Rsi = entryRsiSeries[entryRsiSeries.lastIndex - 2]
        val entryAtr = entryAtrSeries.last()

        if (entryEma.isNaN() || entryRsi.isNaN() || entryAtr.isNaN() || entryAtr <= 0.0) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx.safeValue(),
                ema200_4h = trendEma.safeValue(),
                ema50_1h = entryEma.safeValue(),
                rsi14_1h = entryRsi.safeValue(),
                atr14_1h = entryAtr.safeValue(),
                signal = null,
                statusNote = "Warming up indicators",
                filterMode = mode
            )
        }

        if (trendBias == TrendBias.NEUTRAL) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "$trendTfLabel ADX ${"%.1f".format(trendAdx)} ≤ ${minAdx.toInt()} (ranging)",
                filterMode = mode
            )
        }

        val direction = if (trendBias == TrendBias.BULLISH) TradeDirection.LONG else TradeDirection.SHORT

        // Optional BTC Trend Alignment Filter for altcoins (never blocks BTCUSDT itself)
        if (enforceBtcAlignment && !isAlignedWithBtc(symbol, direction, btcTrendBias)) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Blocked by BTC alignment (BTC is ${btcTrendBias?.name ?: "NEUTRAL"})",
                filterMode = mode
            )
        }

        val upperMult = if (mode == StrategyFilterMode.STRICT) PULLBACK_UPPER_ATR_MULT else BALANCED_PULLBACK_UPPER_ATR_MULT
        val lowerMult = PULLBACK_LOWER_ATR_MULT
        val pullbackCandles = if (mode == StrategyFilterMode.STRICT) {
            listOf(signalCandle, prevCandle, prev2Candle)
        } else {
            listOf(signalCandle, prevCandle)
        }

        val touchedEmaZone = when (direction) {
            TradeDirection.LONG -> {
                val upper = entryEma + (upperMult * entryAtr)
                val lower = entryEma - (lowerMult * entryAtr)
                pullbackCandles.any { it.low <= upper && it.low >= lower }
            }
            TradeDirection.SHORT -> {
                val lower = entryEma - (upperMult * entryAtr)
                val upper = entryEma + (lowerMult * entryAtr)
                pullbackCandles.any { it.high >= lower && it.high <= upper }
            }
        }

        if (!touchedEmaZone) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Waiting for $entryTfLabel pullback to EMA($entryEmaPeriod)",
                filterMode = mode
            )
        }

        val rsiInZone = when (mode) {
            StrategyFilterMode.STRICT -> when (direction) {
                TradeDirection.LONG -> {
                    val pullbackCooled = (!prevRsi.isNaN() && prevRsi <= STRICT_LONG_PULLBACK_RSI_MAX) ||
                        (!prev2Rsi.isNaN() && prev2Rsi <= STRICT_LONG_PULLBACK_RSI_MAX)
                    pullbackCooled && entryRsi < STRICT_LONG_BOUNCE_RSI_MAX
                }
                TradeDirection.SHORT -> {
                    val pullbackWarmed = (!prevRsi.isNaN() && prevRsi >= STRICT_SHORT_PULLBACK_RSI_MIN) ||
                        (!prev2Rsi.isNaN() && prev2Rsi >= STRICT_SHORT_PULLBACK_RSI_MIN)
                    pullbackWarmed && entryRsi > STRICT_SHORT_BOUNCE_RSI_MIN
                }
            }
            StrategyFilterMode.BALANCED -> entryRsi in BALANCED_RSI_MIN..BALANCED_RSI_MAX
        }

        if (!rsiInZone) {
            val expectedBand = when (mode) {
                StrategyFilterMode.STRICT -> if (direction == TradeDirection.LONG) {
                    "pullback ≤ 52 & bounce < 62"
                } else {
                    "pullback ≥ 48 & bounce > 38"
                }
                StrategyFilterMode.BALANCED -> "35–65"
            }
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "$entryTfLabel RSI ${"%.1f".format(entryRsi)} outside $expectedBand zone",
                filterMode = mode
            )
        }

        val bounceConfirmed = when (direction) {
            TradeDirection.LONG -> signalCandle.close > signalCandle.open && signalCandle.close >= entryEma
            TradeDirection.SHORT -> signalCandle.close < signalCandle.open && signalCandle.close <= entryEma
        }

        if (!bounceConfirmed) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Awaiting ${direction.name} bounce close vs EMA($entryEmaPeriod)",
                filterMode = mode
            )
        }

        // Candle Quality 1: Close Location (must close in top 40% for LONG / bottom 40% for SHORT)
        if (!passesCloseLocationFilter(signalCandle, direction)) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Rejected: weak bounce wick (close outside 40% range)",
                filterMode = mode
            )
        }

        // Candle Quality 2: Anti-chasing (entry close must stay within 1.2 * ATR of entry EMA)
        if (!passesAntiChasingFilter(signalCandle.close, entryEma, entryAtr, direction)) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Rejected: anti-chasing (> 1.2×ATR from EMA($entryEmaPeriod))",
                filterMode = mode
            )
        }

        // Compute Structural SL behind pullback wick, then enforce minimum SL floor (1.2% BTC/ETH, 1.5% alts)
        val entryPrice = signalCandle.close
        val slDistance = calculateEffectiveSlDistance(
            symbol = symbol,
            entryPrice = entryPrice,
            direction = direction,
            entryAtr = entryAtr,
            pullbackCandles = pullbackCandles
        )
        val tp1Mult = TP1_RR
        val tp2Mult = if (mode == StrategyFilterMode.STRICT) TP2_RR else BALANCED_TP2_RR
        val tp3Mult = if (mode == StrategyFilterMode.STRICT) TP3_RR else BALANCED_TP3_RR

        val stopLossPrice = when (direction) {
            TradeDirection.LONG -> entryPrice - slDistance
            TradeDirection.SHORT -> entryPrice + slDistance
        }
        val tp1Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * tp1Mult
            TradeDirection.SHORT -> entryPrice - slDistance * tp1Mult
        }
        val tp2Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * tp2Mult
            TradeDirection.SHORT -> entryPrice - slDistance * tp2Mult
        }
        val tp3Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * tp3Mult
            TradeDirection.SHORT -> entryPrice - slDistance * tp3Mult
        }

        val primaryTarget = if (mode == StrategyFilterMode.STRICT) tp2Price else tp1Price
        val primaryRr = RiskCalculations.calculateRiskRewardRatio(entryPrice, stopLossPrice, primaryTarget)
        if (primaryRr < minRr - 1e-6) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Rejected: R:R ${"%.2f".format(primaryRr)} < 1:${"%.1f".format(minRr)}",
                filterMode = mode
            )
        }

        val headlineTp = tp2Price
        val headlineRr = RiskCalculations.calculateRiskRewardRatio(entryPrice, stopLossPrice, headlineTp)

        val riskCheck = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = equityUsdt,
                availableBalanceUsdt = availableBalanceUsdt,
                riskPercent = riskPercent,
                entryPrice = entryPrice,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = headlineTp,
                leverage = leverage,
                direction = direction,
                symbol = symbol,
                entryOrderType = entryOrderType
            )
        )

        if (!riskCheck.hasValidStopLoss || !riskCheck.isLiquidationSafe) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Rejected: unsafe isolated liquidation at ${leverage}X",
                filterMode = mode
            )
        }

        if (!riskCheck.isFeeAcceptable) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trendBias,
                adx4h = trendAdx,
                ema200_4h = trendEma,
                ema50_1h = entryEma,
                rsi14_1h = entryRsi,
                atr14_1h = entryAtr,
                signal = null,
                statusNote = "Rejected: ${riskCheck.feeWarning ?: "Fee too high relative to risk"}",
                filterMode = mode
            )
        }

        val strategyLabel = when (mode) {
            StrategyFilterMode.STRICT -> "Trend + Pullback (1h / 4h)"
            StrategyFilterMode.BALANCED -> "Balanced Pullback (15m / 1h)"
        }

        val signal = StrategySignal(
            symbol = symbol,
            baseAsset = baseAsset,
            direction = direction,
            strategyName = strategyLabel,
            entryPrice = entryPrice,
            stopLossPrice = stopLossPrice,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            atr14 = entryAtr,
            rsi14 = entryRsi,
            adx4h = trendAdx,
            ema50_1h = entryEma,
            ema200_4h = trendEma,
            primaryRiskReward = headlineRr,
            generatedAtMs = nowMs
        )

        return PairScanResult(
            symbol = symbol,
            baseAsset = baseAsset,
            lastClose1h = signalCandle.close,
            trend4h = trendBias,
            adx4h = trendAdx,
            ema200_4h = trendEma,
            ema50_1h = entryEma,
            rsi14_1h = entryRsi,
            atr14_1h = entryAtr,
            signal = signal,
            statusNote = "SIGNAL ACTIVE: ${direction.name} • R:R 1:${"%.1f".format(headlineRr)}",
            filterMode = mode
        )
    }

    private fun Double.safeValue(): Double = if (isNaN() || isInfinite()) 0.0 else this

    companion object {
        const val EMA_1H_PERIOD = 50
        const val EMA_4H_PERIOD = 200
        const val INDICATOR_PERIOD = 14
        const val MIN_1H_CANDLES = 60
        const val MIN_ADX_TREND = 18.0

        const val BALANCED_TREND_EMA_PERIOD = 100
        const val BALANCED_ENTRY_EMA_PERIOD = 21
        const val BALANCED_MIN_ENTRY_CANDLES = 35
        const val BALANCED_MIN_ADX_TREND = 15.0
        const val BALANCED_RSI_MIN = 35.0
        const val BALANCED_RSI_MAX = 65.0
        const val BALANCED_PULLBACK_UPPER_ATR_MULT = 0.65
        const val BALANCED_MIN_RR = 1.5
        const val BALANCED_TP2_RR = 2.0
        const val BALANCED_TP3_RR = 3.0

        // Strict v2 two-step RSI(14) thresholds:
        // pullback candle (prev or prev2) cools down, bounce candle is not overbought/oversold
        const val STRICT_LONG_PULLBACK_RSI_MAX = 52.0
        const val STRICT_LONG_BOUNCE_RSI_MAX = 62.0
        const val STRICT_SHORT_PULLBACK_RSI_MIN = 48.0
        const val STRICT_SHORT_BOUNCE_RSI_MIN = 38.0

        const val PULLBACK_UPPER_ATR_MULT = 0.8
        const val PULLBACK_LOWER_ATR_MULT = 1.5

        // Candle Quality & Structural SL parameters
        const val CLOSE_LOCATION_MIN_RATIO = 0.60 // top 40% for LONG / bottom 40% for SHORT
        const val ANTI_CHASING_MAX_ATR_MULT = 1.2
        const val STRUCTURAL_SL_WICK_BUFFER_ATR = 0.25
        const val STRUCTURAL_SL_MAX_ATR_MULT = 2.2

        const val SL_ATR_MULT = 1.5
        const val MIN_SL_FLOOR_MAJOR_RATIO = 0.012 // 1.2% for BTCUSDT & ETHUSDT
        const val MIN_SL_FLOOR_ALT_RATIO = 0.015   // 1.5% for all other altcoins
        const val TP1_RR = 1.5
        const val TP2_RR = 2.5
        const val TP3_RR = 4.0
        const val MIN_PRIMARY_RR = 2.0

        /**
         * Returns the minimum SL distance ratio from entry price:
         * 1.2% for BTCUSDT and ETHUSDT, 1.5% for all other altcoins.
         */
        fun minSlFloorRatioForSymbol(symbol: String): Double {
            val norm = symbol.trim().uppercase(Locale.US)
            return if (norm == "BTCUSDT" || norm == "ETHUSDT") {
                MIN_SL_FLOOR_MAJOR_RATIO
            } else {
                MIN_SL_FLOOR_ALT_RATIO
            }
        }

        fun calculateMinimumSlDistance(symbol: String, entryPrice: Double): Double {
            if (entryPrice <= 0.0) return 0.0
            return entryPrice * minSlFloorRatioForSymbol(symbol)
        }

        /**
         * Combines Structural SL behind pullback wick with the mandatory minimum SL floor:
         * `max(structuralSlDistance, minSlFloorDistance)` so quiet-market setups never use
         * ultra-narrow 0.35%–0.53% stop-losses.
         */
        fun calculateEffectiveSlDistance(
            symbol: String,
            entryPrice: Double,
            direction: TradeDirection,
            entryAtr: Double,
            pullbackCandles: List<Candle>
        ): Double {
            val structural = calculateStructuralSlDistance(
                entryPrice = entryPrice,
                direction = direction,
                entryAtr = entryAtr,
                pullbackCandles = pullbackCandles
            )
            val floor = calculateMinimumSlDistance(symbol, entryPrice)
            return max(structural, floor)
        }

        /**
         * Computes BTCUSDT higher-timeframe trend bias for altcoin alignment filtering.
         */
        fun evaluateTrendBias(
            trendCandles: List<Candle>,
            mode: StrategyFilterMode
        ): TrendBias {
            val emaPeriod = if (mode == StrategyFilterMode.STRICT) EMA_4H_PERIOD else BALANCED_TREND_EMA_PERIOD
            val minAdx = if (mode == StrategyFilterMode.STRICT) MIN_ADX_TREND else BALANCED_MIN_ADX_TREND
            if (trendCandles.size < emaPeriod) return TrendBias.NEUTRAL

            val closes = trendCandles.map { it.close }
            val ema = calculateEma(closes, emaPeriod).last()
            val adx = calculateAdx(trendCandles, INDICATOR_PERIOD).last()
            val lastClose = closes.last()
            return when {
                ema.isNaN() || adx.isNaN() -> TrendBias.NEUTRAL
                adx > minAdx && lastClose > ema -> TrendBias.BULLISH
                adx > minAdx && lastClose < ema -> TrendBias.BEARISH
                else -> TrendBias.NEUTRAL
            }
        }

        /**
         * Returns true if [symbol] trade [direction] aligns with [btcTrendBias].
         * BTCUSDT itself is never blocked; NEUTRAL/null BTC allows both directions.
         */
        fun isAlignedWithBtc(
            symbol: String,
            direction: TradeDirection,
            btcTrendBias: TrendBias?
        ): Boolean {
            if (symbol.trim().equals("BTCUSDT", ignoreCase = true)) return true
            if (btcTrendBias == null || btcTrendBias == TrendBias.NEUTRAL) return true
            return when (direction) {
                TradeDirection.LONG -> btcTrendBias != TrendBias.BEARISH
                TradeDirection.SHORT -> btcTrendBias != TrendBias.BULLISH
            }
        }

        /**
         * Close Location quality guard:
         * LONG candle must close in the top 40% of its range; SHORT in the bottom 40%.
         */
        fun passesCloseLocationFilter(candle: Candle, direction: TradeDirection): Boolean {
            val range = candle.high - candle.low
            if (range <= 0.0) return false
            val strength = when (direction) {
                TradeDirection.LONG -> (candle.close - candle.low) / range
                TradeDirection.SHORT -> (candle.high - candle.close) / range
            }
            return strength >= CLOSE_LOCATION_MIN_RATIO
        }

        /**
         * Anti-chasing guard: bounce close must not extend more than 1.2 * ATR away from entry EMA.
         */
        fun passesAntiChasingFilter(
            closePrice: Double,
            entryEma: Double,
            entryAtr: Double,
            direction: TradeDirection
        ): Boolean {
            if (entryAtr <= 0.0) return false
            val extension = when (direction) {
                TradeDirection.LONG -> closePrice - entryEma
                TradeDirection.SHORT -> entryEma - closePrice
            }
            return extension <= (ANTI_CHASING_MAX_ATR_MULT * entryAtr)
        }

        /**
         * Structural Stop-Loss behind the pullback swing wick:
         * `max(1.5 * ATR, pullbackLow/High ± 0.25 * ATR)` capped at `2.2 * ATR`.
         */
        fun calculateStructuralSlDistance(
            entryPrice: Double,
            direction: TradeDirection,
            entryAtr: Double,
            pullbackCandles: List<Candle>
        ): Double {
            val baseAtrSl = SL_ATR_MULT * entryAtr
            val maxAtrSl = STRUCTURAL_SL_MAX_ATR_MULT * entryAtr
            if (pullbackCandles.isEmpty() || entryAtr <= 0.0) return baseAtrSl

            val structuralDist = when (direction) {
                TradeDirection.LONG -> {
                    val pullbackLow = pullbackCandles.minOf { it.low }
                    val slPrice = pullbackLow - (STRUCTURAL_SL_WICK_BUFFER_ATR * entryAtr)
                    (entryPrice - slPrice).coerceAtLeast(0.0)
                }
                TradeDirection.SHORT -> {
                    val pullbackHigh = pullbackCandles.maxOf { it.high }
                    val slPrice = pullbackHigh + (STRUCTURAL_SL_WICK_BUFFER_ATR * entryAtr)
                    (slPrice - entryPrice).coerceAtLeast(0.0)
                }
            }
            return max(baseAtrSl, structuralDist).coerceAtMost(maxAtrSl)
        }

        /**
         * Calculates automatic Stop-Loss (ATR-based or fixed %) and Multi-TP levels for Manual Trade entry.
         */
        fun buildManualTradeLevels(
            entryPrice: Double,
            direction: TradeDirection,
            atr14: Double?,
            slBasis: ManualSlBasis,
            targetRr: Double,
            symbol: String = ""
        ): ManualTradeLevels {
            val safeEntry = entryPrice.coerceAtLeast(0.0001)
            var floorApplied = false
            var floorPercent: Double? = null
            val slDistance = when (slBasis) {
                ManualSlBasis.ATR -> {
                    val validAtr = atr14?.takeIf { it > 0.0 && !it.isNaN() }
                    val atrSl = if (validAtr != null) SL_ATR_MULT * validAtr else safeEntry * 0.02
                    if (symbol.isNotBlank()) {
                        val minDist = calculateMinimumSlDistance(symbol, safeEntry)
                        if (minDist > atrSl) {
                            floorApplied = true
                            floorPercent = minSlFloorRatioForSymbol(symbol) * 100.0
                            minDist
                        } else {
                            atrSl
                        }
                    } else {
                        atrSl
                    }
                }
                else -> {
                    val pct = slBasis.fixedPercent ?: 2.0
                    safeEntry * (pct / 100.0)
                }
            }.coerceAtLeast(safeEntry * 0.002)

            val rr = targetRr.coerceIn(1.5, 4.0)
            val tp1Mult = minOf(1.5, rr)
            val tp2Mult = rr
            val tp3Mult = maxOf(rr + 1.0, 3.0)

            return when (direction) {
                TradeDirection.LONG -> ManualTradeLevels(
                    stopLossPrice = (safeEntry - slDistance).coerceAtLeast(safeEntry * 0.05),
                    tp1Price = safeEntry + slDistance * tp1Mult,
                    tp2Price = safeEntry + slDistance * tp2Mult,
                    tp3Price = safeEntry + slDistance * tp3Mult,
                    slFloorApplied = floorApplied,
                    appliedFloorPercent = floorPercent
                )
                TradeDirection.SHORT -> ManualTradeLevels(
                    stopLossPrice = safeEntry + slDistance,
                    tp1Price = (safeEntry - slDistance * tp1Mult).coerceAtLeast(safeEntry * 0.05),
                    tp2Price = (safeEntry - slDistance * tp2Mult).coerceAtLeast(safeEntry * 0.05),
                    tp3Price = (safeEntry - slDistance * tp3Mult).coerceAtLeast(safeEntry * 0.05),
                    slFloorApplied = floorApplied,
                    appliedFloorPercent = floorPercent
                )
            }
        }

        /**
         * Exponential Moving Average seeded with SMA of the first [period] values.
         */
        fun calculateEma(values: List<Double>, period: Int): List<Double> {
            val result = MutableList(values.size) { Double.NaN }
            if (period <= 0 || values.size < period) return result

            var sum = 0.0
            for (i in 0 until period) {
                sum += values[i]
            }
            var prevEma = sum / period
            result[period - 1] = prevEma

            val multiplier = 2.0 / (period + 1).toDouble()
            for (i in period until values.size) {
                val current = (values[i] - prevEma) * multiplier + prevEma
                result[i] = current
                prevEma = current
            }
            return result
        }

        /**
         * Wilder's Relative Strength Index (RSI).
         */
        fun calculateRsi(closes: List<Double>, period: Int = INDICATOR_PERIOD): List<Double> {
            val result = MutableList(closes.size) { Double.NaN }
            if (period <= 0 || closes.size <= period) return result

            var gainSum = 0.0
            var lossSum = 0.0
            for (i in 1..period) {
                val delta = closes[i] - closes[i - 1]
                if (delta > 0.0) gainSum += delta else lossSum += abs(delta)
            }

            var avgGain = gainSum / period
            var avgLoss = lossSum / period
            result[period] = computeRsiFromAverages(avgGain, avgLoss)

            for (i in (period + 1) until closes.size) {
                val delta = closes[i] - closes[i - 1]
                val gain = if (delta > 0.0) delta else 0.0
                val loss = if (delta < 0.0) abs(delta) else 0.0

                avgGain = ((avgGain * (period - 1)) + gain) / period
                avgLoss = ((avgLoss * (period - 1)) + loss) / period
                result[i] = computeRsiFromAverages(avgGain, avgLoss)
            }
            return result
        }

        private fun computeRsiFromAverages(avgGain: Double, avgLoss: Double): Double {
            if (avgLoss == 0.0 && avgGain == 0.0) return 50.0
            if (avgLoss == 0.0) return 100.0
            val rs = avgGain / avgLoss
            return 100.0 - (100.0 / (1.0 + rs))
        }

        /**
         * Wilder's Average True Range (ATR).
         */
        fun calculateAtr(candles: List<Candle>, period: Int = INDICATOR_PERIOD): List<Double> {
            val result = MutableList(candles.size) { Double.NaN }
            if (period <= 0 || candles.size < period) return result

            val trueRanges = DoubleArray(candles.size)
            trueRanges[0] = candles[0].high - candles[0].low
            for (i in 1 until candles.size) {
                val c = candles[i]
                val prevClose = candles[i - 1].close
                val hl = c.high - c.low
                val hc = abs(c.high - prevClose)
                val lc = abs(c.low - prevClose)
                trueRanges[i] = max(hl, max(hc, lc))
            }

            var sumTr = 0.0
            for (i in 0 until period) {
                sumTr += trueRanges[i]
            }
            var prevAtr = sumTr / period
            result[period - 1] = prevAtr

            for (i in period until candles.size) {
                val current = ((prevAtr * (period - 1)) + trueRanges[i]) / period
                result[i] = current
                prevAtr = current
            }
            return result
        }

        /**
         * Wilder's Average Directional Index (ADX).
         */
        fun calculateAdx(candles: List<Candle>, period: Int = INDICATOR_PERIOD): List<Double> {
            val n = candles.size
            val result = MutableList(n) { Double.NaN }
            if (period <= 0 || n < (2 * period)) return result

            val tr = DoubleArray(n)
            val plusDm = DoubleArray(n)
            val minusDm = DoubleArray(n)

            for (i in 1 until n) {
                val curr = candles[i]
                val prev = candles[i - 1]

                val hl = curr.high - curr.low
                val hc = abs(curr.high - prev.close)
                val lc = abs(curr.low - prev.close)
                tr[i] = max(hl, max(hc, lc))

                val upMove = curr.high - prev.high
                val downMove = prev.low - curr.low
                plusDm[i] = if (upMove > downMove && upMove > 0.0) upMove else 0.0
                minusDm[i] = if (downMove > upMove && downMove > 0.0) downMove else 0.0
            }

            var smoothTr = 0.0
            var smoothPlusDm = 0.0
            var smoothMinusDm = 0.0
            for (i in 1..period) {
                smoothTr += tr[i]
                smoothPlusDm += plusDm[i]
                smoothMinusDm += minusDm[i]
            }

            val dxValues = DoubleArray(n) { Double.NaN }
            dxValues[period] = computeDx(smoothTr, smoothPlusDm, smoothMinusDm)

            for (i in (period + 1) until n) {
                smoothTr = smoothTr - (smoothTr / period) + tr[i]
                smoothPlusDm = smoothPlusDm - (smoothPlusDm / period) + plusDm[i]
                smoothMinusDm = smoothMinusDm - (smoothMinusDm / period) + minusDm[i]
                dxValues[i] = computeDx(smoothTr, smoothPlusDm, smoothMinusDm)
            }

            val firstAdxIndex = 2 * period - 1
            if (firstAdxIndex >= n) return result

            var dxSum = 0.0
            for (i in period..firstAdxIndex) {
                dxSum += dxValues[i]
            }
            var prevAdx = dxSum / period
            result[firstAdxIndex] = prevAdx

            for (i in (firstAdxIndex + 1) until n) {
                val currentAdx = ((prevAdx * (period - 1)) + dxValues[i]) / period
                result[i] = currentAdx
                prevAdx = currentAdx
            }

            return result
        }

        private fun computeDx(smoothTr: Double, smoothPlusDm: Double, smoothMinusDm: Double): Double {
            if (smoothTr <= 0.0) return 0.0
            val plusDi = 100.0 * (smoothPlusDm / smoothTr)
            val minusDi = 100.0 * (smoothMinusDm / smoothTr)
            val diSum = plusDi + minusDi
            if (diSum <= 0.0) return 0.0
            return 100.0 * (abs(plusDi - minusDi) / diSum)
        }
    }
}

data class ManualTradeLevels(
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val slFloorApplied: Boolean = false,
    val appliedFloorPercent: Double? = null
)
