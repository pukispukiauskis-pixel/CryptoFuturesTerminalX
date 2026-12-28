package com.cftx.terminal.domain.engine

import java.util.Locale
import kotlin.math.abs

enum class TradeDirection {
    LONG,
    SHORT
}

enum class EntryOrderType(val displayName: String, val shortLabel: String) {
    LIMIT_MAKER("Limit (Maker)", "Maker Limit"),
    MARKET("Market", "Market");

    companion object {
        fun fromStored(raw: String?): EntryOrderType {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LIMIT_MAKER
        }
    }
}

enum class PositionSizingMode(val label: String) {
    RISK_PERCENT("Risk %"),
    FIXED_USDT("Fixed USDT")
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
    val maintenanceMarginRate: Double = RiskCalculations.BYBIT_TIER1_MMR,
    val sizingMode: PositionSizingMode = PositionSizingMode.RISK_PERCENT,
    val fixedMarginUsdt: Double = 0.0,
    val symbol: String = "",
    val minNotionalUsdt: Double = RiskCalculations.BYBIT_MIN_NOTIONAL_USDT,
    val minOrderQtyOverride: Double? = null,
    val entryOrderType: EntryOrderType = EntryOrderType.LIMIT_MAKER,
    val maxFeeToRiskPercent: Double = RiskCalculations.MAX_FEE_TO_RISK_PERCENT
)

data class FeeEstimate(
    val estimatedTpFeeUsdt: Double,
    val worstCaseSlFeeUsdt: Double,
    val feeToRiskPercent: Double,
    val isFeeAcceptable: Boolean,
    val feeWarning: String?
)

data class IsolatedFuturesCalculation(
    val riskAmountUsdt: Double,
    val effectiveRiskPercent: Double,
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
    val meetsExchangeMinimums: Boolean,
    val exchangeMinimumWarning: String?,
    val liquidationSafety: LiquidationSafety,
    val canConfirm: Boolean,
    val estimatedTpFeeUsdt: Double = 0.0,
    val worstCaseSlFeeUsdt: Double = 0.0,
    val feeToRiskPercent: Double = 0.0,
    val isFeeAcceptable: Boolean = true,
    val feeWarning: String? = null
)

/**
 * Exact Bybit USDT Linear Perpetual (Isolated Margin) futures risk & liquidation engine.
 * Supports both Risk % sizing and Fixed USDT margin sizing with exchange minimum guards.
 */
object RiskCalculations {

    /** Bybit USDT Perpetual Tier 1 Maintenance Margin Rate (0.5%) */
    const val BYBIT_TIER1_MMR = 0.005

    /** Bybit Linear USDT Perpetual minimum notional order value (5 USDT) */
    const val BYBIT_MIN_NOTIONAL_USDT = 5.0

    /** Bybit VIP0 USDT Perpetual Taker fee rate (0.055%) */
    const val BYBIT_TAKER_FEE_RATE = 0.00055

    /** Bybit VIP0 USDT Perpetual Maker fee rate (0.02%) */
    const val BYBIT_MAKER_FEE_RATE = 0.0002

    /** Maximum allowable worst-case round-trip fee as a percentage of trade risk */
    const val MAX_FEE_TO_RISK_PERCENT = 10.0

    /**
     * Calculates projected round-trip fees for both TP and worst-case SL outcomes:
     * - MARKET entry: TP = notional * (0.00055 + 0.0002), SL = notional * (0.00055 + 0.00055 = 0.0011)
     * - LIMIT_MAKER entry: TP = notional * (0.0002 + 0.0002), SL = notional * (0.0002 + 0.00055 = 0.00075)
     * Blocks trades where worst-case SL fees exceed [maxFeeToRiskPercent]% of trade risk.
     */
    fun calculateFeeEstimate(
        notionalValueUsdt: Double,
        riskAmountUsdt: Double,
        entryOrderType: EntryOrderType,
        maxFeeToRiskPercent: Double = MAX_FEE_TO_RISK_PERCENT
    ): FeeEstimate {
        if (notionalValueUsdt <= 0.0 || riskAmountUsdt <= 0.0) {
            return FeeEstimate(
                estimatedTpFeeUsdt = 0.0,
                worstCaseSlFeeUsdt = 0.0,
                feeToRiskPercent = 0.0,
                isFeeAcceptable = true,
                feeWarning = null
            )
        }

        val (tpFeeRate, worstSlFeeRate) = when (entryOrderType) {
            EntryOrderType.MARKET -> (BYBIT_TAKER_FEE_RATE + BYBIT_MAKER_FEE_RATE) to (BYBIT_TAKER_FEE_RATE + BYBIT_TAKER_FEE_RATE)
            EntryOrderType.LIMIT_MAKER -> (BYBIT_MAKER_FEE_RATE + BYBIT_MAKER_FEE_RATE) to (BYBIT_MAKER_FEE_RATE + BYBIT_TAKER_FEE_RATE)
        }

        val tpFee = notionalValueUsdt * tpFeeRate
        val worstSlFee = notionalValueUsdt * worstSlFeeRate
        val feeToRiskPct = (worstSlFee / riskAmountUsdt) * 100.0
        val acceptable = feeToRiskPct <= maxFeeToRiskPercent + 1e-9
        val warning = if (!acceptable) {
            "Fee too high relative to risk (${"%.1f".format(Locale.US, feeToRiskPct)}% > ${"%.0f".format(Locale.US, maxFeeToRiskPercent)}%)"
        } else {
            null
        }

        return FeeEstimate(
            estimatedTpFeeUsdt = tpFee,
            worstCaseSlFeeUsdt = worstSlFee,
            feeToRiskPercent = feeToRiskPct,
            isFeeAcceptable = acceptable,
            feeWarning = warning
        )
    }

    fun minOrderQtyForSymbol(symbol: String): Double {
        val norm = symbol.trim().uppercase(Locale.US)
        if (norm.isEmpty()) return 0.0
        return when {
            norm.startsWith("BTC") -> 0.001
            norm.startsWith("ETH") || norm.startsWith("BNB") -> 0.01
            norm.startsWith("SOL") || norm.startsWith("AVAX") || norm.startsWith("LINK") -> 0.1
            norm.startsWith("XRP") || norm.startsWith("DOGE") || norm.startsWith("SUI") || norm.startsWith("ADA") -> 1.0
            else -> 0.1
        }
    }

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
            val baseRisk = if (input.sizingMode == PositionSizingMode.RISK_PERCENT) {
                calculateRiskAmountUsdt(input.equityUsdt, input.riskPercent)
            } else {
                0.0
            }
            return IsolatedFuturesCalculation(
                riskAmountUsdt = baseRisk,
                effectiveRiskPercent = if (input.sizingMode == PositionSizingMode.RISK_PERCENT) input.riskPercent else 0.0,
                positionSizeBase = 0.0,
                notionalValueUsdt = 0.0,
                requiredMarginUsdt = if (input.sizingMode == PositionSizingMode.FIXED_USDT) input.fixedMarginUsdt.coerceAtLeast(0.0) else 0.0,
                liquidationPrice = liqPrice,
                riskRewardRatio = 0.0,
                stopLossPercent = 0.0,
                takeProfitPercent = tpPercent,
                hasValidStopLoss = false,
                isLiquidationSafe = false,
                hasSufficientMargin = false,
                meetsExchangeMinimums = false,
                exchangeMinimumWarning = null,
                liquidationSafety = LiquidationSafety.NO_STOP_LOSS,
                canConfirm = false
            )
        }

        val slPrice = input.stopLossPrice
        val stopDistance = abs(input.entryPrice - slPrice)
        val slPercent = ((slPrice - input.entryPrice) / input.entryPrice) * 100.0

        val qtyBase: Double
        val notional: Double
        val requiredMargin: Double
        val riskAmount: Double
        val effectiveRiskPct: Double

        when (input.sizingMode) {
            PositionSizingMode.RISK_PERCENT -> {
                riskAmount = calculateRiskAmountUsdt(input.equityUsdt, input.riskPercent)
                effectiveRiskPct = input.riskPercent
                qtyBase = calculatePositionSizeBase(
                    accountEquityUsdt = input.equityUsdt,
                    riskPercent = input.riskPercent,
                    entryPrice = input.entryPrice,
                    stopLossPrice = slPrice
                )
                notional = qtyBase * input.entryPrice
                requiredMargin = calculateRequiredMarginUsdt(notional, input.leverage)
            }

            PositionSizingMode.FIXED_USDT -> {
                requiredMargin = input.fixedMarginUsdt.coerceAtLeast(0.0)
                notional = requiredMargin * input.leverage.coerceAtLeast(1).toDouble()
                qtyBase = if (input.entryPrice > 0.0) notional / input.entryPrice else 0.0
                riskAmount = qtyBase * stopDistance
                effectiveRiskPct = if (input.equityUsdt > 0.0) {
                    (riskAmount / input.equityUsdt) * 100.0
                } else {
                    0.0
                }
            }
        }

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

        val minQty = input.minOrderQtyOverride ?: minOrderQtyForSymbol(input.symbol)
        val effectiveQtyForExchangeCheck = if (input.symbol.isNotBlank() && qtyBase > 0.0) {
            val step = MultiTpPlanner.qtyStepForSymbol(input.symbol)
            if (step > 0.0) kotlin.math.floor((qtyBase + 1e-12) / step) * step else qtyBase
        } else {
            qtyBase
        }
        val effectiveNotionalForExchangeCheck = effectiveQtyForExchangeCheck * input.entryPrice
        val meetsMinNotional = effectiveNotionalForExchangeCheck >= input.minNotionalUsdt
        val meetsMinQty = minQty <= 0.0 || effectiveQtyForExchangeCheck >= minQty - 1e-12
        val meetsMinimums = meetsMinNotional && meetsMinQty
        val baseAsset = input.symbol.removeSuffix("USDT").ifBlank { "units" }
        val minWarning = when {
            !meetsMinQty ->
                "Below Bybit min order qty ($minQty $baseAsset required)"
            !meetsMinNotional ->
                "Below Bybit min notional ($${"%.2f".format(Locale.US, input.minNotionalUsdt)} USDT required after qtyStep rounding)"
            else -> null
        }

        // Compute fees on the exact qtyStep-quantized notional & risk (falling back to raw if quantized qty == 0)
        val feeNotional = if (effectiveQtyForExchangeCheck > 0.0) effectiveNotionalForExchangeCheck else notional
        val feeRiskAmount = if (effectiveQtyForExchangeCheck > 0.0) effectiveQtyForExchangeCheck * stopDistance else riskAmount
        val feeEstimate = calculateFeeEstimate(
            notionalValueUsdt = feeNotional,
            riskAmountUsdt = feeRiskAmount,
            entryOrderType = input.entryOrderType,
            maxFeeToRiskPercent = input.maxFeeToRiskPercent
        )

        val canConfirm = validSl &&
            isLiqSafe &&
            hasMargin &&
            meetsMinimums &&
            feeEstimate.isFeeAcceptable &&
            qtyBase > 0.0

        return IsolatedFuturesCalculation(
            riskAmountUsdt = riskAmount,
            effectiveRiskPercent = effectiveRiskPct,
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
            meetsExchangeMinimums = meetsMinimums,
            exchangeMinimumWarning = minWarning,
            liquidationSafety = safetyStatus,
            canConfirm = canConfirm,
            estimatedTpFeeUsdt = feeEstimate.estimatedTpFeeUsdt,
            worstCaseSlFeeUsdt = feeEstimate.worstCaseSlFeeUsdt,
            feeToRiskPercent = feeEstimate.feeToRiskPercent,
            isFeeAcceptable = feeEstimate.isFeeAcceptable,
            feeWarning = feeEstimate.feeWarning
        )
    }
}
