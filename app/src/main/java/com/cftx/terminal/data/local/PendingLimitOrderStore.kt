package com.cftx.terminal.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class PendingLimitOrderPlan(
    val orderId: String,
    val orderLinkId: String = "",
    val symbol: String,
    val baseAsset: String,
    val direction: String,
    val leverage: Int,
    val limitPrice: Double,
    val qtyBase: Double,
    val marginUsdt: Double,
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val liquidationPrice: Double,
    val riskPercent: Double,
    val riskAmountUsdt: Double,
    val riskRewardRatio: Double,
    val autoMultiTpEnabled: Boolean,
    val positionIdx: Int = 0,
    val tradingMode: String = TradingMode.LIVE.storageValue,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Storage contract for pending Limit (Maker) entry orders awaiting fill on Bybit,
 * so deferred 3-part Auto Multi-TP (50/30/20) orders are only placed AFTER the position opens.
 */
interface PendingLimitPlanStore {
    fun getPlansForMode(tradingMode: TradingMode): List<PendingLimitOrderPlan>
    fun upsertPlan(plan: PendingLimitOrderPlan)
    fun removePlanByOrderId(orderId: String)
    fun removePlan(symbol: String, direction: String, tradingMode: TradingMode)
}

/**
 * SharedPreferences-backed JSON persistence for pending Limit (Maker) entry plans.
 * Survives app restarts and cleanly isolates DEMO vs LIVE entries.
 */
class PendingLimitOrderStore(context: Context) : PendingLimitPlanStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _plans = MutableStateFlow(readAll())
    val plans: StateFlow<List<PendingLimitOrderPlan>> = _plans.asStateFlow()

    override fun getPlansForMode(tradingMode: TradingMode): List<PendingLimitOrderPlan> {
        synchronized(lock) {
            return _plans.value.filter {
                it.tradingMode.equals(tradingMode.storageValue, ignoreCase = true)
            }
        }
    }

    override fun upsertPlan(plan: PendingLimitOrderPlan) {
        synchronized(lock) {
            val updated = _plans.value.filterNot {
                it.orderId == plan.orderId ||
                    (it.symbol.equals(plan.symbol, ignoreCase = true) &&
                        it.direction.equals(plan.direction, ignoreCase = true) &&
                        it.tradingMode.equals(plan.tradingMode, ignoreCase = true))
            } + plan
            persist(updated)
        }
    }

    override fun removePlanByOrderId(orderId: String) {
        if (orderId.isBlank()) return
        synchronized(lock) {
            val updated = _plans.value.filterNot { it.orderId == orderId }
            if (updated.size != _plans.value.size) {
                persist(updated)
            }
        }
    }

    override fun removePlan(symbol: String, direction: String, tradingMode: TradingMode) {
        val normSym = symbol.trim().uppercase(Locale.US)
        val normDir = direction.trim().uppercase(Locale.US)
        synchronized(lock) {
            val updated = _plans.value.filterNot {
                it.symbol.equals(normSym, ignoreCase = true) &&
                    it.direction.equals(normDir, ignoreCase = true) &&
                    it.tradingMode.equals(tradingMode.storageValue, ignoreCase = true)
            }
            if (updated.size != _plans.value.size) {
                persist(updated)
            }
        }
    }

    private fun persist(list: List<PendingLimitOrderPlan>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("orderId", p.orderId)
                    put("orderLinkId", p.orderLinkId)
                    put("symbol", p.symbol)
                    put("baseAsset", p.baseAsset)
                    put("direction", p.direction)
                    put("leverage", p.leverage)
                    put("limitPrice", p.limitPrice)
                    put("qtyBase", p.qtyBase)
                    put("marginUsdt", p.marginUsdt)
                    put("stopLossPrice", p.stopLossPrice)
                    put("tp1Price", p.tp1Price)
                    put("tp2Price", p.tp2Price)
                    put("tp3Price", p.tp3Price)
                    put("liquidationPrice", p.liquidationPrice)
                    put("riskPercent", p.riskPercent)
                    put("riskAmountUsdt", p.riskAmountUsdt)
                    put("riskRewardRatio", p.riskRewardRatio)
                    put("autoMultiTpEnabled", p.autoMultiTpEnabled)
                    put("positionIdx", p.positionIdx)
                    put("tradingMode", p.tradingMode)
                    put("createdAtMs", p.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_PLANS_JSON, arr.toString()).apply()
        _plans.value = list
    }

    private fun readAll(): List<PendingLimitOrderPlan> {
        val raw = prefs.getString(KEY_PLANS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<PendingLimitOrderPlan>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val orderId = o.optString("orderId").trim()
                val symbol = o.optString("symbol").trim()
                if (orderId.isEmpty() || symbol.isEmpty()) continue
                result.add(
                    PendingLimitOrderPlan(
                        orderId = orderId,
                        orderLinkId = o.optString("orderLinkId", ""),
                        symbol = symbol,
                        baseAsset = o.optString("baseAsset", symbol.removeSuffix("USDT")),
                        direction = o.optString("direction", "LONG"),
                        leverage = o.optInt("leverage", 5),
                        limitPrice = o.optDouble("limitPrice", 0.0),
                        qtyBase = o.optDouble("qtyBase", 0.0),
                        marginUsdt = o.optDouble("marginUsdt", 0.0),
                        stopLossPrice = o.optDouble("stopLossPrice", 0.0),
                        tp1Price = o.optDouble("tp1Price", 0.0),
                        tp2Price = o.optDouble("tp2Price", 0.0),
                        tp3Price = o.optDouble("tp3Price", 0.0),
                        liquidationPrice = o.optDouble("liquidationPrice", 0.0),
                        riskPercent = o.optDouble("riskPercent", 1.0),
                        riskAmountUsdt = o.optDouble("riskAmountUsdt", 0.0),
                        riskRewardRatio = o.optDouble("riskRewardRatio", 2.0),
                        autoMultiTpEnabled = o.optBoolean("autoMultiTpEnabled", true),
                        positionIdx = o.optInt("positionIdx", 0),
                        tradingMode = TradingMode.fromStored(o.optString("tradingMode", "LIVE")).storageValue,
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "cftx_pending_limit_orders"
        private const val KEY_PLANS_JSON = "pending_limit_plans_v1"
    }
}
