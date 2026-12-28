package com.cftx.terminal.domain.engine

import com.cftx.terminal.data.api.BybitApiResult
import com.cftx.terminal.data.api.BybitClosedPnlRecord
import com.cftx.terminal.data.api.BybitCredentials
import com.cftx.terminal.data.api.BybitOpenPosition
import com.cftx.terminal.data.api.BybitPositionRemoteSource
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.CredentialsProvider
import com.cftx.terminal.data.api.LocalPositionStore
import com.cftx.terminal.data.api.PositionSyncEngine
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.TradeJournalEntity
import com.cftx.terminal.data.local.TradingMode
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MultiTpPlannerTest {

    @Test
    fun split50_30_20_respectsQtyStepAndAlwaysSumsTo100Percent() {
        // Odd BTC quantity: 0.077 BTC (step 0.001, min 0.001)
        val btcPlan = MultiTpPlanner.buildPlan(
            symbol = "BTCUSDT",
            totalQtyBase = 0.077,
            tp1Price = 92_000.0,
            tp2Price = 94_000.0,
            tp3Price = 97_000.0
        )
        assertFalse(btcPlan.usedFallback)
        assertEquals(3, btcPlan.legs.size)
        assertEquals("0.077", btcPlan.totalQtyFormatted)
        assertEquals("0.038", btcPlan.legs[0].qtyFormatted) // floor(77 * 0.5) = 38
        assertEquals("0.023", btcPlan.legs[1].qtyFormatted) // floor(77 * 0.3) = 23
        assertEquals("0.016", btcPlan.legs[2].qtyFormatted) // remainder 77 - 38 - 23 = 16
        val btcSum = btcPlan.legs.fold(BigDecimal.ZERO) { acc, l -> acc.add(BigDecimal(l.qtyFormatted)) }
        assertEquals(BigDecimal("0.077"), btcSum)

        // Odd XRP quantity: 13.7 XRP (step 1.0, min 1.0) -> quantized to 13
        val xrpPlan = MultiTpPlanner.buildPlan(
            symbol = "XRPUSDT",
            totalQtyBase = 13.7,
            tp1Price = 2.60,
            tp2Price = 2.80,
            tp3Price = 3.10
        )
        assertFalse(xrpPlan.usedFallback)
        assertEquals(3, xrpPlan.legs.size)
        assertEquals("13", xrpPlan.totalQtyFormatted)
        assertEquals("6", xrpPlan.legs[0].qtyFormatted) // 50% -> 6
        assertEquals("3", xrpPlan.legs[1].qtyFormatted) // 30% -> 3
        assertEquals("4", xrpPlan.legs[2].qtyFormatted) // remainder -> 4 (6 + 3 + 4 = 13)
        val xrpSum = xrpPlan.legs.fold(BigDecimal.ZERO) { acc, l -> acc.add(BigDecimal(l.qtyFormatted)) }
        assertEquals(BigDecimal("13"), xrpSum)
    }

    @Test
    fun fallbackTo2PartOr1Part_whenSplitLegFallsBelowMinOrderQty() {
        // 0.03 ETH (step 0.01, min 0.01): 30% of 3 steps = 0 (< min) -> must merge into 2 legs (0.01 + 0.02 = 0.03)
        val twoLegPlan = MultiTpPlanner.buildPlan(
            symbol = "ETHUSDT",
            totalQtyBase = 0.03,
            tp1Price = 3300.0,
            tp2Price = 3400.0,
            tp3Price = 3550.0
        )
        assertTrue(twoLegPlan.usedFallback)
        assertEquals(2, twoLegPlan.legs.size)
        assertEquals("TP1", twoLegPlan.legs[0].label)
        assertEquals("0.01", twoLegPlan.legs[0].qtyFormatted)
        assertEquals(3300.0, twoLegPlan.legs[0].price, 0.0001)
        assertEquals("TP2", twoLegPlan.legs[1].label)
        assertEquals("0.02", twoLegPlan.legs[1].qtyFormatted)
        assertEquals(3400.0, twoLegPlan.legs[1].price, 0.0001)
        val sum2 = twoLegPlan.legs.fold(BigDecimal.ZERO) { acc, l -> acc.add(BigDecimal(l.qtyFormatted)) }
        assertEquals(BigDecimal("0.03"), sum2)

        // 0.01 ETH (step 0.01, min 0.01): cannot split into 2 legs -> single 100% leg at TP2
        val singleLegPlan = MultiTpPlanner.buildPlan(
            symbol = "ETHUSDT",
            totalQtyBase = 0.01,
            tp1Price = 3300.0,
            tp2Price = 3400.0,
            tp3Price = 3550.0
        )
        assertTrue(singleLegPlan.usedFallback)
        assertEquals(1, singleLegPlan.legs.size)
        assertEquals("TP2", singleLegPlan.legs[0].label)
        assertEquals("0.01", singleLegPlan.legs[0].qtyFormatted)
        assertEquals(3400.0, singleLegPlan.legs[0].price, 0.0001)
    }

    @Test
    fun openIsolatedPositionWithMultiTp_sendsSlOnlyMarketEntryAnd3ReduceOnlyLimitTpOrders() = runBlocking {
        val createdOrders = mutableListOf<JSONObject>()
        var cancelledSymbol: String? = null

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val bodyBuf = Buffer()
                req.body?.writeTo(bodyBuf)
                val bodyJson = bodyBuf.readUtf8().takeIf { it.isNotBlank() }?.let { JSONObject(it) }

                if (path == "/v5/order/create" && bodyJson != null) {
                    createdOrders.add(bodyJson)
                } else if (path == "/v5/order/cancel-all" && bodyJson != null) {
                    cancelledSymbol = bodyJson.optString("symbol")
                }

                val respJson = if (path == "/v5/order/create") {
                    """{"retCode":0,"retMsg":"OK","result":{"orderId":"ord_${createdOrders.size}"}}"""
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
            credentialsProvider = CredentialsProvider { BybitCredentials("KEY_TEST", "SECRET_TEST") },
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
        val outcome = (res as BybitApiResult.Success).data
        assertTrue(outcome.autoMultiTpActive)
        assertEquals(3, outcome.placedTpOrderCount)
        assertEquals(4, createdOrders.size) // 1 Market entry + 3 Limit TP orders

        // 1) Entry Market order has stopLoss ONLY (NO takeProfit)
        val entryOrder = createdOrders[0]
        assertEquals("Market", entryOrder.getString("orderType"))
        assertEquals("Buy", entryOrder.getString("side"))
        assertEquals("0.10", entryOrder.getString("qty"))
        assertTrue(entryOrder.has("stopLoss"))
        assertFalse(entryOrder.has("takeProfit"))

        // 2) 3 reduceOnly Limit orders on opposite side (Sell) with 0.05 / 0.03 / 0.02
        val tp1Order = createdOrders[1]
        val tp2Order = createdOrders[2]
        val tp3Order = createdOrders[3]
        listOf(tp1Order, tp2Order, tp3Order).forEach { tp ->
            assertEquals("Limit", tp.getString("orderType"))
            assertEquals("Sell", tp.getString("side"))
            assertTrue(tp.getBoolean("reduceOnly"))
            assertEquals(0, tp.getInt("positionIdx"))
        }
        assertEquals("0.05", tp1Order.getString("qty"))
        assertEquals("3350.00", tp1Order.getString("price"))
        assertEquals("0.03", tp2Order.getString("qty"))
        assertEquals("3450.00", tp2Order.getString("price"))
        assertEquals("0.02", tp3Order.getString("qty"))
        assertEquals("3600.00", tp3Order.getString("price"))

        // 3) cancelAllOrders hits /v5/order/cancel-all for symbol
        val cancelRes = client.cancelAllOrders("ETHUSDT")
        assertTrue(cancelRes is BybitApiResult.Success)
        assertEquals("ETHUSDT", cancelledSymbol)
    }

    @Test
    fun positionSyncEngine_cancelsHangingOrdersWhenPositionClosedOnExchange() = runBlocking {
        val cancelledSymbols = mutableListOf<String>()
        val openEth = PositionEntity(
            id = "eth_multi_tp_1",
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = "LONG",
            leverage = 5,
            entryPrice = 3200.0,
            sizeBase = 0.10,
            marginUsdt = 64.0,
            stopLossPrice = 3100.0,
            tp1Price = 3350.0,
            tp2Price = 3450.0,
            tp3Price = 3600.0,
            liquidationPrice = 2580.0,
            riskPercent = 1.0,
            riskAmountUsdt = 10.0,
            riskRewardRatio = 2.5,
            isOpen = true,
            openedAtMs = 1_700_000_000_000L,
            tradingMode = TradingMode.DEMO.storageValue,
            autoMultiTpActive = true
        )
        val storage = mutableMapOf(openEth.id to openEth)
        val localStore = object : LocalPositionStore {
            override suspend fun getAllPositionsOnce(): List<PositionEntity> = storage.values.toList()
            override suspend fun getJournalOnce(positionKey: String): TradeJournalEntity? = null
            override suspend fun upsertPosition(position: PositionEntity) { storage[position.id] = position }
            override suspend fun updatePosition(position: PositionEntity) { storage[position.id] = position }
        }
        val remoteSource = object : BybitPositionRemoteSource {
            override fun hasCredentials(): Boolean = true
            override suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>> =
                BybitApiResult.Success(emptyList())
            override suspend fun getClosedPnl(symbol: String, limit: Int): BybitApiResult<List<BybitClosedPnlRecord>> =
                BybitApiResult.Success(emptyList())
            override suspend fun cancelAllOrders(symbol: String): BybitApiResult<Unit> {
                cancelledSymbols.add(symbol)
                return BybitApiResult.Success(Unit)
            }
        }

        val engine = PositionSyncEngine(remoteSource = remoteSource, localStore = localStore)
        engine.syncWithExchange(tradingMode = TradingMode.DEMO)

        assertEquals(listOf("ETHUSDT"), cancelledSymbols)
        assertFalse(storage[openEth.id]!!.isOpen)
    }
}
