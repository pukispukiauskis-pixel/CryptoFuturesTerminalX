package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.TradeJournalEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionSyncTest {

    private class FakeLocalPositionStore(
        initialPositions: List<PositionEntity> = emptyList(),
        initialJournals: Map<String, TradeJournalEntity> = emptyMap()
    ) : LocalPositionStore {
        val positions = linkedMapOf<String, PositionEntity>().apply {
            initialPositions.forEach { put(it.id, it) }
        }
        val journals = initialJournals.toMutableMap()

        override suspend fun getAllPositionsOnce(): List<PositionEntity> = positions.values.toList()

        override suspend fun getJournalOnce(positionKey: String): TradeJournalEntity? = journals[positionKey]

        override suspend fun upsertPosition(position: PositionEntity) {
            positions[position.id] = position
        }

        override suspend fun updatePosition(position: PositionEntity) {
            positions[position.id] = position
        }

        fun openPositions(): List<PositionEntity> = positions.values.filter { it.isOpen }
        fun closedPositions(): List<PositionEntity> = positions.values.filter { !it.isOpen }
    }

    private class FakeBybitRemoteSource(
        var hasCreds: Boolean = true,
        var openPositionsResult: BybitApiResult<List<BybitOpenPosition>> = BybitApiResult.Success(emptyList()),
        var closedPnlBySymbol: Map<String, BybitApiResult<List<BybitClosedPnlRecord>>> = emptyMap(),
        var setTradingStopResult: BybitApiResult<Unit> = BybitApiResult.Success(Unit)
    ) : BybitPositionRemoteSource {
        val closedPnlQueriedSymbols = mutableListOf<String>()
        val tradingStopsUpdated = mutableListOf<Triple<String, Double, String>>()

        override fun hasCredentials(): Boolean = hasCreds

        override suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>> = openPositionsResult

        override suspend fun getClosedPnl(symbol: String, limit: Int): BybitApiResult<List<BybitClosedPnlRecord>> {
            closedPnlQueriedSymbols.add(symbol)
            return closedPnlBySymbol[symbol] ?: BybitApiResult.Success(emptyList())
        }

        override suspend fun setTradingStop(
            symbol: String,
            stopLossPrice: Double,
            direction: String
        ): BybitApiResult<Unit> {
            tradingStopsUpdated.add(Triple(symbol, stopLossPrice, direction))
            return setTradingStopResult
        }
    }

    private fun sampleOpenEthPosition(): PositionEntity {
        return PositionEntity(
            id = "order_eth_001",
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = "LONG",
            leverage = 5,
            marginMode = "Isolated",
            entryPrice = 3200.0,
            sizeBase = 0.05,
            marginUsdt = 32.0,
            stopLossPrice = 3175.0,
            tp1Price = 3237.5,
            tp2Price = 3262.5,
            tp3Price = 3300.0,
            liquidationPrice = 2580.0,
            riskPercent = 1.0,
            riskAmountUsdt = 1.25,
            riskRewardRatio = 2.5,
            isOpen = true,
            openedAtMs = 1_700_000_000_000L
        )
    }

    @Test
    fun emptyPositionList_clearsLocalGhostPositionAndSavesClosedPnlToHistory() = runBlocking {
        val ethLocal = sampleOpenEthPosition()
        val store = FakeLocalPositionStore(
            initialPositions = listOf(ethLocal),
            initialJournals = mapOf(
                ethLocal.id to TradeJournalEntity(
                    positionKey = ethLocal.id,
                    symbol = "ETHUSDT",
                    selectedTagsCsv = "Trend Pullback|Key Support",
                    note = "4h uptrend retest",
                    updatedAtMs = 1_700_000_050_000L
                )
            )
        )
        val closedRecord = BybitClosedPnlRecord(
            orderId = "bybit_close_999",
            symbol = "ETHUSDT",
            side = "Sell",
            qty = 0.05,
            avgEntryPrice = 3200.0,
            avgExitPrice = 3175.0,
            closedPnl = -1.32,
            leverage = 5,
            updatedTimeMs = 1_700_000_900_000L,
            createdTimeMs = 1_700_000_890_000L
        )
        val remote = FakeBybitRemoteSource(
            openPositionsResult = BybitApiResult.Success(emptyList()),
            closedPnlBySymbol = mapOf("ETHUSDT" to BybitApiResult.Success(listOf(closedRecord)))
        )

        val engine = PositionSyncEngine(remoteSource = remote, localStore = store)
        val report = engine.syncWithExchange(equityUsdtHint = 500.0, nowMs = 1_700_001_000_000L)

        // (a) Active local position is immediately cleared
        assertEquals(0, report.syncedOpenCount)
        assertTrue(store.openPositions().isEmpty())

        // (b) /v5/position/closed-pnl was fetched and real exit/PnL saved in History
        assertEquals(listOf("ETHUSDT"), remote.closedPnlQueriedSymbols)
        val historyList = store.closedPositions()
        assertEquals(1, historyList.size)
        val archived = historyList.first()
        assertFalse(archived.isOpen)
        assertEquals(3175.0, archived.exitPrice ?: 0.0, 0.0001)
        assertEquals(-1.32, archived.realizedPnlUsdt ?: 0.0, 0.0001)
        assertEquals(1_700_000_900_000L, archived.closedAtMs)
        assertEquals("SL", archived.closeReason)
        assertEquals("Trend Pullback|Key Support", archived.journalTagsCsv)
        assertEquals("4h uptrend retest", archived.journalNote)

        // User notification banner matches expected format
        assertEquals(1, report.closedOnExchange.size)
        val banner = report.closedOnExchange.first().formatBanner()
        assertEquals("ETHUSDT pozicija uždaryta biržoje (SL): -1.32 USDT", banner)
    }

    @Test
    fun error110017_triggersSyncAndClearsLocalPositionIntoHistory() = runBlocking {
        assertTrue(BybitPrivateApiClient.isPositionZeroError(110017, "current position is zero"))
        assertTrue(BybitPrivateApiClient.isPositionZeroError(null, "Bybit Error: Current position is zero"))
        assertFalse(BybitPrivateApiClient.isPositionZeroError(10001, "invalid qty"))

        val ethLocal = sampleOpenEthPosition()
        val store = FakeLocalPositionStore(initialPositions = listOf(ethLocal))
        val closedRecord = BybitClosedPnlRecord(
            orderId = "bybit_tp_123",
            symbol = "ETHUSDT",
            side = "Sell",
            qty = 0.05,
            avgEntryPrice = 3200.0,
            avgExitPrice = 3262.5,
            closedPnl = 2.98,
            leverage = 5,
            updatedTimeMs = 1_700_002_000_000L,
            createdTimeMs = 1_700_001_990_000L
        )
        val remote = FakeBybitRemoteSource(
            openPositionsResult = BybitApiResult.Success(emptyList()),
            closedPnlBySymbol = mapOf("ETHUSDT" to BybitApiResult.Success(listOf(closedRecord)))
        )

        val engine = PositionSyncEngine(remoteSource = remote, localStore = store)
        val report = engine.handlePositionZero110017(
            targetPosition = ethLocal,
            equityUsdtHint = 500.0,
            nowMs = 1_700_002_100_000L
        )

        assertTrue(store.openPositions().isEmpty())
        assertEquals(1, store.closedPositions().size)
        val archived = store.closedPositions().first()
        assertEquals(3262.5, archived.exitPrice ?: 0.0, 0.0001)
        assertEquals(2.98, archived.realizedPnlUsdt ?: 0.0, 0.0001)
        assertEquals("TP2", archived.closeReason)
        assertEquals("ETHUSDT pozicija uždaryta biržoje (TP2): +2.98 USDT", report.closedOnExchange.first().formatBanner())
    }

    @Test
    fun parseClosedPnl_parsesBybitV5JsonResponseCorrectly() {
        val sampleJson = JSONObject(
            """
            {
              "retCode": 0,
              "retMsg": "OK",
              "result": {
                "category": "linear",
                "list": [
                  {
                    "symbol": "ETHUSDT",
                    "orderId": "abc-123",
                    "side": "Sell",
                    "qty": "0.05",
                    "avgEntryPrice": "3200.5",
                    "avgExitPrice": "3174.1",
                    "closedPnl": "-1.4125",
                    "leverage": "5",
                    "createdTime": "1700000800000",
                    "updatedTime": "1700000900000"
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val parsed = BybitPrivateApiClient.parseClosedPnl(sampleJson)
        assertTrue(parsed is BybitApiResult.Success)
        val records = (parsed as BybitApiResult.Success).data
        assertEquals(1, records.size)
        val rec = records.first()
        assertEquals("ETHUSDT", rec.symbol)
        assertEquals("Sell", rec.side)
        assertEquals(0.05, rec.qty, 0.0001)
        assertEquals(3200.5, rec.avgEntryPrice, 0.0001)
        assertEquals(3174.1, rec.avgExitPrice, 0.0001)
        assertEquals(-1.4125, rec.closedPnl, 0.0001)
        assertEquals(1700000900000L, rec.updatedTimeMs)
        assertNotNull(rec.orderId)
    }

    @Test
    fun autoBreakevenAfterTp1_movesSlToEntryPlusFeeBufferWhenSizeDrops50Percent() = runBlocking {
        val initialEth = sampleOpenEthPosition().copy(
            sizeBase = 0.10,
            initialSizeBase = 0.10,
            entryPrice = 3200.0,
            stopLossPrice = 3100.0,
            tp1Hit = false
        )
        val store = FakeLocalPositionStore(initialPositions = listOf(initialEth))
        // After TP1 (50%) fills on Bybit, remaining size is 0.05
        val remoteHalfRemaining = BybitOpenPosition(
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = "LONG",
            sizeBase = 0.05,
            entryPrice = 3200.0,
            leverage = 5,
            marginMode = "Isolated",
            marginUsdt = 32.0,
            liquidationPrice = 2580.0,
            stopLossPrice = 3100.0,
            takeProfitPrice = 0.0,
            unrealizedPnlUsdt = 4.5
        )
        val remote = FakeBybitRemoteSource(
            openPositionsResult = BybitApiResult.Success(listOf(remoteHalfRemaining))
        )

        val engine = PositionSyncEngine(remoteSource = remote, localStore = store)
        val report = engine.syncWithExchange(
            equityUsdtHint = 500.0,
            autoBreakevenAfterTp1Enabled = true
        )

        // SL moved automatically to entry * 1.001 = 3203.20
        assertEquals(1, remote.tradingStopsUpdated.size)
        val (sym, newSl, dir) = remote.tradingStopsUpdated.first()
        assertEquals("ETHUSDT", sym)
        assertEquals(3203.20, newSl, 0.001)
        assertEquals("LONG", dir)

        assertEquals(1, report.breakevenMoved.size)
        val updatedLocal = store.positions[initialEth.id]!!
        assertTrue(updatedLocal.tp1Hit)
        assertEquals(3203.20, updatedLocal.stopLossPrice, 0.001)

        // Second sync does NOT call setTradingStop again because tp1Hit is already true
        engine.syncWithExchange(equityUsdtHint = 500.0, autoBreakevenAfterTp1Enabled = true)
        assertEquals(1, remote.tradingStopsUpdated.size)
    }

    @Test
    fun autoBreakevenAfterTp1_shortUsesMinusFeeBufferAndRespectsTickSizeAndToggleOff() = runBlocking {
        assertEquals(99.9, PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(100.0, "SHORT", "SOLUSDT"), 0.0001)
        assertEquals(100.1, PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(100.0, "LONG", "SOLUSDT"), 0.0001)

        // Symbol-aware tickSize quantization: BTCUSDT=0.1, XRPUSDT=0.0001, DOGEUSDT=0.00001
        assertEquals("90213.6", BybitPrivateApiClient.formatOrderPrice(
            PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(90123.4, "LONG", "BTCUSDT"),
            "BTCUSDT"
        ))
        assertEquals("2.4024", BybitPrivateApiClient.formatOrderPrice(
            PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(2.4000, "LONG", "XRPUSDT"),
            "XRPUSDT"
        ))
        assertEquals("0.19980", BybitPrivateApiClient.formatOrderPrice(
            PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(0.20000, "SHORT", "DOGEUSDT"),
            "DOGEUSDT"
        ))

        assertTrue(PositionSyncEngine.isTp1ReductionDetected(initialSizeBase = 0.10, currentSizeBase = 0.05))
        assertFalse(PositionSyncEngine.isTp1ReductionDetected(initialSizeBase = 0.10, currentSizeBase = 0.08))

        // Toggle OFF -> zero trading-stop calls
        val initialEth = sampleOpenEthPosition().copy(sizeBase = 0.10, initialSizeBase = 0.10, tp1Hit = false)
        val store = FakeLocalPositionStore(initialPositions = listOf(initialEth))
        val remoteHalf = BybitOpenPosition(
            symbol = "ETHUSDT", baseAsset = "ETH", direction = "LONG", sizeBase = 0.05,
            entryPrice = 3200.0, leverage = 5, marginMode = "Isolated", marginUsdt = 32.0,
            liquidationPrice = 2580.0, stopLossPrice = 3100.0, takeProfitPrice = 0.0, unrealizedPnlUsdt = 4.0
        )
        val remote = FakeBybitRemoteSource(openPositionsResult = BybitApiResult.Success(listOf(remoteHalf)))
        val engine = PositionSyncEngine(remote, store)
        engine.syncWithExchange(autoBreakevenAfterTp1Enabled = false)
        assertEquals(0, remote.tradingStopsUpdated.size)
    }

    @Test
    fun autoBreakevenAfterTp1_priceAlreadyCrossedBreakeven_doesNotCrashOrSpamRetries() = runBlocking {
        val initialEth = sampleOpenEthPosition().copy(
            sizeBase = 0.10,
            initialSizeBase = 0.10,
            entryPrice = 3200.0,
            stopLossPrice = 3100.0,
            tp1Hit = false
        )
        val store = FakeLocalPositionStore(initialPositions = listOf(initialEth))
        val remoteHalf = BybitOpenPosition(
            symbol = "ETHUSDT", baseAsset = "ETH", direction = "LONG", sizeBase = 0.05,
            entryPrice = 3200.0, leverage = 5, marginMode = "Isolated", marginUsdt = 32.0,
            liquidationPrice = 2580.0, stopLossPrice = 3100.0, takeProfitPrice = 0.0, unrealizedPnlUsdt = -0.5
        )
        val remote = FakeBybitRemoteSource(
            openPositionsResult = BybitApiResult.Success(listOf(remoteHalf)),
            setTradingStopResult = BybitApiResult.ApiError(
                retCode = 10001,
                message = "Bybit Error [/v5/position/trading-stop]: StopLoss set for Buy position should be less than base_price (code 10001)"
            )
        )

        val engine = PositionSyncEngine(remote, store)
        val report1 = engine.syncWithExchange(autoBreakevenAfterTp1Enabled = true)
        assertEquals(1, remote.tradingStopsUpdated.size)
        assertTrue(store.positions[initialEth.id]!!.tp1Hit)
        assertEquals(1, report1.breakevenMoved.size)
        assertTrue(report1.breakevenMoved.first().formatBanner().contains("Breakeven"))

        // Subsequent 7-second syncs MUST NOT spam /v5/position/trading-stop again!
        engine.syncWithExchange(autoBreakevenAfterTp1Enabled = true)
        engine.syncWithExchange(autoBreakevenAfterTp1Enabled = true)
        assertEquals(1, remote.tradingStopsUpdated.size)
    }
}
