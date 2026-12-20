package com.cftx.terminal.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RiskSettings(
    val defaultRiskPercent: Double = 1.0,
    val maxLeverage: Int = 20,
    val marginMode: String = "Isolated",
    val blockUnsafeLiquidation: Boolean = true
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

    fun updateMaxLeverage(maxLeverage: Int) {
        val clamped = maxLeverage.coerceIn(1, 50)
        prefs.edit().putInt(KEY_MAX_LEVERAGE, clamped).apply()
        _settings.value = _settings.value.copy(maxLeverage = clamped)
    }

    fun updateBlockUnsafeLiquidation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_UNSAFE_LIQ, enabled).apply()
        _settings.value = _settings.value.copy(blockUnsafeLiquidation = enabled)
    }

    fun applyAll(newSettings: RiskSettings) {
        val clampedRisk = newSettings.defaultRiskPercent.coerceIn(0.25, 5.0)
        val clampedLev = newSettings.maxLeverage.coerceIn(1, 50)
        prefs.edit()
            .putFloat(KEY_DEFAULT_RISK_PCT, clampedRisk.toFloat())
            .putInt(KEY_MAX_LEVERAGE, clampedLev)
            .putBoolean(KEY_BLOCK_UNSAFE_LIQ, newSettings.blockUnsafeLiquidation)
            .apply()
        _settings.value = RiskSettings(
            defaultRiskPercent = clampedRisk,
            maxLeverage = clampedLev,
            marginMode = "Isolated",
            blockUnsafeLiquidation = newSettings.blockUnsafeLiquidation
        )
    }

    private fun readSettings(): RiskSettings {
        return RiskSettings(
            defaultRiskPercent = prefs.getFloat(KEY_DEFAULT_RISK_PCT, 1.0f).toDouble(),
            maxLeverage = prefs.getInt(KEY_MAX_LEVERAGE, 20),
            marginMode = "Isolated",
            blockUnsafeLiquidation = prefs.getBoolean(KEY_BLOCK_UNSAFE_LIQ, true)
        )
    }

    companion object {
        private const val PREFS_NAME = "cftx_risk_settings"
        private const val KEY_DEFAULT_RISK_PCT = "default_risk_pct"
        private const val KEY_MAX_LEVERAGE = "max_leverage"
        private const val KEY_BLOCK_UNSAFE_LIQ = "block_unsafe_liq"
    }
}
