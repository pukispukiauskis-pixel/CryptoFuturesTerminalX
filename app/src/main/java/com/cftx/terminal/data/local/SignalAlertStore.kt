package com.cftx.terminal.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Pure duplicate-alert suppression helper (1-hour cooldown per symbol + direction).
 */
object SignalDeduplication {
    const val DEFAULT_COOLDOWN_MS: Long = 60L * 60L * 1_000L

    fun keyFor(symbol: String, direction: String): String {
        return "${symbol.trim().uppercase()}_${direction.trim().uppercase()}"
    }

    fun shouldNotify(
        history: Map<String, Long>,
        symbol: String,
        direction: String,
        nowMs: Long,
        cooldownMs: Long = DEFAULT_COOLDOWN_MS
    ): Boolean {
        val key = keyFor(symbol, direction)
        val lastSent = history[key] ?: return true
        return (nowMs - lastSent) >= cooldownMs
    }

    fun recordAndPrune(
        history: Map<String, Long>,
        symbol: String,
        direction: String,
        nowMs: Long,
        retainWindowMs: Long = DEFAULT_COOLDOWN_MS * 24L
    ): Map<String, Long> {
        val key = keyFor(symbol, direction)
        return history
            .filterValues { (nowMs - it) < retainWindowMs }
            .plus(key to nowMs)
    }
}

/**
 * Local storage for Background Signal Alerts preference and 1-hour deduplication ledger.
 */
class SignalAlertStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _backgroundAlertsEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_BACKGROUND_ALERTS_ENABLED, false)
    )
    val backgroundAlertsEnabled: StateFlow<Boolean> = _backgroundAlertsEnabled.asStateFlow()

    fun setBackgroundAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND_ALERTS_ENABLED, enabled).apply()
        _backgroundAlertsEnabled.value = enabled
    }

    @Synchronized
    fun shouldNotify(
        symbol: String,
        direction: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        return SignalDeduplication.shouldNotify(
            history = readHistory(),
            symbol = symbol,
            direction = direction,
            nowMs = nowMs
        )
    }

    @Synchronized
    fun recordNotified(
        symbol: String,
        direction: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val updated = SignalDeduplication.recordAndPrune(
            history = readHistory(),
            symbol = symbol,
            direction = direction,
            nowMs = nowMs
        )
        writeHistory(updated)
    }

    private fun readHistory(): Map<String, Long> {
        val raw = prefs.getString(KEY_SENT_HISTORY, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            val result = mutableMapOf<String, Long>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = json.optLong(k, 0L)
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun writeHistory(map: Map<String, Long>) {
        val json = JSONObject()
        map.forEach { (k, v) -> json.put(k, v) }
        prefs.edit().putString(KEY_SENT_HISTORY, json.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "cftx_signal_alerts"
        private const val KEY_BACKGROUND_ALERTS_ENABLED = "bg_alerts_enabled"
        private const val KEY_SENT_HISTORY = "sent_signal_history"
    }
}
