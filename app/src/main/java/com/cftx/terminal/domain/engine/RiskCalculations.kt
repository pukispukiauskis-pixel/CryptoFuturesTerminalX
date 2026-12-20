package com.cftx.terminal.domain.engine

import kotlin.math.abs

enum class TradeDirection {
    LONG,
    SHORT
}

enum class LiquidationSafety {
    SAFE_BELOW_SL,
    SAFE_ABOVE_SL,
    UNSAFE_LIQ_BEFORE_SL,
    NO_STOP_LOSS
}

data class IsolatedFuturesInput(
    val equityUsdt: Double,
    val availableBalanceUsdt: Double,
    val riskPercent: Double,
    val entryPrice: Double,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double,
    val leverage: Int,
    val direction: TradeDirection,
    val maintenanceMarginRate: Double = RiskCalculations.BYBIT_TIER1_MMR
)

data class IsolatedFuturesCalculation(
    val riskAmountUsdt: Double,
    val positionSizeBase: Double,
    val notionalValueUsdt: Double,
    val requiredMarginUsdt: Double,
    val liquidationPrice: Double,
    val riskRewardRatio: Double,
    val stopLossPercent: Double,
    val takeProfitPercent: Double,
    val hasValidStopLoss: Boolean,
    val isLiquidationSafe: Boolean,
    val hasSufficientMargin: Boolean,
    val liquidationSafety: LiquidationSafety,
    val canConfirm: Boolean
)

/**
 * Exact Bybit USDT Linear Perpetual (Isolated Margin) futures risk & liquidation engine.
 */
object RiskCalculations {

    /** Bybit USDT Perpetual Tier 1 Maintenance Margin Rate (0.5%) */
    const val BYBIT_TIER1_MMR = 0.005

    fun calculateRiskRewardRatio(
        entryPrice: Double,
        stopLossPrice: Double,
        takeProfitPrice: Double
    ): Double {
        val risk = abs(entryPrice - stopLossPrice)
        if (risk <= 0.0) return 0.0
        val reward = abs(takeProfitPrice - entryPrice)
        return reward / risk
    }

    fun calculateRiskAmountUsdt(
        accountEquityUsdt: Double,
        riskPercent: Double
    ): Double {
        if (accountEquityUsdt <= 0.0 || riskPercent <= 0.0) return 0.0
        return accountEquityUsdt * (riskPercent / 100.0)
    }

    fun calculatePositionSizeBase(
        accountEquityUsdt: Double,
        riskPercent: Double,
        entryPrice: Double,
        stopLossPrice: Double
    ): Double {
        val stopDistance = abs(entryPrice - stopLossPrice)
        val riskAmount = calculateRiskAmountUsdt(accountEquityUsdt, riskPercent)
        if (riskAmount <= 0.0 || entryPrice <= 0.0 || stopDistance <= 0.0) return 0.0
        return riskAmount / stopDistance
    }

    fun calculateRequiredMarginUsdt(
        notionalValueUsdt: Double,
        leverage: Int
    ): Double {
        if (notionalValueUsdt <= 0.0 || leverage <= 0) return 0.0
        return notionalValueUsdt / leverage.toDouble()
    }

    /**
     * Bybit Linear Perpetual Isolated Margin Liquidation Price:
     * - LONG 1x: 0.0 (fully collateralized spot-equivalent isolated long; never falsely liquidated above 0)
     * - LONG >=2x: Entry * (1 - 1/Leverage + MMR)
     * - SHORT >=1x: Entry * (1 + 1/Leverage - MMR)
     */
    fun calculateIsolatedLiquidationPrice(
        entryPrice: Double,
        leverage: Int,
        direction: TradeDirection,
        maintenanceMarginRate: Double = BYBIT_TIER1_MMR
    ): Double {
        if (entryPrice <= 0.0 || leverage <= 0) return 0.0
        if (direction == TradeDirection.LONG && leverage == 1) return 0.0
        val invLeverage = 1.0 / leverage.toDouble()
        return when (direction) {
            TradeDirection.LONG -> (entryPrice * (1.0 - invLeverage + maintenanceMarginRate)).coerceAtLeast(0.0)
            TradeDirection.SHORT -> (entryPrice * (1.0 + invLeverage - maintenanceMarginRate)).coerceAtLeast(0.0)
        }
    }

    fun isStopLossValid(
        entryPrice: Double,
        stopLossPrice: Double?,
        direction: TradeDirection
    ): Boolean {
        if (entryPrice <= 0.0 || stopLossPrice == null || stopLossPrice <= 0.0) return false
        return when (direction) {
            TradeDirection.LONG -> stopLossPrice < entryPrice
            TradeDirection.SHORT -> stopLossPrice > entryPrice
        }
    }

    fun evaluateIsolatedTrade(input: IsolatedFuturesInput): IsolatedFuturesCalculation {
        val validSl = isStopLossValid(input.entryPrice, input.stopLossPrice, input.direction)
        val riskAmount = calculateRiskAmountUsdt(input.equityUsdt, input.riskPercent)
        val liqPrice = calculateIsolatedLiquidationPrice(
            entryPrice = input.entryPrice,
            leverage = input.leverage,
            direction = input.direction,
            maintenanceMarginRate = input.maintenanceMarginRate
        )

        val tpPercent = if (input.entryPrice > 0.0) {
            ((input.takeProfitPrice - input.entryPrice) / input.entryPrice) * 100.0
        } else {
            0.0
        }

        if (!validSl || input.stopLossPrice == null) {
            return IsolatedFuturesCalculation(
                riskAmountUsdt = riskAmount,
                positionSizeBase = 0.0,
                notionalValueUsdt = 0.0,
                requiredMarginUsdt = 0.0,
                liquidationPrice = liqPrice,
                riskRewardRatio = 0.0,
                stopLossPercent = 0.0,
                takeProfitPercent = tpPercent,
                hasValidStopLoss = false,
                isLiquidationSafe = false,
                hasSufficientMargin = false,
                liquidationSafety = LiquidationSafety.NO_STOP_LOSS,
                canConfirm = false
            )
        }

        val slPrice = input.stopLossPrice
        val slPercent = ((slPrice - input.entryPrice) / input.entryPrice) * 100.0
        val qtyBase = calculatePositionSizeBase(
            accountEquityUsdt = input.equityUsdt,
            riskPercent = input.riskPercent,
            entryPrice = input.entryPrice,
            stopLossPrice = slPrice
        )
        val notional = qtyBase * input.entryPrice
        val requiredMargin = calculateRequiredMarginUsdt(notional, input.leverage)
        val rr = calculateRiskRewardRatio(input.entryPrice, slPrice, input.takeProfitPrice)

        val isLiqSafe = when (input.direction) {
            TradeDirection.LONG -> liqPrice < slPrice
            TradeDirection.SHORT -> liqPrice > slPrice
        }

        val safetyStatus = when {
            !isLiqSafe -> LiquidationSafety.UNSAFE_LIQ_BEFORE_SL
            input.direction == TradeDirection.LONG -> LiquidationSafety.SAFE_BELOW_SL
            else -> LiquidationSafety.SAFE_ABOVE_SL
        }

        val hasMargin = requiredMargin > 0.0 && requiredMargin <= input.availableBalanceUsdt
        val canConfirm = validSl && isLiqSafe && hasMargin && qtyBase > 0.0

        return IsolatedFuturesCalculation(
            riskAmountUsdt = riskAmount,
            positionSizeBase = qtyBase,
            notionalValueUsdt = notional,
            requiredMarginUsdt = requiredMargin,
            liquidationPrice = liqPrice,
            riskRewardRatio = rr,
            stopLossPercent = slPercent,
            takeProfitPercent = tpPercent,
            hasValidStopLoss = true,
            isLiquidationSafe = isLiqSafe,
            hasSufficientMargin = hasMargin,
            liquidationSafety = safetyStatus,
            canConfirm = canConfirm
        )
    }
}
