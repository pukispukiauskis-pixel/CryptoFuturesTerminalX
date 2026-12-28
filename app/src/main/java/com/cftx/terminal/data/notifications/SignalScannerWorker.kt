package com.cftx.terminal.data.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cftx.terminal.data.api.BybitApiResult
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.api.SecureVaultCredentialsProvider
import com.cftx.terminal.data.local.CftxDatabase
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.SignalAlertStore
import com.cftx.terminal.data.local.SignalInboxLogic
import com.cftx.terminal.data.local.SignalInboxStore
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.data.local.WatchlistStore
import com.cftx.terminal.domain.engine.StrategyEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Periodic 15-minute background scanner evaluating all Watchlist USDT Perpetual pairs
 * using the user's selected filter mode (Strict 1h/4h or Balanced 15m/1h) and sending
 * deduplicated Android notifications.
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
        val signalInboxStore = SignalInboxStore(applicationContext)
        val riskSettings = RiskSettingsStore(applicationContext).settings.value
        val marketClient = BybitMarketClient()
        val strategyEngine = StrategyEngine()

        val symbols = watchlistStore.currentSymbols()
        if (symbols.isEmpty()) return Result.success()

        val mode = riskSettings.strategyMode
        val entryInterval = if (mode == StrategyFilterMode.STRICT) KlineInterval.H1 else KlineInterval.M15
        val trendInterval = if (mode == StrategyFilterMode.STRICT) KlineInterval.H4 else KlineInterval.H1

        val nowMs = System.currentTimeMillis()
        signalInboxStore.refresh(nowMs)
        val openPositionSymbols = fetchOpenPositionSymbols(riskSettings)
        val enforceBtcAlignment = riskSettings.btcTrendAlignmentEnabled
        val cachedBtcTrendResult = if (enforceBtcAlignment) {
            marketClient.fetchKlines(
                symbol = "BTCUSDT",
                interval = trendInterval,
                limit = BybitMarketClient.DEFAULT_CANDLE_LIMIT
            )
        } else {
            null
        }
        val btcTrendBias = cachedBtcTrendResult?.getOrNull()?.let { candles ->
            val closedBtcTrend = dropFormingCandle(candles, trendInterval, nowMs)
            StrategyEngine.evaluateTrendBias(closedBtcTrend, mode)
        }
        val gate = Semaphore(permits = 3)
        val evalLeverage = riskSettings.defaultLeverage.coerceIn(1, riskSettings.maxLeverage)

        return runCatching {
            coroutineScope {
                symbols.map { symbol ->
                    async {
                        gate.withPermit {
                            val entryRes = marketClient.fetchKlines(
                                symbol = symbol,
                                interval = entryInterval,
                                limit = BybitMarketClient.DEFAULT_CANDLE_LIMIT
                            )
                            val trendRes = if (symbol.equals("BTCUSDT", ignoreCase = true) && cachedBtcTrendResult != null) {
                                cachedBtcTrendResult
                            } else {
                                marketClient.fetchKlines(
                                    symbol = symbol,
                                    interval = trendInterval,
                                    limit = BybitMarketClient.DEFAULT_CANDLE_LIMIT
                                )
                            }
                            if (entryRes.isFailure || trendRes.isFailure) return@withPermit

                            val closedEntry = dropFormingCandle(entryRes.getOrDefault(emptyList()), entryInterval, nowMs)
                            val closedTrend = dropFormingCandle(trendRes.getOrDefault(emptyList()), trendInterval, nowMs)

                            val scan = strategyEngine.evaluatePairWithMode(
                                symbol = symbol,
                                entryCandles = closedEntry,
                                trendCandles = closedTrend,
                                mode = mode,
                                riskPercent = riskSettings.defaultRiskPercent,
                                leverage = evalLeverage,
                                btcTrendBias = btcTrendBias,
                                enforceBtcAlignment = enforceBtcAlignment,
                                entryOrderType = riskSettings.entryOrderType,
                                nowMs = nowMs
                            )

                            val signal = scan.signal ?: return@withPermit
                            val pushAllowed = signalInboxStore.recordSignalAndCheckPushAllowed(
                                signal = signal,
                                openPositionSymbols = openPositionSymbols,
                                nowMs = nowMs
                            )
                            if (pushAllowed && alertStore.shouldNotify(signal.symbol, signal.direction.name, nowMs)) {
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

    private suspend fun fetchOpenPositionSymbols(
        riskSettings: com.cftx.terminal.data.local.RiskSettings
    ): Set<String> {
        val secureVault = SecureVault(applicationContext)
        val activeMode = TradingModeStore(applicationContext).currentMode()
        val privateApiClient = BybitPrivateApiClient(
            credentialsProvider = SecureVaultCredentialsProvider(
                secureVault = secureVault,
                tradingModeProvider = { activeMode }
            ),
            riskSettingsProvider = { riskSettings },
            tradingModeProvider = { activeMode },
            baseUrlProvider = { activeMode.baseUrl }
        )
        if (privateApiClient.hasCredentials()) {
            when (val openRes = privateApiClient.getOpenPositions()) {
                is BybitApiResult.Success -> {
                    return SignalInboxLogic.extractOpenPositionSymbols(
                        openRes.data.map { it.symbol to it.sizeBase }
                    )
                }
                else -> {
                    // Fall through to local DB snapshot when API is temporarily unreachable
                }
            }
        }
        return runCatching {
            val localPositions = CftxDatabase.getInstance(applicationContext)
                .tradeJournalDao()
                .getPositionsByModeOnce(activeMode.storageValue)
                .filter { it.isOpen }
            SignalInboxLogic.extractOpenPositionSymbols(
                localPositions.map { it.symbol to it.sizeBase }
            )
        }.getOrDefault(emptySet())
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
