package com.cftx.terminal.ui.screens.signals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiResult
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.api.LinearInstrument
import com.cftx.terminal.data.api.LiveTicker
import com.cftx.terminal.data.api.WsConnectionStatus
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.WatchlistStore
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class AccountBalanceSummary(
    val totalEquityUsdt: Double = 0.0,
    val availableUsdt: Double = 0.0,
    val marginUsdt: Double = 0.0,
    val todayPnlUsdt: Double = 0.0,
    val todayPnlPercent: Double = 0.0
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
    val watchlistSymbols: List<String> = emptyList(),
    val showWatchlistDialog: Boolean = false,
    val watchlistSearchQuery: String = "",
    val availableInstruments: List<LinearInstrument> = emptyList(),
    val isLoadingInstruments: Boolean = false,
    val instrumentsError: String? = null,
    val isScanning: Boolean = true,
    val lastScanError: String? = null,
    val lastScanTimestampMs: Long? = null,
    val scanResults: List<PairScanResult> = emptyList(),
    val activeSignal: SniperSignal? = null,
    val activeSignalCount: Int = 0,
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
    private val bybitPrivateApiClient: BybitPrivateApiClient,
    private val strategyEngine: StrategyEngine,
    private val tradeJournalDao: TradeJournalDao,
    private val riskSettingsStore: RiskSettingsStore,
    private val watchlistStore: WatchlistStore
) : ViewModel() {

    private val riskPresets = listOf(0.5, 1.0, 1.5, 2.0)

    private val detectedSignals = mutableListOf<SniperSignal>()
    private val rejectedSignalIds = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(
        SignalsUiState(
            watchlistSymbols = watchlistStore.currentSymbols(),
            riskPercent = riskSettingsStore.settings.value.defaultRiskPercent,
            leverage = riskSettingsStore.settings.value.defaultLeverage
                .coerceIn(1, riskSettingsStore.settings.value.maxLeverage)
        )
    )
    val uiState: StateFlow<SignalsUiState> = _uiState.asStateFlow()

    init {
        bybitPublicWebSocket.updateSymbols(watchlistStore.currentSymbols())
        bybitPublicWebSocket.connect()
        observeWatchlist()
        observeLiveMarketStream()
        observeRiskDefaults()
        refreshWalletBalance()
        startExpiryTicker()
        startPeriodicScanner()
    }

    private fun observeWatchlist() {
        viewModelScope.launch {
            watchlistStore.symbols.collect { symbols ->
                val changed = symbols != _uiState.value.watchlistSymbols
                _uiState.update { it.copy(watchlistSymbols = symbols) }
                bybitPublicWebSocket.updateSymbols(symbols)
                if (changed) {
                    scanMarket(manual = false)
                }
            }
        }
    }

    fun openWatchlistDialog() {
        _uiState.update { it.copy(showWatchlistDialog = true, instrumentsError = null) }
        if (_uiState.value.availableInstruments.isEmpty()) {
            loadAllBybitLinearInstruments()
        }
    }

    fun dismissWatchlistDialog() {
        _uiState.update { it.copy(showWatchlistDialog = false, watchlistSearchQuery = "") }
    }

    fun onWatchlistSearchChanged(query: String) {
        _uiState.update { it.copy(watchlistSearchQuery = query) }
    }

    fun toggleWatchlistSymbol(symbol: String) {
        watchlistStore.toggleSymbol(symbol)
    }

    fun resetWatchlistDefaults() {
        watchlistStore.resetToDefaults()
    }

    fun loadAllBybitLinearInstruments() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingInstruments = true, instrumentsError = null) }
            bybitMarketClient.fetchLinearUsdtInstruments()
                .onSuccess { list ->
                    _uiState.update {
                        it.copy(
                            availableInstruments = list,
                            isLoadingInstruments = false,
                            instrumentsError = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingInstruments = false,
                            instrumentsError = err.message ?: "Unable to fetch Bybit USDT pairs"
                        )
                    }
                }
        }
    }

    private fun observeRiskDefaults() {
        viewModelScope.launch {
            riskSettingsStore.settings.collect { settings ->
                _uiState.update { state ->
                    val targetLev = settings.defaultLeverage.coerceIn(1, settings.maxLeverage)
                    val calc = state.activeSignal?.let {
                        compute(state.balance, it, targetLev, settings.defaultRiskPercent)
                    }
                    state.copy(
                        riskPercent = settings.defaultRiskPercent,
                        leverage = targetLev,
                        calculation = calc
                    )
                }
            }
        }
    }

    private fun refreshWalletBalance() {
        viewModelScope.launch {
            if (!bybitPrivateApiClient.hasCredentials()) {
                _uiState.update {
                    it.copy(
                        actionBanner = "Connect Bybit API keys in Settings",
                        actionBannerIsError = false
                    )
                }
                return@launch
            }
            when (val res = bybitPrivateApiClient.getWalletBalance()) {
                is BybitApiResult.Success -> {
                    val w = res.data
                    val pct = if (w.totalEquityUsdt > 0.0) {
                        (w.unrealizedPnlUsdt / w.totalEquityUsdt) * 100.0
                    } else {
                        0.0
                    }
                    val updatedBalance = AccountBalanceSummary(
                        totalEquityUsdt = w.totalEquityUsdt,
                        availableUsdt = w.availableUsdt,
                        marginUsdt = w.marginUsdt,
                        todayPnlUsdt = w.unrealizedPnlUsdt,
                        todayPnlPercent = pct
                    )
                    _uiState.update { state ->
                        val calc = state.activeSignal?.let {
                            compute(updatedBalance, it, state.leverage, state.riskPercent)
                        }
                        state.copy(balance = updatedBalance, calculation = calc)
                    }
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update {
                        it.copy(actionBanner = res.message, actionBannerIsError = false)
                    }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            actionBanner = "Bybit balance sync: ${res.message}",
                            actionBannerIsError = true
                        )
                    }
                }
                is BybitApiResult.SafetyBlocked -> Unit
            }
        }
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
        refreshWalletBalance()
        viewModelScope.launch {
            scanMarket(manual = true)
        }
    }

    private suspend fun scanMarket(manual: Boolean) {
        val symbolsToScan = watchlistStore.currentSymbols()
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
        val evalEquity = currentState.balance.totalEquityUsdt.takeIf { it > 0.0 } ?: 10_000.0
        val evalAvail = currentState.balance.availableUsdt.takeIf { it > 0.0 } ?: evalEquity

        // Limit parallel Bybit kline requests to stay comfortably within public rate limits
        val concurrencyGate = Semaphore(permits = 4)

        val results = coroutineScope {
            symbolsToScan.map { symbol ->
                async {
                    concurrencyGate.withPermit {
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
                            return@withPermit null
                        }

                        val closed1h = dropFormingCandle(h1Res.getOrDefault(emptyList()), KlineInterval.H1, nowMs)
                        val closed4h = dropFormingCandle(h4Res.getOrDefault(emptyList()), KlineInterval.H4, nowMs)

                        strategyEngine.evaluatePair(
                            symbol = symbol,
                            candles1h = closed1h,
                            candles4h = closed4h,
                            equityUsdt = evalEquity,
                            availableBalanceUsdt = evalAvail,
                            riskPercent = currentState.riskPercent,
                            leverage = currentState.leverage,
                            nowMs = nowMs
                        )
                    }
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
                activeSignalCount = detectedSignals.size,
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
            takeProfitPrice = tp2Price,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            expiresInSeconds = SIGNAL_TTL_SECONDS
        )
    }

    fun onLeverageChanged(newLeverage: Int) {
        val maxLev = riskSettingsStore.settings.value.maxLeverage
        val clamped = newLeverage.coerceIn(1, maxLev)
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(state.balance, it, clamped, state.riskPercent)
            }
            state.copy(
                leverage = clamped,
                calculation = calc,
                actionBanner = if (newLeverage > maxLev) {
                    "Leverage capped at ${maxLev}X (Max Leverage in Settings)."
                } else {
                    null
                },
                actionBannerIsError = false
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
                activeSignalCount = detectedSignals.size,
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

        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    actionBanner = "Connect Bybit API keys in Settings",
                    actionBannerIsError = true
                )
            }
            return
        }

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

        _uiState.update {
            it.copy(
                actionBanner = "Submitting ${signal.direction.name} ${signal.symbol} (${state.leverage}X Isolated) to Bybit Mainnet…",
                actionBannerIsError = false
            )
        }

        viewModelScope.launch {
            val result = bybitPrivateApiClient.openIsolatedPosition(
                symbol = signal.symbol,
                direction = signal.direction,
                leverage = state.leverage,
                qtyBase = calc.positionSizeBase,
                entryPrice = signal.entryPrice,
                stopLossPrice = signal.stopLossPrice,
                takeProfitPrice = signal.takeProfitPrice,
                equityUsdt = state.balance.totalEquityUsdt,
                availableBalanceUsdt = state.balance.availableUsdt,
                riskPercent = state.riskPercent
            )

            when (result) {
                is BybitApiResult.Success -> {
                    val now = System.currentTimeMillis()
                    val posEntity = PositionEntity(
                        id = result.data,
                        symbol = signal.symbol,
                        baseAsset = signal.baseAsset,
                        direction = signal.direction.name,
                        leverage = state.leverage,
                        marginMode = "Isolated",
                        entryPrice = state.liveTickers[signal.symbol]?.lastPrice ?: signal.entryPrice,
                        sizeBase = calc.positionSizeBase,
                        marginUsdt = calc.requiredMarginUsdt,
                        stopLossPrice = signal.stopLossPrice ?: 0.0,
                        tp1Price = signal.tp1Price,
                        tp2Price = signal.tp2Price,
                        tp3Price = signal.tp3Price,
                        liquidationPrice = calc.liquidationPrice,
                        riskPercent = state.riskPercent,
                        riskAmountUsdt = calc.riskAmountUsdt,
                        riskRewardRatio = calc.riskRewardRatio,
                        isOpen = true,
                        openedAtMs = now
                    )
                    tradeJournalDao.upsertPosition(posEntity)
                    _uiState.update {
                        it.copy(
                            actionBanner = "Order Executed: ${signal.direction.name} ${signal.symbol} (${state.leverage}X Isolated) • ID ${result.data.take(10)}",
                            actionBannerIsError = false
                        )
                    }
                    refreshWalletBalance()
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update {
                        it.copy(actionBanner = result.message, actionBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update {
                        it.copy(actionBanner = result.reason, actionBannerIsError = true)
                    }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            actionBanner = "Bybit Order Error: ${result.message}",
                            actionBannerIsError = true
                        )
                    }
                }
            }
        }
    }

    fun onOneTapSlToBreakeven() {
        executeOneTapAction("SL → Breakeven") { positions ->
            var updatedCount = 0
            for (pos in positions) {
                val res = bybitPrivateApiClient.setTradingStop(
                    symbol = pos.symbol,
                    stopLossPrice = pos.entryPrice,
                    takeProfitPrice = null
                )
                if (res is BybitApiResult.Success) updatedCount++
            }
            "SL moved to Breakeven on $updatedCount Bybit Mainnet position(s)."
        }
    }

    fun onOneTapPartialClose() {
        executeOneTapAction("Partial Close (50%)") { positions ->
            var closedCount = 0
            for (pos in positions) {
                val res = bybitPrivateApiClient.closePositionMarket(
                    symbol = pos.symbol,
                    currentDirection = pos.direction,
                    qtyBase = pos.sizeBase * 0.5
                )
                if (res is BybitApiResult.Success) closedCount++
            }
            refreshWalletBalance()
            "Partial Close (50%) dispatched on $closedCount Bybit Mainnet position(s)."
        }
    }

    fun onOneTapCloseAll() {
        executeOneTapAction("Close All") { positions ->
            var closedCount = 0
            for (pos in positions) {
                val res = bybitPrivateApiClient.closePositionMarket(
                    symbol = pos.symbol,
                    currentDirection = pos.direction,
                    qtyBase = pos.sizeBase
                )
                if (res is BybitApiResult.Success) closedCount++
            }
            refreshWalletBalance()
            "Close All executed on $closedCount Bybit Mainnet position(s)."
        }
    }

    private fun executeOneTapAction(
        label: String,
        action: suspend (List<com.cftx.terminal.data.api.BybitOpenPosition>) -> String
    ) {
        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    actionBanner = "Connect Bybit API keys in Settings",
                    actionBannerIsError = true
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(actionBanner = "Executing $label on Bybit Mainnet…", actionBannerIsError = false)
            }
            when (val posRes = bybitPrivateApiClient.getOpenPositions()) {
                is BybitApiResult.Success -> {
                    if (posRes.data.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                actionBanner = "$label: No open Bybit Mainnet positions.",
                                actionBannerIsError = false
                            )
                        }
                    } else {
                        val summary = action(posRes.data)
                        _uiState.update {
                            it.copy(actionBanner = summary, actionBannerIsError = false)
                        }
                    }
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update { it.copy(actionBanner = posRes.message, actionBannerIsError = true) }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(actionBanner = "$label failed: ${posRes.message}", actionBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update { it.copy(actionBanner = posRes.reason, actionBannerIsError = true) }
                }
            }
        }
    }

    private fun compute(
        balance: AccountBalanceSummary,
        signal: SniperSignal,
        leverage: Int,
        riskPercent: Double
    ): IsolatedFuturesCalculation {
        val evalEquity = balance.totalEquityUsdt.takeIf { it > 0.0 } ?: 10_000.0
        val evalAvail = balance.availableUsdt.takeIf { it > 0.0 } ?: evalEquity
        return RiskCalculations.evaluateIsolatedTrade(
            IsolatedFuturesInput(
                equityUsdt = evalEquity,
                availableBalanceUsdt = evalAvail,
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
        private val bybitPrivateApiClient: BybitPrivateApiClient,
        private val strategyEngine: StrategyEngine,
        private val tradeJournalDao: TradeJournalDao,
        private val riskSettingsStore: RiskSettingsStore,
        private val watchlistStore: WatchlistStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SignalsViewModel(
                bybitPublicWebSocket = bybitPublicWebSocket,
                bybitMarketClient = bybitMarketClient,
                bybitPrivateApiClient = bybitPrivateApiClient,
                strategyEngine = strategyEngine,
                tradeJournalDao = tradeJournalDao,
                riskSettingsStore = riskSettingsStore,
                watchlistStore = watchlistStore
            ) as T
        }
    }

    companion object {
        private const val AUTO_RESCAN_INTERVAL_MS = 60_000L
        private const val SIGNAL_TTL_SECONDS = 15 * 60
    }
}
