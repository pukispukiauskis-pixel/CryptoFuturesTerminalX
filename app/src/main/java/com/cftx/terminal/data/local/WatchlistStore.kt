package com.cftx.terminal.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure watchlist reducer logic for unit testing and persistence.
 */
object WatchlistLogic {
    val DEFAULT_WATCHLIST: List<String> = listOf(
        "BTCUSDT",
        "ETHUSDT",
        "SOLUSDT",
        "XRPUSDT",
        "DOGEUSDT",
        "SUIUSDT",
        "LINKUSDT",
        "AVAXUSDT",
        "BNBUSDT",
        "ADAUSDT"
    )

    fun normalizeSymbol(raw: String): String = raw.trim().uppercase()

    fun add(current: List<String>, symbol: String): List<String> {
        val norm = normalizeSymbol(symbol)
        if (norm.isBlank() || norm in current) return current
        return current + norm
    }

    fun remove(current: List<String>, symbol: String): List<String> {
        if (current.size <= 1) return current
        val norm = normalizeSymbol(symbol)
        return current.filterNot { it == norm }.ifEmpty { current }
    }

    fun encode(symbols: List<String>): String = symbols.joinToString(",")

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return DEFAULT_WATCHLIST
        val parsed = raw.split(",")
            .map { normalizeSymbol(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        return parsed.ifEmpty { DEFAULT_WATCHLIST }
    }
}

/**
 * Local persistent storage for the user's dynamic Bybit Linear USDT Perpetual Watchlist.
 */
class WatchlistStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _symbols = MutableStateFlow(readSymbols())
    val symbols: StateFlow<List<String>> = _symbols.asStateFlow()

    fun currentSymbols(): List<String> = _symbols.value

    fun addSymbol(symbol: String) {
        val updated = WatchlistLogic.add(_symbols.value, symbol)
        if (updated != _symbols.value) save(updated)
    }

    fun removeSymbol(symbol: String) {
        val updated = WatchlistLogic.remove(_symbols.value, symbol)
        if (updated != _symbols.value) save(updated)
    }

    fun toggleSymbol(symbol: String) {
        val norm = WatchlistLogic.normalizeSymbol(symbol)
        if (norm in _symbols.value) {
            removeSymbol(norm)
        } else {
            addSymbol(norm)
        }
    }

    fun resetToDefaults() {
        save(WatchlistLogic.DEFAULT_WATCHLIST)
    }

    private fun save(list: List<String>) {
        prefs.edit().putString(KEY_SYMBOLS, WatchlistLogic.encode(list)).apply()
        _symbols.value = list
    }

    private fun readSymbols(): List<String> {
        return WatchlistLogic.decode(prefs.getString(KEY_SYMBOLS, null))
    }

    companion object {
        private const val PREFS_NAME = "cftx_watchlist_store"
        private const val KEY_SYMBOLS = "watchlist_symbols"
    }
}
