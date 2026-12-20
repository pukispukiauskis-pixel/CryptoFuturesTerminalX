package com.cftx.terminal.data.local

import com.cftx.terminal.data.api.BybitMarketClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistAndAlertsTest {

    @Test
    fun defaultWatchlist_containsAllTenPopularUsdtPairs() {
        val defaults = WatchlistLogic.DEFAULT_WATCHLIST
        assertEquals(10, defaults.size)
        assertEquals(
            listOf(
                "BTCUSDT", "ETHUSDT", "SOLUSDT", "XRPUSDT", "DOGEUSDT",
                "SUIUSDT", "LINKUSDT", "AVAXUSDT", "BNBUSDT", "ADAUSDT"
            ),
            defaults
        )
    }

    @Test
    fun watchlistAddAndRemove_deduplicatesAndKeepsAtLeastOneSymbol() {
        val initial = listOf("BTCUSDT", "ETHUSDT")
        val added = WatchlistLogic.add(initial, " suiUsdt ")
        assertEquals(listOf("BTCUSDT", "ETHUSDT", "SUIUSDT"), added)

        val deduped = WatchlistLogic.add(added, "BTCUSDT")
        assertEquals(added, deduped)

        val removed = WatchlistLogic.remove(listOf("BTCUSDT", "ETHUSDT"), "ETHUSDT")
        assertEquals(listOf("BTCUSDT"), removed)

        // Cannot remove the last remaining symbol
        val kept = WatchlistLogic.remove(removed, "BTCUSDT")
        assertEquals(listOf("BTCUSDT"), kept)

        val encoded = WatchlistLogic.encode(added)
        assertEquals(added, WatchlistLogic.decode(encoded))
    }

    @Test
    fun signalDeduplication_blocksDuplicateWithinOneHourAndAllowsAfterCooldown() {
        val t0 = 1_700_000_000_000L
        var history = emptyMap<String, Long>()

        assertTrue(SignalDeduplication.shouldNotify(history, "BTCUSDT", "LONG", t0))
        history = SignalDeduplication.recordAndPrune(history, "BTCUSDT", "LONG", t0)

        // 15 minutes later -> suppressed
        val t15m = t0 + 15L * 60L * 1_000L
        assertFalse(SignalDeduplication.shouldNotify(history, "BTCUSDT", "LONG", t15m))

        // 59 minutes later -> still suppressed
        val t59m = t0 + 59L * 60L * 1_000L
        assertFalse(SignalDeduplication.shouldNotify(history, "BTCUSDT", "LONG", t59m))

        // Different direction or different symbol -> allowed immediately
        assertTrue(SignalDeduplication.shouldNotify(history, "BTCUSDT", "SHORT", t15m))
        assertTrue(SignalDeduplication.shouldNotify(history, "ETHUSDT", "LONG", t15m))

        // 61 minutes later -> allowed again
        val t61m = t0 + 61L * 60L * 1_000L
        assertTrue(SignalDeduplication.shouldNotify(history, "BTCUSDT", "LONG", t61m))
    }

    @Test
    fun parseLinearInstrumentsPage_filtersActiveLinearUsdtPerpetuals() {
        val payload = """
            {
              "retCode": 0,
              "retMsg": "OK",
              "result": {
                "nextPageCursor": "cursor123",
                "list": [
                  {
                    "symbol": "BTCUSDT",
                    "baseCoin": "BTC",
                    "quoteCoin": "USDT",
                    "contractType": "LinearPerpetual",
                    "status": "Trading",
                    "leverageFilter": { "maxLeverage": "100.00" }
                  },
                  {
                    "symbol": "BTCUSD",
                    "baseCoin": "BTC",
                    "quoteCoin": "USD",
                    "contractType": "InversePerpetual",
                    "status": "Trading"
                  },
                  {
                    "symbol": "SUIUSDT",
                    "baseCoin": "SUI",
                    "quoteCoin": "USDT",
                    "contractType": "LinearPerpetual",
                    "status": "Trading",
                    "leverageFilter": { "maxLeverage": "50.00" }
                  }
                ]
              }
            }
        """.trimIndent()

        val (instruments, cursor) = BybitMarketClient.parseLinearInstrumentsPage(payload)
        assertEquals("cursor123", cursor)
        assertEquals(2, instruments.size)
        assertEquals("BTCUSDT", instruments[0].symbol)
        assertEquals("SUIUSDT", instruments[1].symbol)
        assertEquals("50.00", instruments[1].maxLeverage)
    }
}
