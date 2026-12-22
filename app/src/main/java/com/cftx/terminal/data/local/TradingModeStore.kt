package com.cftx.terminal.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TradingMode(
    val storageValue: String,
    val label: String,
    val baseUrl: String
) {
    LIVE(
        storageValue = "LIVE",
        label = "LIVE",
        baseUrl = "https://api.bybit.com"
    ),
    DEMO(
        storageValue = "DEMO",
        label = "DEMO",
        baseUrl = "https://api-demo.bybit.com"
    );

    val isDemo: Boolean get() = this == DEMO

    companion object {
        fun fromStored(raw: String?): TradingMode {
            return entries.firstOrNull { it.storageValue.equals(raw, ignoreCase = true) } ?: LIVE
        }
    }
}

data class DemoBalanceConfig(
    val enabled: Boolean = true,
    val startingBalanceUsdt: Double = DEFAULT_DEMO_STARTING_BALANCE_USDT,
    val resetAtMs: Long = 0L
) {
    val isEffective: Boolean
        get() = enabled && startingBalanceUsdt > 0.0

    companion object {
        const val DEFAULT_DEMO_STARTING_BALANCE_USDT = 100.0
    }
}

data class RawWalletSnapshot(
    val totalEquityUsdt: Double = 0.0,
    val availableUsdt: Double = 0.0,
    val marginUsdt: Double = 0.0,
    val unrealizedPnlUsdt: Double = 0.0,
    val todayPnlPercent: Double = 0.0
)

data class EffectiveBalanceSnapshot(
    val totalEquityUsdt: Double,
    val availableUsdt: Double,
    val marginUsdt: Double,
    val pnlUsdt: Double,
    val pnlPercent: Double,
    val isDemoCapActive: Boolean,
    val demoStartingBalanceUsdt: Double,
    val realizedDemoPnlUsdt: Double
)

/**
 * Pure virtual Demo capital cap calculator:
 * - In LIVE mode (or when Demo cap is disabled): always returns the real Bybit wallet snapshot.
 * - In DEMO mode with cap enabled: uses `virtualDemoBalance = startingBalance + realizedDemoPnl`
 *   (summing only DEMO closed trades completed at or after `resetAtMs`).
 */
object DemoBalanceCalculator {

    fun calculateRealizedDemoPnl(
        closedPositions: List<PositionEntity>,
        resetAtMs: Long
    ): Double {
        return closedPositions
            .asSequence()
            .filter { !it.isOpen }
            .filter { it.tradingMode.equals(TradingMode.DEMO.storageValue, ignoreCase = true) }
            .filter { (it.closedAtMs ?: it.openedAtMs) >= resetAtMs }
            .sumOf { it.realizedPnlUsdt ?: 0.0 }
    }

    fun resolveEffectiveBalance(
        tradingMode: TradingMode,
        config: DemoBalanceConfig,
        rawWallet: RawWalletSnapshot,
        demoClosedPositions: List<PositionEntity>,
        demoOpenPositions: List<PositionEntity>
    ): EffectiveBalanceSnapshot {
        if (tradingMode != TradingMode.DEMO || !config.isEffective) {
            return EffectiveBalanceSnapshot(
                totalEquityUsdt = rawWallet.totalEquityUsdt,
                availableUsdt = rawWallet.availableUsdt,
                marginUsdt = rawWallet.marginUsdt,
                pnlUsdt = rawWallet.unrealizedPnlUsdt,
                pnlPercent = rawWallet.todayPnlPercent,
                isDemoCapActive = false,
                demoStartingBalanceUsdt = config.startingBalanceUsdt,
                realizedDemoPnlUsdt = 0.0
            )
        }

        val realizedDemoPnl = calculateRealizedDemoPnl(demoClosedPositions, config.resetAtMs)
        val virtualDemoBalance = (config.startingBalanceUsdt + realizedDemoPnl).coerceAtLeast(0.0)
        val usedMargin = demoOpenPositions
            .asSequence()
            .filter { it.isOpen && it.tradingMode.equals(TradingMode.DEMO.storageValue, ignoreCase = true) }
            .sumOf { it.marginUsdt.coerceAtLeast(0.0) }
        val available = (virtualDemoBalance - usedMargin).coerceAtLeast(0.0)
        val pnlPct = if (config.startingBalanceUsdt > 0.0) {
            (realizedDemoPnl / config.startingBalanceUsdt) * 100.0
        } else {
            0.0
        }

        return EffectiveBalanceSnapshot(
            totalEquityUsdt = virtualDemoBalance,
            availableUsdt = available,
            marginUsdt = usedMargin,
            pnlUsdt = realizedDemoPnl,
            pnlPercent = pnlPct,
            isDemoCapActive = true,
            demoStartingBalanceUsdt = config.startingBalanceUsdt,
            realizedDemoPnlUsdt = realizedDemoPnl
        )
    }
}

/**
 * Local persistent store for active Bybit trading environment (LIVE Mainnet vs DEMO Trading)
 * and the optional Demo Virtual Balance capital cap.
 */
class TradingModeStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(
        TradingMode.fromStored(prefs.getString(KEY_TRADING_MODE, TradingMode.LIVE.storageValue))
    )
    val mode: StateFlow<TradingMode> = _mode.asStateFlow()

    private val _demoBalanceConfig = MutableStateFlow(readDemoBalanceConfig())
    val demoBalanceConfig: StateFlow<DemoBalanceConfig> = _demoBalanceConfig.asStateFlow()

    fun currentMode(): TradingMode = _mode.value

    fun currentDemoBalanceConfig(): DemoBalanceConfig = _demoBalanceConfig.value

    fun setMode(newMode: TradingMode) {
        prefs.edit().putString(KEY_TRADING_MODE, newMode.storageValue).apply()
        _mode.value = newMode
    }

    fun setDemoCapEnabled(enabled: Boolean) {
        val updated = _demoBalanceConfig.value.copy(enabled = enabled)
        persistDemoBalanceConfig(updated)
    }

    fun setDemoStartingBalance(amountUsdt: Double) {
        val clean = amountUsdt.coerceIn(1.0, 10_000_000.0)
        val updated = _demoBalanceConfig.value.copy(
            enabled = true,
            startingBalanceUsdt = clean
        )
        persistDemoBalanceConfig(updated)
    }

    fun resetDemoBalance(nowMs: Long = System.currentTimeMillis()) {
        val updated = _demoBalanceConfig.value.copy(resetAtMs = nowMs)
        persistDemoBalanceConfig(updated)
    }

    private fun readDemoBalanceConfig(): DemoBalanceConfig {
        val enabled = prefs.getBoolean(KEY_DEMO_CAP_ENABLED, true)
        val startStr = prefs.getString(KEY_DEMO_START_BALANCE, null)
        val start = startStr?.toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: DemoBalanceConfig.DEFAULT_DEMO_STARTING_BALANCE_USDT
        val resetAtMs = prefs.getLong(KEY_DEMO_RESET_AT_MS, 0L)
        return DemoBalanceConfig(
            enabled = enabled,
            startingBalanceUsdt = start,
            resetAtMs = resetAtMs
        )
    }

    private fun persistDemoBalanceConfig(config: DemoBalanceConfig) {
        prefs.edit()
            .putBoolean(KEY_DEMO_CAP_ENABLED, config.enabled)
            .putString(KEY_DEMO_START_BALANCE, config.startingBalanceUsdt.toString())
            .putLong(KEY_DEMO_RESET_AT_MS, config.resetAtMs)
            .apply()
        _demoBalanceConfig.value = config
    }

    companion object {
        private const val PREFS_NAME = "cftx_trading_mode"
        private const val KEY_TRADING_MODE = "active_trading_mode"
        private const val KEY_DEMO_CAP_ENABLED = "demo_cap_enabled"
        private const val KEY_DEMO_START_BALANCE = "demo_starting_balance_usdt"
        private const val KEY_DEMO_RESET_AT_MS = "demo_balance_reset_at_ms"
    }
}
