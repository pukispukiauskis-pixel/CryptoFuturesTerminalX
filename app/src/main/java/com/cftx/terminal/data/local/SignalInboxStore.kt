package com.cftx.terminal.data.local

import android.content.Context
import com.cftx.terminal.domain.engine.StrategySignal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class SignalRecordStatus(val label: String) {
    ACTIVE("Active"),
    EXPIRED("Expired"),
    EXECUTED("Executed"),
    REJECTED("Rejected"),
    SUPPRESSED_OPEN_POSITION("Suppressed / Open Position");

    companion object {
        fun fromStored(raw: String?): SignalRecordStatus {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: EXPIRED
        }
    }
}

data class SignalHistoryRecord(
    val id: String,
    val symbol: String,
    val baseAsset: String,
    val direction: String,
    val strategyName: String,
    val entryPrice: Double,
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val primaryRiskReward: Double,
    val generatedAtMs: Long,
    val expiresAtMs: Long,
    val status: SignalRecordStatus = SignalRecordStatus.ACTIVE
) {
    fun remainingSeconds(nowMs: Long): Int {
        if (status != SignalRecordStatus.ACTIVE) return 0
        return ((expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
    }

    fun isCurrentlyActive(nowMs: Long): Boolean {
        return status == SignalRecordStatus.ACTIVE && nowMs < expiresAtMs
    }
}

/**
 * Pure multi-signal queue and 24h signal history state logic.
 */
object SignalInboxLogic {

    const val SIGNAL_TTL_MS: Long = 15L * 60L * 1_000L
    const val RETENTION_24H_MS: Long = 24L * 60L * 60L * 1_000L
    const val SUPPRESSED_DEDUP_WINDOW_MS: Long = 60L * 60L * 1_000L

    /**
     * Extracts normalized uppercase symbols for all positions with non-zero size.
     */
    fun extractOpenPositionSymbols(positions: List<Pair<String, Double>>): Set<String> {
        return positions
            .filter { (_, size) -> kotlin.math.abs(size) > 0.0 }
            .map { (symbol, _) -> symbol.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * Returns true when [symbol] already has an open position (`size != 0`), so duplicate
     * push notifications for this coin must be suppressed.
     */
    fun shouldSuppressPushForOpenPosition(
        symbol: String,
        openPositionSymbols: Set<String>
    ): Boolean {
        val norm = symbol.trim().uppercase()
        if (norm.isEmpty()) return false
        return openPositionSymbols.any { it.trim().uppercase() == norm }
    }

    fun notificationIdForSymbol(symbol: String): Int {
        val norm = symbol.trim().uppercase()
        val positiveHash = norm.hashCode() and 0x7FFFFFFF
        return if (positiveHash == 0) 1 else positiveHash
    }

    fun fromStrategySignal(
        signal: StrategySignal,
        nowMs: Long = signal.generatedAtMs,
        ttlMs: Long = SIGNAL_TTL_MS
    ): SignalHistoryRecord {
        return SignalHistoryRecord(
            id = "${signal.symbol}_${signal.direction.name}_${nowMs}",
            symbol = signal.symbol,
            baseAsset = signal.baseAsset,
            direction = signal.direction.name,
            strategyName = signal.strategyName,
            entryPrice = signal.entryPrice,
            stopLossPrice = signal.stopLossPrice,
            tp1Price = signal.tp1Price,
            tp2Price = signal.tp2Price,
            tp3Price = signal.tp3Price,
            primaryRiskReward = signal.primaryRiskReward,
            generatedAtMs = nowMs,
            expiresAtMs = nowMs + ttlMs,
            status = SignalRecordStatus.ACTIVE
        )
    }

    fun pruneAndRefresh(
        records: List<SignalHistoryRecord>,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        return records
            .filter { (nowMs - it.generatedAtMs) <= RETENTION_24H_MS }
            .map { rec ->
                if (rec.status == SignalRecordStatus.ACTIVE && nowMs >= rec.expiresAtMs) {
                    rec.copy(status = SignalRecordStatus.EXPIRED)
                } else {
                    rec
                }
            }
            .sortedByDescending { it.generatedAtMs }
    }

    fun activeSignals(
        records: List<SignalHistoryRecord>,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        return pruneAndRefresh(records, nowMs).filter { it.isCurrentlyActive(nowMs) }
    }

    fun upsertSignal(
        records: List<SignalHistoryRecord>,
        incoming: SignalHistoryRecord,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        val refreshed = pruneAndRefresh(records, nowMs).toMutableList()
        val existingActiveIdx = refreshed.indexOfFirst {
            it.symbol.equals(incoming.symbol, ignoreCase = true) &&
                it.direction.equals(incoming.direction, ignoreCase = true) &&
                it.isCurrentlyActive(nowMs)
        }
        if (existingActiveIdx >= 0) {
            val prev = refreshed[existingActiveIdx]
            refreshed[existingActiveIdx] = incoming.copy(
                id = prev.id,
                generatedAtMs = prev.generatedAtMs,
                expiresAtMs = maxOf(prev.expiresAtMs, incoming.expiresAtMs)
            )
        } else {
            refreshed.add(0, incoming)
        }
        return pruneAndRefresh(refreshed, nowMs)
    }

    fun upsertSuppressedSignal(
        records: List<SignalHistoryRecord>,
        incoming: SignalHistoryRecord,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        val refreshed = pruneAndRefresh(records, nowMs).toMutableList()
        val suppressedIncoming = incoming.copy(
            status = SignalRecordStatus.SUPPRESSED_OPEN_POSITION,
            expiresAtMs = nowMs
        )
        val recentSameIdx = refreshed.indexOfFirst {
            it.symbol.equals(incoming.symbol, ignoreCase = true) &&
                it.direction.equals(incoming.direction, ignoreCase = true) &&
                it.status == SignalRecordStatus.SUPPRESSED_OPEN_POSITION &&
                (nowMs - it.generatedAtMs) < SUPPRESSED_DEDUP_WINDOW_MS
        }
        if (recentSameIdx >= 0) {
            val prev = refreshed[recentSameIdx]
            refreshed[recentSameIdx] = suppressedIncoming.copy(id = prev.id)
        } else {
            refreshed.add(0, suppressedIncoming)
        }
        return pruneAndRefresh(refreshed, nowMs)
    }

    fun markStatusById(
        records: List<SignalHistoryRecord>,
        signalId: String,
        newStatus: SignalRecordStatus,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        val updated = records.map { rec ->
            if (rec.id == signalId) rec.copy(status = newStatus) else rec
        }
        return pruneAndRefresh(updated, nowMs)
    }

    fun markExecutedBySymbol(
        records: List<SignalHistoryRecord>,
        symbol: String,
        direction: String,
        nowMs: Long
    ): List<SignalHistoryRecord> {
        val updated = records.map { rec ->
            if (rec.symbol.equals(symbol, ignoreCase = true) &&
                rec.direction.equals(direction, ignoreCase = true) &&
                rec.status == SignalRecordStatus.ACTIVE
            ) {
                rec.copy(status = SignalRecordStatus.EXECUTED)
            } else {
                rec
            }
        }
        return pruneAndRefresh(updated, nowMs)
    }

    fun encodeJson(records: List<SignalHistoryRecord>): String {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("symbol", r.symbol)
                    put("baseAsset", r.baseAsset)
                    put("direction", r.direction)
                    put("strategyName", r.strategyName)
                    put("entryPrice", r.entryPrice)
                    put("stopLossPrice", r.stopLossPrice)
                    put("tp1Price", r.tp1Price)
                    put("tp2Price", r.tp2Price)
                    put("tp3Price", r.tp3Price)
                    put("primaryRiskReward", r.primaryRiskReward)
                    put("generatedAtMs", r.generatedAtMs)
                    put("expiresAtMs", r.expiresAtMs)
                    put("status", r.status.name)
                }
            )
        }
        return arr.toString()
    }

    fun decodeJson(raw: String?): List<SignalHistoryRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<SignalHistoryRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val symbol = o.optString("symbol", "").trim()
                if (symbol.isEmpty()) continue
                list.add(
                    SignalHistoryRecord(
                        id = o.optString("id", "${symbol}_${i}"),
                        symbol = symbol,
                        baseAsset = o.optString("baseAsset", symbol.removeSuffix("USDT")),
                        direction = o.optString("direction", "LONG"),
                        strategyName = o.optString("strategyName", "Trend + Pullback"),
                        entryPrice = o.optDouble("entryPrice", 0.0),
                        stopLossPrice = o.optDouble("stopLossPrice", 0.0),
                        tp1Price = o.optDouble("tp1Price", 0.0),
                        tp2Price = o.optDouble("tp2Price", 0.0),
                        tp3Price = o.optDouble("tp3Price", 0.0),
                        primaryRiskReward = o.optDouble("primaryRiskReward", 2.0),
                        generatedAtMs = o.optLong("generatedAtMs", 0L),
                        expiresAtMs = o.optLong("expiresAtMs", 0L),
                        status = SignalRecordStatus.fromStored(o.optString("status", ""))
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}

/**
 * Local persistent store for active signals and last-24h signal history shared between
 * foreground SignalsViewModel, TopBar Bell History modal, and background SignalScannerWorker.
 */
class SignalInboxStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _signals24h = MutableStateFlow(readAndPrune(System.currentTimeMillis()))
    val signals24h: StateFlow<List<SignalHistoryRecord>> = _signals24h.asStateFlow()

    @Synchronized
    fun refresh(nowMs: Long = System.currentTimeMillis()): List<SignalHistoryRecord> {
        val current = readAndPrune(nowMs)
        _signals24h.value = current
        return current
    }

    @Synchronized
    fun upsertSignals(signals: List<StrategySignal>, nowMs: Long = System.currentTimeMillis()) {
        var list = readAndPrune(nowMs)
        signals.forEach { sig ->
            val rec = SignalInboxLogic.fromStrategySignal(sig, nowMs = nowMs)
            list = SignalInboxLogic.upsertSignal(list, rec, nowMs)
        }
        save(list)
    }

    @Synchronized
    fun upsertSignal(signal: StrategySignal, nowMs: Long = System.currentTimeMillis()) {
        val rec = SignalInboxLogic.fromStrategySignal(signal, nowMs = nowMs)
        val updated = SignalInboxLogic.upsertSignal(readAndPrune(nowMs), rec, nowMs)
        save(updated)
    }

    @Synchronized
    fun upsertSuppressedSignal(signal: StrategySignal, nowMs: Long = System.currentTimeMillis()) {
        val rec = SignalInboxLogic.fromStrategySignal(signal, nowMs = nowMs)
        val updated = SignalInboxLogic.upsertSuppressedSignal(readAndPrune(nowMs), rec, nowMs)
        save(updated)
    }

    /**
     * Records [signal] in the 24h inbox and returns `true` if an Android push notification
     * should be sent, or `false` if suppressed because [openPositionSymbols] already holds
     * an open position on `signal.symbol`.
     */
    @Synchronized
    fun recordSignalAndCheckPushAllowed(
        signal: StrategySignal,
        openPositionSymbols: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        return if (SignalInboxLogic.shouldSuppressPushForOpenPosition(signal.symbol, openPositionSymbols)) {
            upsertSuppressedSignal(signal, nowMs)
            false
        } else {
            upsertSignal(signal, nowMs)
            true
        }
    }

    @Synchronized
    fun markExecuted(symbol: String, direction: String, nowMs: Long = System.currentTimeMillis()) {
        val updated = SignalInboxLogic.markExecutedBySymbol(readAndPrune(nowMs), symbol, direction, nowMs)
        save(updated)
    }

    @Synchronized
    fun markRejected(signalId: String, nowMs: Long = System.currentTimeMillis()) {
        val updated = SignalInboxLogic.markStatusById(
            records = readAndPrune(nowMs),
            signalId = signalId,
            newStatus = SignalRecordStatus.REJECTED,
            nowMs = nowMs
        )
        save(updated)
    }

    private fun readAndPrune(nowMs: Long): List<SignalHistoryRecord> {
        val decoded = SignalInboxLogic.decodeJson(prefs.getString(KEY_RECORDS, null))
        return SignalInboxLogic.pruneAndRefresh(decoded, nowMs)
    }

    private fun save(records: List<SignalHistoryRecord>) {
        prefs.edit().putString(KEY_RECORDS, SignalInboxLogic.encodeJson(records)).apply()
        _signals24h.value = records
    }

    companion object {
        private const val PREFS_NAME = "cftx_signal_inbox"
        private const val KEY_RECORDS = "records_24h"
    }
}
