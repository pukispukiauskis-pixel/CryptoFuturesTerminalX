package com.cftx.terminal.data.local

import android.content.Context
import com.cftx.terminal.domain.engine.EntryOrderType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StrategyFilterMode(val displayName: String, val timeframesLabel: String) {
    STRICT("Strict", "1h / 4h"),
    BALANCED("Balanced", "15m / 1h");

    companion object {
        fun fromStored(raw: String?): StrategyFilterMode {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STRICT
        }
    }
}

data class RiskSettings(
    val defaultRiskPercent: Double = 1.0,
    val defaultLeverage: Int = 10,
    val maxLeverage: Int = 20,
    val marginMode: String = "Isolated",
    val blockUnsafeLiquidation: Boolean = true,
    val strategyMode: StrategyFilterMode = StrategyFilterMode.STRICT,
    val autoMultiTpEnabled: Boolean = true,
    val autoBreakevenAfterTp1Enabled: Boolean = true,
    val btcTrendAlignmentEnabled: Boolean = true,
    val entryOrderType: EntryOrderType = EntryOrderType.LIMIT_MAKER
)

/**
 * Local storage for non-secret risk and execution defaults.
 * Intentionally separated from SecureVault so API credentials are never included in backups.
 */
class RiskSettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<RiskSettings> = _settings.asStateFlow()

    fun updateRiskPercent(riskPercent: Double) {
        val clamped = riskPercent.coerceIn(0.25, 5.0)
        prefs.edit().putFloat(KEY_DEFAULT_RISK_PCT, clamped.toFloat()).apply()
        _settings.value = _settings.value.copy(defaultRiskPercent = clamped)
    }

    fun updateDefaultLeverage(defaultLeverage: Int) {
        val currentMax = _settings.value.maxLeverage.coerceIn(MIN_LEVERAGE, MAX_LEVERAGE)
        val clamped = defaultLeverage.coerceIn(MIN_LEVERAGE, currentMax)
        prefs.edit().putInt(KEY_DEFAULT_LEVERAGE, clamped).apply()
        _settings.value = _settings.value.copy(defaultLeverage = clamped)
    }

    fun updateMaxLeverage(maxLeverage: Int) {
        val clampedMax = maxLeverage.coerceIn(MIN_LEVERAGE, MAX_LEVERAGE)
        val clampedDefault = _settings.value.defaultLeverage.coerceIn(MIN_LEVERAGE, clampedMax)
        prefs.edit()
            .putInt(KEY_MAX_LEVERAGE, clampedMax)
            .putInt(KEY_DEFAULT_LEVERAGE, clampedDefault)
            .apply()
        _settings.value = _settings.value.copy(
            maxLeverage = clampedMax,
            defaultLeverage = clampedDefault
        )
    }

    fun updateBlockUnsafeLiquidation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_UNSAFE_LIQ, enabled).apply()
        _settings.value = _settings.value.copy(blockUnsafeLiquidation = enabled)
    }

    fun updateStrategyMode(mode: StrategyFilterMode) {
        prefs.edit().putString(KEY_STRATEGY_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(strategyMode = mode)
    }

    fun updateAutoMultiTpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_MULTI_TP, enabled).apply()
        _settings.value = _settings.value.copy(autoMultiTpEnabled = enabled)
    }

    fun updateAutoBreakevenAfterTp1Enabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BE_AFTER_TP1, enabled).apply()
        _settings.value = _settings.value.copy(autoBreakevenAfterTp1Enabled = enabled)
    }

    fun updateBtcTrendAlignmentEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BTC_TREND_ALIGNMENT, enabled).apply()
        _settings.value = _settings.value.copy(btcTrendAlignmentEnabled = enabled)
    }

    fun updateEntryOrderType(orderType: EntryOrderType) {
        prefs.edit().putString(KEY_ENTRY_ORDER_TYPE, orderType.name).apply()
        _settings.value = _settings.value.copy(entryOrderType = orderType)
    }

    fun applyAll(newSettings: RiskSettings) {
        val clampedRisk = newSettings.defaultRiskPercent.coerceIn(0.25, 5.0)
        val clampedMax = newSettings.maxLeverage.coerceIn(MIN_LEVERAGE, MAX_LEVERAGE)
        val clampedDefault = newSettings.defaultLeverage.coerceIn(MIN_LEVERAGE, clampedMax)
        prefs.edit()
            .putFloat(KEY_DEFAULT_RISK_PCT, clampedRisk.toFloat())
            .putInt(KEY_DEFAULT_LEVERAGE, clampedDefault)
            .putInt(KEY_MAX_LEVERAGE, clampedMax)
            .putBoolean(KEY_BLOCK_UNSAFE_LIQ, newSettings.blockUnsafeLiquidation)
            .putString(KEY_STRATEGY_MODE, newSettings.strategyMode.name)
            .putBoolean(KEY_AUTO_MULTI_TP, newSettings.autoMultiTpEnabled)
            .putBoolean(KEY_AUTO_BE_AFTER_TP1, newSettings.autoBreakevenAfterTp1Enabled)
            .putBoolean(KEY_BTC_TREND_ALIGNMENT, newSettings.btcTrendAlignmentEnabled)
            .putString(KEY_ENTRY_ORDER_TYPE, newSettings.entryOrderType.name)
            .apply()
        _settings.value = RiskSettings(
            defaultRiskPercent = clampedRisk,
            defaultLeverage = clampedDefault,
            maxLeverage = clampedMax,
            marginMode = "Isolated",
            blockUnsafeLiquidation = newSettings.blockUnsafeLiquidation,
            strategyMode = newSettings.strategyMode,
            autoMultiTpEnabled = newSettings.autoMultiTpEnabled,
            autoBreakevenAfterTp1Enabled = newSettings.autoBreakevenAfterTp1Enabled,
            btcTrendAlignmentEnabled = newSettings.btcTrendAlignmentEnabled,
            entryOrderType = newSettings.entryOrderType
        )
    }

    private fun readSettings(): RiskSettings {
        val maxLev = prefs.getInt(KEY_MAX_LEVERAGE, 20).coerceIn(MIN_LEVERAGE, MAX_LEVERAGE)
        val defaultLev = prefs.getInt(KEY_DEFAULT_LEVERAGE, 10).coerceIn(MIN_LEVERAGE, maxLev)
        val mode = StrategyFilterMode.fromStored(prefs.getString(KEY_STRATEGY_MODE, null))
        val entryType = EntryOrderType.fromStored(prefs.getString(KEY_ENTRY_ORDER_TYPE, null))
        return RiskSettings(
            defaultRiskPercent = prefs.getFloat(KEY_DEFAULT_RISK_PCT, 1.0f).toDouble(),
            defaultLeverage = defaultLev,
            maxLeverage = maxLev,
            marginMode = "Isolated",
            blockUnsafeLiquidation = prefs.getBoolean(KEY_BLOCK_UNSAFE_LIQ, true),
            strategyMode = mode,
            autoMultiTpEnabled = prefs.getBoolean(KEY_AUTO_MULTI_TP, true),
            autoBreakevenAfterTp1Enabled = prefs.getBoolean(KEY_AUTO_BE_AFTER_TP1, true),
            btcTrendAlignmentEnabled = prefs.getBoolean(KEY_BTC_TREND_ALIGNMENT, true),
            entryOrderType = entryType
        )
    }

    companion object {
        const val MIN_LEVERAGE = 1
        const val MAX_LEVERAGE = 50
        private const val PREFS_NAME = "cftx_risk_settings"
        private const val KEY_DEFAULT_RISK_PCT = "default_risk_pct"
        private const val KEY_DEFAULT_LEVERAGE = "default_leverage"
        private const val KEY_MAX_LEVERAGE = "max_leverage"
        private const val KEY_BLOCK_UNSAFE_LIQ = "block_unsafe_liq"
        private const val KEY_STRATEGY_MODE = "strategy_filter_mode"
        private const val KEY_AUTO_MULTI_TP = "auto_multi_tp_enabled"
        private const val KEY_AUTO_BE_AFTER_TP1 = "auto_be_after_tp1_enabled"
        private const val KEY_BTC_TREND_ALIGNMENT = "btc_trend_alignment_enabled"
        private const val KEY_ENTRY_ORDER_TYPE = "entry_order_type"
    }
}
