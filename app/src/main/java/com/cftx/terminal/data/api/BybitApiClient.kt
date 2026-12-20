package com.cftx.terminal.data.api

import com.cftx.terminal.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Bybit V5 Mainnet HTTP client.
 * Provides connectivity/latency checks and HMAC-SHA256 signing primitives for upcoming trading modules.
 */
class BybitApiClient(
    private val baseUrl: String = BuildConfig.BYBIT_MAINNET_BASE_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    suspend fun pingMainnet(): BybitServerHealth = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val request = Request.Builder()
            .url("$baseUrl/v5/market/time")
            .get()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext BybitServerHealth(
                        reachable = false,
                        latencyMs = elapsedMs,
                        serverTimeSeconds = null,
                        errorMessage = "HTTP ${response.code}"
                    )
                }
                val json = JSONObject(body)
                val retCode = json.optInt("retCode", -1)
                val timeSecond = json.optJSONObject("result")?.optString("timeSecond")?.toLongOrNull()
                BybitServerHealth(
                    reachable = retCode == 0,
                    latencyMs = elapsedMs,
                    serverTimeSeconds = timeSecond,
                    errorMessage = if (retCode == 0) null else json.optString("retMsg", "API error")
                )
            }
        }.getOrElse { ex ->
            BybitServerHealth(
                reachable = false,
                latencyMs = null,
                serverTimeSeconds = null,
                errorMessage = ex.message ?: "Network unreachable"
            )
        }
    }

    /**
     * Generates Bybit V5 HMAC-SHA256 signature for authenticated endpoints:
     * signature = HMAC_SHA256(secret, timestamp + apiKey + recvWindow + payload)
     */
    fun signV5Payload(
        apiKey: String,
        apiSecret: String,
        timestampMs: String,
        recvWindow: String = "5000",
        payload: String = ""
    ): String {
        val preSign = "$timestampMs$apiKey$recvWindow$payload"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(apiSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(preSign.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
