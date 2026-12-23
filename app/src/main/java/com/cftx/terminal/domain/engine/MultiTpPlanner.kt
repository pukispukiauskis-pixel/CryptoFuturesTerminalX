package com.cftx.terminal.domain.engine

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class TpOrderLeg(
    val label: String,
    val qtyBase: Double,
    val qtyFormatted: String,
    val price: Double,
    val allocationPercent: Int
)

data class MultiTpPlan(
    val totalQtyBase: Double,
    val totalQtyFormatted: String,
    val legs: List<TpOrderLeg>,
    val usedFallback: Boolean
)

/**
 * Splits a futures position into up to 3 Take-Profit reduceOnly Limit orders (50% / 30% / 20%)
 * using exact BigDecimal qtyStep quantization so `sum(legs) == totalQty` always holds.
 * Automatically merges into 2 orders (50% / 50% at TP1 & TP2) or 1 order (100% at TP2)
 * when any split leg would fall below Bybit's `minOrderQty`.
 */
object MultiTpPlanner {

    fun qtyStepForSymbol(symbol: String): Double {
        val norm = symbol.trim().uppercase(Locale.US)
        if (norm.isEmpty()) return 0.1
        return when {
            norm.startsWith("BTC") -> 0.001
            norm.startsWith("ETH") || norm.startsWith("BNB") -> 0.01
            norm.startsWith("SOL") || norm.startsWith("AVAX") || norm.startsWith("LINK") -> 0.1
            norm.startsWith("XRP") || norm.startsWith("DOGE") || norm.startsWith("SUI") || norm.startsWith("ADA") -> 1.0
            else -> 0.1
        }
    }

    fun formatQtyForStep(qty: BigDecimal, step: BigDecimal): String {
        val scale = step.stripTrailingZeros().scale().coerceAtLeast(0)
        return qty.setScale(scale, RoundingMode.HALF_UP).toPlainString()
    }

    fun buildPlan(
        symbol: String,
        totalQtyBase: Double,
        tp1Price: Double,
        tp2Price: Double,
        tp3Price: Double,
        qtyStep: Double = qtyStepForSymbol(symbol),
        minOrderQty: Double = RiskCalculations.minOrderQtyForSymbol(symbol)
    ): MultiTpPlan {
        val effectiveStep = if (qtyStep > 0.0) qtyStep else 0.001
        val effectiveMin = if (minOrderQty > 0.0) minOrderQty else effectiveStep

        val stepBd = BigDecimal.valueOf(effectiveStep)
        val minBd = BigDecimal.valueOf(effectiveMin)
        val rawTotalBd = BigDecimal.valueOf(totalQtyBase.coerceAtLeast(0.0))

        val minSteps = minBd.divide(stepBd, 0, RoundingMode.CEILING).toLong().coerceAtLeast(1L)
        val flooredTotalSteps = rawTotalBd.divide(stepBd, 0, RoundingMode.DOWN).toLong()
        val totalSteps = if (flooredTotalSteps < minSteps && totalQtyBase > 0.0) {
            minSteps
        } else {
            flooredTotalSteps
        }

        if (totalSteps <= 0L) {
            return MultiTpPlan(
                totalQtyBase = 0.0,
                totalQtyFormatted = formatQtyForStep(BigDecimal.ZERO, stepBd),
                legs = emptyList(),
                usedFallback = true
            )
        }

        val totalBd = stepBd.multiply(BigDecimal.valueOf(totalSteps))
        val totalFormatted = formatQtyForStep(totalBd, stepBd)

        // Attempt 1: 3-part split — TP1 (50%), TP2 (30%), TP3 (exact remainder ~20%)
        val tp1Steps = (totalSteps * 50L) / 100L
        val tp2Steps = (totalSteps * 30L) / 100L
        val tp3Steps = totalSteps - tp1Steps - tp2Steps

        val hasAllThreePrices = tp1Price > 0.0 && tp2Price > 0.0 && tp3Price > 0.0
        if (hasAllThreePrices && tp1Steps >= minSteps && tp2Steps >= minSteps && tp3Steps >= minSteps) {
            val leg1Bd = stepBd.multiply(BigDecimal.valueOf(tp1Steps))
            val leg2Bd = stepBd.multiply(BigDecimal.valueOf(tp2Steps))
            val leg3Bd = stepBd.multiply(BigDecimal.valueOf(tp3Steps))
            return MultiTpPlan(
                totalQtyBase = totalBd.toDouble(),
                totalQtyFormatted = totalFormatted,
                legs = listOf(
                    TpOrderLeg("TP1", leg1Bd.toDouble(), formatQtyForStep(leg1Bd, stepBd), tp1Price, 50),
                    TpOrderLeg("TP2", leg2Bd.toDouble(), formatQtyForStep(leg2Bd, stepBd), tp2Price, 30),
                    TpOrderLeg("TP3", leg3Bd.toDouble(), formatQtyForStep(leg3Bd, stepBd), tp3Price, 20)
                ),
                usedFallback = false
            )
        }

        // Attempt 2 (Fallback): 2-part split — 50% at TP1, 50% remainder at TP2
        val half1Steps = totalSteps / 2L
        val half2Steps = totalSteps - half1Steps
        val hasTwoPrices = tp1Price > 0.0 && tp2Price > 0.0
        if (hasTwoPrices && half1Steps >= minSteps && half2Steps >= minSteps) {
            val leg1Bd = stepBd.multiply(BigDecimal.valueOf(half1Steps))
            val leg2Bd = stepBd.multiply(BigDecimal.valueOf(half2Steps))
            return MultiTpPlan(
                totalQtyBase = totalBd.toDouble(),
                totalQtyFormatted = totalFormatted,
                legs = listOf(
                    TpOrderLeg("TP1", leg1Bd.toDouble(), formatQtyForStep(leg1Bd, stepBd), tp1Price, 50),
                    TpOrderLeg("TP2", leg2Bd.toDouble(), formatQtyForStep(leg2Bd, stepBd), tp2Price, 50)
                ),
                usedFallback = true
            )
        }

        // Attempt 3 (Final Fallback): Single 100% TP order at TP2 (or best available TP price)
        val fallbackPrice = when {
            tp2Price > 0.0 -> tp2Price
            tp1Price > 0.0 -> tp1Price
            else -> tp3Price
        }
        val legs = if (fallbackPrice > 0.0) {
            listOf(
                TpOrderLeg("TP2", totalBd.toDouble(), totalFormatted, fallbackPrice, 100)
            )
        } else {
            emptyList()
        }
        return MultiTpPlan(
            totalQtyBase = totalBd.toDouble(),
            totalQtyFormatted = totalFormatted,
            legs = legs,
            usedFallback = true
        )
    }
}
