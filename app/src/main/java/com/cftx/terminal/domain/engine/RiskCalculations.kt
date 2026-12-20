package com.cftx.terminal.domain.engine

import kotlin.math.abs

/**
 * Core futures risk calculation primitives shared across upcoming Signals and Positions engines.
 */
object RiskCalculations {

    fun calculateRiskRewardRatio(entryPrice: Double, stopLossPrice: Double, takeProfitPrice: Double): Double {
        val risk = abs(entryPrice - stopLossPrice)
        if (risk <= 0.0) return 0.0
        val reward = abs(takeProfitPrice - entryPrice)
        return reward / risk
    }

    fun calculatePositionSizeBase(
        accountEquityUsdt: Double,
        riskPercent: Double,
        entryPrice: Double,
        stopLossPrice: Double
    ): Double {
        val stopDistance = abs(entryPrice - stopLossPrice)
        if (accountEquityUsdt <= 0.0 || riskPercent <= 0.0 || stopDistance <= 0.0) return 0.0
        val riskAmountUsdt = accountEquityUsdt * (riskPercent / 100.0)
        return riskAmountUsdt / stopDistance
    }

    fun estimateIsolatedLiquidationPrice(
        entryPrice: Double,
        leverage: Int,
        isLong: Boolean,
        maintenanceMarginRate: Double = 0.005
    ): Double {
        if (entryPrice <= 0.0 || leverage <= 0) return 0.0
        val factor = (1.0 / leverage.toDouble()) - maintenanceMarginRate
        return if (isLong) {
            (entryPrice * (1.0 - factor)).coerceAtLeast(0.0)
        } else {
            entryPrice * (1.0 + factor)
        }
    }
}
