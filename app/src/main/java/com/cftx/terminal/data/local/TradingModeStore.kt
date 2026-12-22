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

/**
 * Local persistent store for active Bybit trading environment (LIVE Mainnet vs DEMO Trading).
 * Defaults to LIVE to preserve existing Mainnet sessions on upgrade.
 */
class TradingModeStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(
        TradingMode.fromStored(prefs.getString(KEY_TRADING_MODE, TradingMode.LIVE.storageValue))
    )
    val mode: StateFlow<TradingMode> = _mode.asStateFlow()

    fun currentMode(): TradingMode = _mode.value

    fun setMode(newMode: TradingMode) {
        prefs.edit().putString(KEY_TRADING_MODE, newMode.storageValue).apply()
        _mode.value = newMode
    }

    companion object {
        private const val PREFS_NAME = "cftx_trading_mode"
        private const val KEY_TRADING_MODE = "active_trading_mode"
    }
}
