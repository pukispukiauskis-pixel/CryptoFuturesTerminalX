package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdversarialAuditTest {

    @Test
    fun partialMultiTpFailure_reportsExactPlacedCountWarningAndUniqueOrderLinkIds() = runBlocking {
        val linkIds = mutableListOf<String>()
        var createCount = 0

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val bodyBuf = Buffer()
                req.body?.writeTo(bodyBuf)
                val bodyJson = bodyBuf.readUtf8().takeIf { it.isNotBlank() }?.let { JSONObject(it) }

                val respJson = if (path == "/v5/order/create") {
                    createCount++
                    val linkId = bodyJson?.optString("orderLinkId", "").orEmpty()
                    linkIds.add(linkId)
                    // 1 = Market entry (OK), 2 = TP1 (OK), 3 = TP2 (OK), 4 = TP3 (FAIL!)
                    if (createCount == 4) {
                        """{"retCode":110007,"retMsg":"Order limit exceeded","result":{}}"""
                    } else {
                        """{"retCode":0,"retMsg":"OK","result":{"orderId":"ord_$createCount"}}"""
                    }
                } else {
                    """{"retCode":0,"retMsg":"OK","result":{}}"""
                }

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(respJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = CredentialsProvider { BybitCredentials("KEY_1", "SEC_1") },
            riskSettingsProvider = { RiskSettings(autoMultiTpEnabled = true) },
            baseUrl = "https://api-demo.bybit.com",
            httpClient = mockHttp
        )

        val res = client.openIsolatedPositionWithMultiTp(
            symbol = "ETHUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.10,
            entryPrice = 3200.0,
            stopLossPrice = 3100.0,
            takeProfitPrice = 3450.0,
            tp1Price = 3350.0,
            tp2Price = 3450.0,
            tp3Price = 3600.0,
            autoMultiTp = true,
            entryOrderType = EntryOrderType.MARKET,
            equityUsdt = 1000.0,
            availableBalanceUsdt = 1000.0,
            riskPercent = 1.0
        )

        assertTrue(res is BybitApiResult.Success)
        val exec = (res as BybitApiResult.Success).data
        assertEquals(2, exec.placedTpOrderCount)
        assertEquals(3, exec.plannedTpOrderCount)
        assertNotNull("Partial TP failure must expose explicit tpWarning", exec.tpWarning)
        assertTrue(exec.tpWarning!!.contains("TP3"))

        // Every single order (entry + 3 TP legs) had a unique non-blank orderLinkId <= 36 chars
        assertEquals(4, linkIds.size)
        assertEquals(4, linkIds.toSet().size)
        assertTrue(linkIds.all { it.isNotBlank() && it.length <= 36 })
    }

    @Test
    fun clockDriftCode10002_autoCalibratesServerTimeAndRetriesSuccessfully() = runBlocking {
        var posCalls = 0
        var timeSyncCalls = 0
        val timestampsSent = mutableListOf<Long>()
        val simulatedServerTimeMs = System.currentTimeMillis() + 12_000L

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when (path) {
                    "/v5/market/time" -> {
                        timeSyncCalls++
                        """{"retCode":0,"retMsg":"OK","time":$simulatedServerTimeMs,"result":{"timeSecond":"${simulatedServerTimeMs / 1000}"}}"""
                    }
                    "/v5/position/list" -> {
                        posCalls++
                        req.header("X-BAPI-TIMESTAMP")?.toLongOrNull()?.let { timestampsSent.add(it) }
                        if (posCalls == 1) {
                            """{"retCode":10002,"retMsg":"invalid request, please check your server timestamp or recv_window","result":{}}"""
                        } else {
                            """{"retCode":0,"retMsg":"OK","result":{"list":[]}}"""
                        }
                    }
                    else -> """{"retCode":0,"retMsg":"OK","result":{}}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = CredentialsProvider { BybitCredentials("KEY_1", "SEC_1") },
            riskSettingsProvider = { RiskSettings() },
            baseUrl = "https://api-demo.bybit.com",
            httpClient = mockHttp
        )

        val res = client.getOpenPositions()
        assertTrue("Expected retry after 10002 to succeed", res is BybitApiResult.Success)
        assertEquals(1, timeSyncCalls)
        assertEquals(2, posCalls)
        assertTrue("Second timestamp should be shifted forward by ~12s", timestampsSent[1] - timestampsSent[0] >= 10_000L)
    }

    @Test
    fun http429AndEmptyBody_returnCleanApiErrorWithoutCrashing() = runBlocking {
        var scenario = 0
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                scenario++
                val req = chain.request()
                when (scenario) {
                    1 -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    2 -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<html>502 Bad Gateway</html>".toResponseBody("text/html".toMediaType()))
                        .build()
                }
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = CredentialsProvider { BybitCredentials("KEY_1", "SEC_1") },
            riskSettingsProvider = { RiskSettings() },
            baseUrl = "https://api-demo.bybit.com",
            httpClient = mockHttp
        )

        val r429 = client.getOpenPositions()
        assertTrue(r429 is BybitApiResult.ApiError)
        assertEquals(429, (r429 as BybitApiResult.ApiError).retCode)
        assertTrue(r429.message.contains("429"))

        val rEmpty = client.getOpenPositions()
        assertTrue(rEmpty is BybitApiResult.ApiError)
        assertTrue((rEmpty as BybitApiResult.ApiError).message.contains("Empty response"))

        val rCorrupt = client.getOpenPositions()
        assertTrue(rCorrupt is BybitApiResult.ApiError)
    }

    @Test
    fun midFlightModeSwitch_neverMixesDemoKeysWithLiveEndpoint() = runBlocking {
        var currentMode = TradingMode.DEMO
        val liveCreds = BybitCredentials("LIVE_KEY", "LIVE_SEC")
        val demoCreds = BybitCredentials("DEMO_KEY", "DEMO_SEC")
        val observedPairs = mutableListOf<Pair<String, String?>>()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val apiKey = req.header("X-BAPI-API-KEY")
                observedPairs.add(host to apiKey)
                // Simulate user switching DEMO -> LIVE mid-flight right after first pre-order request!
                currentMode = TradingMode.LIVE
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"retCode":0,"retMsg":"OK","result":{"orderId":"ok_1"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = CredentialsProvider {
                BybitEnvironmentRouter.resolve(currentMode, liveCreds, demoCreds).credentials
            },
            riskSettingsProvider = { RiskSettings(autoMultiTpEnabled = false) },
            httpClient = mockHttp,
            tradingModeProvider = { currentMode },
            baseUrlProvider = { currentMode.baseUrl }
        )

        val res = client.openIsolatedPosition(
            symbol = "ETHUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.05,
            entryPrice = 3200.0,
            stopLossPrice = 3100.0,
            takeProfitPrice = 3450.0,
            equityUsdt = 1000.0,
            availableBalanceUsdt = 1000.0,
            riskPercent = 1.0
        )

        assertTrue(res is BybitApiResult.Success)
        // EVERY request in the operation stayed atomically pinned to api-demo.bybit.com + DEMO_KEY!
        assertTrue(observedPairs.isNotEmpty())
        assertTrue(
            "Expected all mid-flight requests to stay on api-demo.bybit.com with DEMO_KEY, got $observedPairs",
            observedPairs.all { (host, key) -> host == "api-demo.bybit.com" && key == "DEMO_KEY" }
        )
    }

    @Test
    fun small100DemoBalance_blocksBelowMinOrderQtyAndBelowQuantizedMinNotionalBeforeApi() {
        // $100 equity, 1% risk ($1), 2x leverage on BTCUSDT ($90,000, SL $88,650 -> qty 0.00074 < 0.001 BTC)
        val btcEval = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 90_000.0,
                stopLossPrice = 88_650.0,
                takeProfitPrice = 93_375.0,
                leverage = 2,
                direction = TradeDirection.LONG,
                symbol = "BTCUSDT"
            )
        )
        assertFalse(btcEval.meetsExchangeMinimums)
        assertFalse(btcEval.canConfirm)
        assertNotNull(btcEval.exchangeMinimumWarning)
        assertTrue(btcEval.exchangeMinimumWarning!!.contains("0.001 BTC"))

        // XRPUSDT ($2.40, qtyStep=1.0): raw qty = $1.00 / $0.45 = 2.22 XRP ($5.33 raw),
        // but floored to qtyStep=1.0 -> 2 XRP ($4.80 < $5.00 Bybit min notional) -> blocked cleanly!
        val xrpEval = RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = 100.0,
                availableBalanceUsdt = 100.0,
                riskPercent = 1.0,
                entryPrice = 2.40,
                stopLossPrice = 1.95,
                takeProfitPrice = 3.50,
                leverage = 2,
                direction = TradeDirection.LONG,
                symbol = "XRPUSDT"
            )
        )
        assertFalse(xrpEval.meetsExchangeMinimums)
        assertFalse(xrpEval.canConfirm)
        assertNotNull(xrpEval.exchangeMinimumWarning)
        assertTrue(xrpEval.exchangeMinimumWarning!!.contains("min notional"))
    }
}
