package com.cftx.terminal.ui.screens.signals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.api.LiveTicker
import com.cftx.terminal.data.api.WsConnectionStatus
import com.cftx.terminal.domain.engine.IsolatedFuturesCalculation
import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.PairScanResult
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.StrategyEngine
import com.cftx.terminal.domain.engine.StrategySignal
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AccountBalanceSummary(
    val totalEquityUsdt: Double = 10_482.50,
    val availableUsdt: Double = 9_210.00,
    val marginUsdt: Double = 1_272.50,
    val todayPnlUsdt: Double = 142.80,
    val todayPnlPercent: Double = 1.38
)

data class SniperSignal(
    val id: String,
    val symbol: String,
    val baseAsset: String,
    val direction: TradeDirection,
    val marginMode: String = "Isolated",
    val strategyName: String,
    val entryPrice: Double,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val expiresInSeconds: Int,
    val maintenanceMarginRate: Double = RiskCalculations.BYBIT_TIER1_MMR
)

data class SignalsUiState(
    val balance: AccountBalanceSummary = AccountBalanceSummary(),
    val wsStatus: WsConnectionStatus = WsConnectionStatus.CONNECTING,
    val latencyMs: Long? = null,
    val liveTickers: Map<String, LiveTicker> = emptyMap(),
    val isScanning: Boolean = true,
    val lastScanError: String? = null,
    val lastScanTimestampMs: Long? = null,
    val scanResults: List<PairScanResult> = emptyList(),
    val activeSignal: SniperSignal? = null,
    val remainingSeconds: Int = 0,
    val leverage: Int = 10,
    val riskPercent: Double = 1.0,
    val calculation: IsolatedFuturesCalculation? = null,
    val actionBanner: String? = null,
    val actionBannerIsError: Boolean = false
)

class SignalsViewModel(
    private val bybitPublicWebSocket: BybitPublicWebSocket,
    private val bybitMarketClient: BybitMarketClient,
    private val strategyEngine: StrategyEngine
) : ViewModel() {

    private val riskPresets = listOf(0.5, 1.0, 1.5, 2.0)
    private val trackedSymbols = BybitPublicWebSocket.DEFAULT_SYMBOLS

    private val detectedSignals = mutableListOf<SniperSignal>()
    private val rejectedSignalIds = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(SignalsUiState())
    val uiState: StateFlow<SignalsUiState> = _uiState.asStateFlow()

    init {
        bybitPublicWebSocket.connect()
        observeLiveMarketStream()
        startExpiryTicker()
        startPeriodicScanner()
    }

    private fun observeLiveMarketStream() {
        viewModelScope.launch {
            bybitPublicWebSocket.streamState.collect { stream ->
                _uiState.update { state ->
                    state.copy(
                        wsStatus = stream.status,
                        latencyMs = stream.latencyMs,
                        liveTickers = stream.tickers
                    )
                }
            }
        }
    }

    private fun startExpiryTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                _uiState.update { state ->
                    if (state.activeSignal != null && state.remainingSeconds > 0) {
                        state.copy(remainingSeconds = state.remainingSeconds - 1)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun startPeriodicScanner() {
        viewModelScope.launch {
            scanMarket(manual = false)
            while (isActive) {
                delay(AUTO_RESCAN_INTERVAL_MS)
                scanMarket(manual = false)
            }
        }
    }

    fun rescanNow() {
        rejectedSignalIds.clear()
        viewModelScope.launch {
            scanMarket(manual = true)
        }
    }

    private suspend fun scanMarket(manual: Boolean) {
        _uiState.update {
            it.copy(
                isScanning = true,
                lastScanError = null,
                actionBanner = if (manual) null else it.actionBanner
            )
        }

        val currentState = _uiState.value
        val nowMs = System.currentTimeMillis()
        val errors = mutableListOf<String>()

        val results = coroutineScope {
            trackedSymbols.map { symbol ->
                async {
                    val h1Deferred = async {
                        bybitMarketClient.fetchKlines(symbol, KlineInterval.H1, BybitMarketClient.DEFAULT_CANDLE_LIMIT)
                    }
                    val h4Deferred = async {
                        bybitMarketClient.fetchKlines(symbol, KlineInterval.H4, BybitMarketClient.DEFAULT_CANDLE_LIMIT)
                    }

                    val h1Res = h1Deferred.await()
                    val h4Res = h4Deferred.await()

                    if (h1Res.isFailure || h4Res.isFailure) {
                        val err = h1Res.exceptionOrNull()?.message
                            ?: h4Res.exceptionOrNull()?.message
                            ?: "Kline request failed"
                        synchronized(errors) { errors.add("$symbol: $err") }
                        return@async null
                    }

                    val closed1h = dropFormingCandle(h1Res.getOrDefault(emptyList()), KlineInterval.H1, nowMs)
                    val closed4h = dropFormingCandle(h4Res.getOrDefault(emptyList()), KlineInterval.H4, nowMs)

                    strategyEngine.evaluatePair(
                        symbol = symbol,
                        candles1h = closed1h,
                        candles4h = closed4h,
                        equityUsdt = currentState.balance.totalEquityUsdt,
                        availableBalanceUsdt = currentState.balance.availableUsdt,
                        riskPercent = currentState.riskPercent,
                        leverage = currentState.leverage,
                        nowMs = nowMs
                    )
                }
            }.awaitAll().filterNotNull()
        }

        detectedSignals.clear()
        results.mapNotNull { it.signal }
            .map { it.toSniperSignal() }
            .filterNot { rejectedSignalIds.contains(it.id) }
            .forEach { detectedSignals.add(it) }

        val nextActive = detectedSignals.firstOrNull()

        _uiState.update { state ->
            val calc = nextActive?.let {
                compute(state.balance, it, state.leverage, state.riskPercent)
            }
            state.copy(
                isScanning = false,
                lastScanTimestampMs = System.currentTimeMillis(),
                lastScanError = if (results.isEmpty() && errors.isNotEmpty()) errors.first() else null,
                scanResults = results,
                activeSignal = nextActive,
                remainingSeconds = nextActive?.expiresInSeconds ?: 0,
                calculation = calc
            )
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

    private fun StrategySignal.toSniperSignal(): SniperSignal {
        return SniperSignal(
            id = "${symbol}_${direction.name}_${entryPrice.toLong()}",
            symbol = symbol,
            baseAsset = baseAsset,
            direction = direction,
            strategyName = strategyName,
            entryPrice = entryPrice,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = tp2Price, // Primary R:R 1:2.5 (>= 1:2.0)
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            expiresInSeconds = SIGNAL_TTL_SECONDS
        )
    }

    fun onLeverageChanged(newLeverage: Int) {
        val clamped = newLeverage.coerceIn(1, 50)
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(state.balance, it, clamped, state.riskPercent)
            }
            state.copy(
                leverage = clamped,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    fun cycleRiskPercent() {
        _uiState.update { state ->
            val currentIdx = riskPresets.indexOfFirst { it == state.riskPercent }
            val nextRisk = riskPresets[(currentIdx + 1) % riskPresets.size]
            val calc = state.activeSignal?.let {
                compute(state.balance, it, state.leverage, nextRisk)
            }
            state.copy(
                riskPercent = nextRisk,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    fun rejectCurrentSignal() {
        val current = _uiState.value.activeSignal ?: return
        rejectedSignalIds.add(current.id)
        detectedSignals.removeAll { it.id == current.id }

        val nextSignal = detectedSignals.firstOrNull()
        _uiState.update { state ->
            val calc = nextSignal?.let {
                compute(state.balance, it, state.leverage, state.riskPercent)
            }
            state.copy(
                activeSignal = nextSignal,
                remainingSeconds = nextSignal?.expiresInSeconds ?: 0,
                calculation = calc,
                actionBanner = if (nextSignal != null) {
                    "${current.symbol} rejected. Loaded ${nextSignal.symbol} setup."
                } else {
                    "${current.symbol} signal rejected. Returning to live Bybit Mainnet scanner."
                },
                actionBannerIsError = false
            )
        }
    }

    fun confirmCurrentSignal() {
        val state = _uiState.value
        val signal = state.activeSignal ?: return
        val calc = state.calculation ?: return
        if (!calc.canConfirm) {
            val reason = when {
                !calc.hasValidStopLoss -> "Order blocked: mandatory Stop-Loss is missing or invalid."
                !calc.isLiquidationSafe -> "Order blocked: liquidation price is closer than Stop-Loss. Lower leverage."
                !calc.hasSufficientMargin -> "Order blocked: required margin exceeds available USDT balance."
                else -> "Order validation failed."
            }
            _uiState.update { it.copy(actionBanner = reason, actionBannerIsError = true) }
            return
        }

        val updatedBalance = state.balance.copy(
            availableUsdt = (state.balance.availableUsdt - calc.requiredMarginUsdt).coerceAtLeast(0.0),
            marginUsdt = state.balance.marginUsdt + calc.requiredMarginUsdt
        )
        val summary = "Queued ${signal.direction.name} ${signal.symbol} (${state.leverage}X Isolated) • Margin $${"%.2f".format(calc.requiredMarginUsdt)} USDT"

        _uiState.update {
            it.copy(
                balance = updatedBalance,
                calculation = compute(updatedBalance, signal, it.leverage, it.riskPercent),
                actionBanner = summary,
                actionBannerIsError = false
            )
        }
    }

    fun onOneTapSlToBreakeven() {
        _uiState.update {
            it.copy(
                actionBanner = "One-Tap Command: Stop-Loss moved to Breakeven on active positions.",
                actionBannerIsError = false
            )
        }
    }

    fun onOneTapPartialClose() {
        _uiState.update {
            it.copy(
                actionBanner = "One-Tap Command: Partial Close (50%) market reduce-only dispatched.",
                actionBannerIsError = false
            )
        }
    }

    fun onOneTapCloseAll() {
        _uiState.update { state ->
            val releasedBalance = state.balance.copy(
                availableUsdt = state.balance.totalEquityUsdt,
                marginUsdt = 0.0
            )
            val calc = state.activeSignal?.let {
                compute(releasedBalance, it, state.leverage, state.riskPercent)
            }
            state.copy(
                balance = releasedBalance,
                calculation = calc,
                actionBanner = "One-Tap Command: Close All executed. Active margin released.",
                actionBannerIsError = false
            )
        }
    }

    private fun compute(
        balance: AccountBalanceSummary,
        signal: SniperSignal,
        leverage: Int,
        riskPercent: Double
    ): IsolatedFuturesCalculation {
        return RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = balance.totalEquityUsdt,
                availableBalanceUsdt = balance.availableUsdt,
                riskPercent = riskPercent,
                entryPrice = signal.entryPrice,
                stopLossPrice = signal.stopLossPrice,
                takeProfitPrice = signal.takeProfitPrice,
                leverage = leverage,
                direction = signal.direction,
                maintenanceMarginRate = signal.maintenanceMarginRate
            )
        )
    }

    class Factory(
        private val bybitPublicWebSocket: BybitPublicWebSocket,
        private val bybitMarketClient: BybitMarketClient,
        private val strategyEngine: StrategyEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SignalsViewModel(
                bybitPublicWebSocket = bybitPublicWebSocket,
                bybitMarketClient = bybitMarketClient,
                strategyEngine = strategyEngine
            ) as T
        }
    }

    companion object {
        private const val AUTO_RESCAN_INTERVAL_MS = 60_000L
        private const val SIGNAL_TTL_SECONDS = 15 * 60
    }
}
