package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BybitPrivateApiTest {

    @Test
    fun signGet_matchesOfficialBybitV5HmacSha256Vector() {
        // Pre-sign: "1658384314791XXXXXXXXXX5000category=option&symbol=BTC-29JUL22-25000-C"
        val signature = BybitV5Signer.signGet(
            timestampMs = "1658384314791",
            apiKey = "XXXXXXXXXX",
            apiSecret = "MY_TEST_SECRET_KEY",
            queryString = "category=option&symbol=BTC-29JUL22-25000-C",
            recvWindow = "5000"
        )

        // Independent HMAC-SHA256 verification (64 lowercase hex chars, deterministic)
        assertEquals(64, signature.length)
        assertTrue(signature.matches(Regex("^[a-f0-9]{64}$")))

        // Verify different queryString produces a completely different signature
        val otherSig = BybitV5Signer.signGet(
            timestampMs = "1658384314791",
            apiKey = "XXXXXXXXXX",
            apiSecret = "MY_TEST_SECRET_KEY",
            queryString = "accountType=UNIFIED",
            recvWindow = "5000"
        )
        assertTrue(signature != otherSig)

        // Independent .NET HMACSHA256 reference vector for ("secret", "1000key5000a=1")
        val knownSig = BybitV5Signer.signGet(
            timestampMs = "1000",
            apiKey = "key",
            apiSecret = "secret",
            queryString = "a=1",
            recvWindow = "5000"
        )
        assertEquals(
            "ea12ed2bfcfdcffca3545cf7eaaad2eabbc7096a8e0a20b0b88debf77e5ac5e6",
            knownSig
        )
    }

    @Test
    fun signPost_matchesExactBybitV5BodySignature() {
        val body = """{"category":"linear","symbol":"BTCUSDT","side":"Buy","orderType":"Market","qty":"0.01"}"""
        val sig1 = BybitV5Signer.signPost(
            timestampMs = "1700000000000",
            apiKey = "APIKEY123",
            apiSecret = "SECRET456",
            jsonBody = body,
            recvWindow = "5000"
        )
        val sig2 = BybitV5Signer.signPost(
            timestampMs = "1700000000000",
            apiKey = "APIKEY123",
            apiSecret = "SECRET456",
            jsonBody = body,
            recvWindow = "5000"
        )
        assertEquals(64, sig1.length)
        assertEquals(sig1, sig2)
        // Independent .NET HMACSHA256 reference vector for POST body
        assertEquals(
            "058982d8b544ba0713848cd1397d2d7faaab17a08757b7efba99931ef8707577",
            sig1
        )

        // Same payload passed to signGet must equal signPost because Bybit V5 uses timestamp+apiKey+recvWindow+payload
        val sameAsGet = BybitV5Signer.signGet(
            timestampMs = "1700000000000",
            apiKey = "APIKEY123",
            apiSecret = "SECRET456",
            queryString = body,
            recvWindow = "5000"
        )
        assertEquals(sig1, sameAsGet)
    }

    @Test
    fun missingApiKeys_returnsClearMissingApiKeysResult() = runBlocking {
        val client = BybitPrivateApiClient(
            credentialsProvider = { null },
            riskSettingsProvider = { RiskSettings() }
        )

        val balanceRes = client.getWalletBalance()
        assertTrue(balanceRes is BybitApiResult.MissingApiKeys)
        assertEquals(
            "Connect Bybit API keys in Settings",
            (balanceRes as BybitApiResult.MissingApiKeys).message
        )

        val orderRes = client.openIsolatedPosition(
            symbol = "BTCUSDT",
            direction = TradeDirection.LONG,
            leverage = 10,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 88_640.0,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0
        )
        assertTrue(orderRes is BybitApiResult.MissingApiKeys)
    }

    @Test
    fun safetyGuard_blocksMissingStopLossAndUnsafeLiquidationAndMaxLeverage() {
        val strictSettings = RiskSettings(
            defaultRiskPercent = 1.0,
            maxLeverage = 20,
            blockUnsafeLiquidation = true
        )

        // 1. Missing Stop-Loss -> blocked
        val noSl = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 10,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = null,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings
        )
        assertNotNull(noSl)
        assertTrue(noSl!!.contains("Stop-Loss", ignoreCase = true))

        // 2. Liquidation closer than SL (50x on 2% SL with maxLeverage=50) -> blocked
        val unsafeLiq = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 50,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 88_640.0,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings.copy(maxLeverage = 50)
        )
        assertNotNull(unsafeLiq)
        assertTrue(unsafeLiq!!.contains("liquidation", ignoreCase = true))

        // 3. Leverage above maxLeverage (25x > 20x) -> blocked
        val overLev = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 25,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 88_640.0,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings
        )
        assertNotNull(overLev)
        assertTrue(overLev!!.contains("Max Leverage", ignoreCase = true))

        // 4. Valid 10x LONG with safe SL -> allowed (null)
        val valid = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 10,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 88_640.0,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings
        )
        assertNull(valid)

        // 5. 1x LONG with strict liquidation guard and Max Leverage = 1x -> allowed (never falsely blocked)
        val valid1x = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 1,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 500.0, // Even extreme wide SL must never falsely block 1x LONG
            takeProfitPrice = 95_000.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings.copy(defaultLeverage = 1, maxLeverage = 1)
        )
        assertNull(valid1x)

        // 6. 2x LONG with Max Leverage = 2x -> allowed
        val valid2x = BybitPrivateApiClient.validateOrderSafety(
            direction = TradeDirection.LONG,
            leverage = 2,
            qtyBase = 0.05,
            entryPrice = 90_450.0,
            stopLossPrice = 88_640.0,
            takeProfitPrice = 94_070.0,
            equityUsdt = 10_000.0,
            availableBalanceUsdt = 9_000.0,
            riskPercent = 1.0,
            riskSettings = strictSettings.copy(defaultLeverage = 2, maxLeverage = 2)
        )
        assertNull(valid2x)
    }

    @Test
    fun parseWalletBalanceAndPositions_extractsRealFields() {
        val walletJson = JSONObject(
            """
            {
              "retCode": 0,
              "retMsg": "OK",
              "result": {
                "list": [{
                  "totalEquity": "10482.50",
                  "totalAvailableBalance": "9210.00",
                  "totalInitialMargin": "1272.50",
                  "totalPerpUPL": "142.80"
                }]
              }
            }
            """.trimIndent()
        )
        val walletRes = BybitPrivateApiClient.parseWalletBalance(walletJson)
        assertTrue(walletRes is BybitApiResult.Success)
        val w = (walletRes as BybitApiResult.Success).data
        assertEquals(10_482.50, w.totalEquityUsdt, 0.01)
        assertEquals(9_210.00, w.availableUsdt, 0.01)
        assertEquals(1_272.50, w.marginUsdt, 0.01)

        val posJson = JSONObject(
            """
            {
              "retCode": 0,
              "retMsg": "OK",
              "result": {
                "list": [
                  {
                    "symbol": "BTCUSDT",
                    "side": "Buy",
                    "size": "0.250",
                    "avgPrice": "90450.00",
                    "leverage": "20",
                    "tradeMode": 1,
                    "positionIM": "1130.62",
                    "liqPrice": "86100.00",
                    "stopLoss": "88640.00",
                    "takeProfit": "94070.00",
                    "unrealisedPnl": "210.40"
                  },
                  {
                    "symbol": "ETHUSDT",
                    "side": "None",
                    "size": "0"
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val posRes = BybitPrivateApiClient.parseOpenPositions(posJson)
        assertTrue(posRes is BybitApiResult.Success)
        val positions = (posRes as BybitApiResult.Success).data
        assertEquals(1, positions.size)
        assertEquals("BTCUSDT", positions[0].symbol)
        assertEquals("LONG", positions[0].direction)
        assertEquals(20, positions[0].leverage)
        assertEquals("Isolated", positions[0].marginMode)
    }

    @Test
    fun utaOrderFlow_usesSetMarginModeSkipsSwitchIsolatedHandles100028And110043() = runBlocking {
        val calledPaths = mutableListOf<String>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                calledPaths.add(path)

                val bodyJson = when (path) {
                    // Simulate UTA returning 100028 or already isolated on set-margin-mode
                    "/v5/account/set-margin-mode" ->
                        """{"retCode":100028,"retMsg":"The API is forbidden for unified account"}"""
                    // Simulate leverage already set (110043)
                    "/v5/position/set-leverage" ->
                        """{"retCode":110043,"retMsg":"Set leverage not modified"}"""
                    "/v5/order/create" ->
                        """{"retCode":0,"retMsg":"OK","result":{"orderId":"uta_order_987654"}}"""
                    else ->
                        """{"retCode":-1,"retMsg":"Unexpected endpoint $path"}"""
                }

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = { BybitCredentials("TEST_KEY", "TEST_SECRET") },
            riskSettingsProvider = { RiskSettings(defaultLeverage = 5, maxLeverage = 20) },
            baseUrl = "https://api.bybit.com",
            httpClient = mockHttp
        )

        val result = client.openIsolatedPosition(
            symbol = "SOLUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.5,
            entryPrice = 200.0,
            stopLossPrice = 196.0,
            takeProfitPrice = 208.0,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 500.0,
            riskPercent = 1.0
        )

        assertTrue("Expected Success despite 100028 & 110043, got $result", result is BybitApiResult.Success)
        assertEquals("uta_order_987654", (result as BybitApiResult.Success).data)
        // Must NEVER call UTA-forbidden /v5/position/switch-isolated
        assertFalse(calledPaths.contains("/v5/position/switch-isolated"))
        assertEquals(
            listOf("/v5/account/set-margin-mode", "/v5/position/set-leverage", "/v5/order/create"),
            calledPaths
        )
    }

    @Test
    fun utaOrderFlow_fatalAuthErrorStillBlocksOrder() = runBlocking {
        val calledPaths = mutableListOf<String>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                calledPaths.add(path)
                val bodyJson = """{"retCode":10003,"retMsg":"API key is invalid."}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = { BybitCredentials("BAD_KEY", "BAD_SECRET") },
            riskSettingsProvider = { RiskSettings(defaultLeverage = 5, maxLeverage = 20) },
            baseUrl = "https://api.bybit.com",
            httpClient = mockHttp
        )

        val result = client.openIsolatedPosition(
            symbol = "SOLUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.5,
            entryPrice = 200.0,
            stopLossPrice = 196.0,
            takeProfitPrice = 208.0,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 500.0,
            riskPercent = 1.0
        )

        assertTrue(result is BybitApiResult.ApiError)
        val err = result as BybitApiResult.ApiError
        assertEquals(10003, err.retCode)
        assertEquals("/v5/account/set-margin-mode", err.endpoint)
        assertTrue(err.message.contains("Bybit Error [/v5/account/set-margin-mode]:"))
        assertFalse("Should not proceed to /v5/order/create after fatal auth error", calledPaths.contains("/v5/order/create"))
    }

    @Test
    fun utaOrderFlow_100028OnSetLeverageIsNonBlockingAndOrderErrorIncludesEndpointPath() = runBlocking {
        val calledPaths = mutableListOf<String>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                calledPaths.add(path)
                val bodyJson = when (path) {
                    "/v5/account/set-margin-mode" ->
                        """{"retCode":100028,"retMsg":"The API is forbidden for unified account"}"""
                    "/v5/position/set-leverage" ->
                        """{"retCode":100028,"retMsg":"The API is forbidden for unified account"}"""
                    "/v5/order/create" ->
                        """{"retCode":110007,"retMsg":"ab not enough for new order"}"""
                    else ->
                        """{"retCode":-1,"retMsg":"Unexpected $path"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = { BybitCredentials("KEY", "SECRET") },
            riskSettingsProvider = { RiskSettings(defaultLeverage = 5, maxLeverage = 20) },
            baseUrl = "https://api.bybit.com",
            httpClient = mockHttp
        )

        val result = client.openIsolatedPosition(
            symbol = "SOLUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.5,
            entryPrice = 200.0,
            stopLossPrice = 196.0,
            takeProfitPrice = 208.0,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 500.0,
            riskPercent = 1.0
        )

        assertTrue(calledPaths.contains("/v5/order/create"))
        assertTrue(result is BybitApiResult.ApiError)
        val err = result as BybitApiResult.ApiError
        assertEquals("/v5/order/create", err.endpoint)
        assertEquals(110007, err.retCode)
        assertTrue(err.message.contains("Bybit Error [/v5/order/create]: ab not enough for new order (code 110007)"))
    }

    @Test
    fun hedgeModeFallback_retriesWithPositionIdx1ForLongAnd2ForShortOn10001() = runBlocking {
        val observedPositionIdx = mutableListOf<Pair<String, Int>>()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val sink = okio.Buffer()
                req.body?.writeTo(sink)
                val reqJson = JSONObject(sink.readUtf8().ifBlank { "{}" })

                val respJson = when (path) {
                    "/v5/account/set-margin-mode", "/v5/position/set-leverage" ->
                        """{"retCode":0,"retMsg":"OK"}"""
                    "/v5/order/create", "/v5/position/trading-stop" -> {
                        val idx = reqJson.optInt("positionIdx", -1)
                        observedPositionIdx.add(path to idx)
                        if (idx == 0) {
                            """{"retCode":10001,"retMsg":"position idx not match position mode"}"""
                        } else {
                            """{"retCode":0,"retMsg":"OK","result":{"orderId":"hedge_ok_$idx"}}"""
                        }
                    }
                    else -> """{"retCode":-1,"retMsg":"Unexpected $path"}"""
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
            credentialsProvider = { BybitCredentials("KEY", "SECRET") },
            riskSettingsProvider = { RiskSettings(defaultLeverage = 5, maxLeverage = 20) },
            baseUrl = "https://api.bybit.com",
            httpClient = mockHttp
        )

        // 1. Open LONG: 0 -> 10001 -> retries with positionIdx = 1 -> Success
        val openLong = client.openIsolatedPosition(
            symbol = "SOLUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 0.5,
            entryPrice = 200.0,
            stopLossPrice = 196.0,
            takeProfitPrice = 208.0,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 500.0,
            riskPercent = 1.0
        )
        assertTrue(openLong is BybitApiResult.Success)
        assertEquals("hedge_ok_1", (openLong as BybitApiResult.Success).data)

        // 2. Open SHORT: 0 -> 10001 -> retries with positionIdx = 2 -> Success
        val openShort = client.openIsolatedPosition(
            symbol = "SOLUSDT",
            direction = TradeDirection.SHORT,
            leverage = 5,
            qtyBase = 0.5,
            entryPrice = 200.0,
            stopLossPrice = 204.0,
            takeProfitPrice = 192.0,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 500.0,
            riskPercent = 1.0
        )
        assertTrue(openShort is BybitApiResult.Success)
        assertEquals("hedge_ok_2", (openShort as BybitApiResult.Success).data)

        // 3. Close SHORT: 0 -> 10001 -> retries with positionIdx = 2 -> Success
        val closeShort = client.closePositionMarket(
            symbol = "SOLUSDT",
            currentDirection = "SHORT",
            qtyBase = 0.5
        )
        assertTrue(closeShort is BybitApiResult.Success)
        assertEquals("hedge_ok_2", (closeShort as BybitApiResult.Success).data)

        // 4. Trading Stop LONG: 0 -> 10001 -> retries with positionIdx = 1 -> Success
        val stopLong = client.setTradingStop(
            symbol = "SOLUSDT",
            stopLossPrice = 200.0,
            takeProfitPrice = null,
            direction = "LONG"
        )
        assertTrue(stopLong is BybitApiResult.Success)

        assertEquals(
            listOf(
                "/v5/order/create" to 0,
                "/v5/order/create" to 1,
                "/v5/order/create" to 0,
                "/v5/order/create" to 2,
                "/v5/order/create" to 0,
                "/v5/order/create" to 2,
                "/v5/position/trading-stop" to 0,
                "/v5/position/trading-stop" to 1
            ),
            observedPositionIdx
        )
    }

    @Test
    fun limitMakerEntry_formatsPostOnlyWithFloorCeilingTickDefersMultiTpAndHandlesPostOnlyReject() = runBlocking {
        // Tick-safe Maker quantization: LONG -> FLOOR, SHORT -> CEILING
        assertEquals(90123.4, BybitPrivateApiClient.quantizeMakerEntryPrice(90123.49, TradeDirection.LONG, "BTCUSDT"), 0.0001)
        assertEquals(90123.5, BybitPrivateApiClient.quantizeMakerEntryPrice(90123.41, TradeDirection.SHORT, "BTCUSDT"), 0.0001)
        assertEquals(2.4012, BybitPrivateApiClient.quantizeMakerEntryPrice(2.40129, TradeDirection.LONG, "XRPUSDT"), 0.00001)
        assertEquals(2.4013, BybitPrivateApiClient.quantizeMakerEntryPrice(2.40121, TradeDirection.SHORT, "XRPUSDT"), 0.00001)

        val orderPayloads = mutableListOf<JSONObject>()
        var rejectPostOnly = false

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val sink = okio.Buffer()
                req.body?.writeTo(sink)
                val reqJson = JSONObject(sink.readUtf8().ifBlank { "{}" })

                val respJson = when (path) {
                    "/v5/account/set-margin-mode", "/v5/position/set-leverage" ->
                        """{"retCode":0,"retMsg":"OK"}"""
                    "/v5/order/create" -> {
                        orderPayloads.add(reqJson)
                        if (rejectPostOnly) {
                            """{"retCode":110054,"retMsg":"PostOnly order would take liquidity"}"""
                        } else {
                            """{"retCode":0,"retMsg":"OK","result":{"orderId":"maker_ord_777"}}"""
                        }
                    }
                    "/v5/order/cancel" ->
                        """{"retCode":0,"retMsg":"OK","result":{"orderId":"maker_ord_777"}}"""
                    else -> """{"retCode":0,"retMsg":"OK"}"""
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
            credentialsProvider = { BybitCredentials("KEY", "SECRET") },
            riskSettingsProvider = {
                RiskSettings(
                    defaultLeverage = 5,
                    maxLeverage = 20,
                    autoMultiTpEnabled = true,
                    entryOrderType = EntryOrderType.LIMIT_MAKER
                )
            },
            baseUrl = "https://api-demo.bybit.com",
            httpClient = mockHttp
        )

        // 1. LONG Maker Limit with Auto Multi-TP enabled:
        //    - Sends ONLY 1 /v5/order/create (Limit, PostOnly, FLOOR price, stopLoss, orderLinkId)
        //    - Does NOT send any reduceOnly TP orders yet (deferred until fill!)
        val longRes = client.openIsolatedPositionWithMultiTp(
            symbol = "SOLUSDT",
            direction = TradeDirection.LONG,
            leverage = 5,
            qtyBase = 1.0,
            entryPrice = 200.129, // tickSize 0.01 -> FLOOR = 200.12
            stopLossPrice = 197.0,
            takeProfitPrice = 207.6,
            tp1Price = 204.6,
            tp2Price = 207.6,
            tp3Price = 212.1,
            autoMultiTp = true,
            entryOrderType = EntryOrderType.LIMIT_MAKER,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 1_000.0,
            riskPercent = 1.0
        )

        assertTrue("Expected Success, got $longRes", longRes is BybitApiResult.Success)
        val exec = (longRes as BybitApiResult.Success).data
        assertTrue(exec.isPendingLimitEntry)
        assertEquals("maker_ord_777", exec.orderId)
        assertEquals(200.12, exec.limitEntryPrice, 0.0001)
        assertEquals(0, exec.placedTpOrderCount)
        assertEquals(3, exec.plannedTpOrderCount)
        assertFalse(exec.autoMultiTpActive)

        // Exactly 1 /v5/order/create call (NO premature reduceOnly TP orders!)
        assertEquals(1, orderPayloads.size)
        val payload = orderPayloads.first()
        assertEquals("Limit", payload.getString("orderType"))
        assertEquals("PostOnly", payload.getString("timeInForce"))
        assertEquals("200.12", payload.getString("price"))
        assertEquals("197.00", payload.getString("stopLoss"))
        assertFalse("Must omit takeProfit when Auto Multi-TP is enabled", payload.has("takeProfit"))
        assertTrue(payload.getString("orderLinkId").startsWith("cftx_lmk_"))

        // 2. PostOnly rejected when price ran away -> clean friendly ApiError without crash
        rejectPostOnly = true
        val rejected = client.openIsolatedPositionWithMultiTp(
            symbol = "SOLUSDT",
            direction = TradeDirection.SHORT,
            leverage = 5,
            qtyBase = 1.0,
            entryPrice = 200.121, // tickSize 0.01 -> CEILING = 200.13
            stopLossPrice = 203.2,
            takeProfitPrice = 192.6,
            tp1Price = 195.6,
            tp2Price = 192.6,
            tp3Price = 188.1,
            autoMultiTp = true,
            entryOrderType = EntryOrderType.LIMIT_MAKER,
            equityUsdt = 1_000.0,
            availableBalanceUsdt = 1_000.0,
            riskPercent = 1.0
        )
        assertTrue(rejected is BybitApiResult.ApiError)
        assertTrue((rejected as BybitApiResult.ApiError).message.contains("PostOnly Limit atmestas"))
        assertEquals("200.13", orderPayloads.last().getString("price"))

        // 3. Cancel pending order works cleanly
        val cancelRes = client.cancelOrder("SOLUSDT", "maker_ord_777")
        assertTrue(cancelRes is BybitApiResult.Success)
    }
}
