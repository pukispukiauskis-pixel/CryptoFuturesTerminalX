package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.BackupCodec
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TradingModeAndIsolationTest {

    @Test
    fun environmentRouter_selectsCorrectBaseUrlAndCredentialsForLiveAndDemo() {
        val liveCreds = BybitCredentials(apiKey = "LIVE_KEY_1234", apiSecret = "LIVE_SECRET_1234")
        val demoCreds = BybitCredentials(apiKey = "DEMO_KEY_9999", apiSecret = "DEMO_SECRET_9999")

        val liveEnv = BybitEnvironmentRouter.resolve(TradingMode.LIVE, liveCreds, demoCreds)
        assertEquals("https://api.bybit.com", liveEnv.baseUrl)
        assertEquals("LIVE_KEY_1234", liveEnv.credentials?.apiKey)

        val demoEnv = BybitEnvironmentRouter.resolve(TradingMode.DEMO, liveCreds, demoCreds)
        assertEquals("https://api-demo.bybit.com", demoEnv.baseUrl)
        assertEquals("DEMO_KEY_9999", demoEnv.credentials?.apiKey)
    }

    @Test
    fun privateApiClient_dynamicallyRoutesRequestsBetweenDemoAndLiveEndpoints() = runBlocking {
        var activeMode = TradingMode.DEMO
        val liveCreds = BybitCredentials("LIVE_KEY_AAAA", "LIVE_SECRET_AAAA")
        val demoCreds = BybitCredentials("DEMO_KEY_BBBB", "DEMO_SECRET_BBBB")

        val observedHosts = mutableListOf<String>()
        val observedApiKeys = mutableListOf<String?>()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                observedHosts.add("${req.url.scheme}://${req.url.host}")
                observedApiKeys.add(req.header("X-BAPI-API-KEY"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"retCode":0,"retMsg":"OK","result":{"list":[]}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val client = BybitPrivateApiClient(
            credentialsProvider = CredentialsProvider {
                BybitEnvironmentRouter.resolve(activeMode, liveCreds, demoCreds).credentials
            },
            riskSettingsProvider = { RiskSettings() },
            httpClient = mockHttp,
            tradingModeProvider = { activeMode },
            baseUrlProvider = { activeMode.baseUrl }
        )

        // 1. DEMO request hits api-demo.bybit.com with Demo API key
        val demoRes = client.getOpenPositions()
        assertTrue(demoRes is BybitApiResult.Success)
        assertEquals("https://api-demo.bybit.com", observedHosts.last())
        assertEquals("DEMO_KEY_BBBB", observedApiKeys.last())

        // 2. Switch to LIVE -> next request hits api.bybit.com with Live API key
        activeMode = TradingMode.LIVE
        val liveRes = client.getOpenPositions()
        assertTrue(liveRes is BybitApiResult.Success)
        assertEquals("https://api.bybit.com", observedHosts.last())
        assertEquals("LIVE_KEY_AAAA", observedApiKeys.last())
    }

    @Test
    fun positionSyncEngine_isolatesDemoAndLivePositionsAndHistory() = runBlocking {
        val liveOpenEth = PositionEntity(
            id = "live_eth_1",
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = "LONG",
            leverage = 5,
            entryPrice = 3200.0,
            sizeBase = 0.1,
            marginUsdt = 64.0,
            stopLossPrice = 3150.0,
            tp1Price = 3275.0,
            tp2Price = 3325.0,
            tp3Price = 3400.0,
            liquidationPrice = 2600.0,
            riskPercent = 1.0,
            riskAmountUsdt = 5.0,
            riskRewardRatio = 2.5,
            isOpen = true,
            openedAtMs = 1_700_000_000_000L,
            tradingMode = TradingMode.LIVE.storageValue
        )
        val demoOpenSol = liveOpenEth.copy(
            id = "demo_sol_1",
            symbol = "SOLUSDT",
            baseAsset = "SOL",
            entryPrice = 180.0,
            stopLossPrice = 175.0,
            tp1Price = 187.5,
            tp2Price = 192.5,
            tp3Price = 200.0,
            sizeBase = 2.0,
            marginUsdt = 72.0,
            tradingMode = TradingMode.DEMO.storageValue
        )

        val storage = linkedMapOf(
            liveOpenEth.id to liveOpenEth,
            demoOpenSol.id to demoOpenSol
        )
        val localStore = object : LocalPositionStore {
            override suspend fun getAllPositionsOnce(): List<PositionEntity> = storage.values.toList()
            override suspend fun getJournalOnce(positionKey: String): TradeJournalEntity? = null
            override suspend fun upsertPosition(position: PositionEntity) {
                storage[position.id] = position
            }
            override suspend fun updatePosition(position: PositionEntity) {
                storage[position.id] = position
            }
        }

        // Demo server returns empty open positions + closed SOLUSDT PnL
        val demoRemote = object : BybitPositionRemoteSource {
            override fun hasCredentials(): Boolean = true
            override suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>> =
                BybitApiResult.Success(emptyList())
            override suspend fun getClosedPnl(symbol: String, limit: Int): BybitApiResult<List<BybitClosedPnlRecord>> {
                return BybitApiResult.Success(
                    listOf(
                        BybitClosedPnlRecord(
                            orderId = "demo_close_1",
                            symbol = "SOLUSDT",
                            side = "Sell",
                            qty = 2.0,
                            avgEntryPrice = 180.0,
                            avgExitPrice = 192.5,
                            closedPnl = 24.40,
                            leverage = 5,
                            updatedTimeMs = 1_700_000_500_000L,
                            createdTimeMs = 1_700_000_490_000L
                        )
                    )
                )
            }
        }

        val engine = PositionSyncEngine(remoteSource = demoRemote, localStore = localStore)
        val report = engine.syncWithExchange(
            equityUsdtHint = 10_000.0,
            nowMs = 1_700_000_600_000L,
            tradingMode = TradingMode.DEMO
        )

        // Demo SOL position was closed & moved to DEMO history
        assertEquals(0, report.syncedOpenCount)
        assertEquals(1, report.closedOnExchange.size)
        val archivedDemoSol = storage[demoOpenSol.id]!!
        assertFalse(archivedDemoSol.isOpen)
        assertEquals(TradingMode.DEMO.storageValue, archivedDemoSol.tradingMode)
        assertEquals(24.40, archivedDemoSol.realizedPnlUsdt ?: 0.0, 0.0001)

        // LIVE ETH position remains 100% untouched & open!
        val untouchedLiveEth = storage[liveOpenEth.id]!!
        assertTrue(untouchedLiveEth.isOpen)
        assertEquals(TradingMode.LIVE.storageValue, untouchedLiveEth.tradingMode)

        // BackupCodec preserves DEMO vs LIVE mode on JSON round-trip
        val json = BackupCodec.encodeJsonBackup(
            positions = storage.values.toList(),
            journals = emptyList(),
            riskSettings = RiskSettings()
        )
        val decoded = BackupCodec.decodeJsonBackup(json).getOrThrow()
        assertEquals(
            TradingMode.DEMO.storageValue,
            decoded.positions.first { it.id == demoOpenSol.id }.tradingMode
        )
        assertEquals(
            TradingMode.LIVE.storageValue,
            decoded.positions.first { it.id == liveOpenEth.id }.tradingMode
        )
    }
}
