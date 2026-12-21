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

data class LinearInstrument(
    val symbol: String,
    val baseCoin: String,
    val quoteCoin: String,
    val maxLeverage: String
)

enum class KlineInterval(val bybitCode: String, val durationMs: Long) {
    M15("15", 15L * 60L * 1_000L),
    H1("60", 60L * 60L * 1_000L),
    H4("240", 4L * 60L * 60L * 1_000L)
}

/**
 * Public Bybit V5 Linear Perpetual market data client (/v5/market/kline & /v5/market/instruments-info).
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

    /**
     * Fetches all active Bybit V5 Linear USDT Perpetual instruments:
     * GET /v5/market/instruments-info?category=linear&status=Trading
     */
    suspend fun fetchLinearUsdtInstruments(): Result<List<LinearInstrument>> = withContext(Dispatchers.IO) {
        runCatching {
            val collected = LinkedHashMap<String, LinearInstrument>()
            var cursor = ""
            var pages = 0

            while (pages < 4) {
                val urlBuilder = "$baseUrl/v5/market/instruments-info".toHttpUrl().newBuilder()
                    .addQueryParameter("category", "linear")
                    .addQueryParameter("status", "Trading")
                    .addQueryParameter("limit", "1000")
                if (cursor.isNotBlank()) {
                    urlBuilder.addQueryParameter("cursor", cursor)
                }

                val request = Request.Builder()
                    .url(urlBuilder.build())
                    .get()
                    .build()

                val pageResult = httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Bybit instruments HTTP ${response.code}")
                    }
                    parseLinearInstrumentsPage(response.body?.string().orEmpty())
                }

                pageResult.first.forEach { inst -> collected[inst.symbol] = inst }
                cursor = pageResult.second
                pages++
                if (cursor.isBlank()) break
            }

            collected.values.sortedBy { it.symbol }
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
            return candles.sortedBy { it.openTimeMs }
        }

        internal fun parseLinearInstrumentsPage(body: String): Pair<List<LinearInstrument>, String> {
            val json = JSONObject(body)
            val retCode = json.optInt("retCode", -1)
            if (retCode != 0) {
                val retMsg = json.optString("retMsg", "Bybit API error")
                error("Bybit instruments error ($retCode): $retMsg")
            }
            val resultObj = json.optJSONObject("result") ?: return emptyList<LinearInstrument>() to ""
            val nextCursor = resultObj.optString("nextPageCursor", "").trim()
            val list = resultObj.optJSONArray("list") ?: return emptyList<LinearInstrument>() to nextCursor

            val instruments = ArrayList<LinearInstrument>(list.length())
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol", "").trim().uppercase()
                val quoteCoin = item.optString("quoteCoin", "").trim().uppercase()
                val baseCoin = item.optString("baseCoin", symbol.removeSuffix("USDT")).trim().uppercase()
                val contractType = item.optString("contractType", "")
                val status = item.optString("status", "")

                if (symbol.isBlank() || quoteCoin != "USDT") continue
                if (contractType.isNotBlank() && !contractType.equals("LinearPerpetual", ignoreCase = true)) continue
                if (status.isNotBlank() && !status.equals("Trading", ignoreCase = true)) continue

                val maxLev = item.optJSONObject("leverageFilter")?.optString("maxLeverage", "50") ?: "50"
                instruments.add(
                    LinearInstrument(
                        symbol = symbol,
                        baseCoin = baseCoin,
                        quoteCoin = quoteCoin,
                        maxLeverage = maxLev
                    )
                )
            }
            return instruments to nextCursor
        }
    }
}
