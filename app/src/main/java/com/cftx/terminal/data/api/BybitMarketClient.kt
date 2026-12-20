package com.cftx.terminal.data.api

import com.cftx.terminal.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Candle(
    val openTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

enum class KlineInterval(val bybitCode: String, val durationMs: Long) {
    H1("60", 60L * 60L * 1_000L),
    H4("240", 4L * 60L * 60L * 1_000L)
}

/**
 * Public Bybit V5 Linear Perpetual market data client (/v5/market/kline).
 * Fetches 1h and 4h candle history (250 candles) sorted chronologically (oldest -> newest).
 */
class BybitMarketClient(
    private val baseUrl: String = BuildConfig.BYBIT_MAINNET_BASE_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {

    suspend fun fetchKlines(
        symbol: String,
        interval: KlineInterval,
        limit: Int = DEFAULT_CANDLE_LIMIT
    ): Result<List<Candle>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$baseUrl/v5/market/kline".toHttpUrl().newBuilder()
                .addQueryParameter("category", "linear")
                .addQueryParameter("symbol", symbol)
                .addQueryParameter("interval", interval.bybitCode)
                .addQueryParameter("limit", limit.coerceIn(1, 1000).toString())
                .build()

            val request = Request.Builder()
                .url(url)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Bybit kline HTTP ${response.code} for $symbol (${interval.bybitCode})")
                }
                val body = response.body?.string().orEmpty()
                parseKlineResponse(body)
            }
        }
    }

    companion object {
        const val DEFAULT_CANDLE_LIMIT = 250

        internal fun parseKlineResponse(body: String): List<Candle> {
            val json = JSONObject(body)
            val retCode = json.optInt("retCode", -1)
            if (retCode != 0) {
                val retMsg = json.optString("retMsg", "Bybit API error")
                error("Bybit kline error ($retCode): $retMsg")
            }
            val list = json.optJSONObject("result")?.optJSONArray("list") ?: return emptyList()
            val candles = ArrayList<Candle>(list.length())
            for (i in 0 until list.length()) {
                val item = list.optJSONArray(i) ?: continue
                if (item.length() < 6) continue
                val openTime = item.optString(0).toLongOrNull() ?: continue
                val open = item.optString(1).toDoubleOrNull() ?: continue
                val high = item.optString(2).toDoubleOrNull() ?: continue
                val low = item.optString(3).toDoubleOrNull() ?: continue
                val close = item.optString(4).toDoubleOrNull() ?: continue
                val volume = item.optString(5).toDoubleOrNull() ?: 0.0
                candles.add(
                    Candle(
                        openTimeMs = openTime,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        volume = volume
                    )
                )
            }
            // Bybit returns newest-first; sort ascending (oldest -> newest) for indicator math
            return candles.sortedBy { it.openTimeMs }
        }
    }
}
