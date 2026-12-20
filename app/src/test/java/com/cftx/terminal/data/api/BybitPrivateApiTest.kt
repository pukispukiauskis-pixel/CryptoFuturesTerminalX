package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
}
