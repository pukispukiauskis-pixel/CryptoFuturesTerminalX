package com.cftx.terminal.data.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.WatchlistStore
import com.cftx.terminal.domain.engine.StrategyEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Periodic 15-minute background scanner evaluating all Watchlist USDT Perpetual pairs
 * against StrategyEngine ("Trend + Pullback" v1.0) and sending deduplicated Android alerts.
 */
class SignalScannerWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val alertStore = SignalAlertStore(applicationContext)
        if (!alertStore.backgroundAlertsEnabled.value) {
            return Result.success()
        }

        val notificationManager = SignalNotificationManager(applicationContext)
        if (!notificationManager.hasNotificationPermission()) {
            return Result.success()
        }

        val watchlistStore = WatchlistStore(applicationContext)
        val riskSettings = RiskSettingsStore(applicationContext).settings.value
        val marketClient = BybitMarketClient()
        val strategyEngine = StrategyEngine()

        val symbols = watchlistStore.currentSymbols()
        if (symbols.isEmpty()) return Result.success()

        val nowMs = System.currentTimeMillis()
        val gate = Semaphore(permits = 3)
        val evalLeverage = riskSettings.defaultLeverage.coerceIn(1, riskSettings.maxLeverage)

        return runCatching {
            coroutineScope {
                symbols.map { symbol ->
                    async {
                        gate.withPermit {
                            val h1Res = marketClient.fetchKlines(
                                symbol = symbol,
                                interval = KlineInterval.H1,
                                limit = BybitMarketClient.DEFAULT_CANDLE_LIMIT
                            )
                            val h4Res = marketClient.fetchKlines(
                                symbol = symbol,
                                interval = KlineInterval.H4,
                                limit = BybitMarketClient.DEFAULT_CANDLE_LIMIT
                            )
                            if (h1Res.isFailure || h4Res.isFailure) return@withPermit

                            val closed1h = dropFormingCandle(h1Res.getOrDefault(emptyList()), KlineInterval.H1, nowMs)
                            val closed4h = dropFormingCandle(h4Res.getOrDefault(emptyList()), KlineInterval.H4, nowMs)

                            val scan = strategyEngine.evaluatePair(
                                symbol = symbol,
                                candles1h = closed1h,
                                candles4h = closed4h,
                                riskPercent = riskSettings.defaultRiskPercent,
                                leverage = evalLeverage,
                                nowMs = nowMs
                            )

                            val signal = scan.signal ?: return@withPermit
                            if (alertStore.shouldNotify(signal.symbol, signal.direction.name, nowMs)) {
                                if (notificationManager.showSignalNotification(signal)) {
                                    alertStore.recordNotified(signal.symbol, signal.direction.name, nowMs)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    private fun dropFormingCandle(
        candles: List<Candle>,
        interval: KlineInterval,
        nowMs: Long
    ): List<Candle> {
        if (candles.size <= 1) return candles
        val last = candles.last()
        return if (last.openTimeMs + interval.durationMs > nowMs) {
            candles.dropLast(1)
        } else {
            candles
        }
    }
}
