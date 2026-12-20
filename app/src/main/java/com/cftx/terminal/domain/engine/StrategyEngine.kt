package com.cftx.terminal.domain.engine

import com.cftx.terminal.data.api.Candle
import kotlin.math.abs
import kotlin.math.max

enum class TrendBias {
    BULLISH,
    BEARISH,
    NEUTRAL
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
    val statusNote: String
)

/**
 * Internal "Trend + Pullback" v1.0 Strategy Engine operating on Bybit V5 4h + 1h linear klines.
 * Pure Kotlin indicators: EMA(50), EMA(200), RSI(14), ATR(14), ADX(14).
 */
class StrategyEngine {

    fun evaluatePair(
        symbol: String,
        candles1h: List<Candle>,
        candles4h: List<Candle>,
        equityUsdt: Double = 10_482.50,
        availableBalanceUsdt: Double = 9_210.00,
        riskPercent: Double = 1.0,
        leverage: Int = 10,
        minRiskReward: Double = MIN_PRIMARY_RR,
        nowMs: Long = System.currentTimeMillis()
    ): PairScanResult {
        val baseAsset = symbol.removeSuffix("USDT")

        if (candles4h.size < EMA_4H_PERIOD || candles1h.size < MIN_1H_CANDLES) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = candles1h.lastOrNull()?.close ?: 0.0,
                trend4h = TrendBias.NEUTRAL,
                adx4h = 0.0,
                ema200_4h = 0.0,
                ema50_1h = 0.0,
                rsi14_1h = 0.0,
                atr14_1h = 0.0,
                signal = null,
                statusNote = "Insufficient candle history (need 200x 4h, 60x 1h)"
            )
        }

        // 4h Trend Filter: EMA(200) + ADX(14) > 20
        val closes4h = candles4h.map { it.close }
        val ema200Series4h = calculateEma(closes4h, EMA_4H_PERIOD)
        val adxSeries4h = calculateAdx(candles4h, INDICATOR_PERIOD)

        val lastClose4h = closes4h.last()
        val ema200_4h = ema200Series4h.last()
        val adx4h = adxSeries4h.last()

        val trend4h = when {
            ema200_4h.isNaN() || adx4h.isNaN() -> TrendBias.NEUTRAL
            adx4h > MIN_ADX_TREND && lastClose4h > ema200_4h -> TrendBias.BULLISH
            adx4h > MIN_ADX_TREND && lastClose4h < ema200_4h -> TrendBias.BEARISH
            else -> TrendBias.NEUTRAL
        }

        // 1h Entry Indicators: EMA(50), RSI(14), ATR(14)
        val closes1h = candles1h.map { it.close }
        val ema50Series1h = calculateEma(closes1h, EMA_1H_PERIOD)
        val rsiSeries1h = calculateRsi(closes1h, INDICATOR_PERIOD)
        val atrSeries1h = calculateAtr(candles1h, INDICATOR_PERIOD)

        val signalCandle = candles1h.last()
        val prevCandle = candles1h[candles1h.lastIndex - 1]
        val ema50_1h = ema50Series1h.last()
        val rsi14_1h = rsiSeries1h.last()
        val atr14_1h = atrSeries1h.last()

        if (ema50_1h.isNaN() || rsi14_1h.isNaN() || atr14_1h.isNaN() || atr14_1h <= 0.0) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h.safeValue(),
                ema200_4h = ema200_4h.safeValue(),
                ema50_1h = ema50_1h.safeValue(),
                rsi14_1h = rsi14_1h.safeValue(),
                atr14_1h = atr14_1h.safeValue(),
                signal = null,
                statusNote = "Warming up indicators"
            )
        }

        if (trend4h == TrendBias.NEUTRAL) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "4h ADX ${"%.1f".format(adx4h)} ≤ 20 (ranging)"
            )
        }

        val direction = if (trend4h == TrendBias.BULLISH) TradeDirection.LONG else TradeDirection.SHORT

        // 1h Pullback to EMA(50) zone + RSI(14) cooldown + Bounce candle in trend direction
        val pullbackZoneUpper = ema50_1h + (PULLBACK_UPPER_ATR_MULT * atr14_1h)
        val pullbackZoneLower = ema50_1h - (PULLBACK_LOWER_ATR_MULT * atr14_1h)

        val touchedEma50Zone = when (direction) {
            TradeDirection.LONG -> {
                val currTouch = signalCandle.low <= pullbackZoneUpper && signalCandle.low >= pullbackZoneLower
                val prevTouch = prevCandle.low <= pullbackZoneUpper && prevCandle.low >= pullbackZoneLower
                currTouch || prevTouch
            }
            TradeDirection.SHORT -> {
                val shortLower = ema50_1h - (PULLBACK_UPPER_ATR_MULT * atr14_1h)
                val shortUpper = ema50_1h + (PULLBACK_LOWER_ATR_MULT * atr14_1h)
                val currTouch = signalCandle.high >= shortLower && signalCandle.high <= shortUpper
                val prevTouch = prevCandle.high >= shortLower && prevCandle.high <= shortUpper
                currTouch || prevTouch
            }
        }

        if (!touchedEma50Zone) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "Waiting for 1h pullback to EMA(50)"
            )
        }

        val rsiInCooldown = when (direction) {
            TradeDirection.LONG -> rsi14_1h in LONG_RSI_MIN..LONG_RSI_MAX
            TradeDirection.SHORT -> rsi14_1h in SHORT_RSI_MIN..SHORT_RSI_MAX
        }

        if (!rsiInCooldown) {
            val expectedBand = if (direction == TradeDirection.LONG) "40–50" else "50–60"
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "1h RSI ${"%.1f".format(rsi14_1h)} outside $expectedBand zone"
            )
        }

        val bounceConfirmed = when (direction) {
            TradeDirection.LONG -> signalCandle.close > signalCandle.open && signalCandle.close >= ema50_1h
            TradeDirection.SHORT -> signalCandle.close < signalCandle.open && signalCandle.close <= ema50_1h
        }

        if (!bounceConfirmed) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "Awaiting ${direction.name} bounce close vs EMA(50)"
            )
        }

        // Compute SL (1.5 * ATR) and Multi-TP (1:1.5, 1:2.5, 1:4.0)
        val entryPrice = signalCandle.close
        val slDistance = SL_ATR_MULT * atr14_1h
        val stopLossPrice = when (direction) {
            TradeDirection.LONG -> entryPrice - slDistance
            TradeDirection.SHORT -> entryPrice + slDistance
        }
        val tp1Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * TP1_RR
            TradeDirection.SHORT -> entryPrice - slDistance * TP1_RR
        }
        val tp2Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * TP2_RR
            TradeDirection.SHORT -> entryPrice - slDistance * TP2_RR
        }
        val tp3Price = when (direction) {
            TradeDirection.LONG -> entryPrice + slDistance * TP3_RR
            TradeDirection.SHORT -> entryPrice - slDistance * TP3_RR
        }

        val primaryRr = RiskCalculations.calculateRiskRewardRatio(entryPrice, stopLossPrice, tp2Price)
        if (primaryRr < minRiskReward) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "Rejected: R:R ${"%.2f".format(primaryRr)} < 1:2.0"
            )
        }

        val riskCheck = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = equityUsdt,
                availableBalanceUsdt = availableBalanceUsdt,
                riskPercent = riskPercent,
                entryPrice = entryPrice,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = tp2Price,
                leverage = leverage,
                direction = direction
            )
        )

        if (!riskCheck.hasValidStopLoss || !riskCheck.isLiquidationSafe) {
            return PairScanResult(
                symbol = symbol,
                baseAsset = baseAsset,
                lastClose1h = signalCandle.close,
                trend4h = trend4h,
                adx4h = adx4h,
                ema200_4h = ema200_4h,
                ema50_1h = ema50_1h,
                rsi14_1h = rsi14_1h,
                atr14_1h = atr14_1h,
                signal = null,
                statusNote = "Rejected: unsafe isolated liquidation at ${leverage}X"
            )
        }

        val signal = StrategySignal(
            symbol = symbol,
            baseAsset = baseAsset,
            direction = direction,
            strategyName = "Trend + Pullback (1h / 4h)",
            entryPrice = entryPrice,
            stopLossPrice = stopLossPrice,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            atr14 = atr14_1h,
            rsi14 = rsi14_1h,
            adx4h = adx4h,
            ema50_1h = ema50_1h,
            ema200_4h = ema200_4h,
            primaryRiskReward = primaryRr,
            generatedAtMs = nowMs
        )

        return PairScanResult(
            symbol = symbol,
            baseAsset = baseAsset,
            lastClose1h = signalCandle.close,
            trend4h = trend4h,
            adx4h = adx4h,
            ema200_4h = ema200_4h,
            ema50_1h = ema50_1h,
            rsi14_1h = rsi14_1h,
            atr14_1h = atr14_1h,
            signal = signal,
            statusNote = "SIGNAL ACTIVE: ${direction.name} • R:R 1:${"%.1f".format(primaryRr)}"
        )
    }

    private fun Double.safeValue(): Double = if (isNaN() || isInfinite()) 0.0 else this

    companion object {
        const val EMA_1H_PERIOD = 50
        const val EMA_4H_PERIOD = 200
        const val INDICATOR_PERIOD = 14
        const val MIN_1H_CANDLES = 60
        const val MIN_ADX_TREND = 20.0

        const val LONG_RSI_MIN = 40.0
        const val LONG_RSI_MAX = 50.0
        const val SHORT_RSI_MIN = 50.0
        const val SHORT_RSI_MAX = 60.0

        const val PULLBACK_UPPER_ATR_MULT = 0.5
        const val PULLBACK_LOWER_ATR_MULT = 1.5

        const val SL_ATR_MULT = 1.5
        const val TP1_RR = 1.5
        const val TP2_RR = 2.5
        const val TP3_RR = 4.0
        const val MIN_PRIMARY_RR = 2.0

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
