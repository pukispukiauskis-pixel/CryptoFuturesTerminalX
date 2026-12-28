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
import com.cftx.terminal.data.local.DemoBalanceCalculator
import com.cftx.terminal.data.local.DemoBalanceConfig
import com.cftx.terminal.data.local.PendingLimitOrderPlan
import com.cftx.terminal.data.local.PendingLimitOrderStore
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RawWalletSnapshot
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.SignalHistoryRecord
import com.cftx.terminal.data.local.SignalInboxLogic
import com.cftx.terminal.data.local.SignalInboxStore
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.data.local.WatchlistStore
import com.cftx.terminal.ui.screens.main.SignalSelectionRequest
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.domain.engine.IsolatedFuturesCalculation
import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.ManualSlBasis
import com.cftx.terminal.domain.engine.PairScanResult
import com.cftx.terminal.domain.engine.PositionSizingMode
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.StrategyEngine
import com.cftx.terminal.domain.engine.StrategySignal
import com.cftx.terminal.domain.engine.TradeDirection
import com.cftx.terminal.domain.engine.TrendBias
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
import java.util.concurrent.atomic.AtomicBoolean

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
    val expiresAtMs: Long = 0L,
    val maintenanceMarginRate: Double = RiskCalculations.BYBIT_TIER1_MMR,
    val isManual: Boolean = false
)

data class SignalsUiState(
    val tradingMode: TradingMode = TradingMode.LIVE,
    val isDemoCapActive: Boolean = false,
    val demoStartingBalanceUsdt: Double = DemoBalanceConfig.DEFAULT_DEMO_STARTING_BALANCE_USDT,
    val balance: AccountBalanceSummary = AccountBalanceSummary(),
    val wsStatus: WsConnectionStatus = WsConnectionStatus.CONNECTING,
    val latencyMs: Long? = null,
    val liveTickers: Map<String, LiveTicker> = emptyMap(),
    val watchlistSymbols: List<String> = emptyList(),
    val strategyMode: StrategyFilterMode = StrategyFilterMode.STRICT,
    val entryOrderType: EntryOrderType = EntryOrderType.LIMIT_MAKER,
    val showWatchlistDialog: Boolean = false,
    val watchlistSearchQuery: String = "",
    val availableInstruments: List<LinearInstrument> = emptyList(),
    val isLoadingInstruments: Boolean = false,
    val instrumentsError: String? = null,
    val isScanning: Boolean = true,
    val lastScanError: String? = null,
    val lastScanTimestampMs: Long? = null,
    val scanResults: List<PairScanResult> = emptyList(),
    val activeSignals: List<SniperSignal> = emptyList(),
    val activeSignal: SniperSignal? = null,
    val activeSignalCount: Int = 0,
    val remainingSeconds: Int = 0,
    val leverage: Int = 10,
    val riskPercent: Double = 1.0,
    val sizingMode: PositionSizingMode = PositionSizingMode.RISK_PERCENT,
    val fixedMarginText: String = "10",
    val fixedMarginUsdt: Double = 10.0,
    val manualSlBasis: ManualSlBasis = ManualSlBasis.ATR,
    val manualTargetRr: Double = 2.0,
    val calculation: IsolatedFuturesCalculation? = null,
    val isSubmittingOrder: Boolean = false,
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
    private val watchlistStore: WatchlistStore,
    private val signalInboxStore: SignalInboxStore,
    private val pendingLimitOrderStore: PendingLimitOrderStore,
    private val tradingModeStore: TradingModeStore
) : ViewModel() {

    private val riskPresets = listOf(0.5, 1.0, 1.5, 2.0)

    private val rejectedSignalKeys = mutableSetOf<String>()
    private var lastHandledSelectionNonce: Int = 0
    private val orderSubmitLock = AtomicBoolean(false)
    private var rawWalletSnapshot = RawWalletSnapshot()
    private var cachedDemoClosedPositions: List<PositionEntity> = emptyList()
    private var cachedDemoOpenPositions: List<PositionEntity> = emptyList()

    private val _uiState = MutableStateFlow(
        SignalsUiState(
            tradingMode = tradingModeStore.currentMode(),
            isDemoCapActive = tradingModeStore.currentMode().isDemo && tradingModeStore.currentDemoBalanceConfig().isEffective,
            demoStartingBalanceUsdt = tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt,
            watchlistSymbols = watchlistStore.currentSymbols(),
            strategyMode = riskSettingsStore.settings.value.strategyMode,
            entryOrderType = riskSettingsStore.settings.value.entryOrderType,
            riskPercent = riskSettingsStore.settings.value.defaultRiskPercent,
            leverage = riskSettingsStore.settings.value.defaultLeverage
                .coerceIn(1, riskSettingsStore.settings.value.maxLeverage)
        )
    )
    val uiState: StateFlow<SignalsUiState> = _uiState.asStateFlow()

    init {
        bybitPublicWebSocket.updateSymbols(watchlistStore.currentSymbols())
        bybitPublicWebSocket.connect()
        observeTradingMode()
        observeDemoBalanceInputs()
        observeSignalInbox()
        observeWatchlist()
        observeLiveMarketStream()
        observeRiskDefaults()
        applyEffectiveBalance()
        refreshWalletBalance()
        startExpiryTicker()
        startPeriodicScanner()
    }

    private fun observeDemoBalanceInputs() {
        viewModelScope.launch {
            tradingModeStore.demoBalanceConfig.collect {
                applyEffectiveBalance()
            }
        }
        viewModelScope.launch {
            tradeJournalDao.observeClosedPositionsByMode(TradingMode.DEMO.storageValue).collect { closed ->
                cachedDemoClosedPositions = closed
                applyEffectiveBalance()
            }
        }
        viewModelScope.launch {
            tradeJournalDao.observeOpenPositionsByMode(TradingMode.DEMO.storageValue).collect { open ->
                cachedDemoOpenPositions = open
                applyEffectiveBalance()
            }
        }
    }

    private fun applyEffectiveBalance() {
        val mode = tradingModeStore.currentMode()
        val config = tradingModeStore.currentDemoBalanceConfig()
        val effective = DemoBalanceCalculator.resolveEffectiveBalance(
            tradingMode = mode,
            config = config,
            rawWallet = rawWalletSnapshot,
            demoClosedPositions = cachedDemoClosedPositions,
            demoOpenPositions = cachedDemoOpenPositions
        )
        val summary = AccountBalanceSummary(
            totalEquityUsdt = effective.totalEquityUsdt,
            availableUsdt = effective.availableUsdt,
            marginUsdt = effective.marginUsdt,
            todayPnlUsdt = effective.pnlUsdt,
            todayPnlPercent = effective.pnlPercent
        )
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = summary,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = state.riskPercent,
                    sizingMode = state.sizingMode,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
            }
            state.copy(
                tradingMode = mode,
                isDemoCapActive = effective.isDemoCapActive,
                demoStartingBalanceUsdt = effective.demoStartingBalanceUsdt,
                balance = summary,
                calculation = calc
            )
        }
    }

    private fun observeTradingMode() {
        viewModelScope.launch {
            tradingModeStore.mode.collect { mode ->
                val changed = mode != _uiState.value.tradingMode
                if (changed) {
                    rawWalletSnapshot = RawWalletSnapshot()
                    _uiState.update { it.copy(tradingMode = mode, actionBanner = null) }
                    applyEffectiveBalance()
                    refreshWalletBalance()
                } else {
                    _uiState.update { it.copy(tradingMode = mode) }
                }
            }
        }
    }

    private fun observeSignalInbox() {
        viewModelScope.launch {
            signalInboxStore.signals24h.collect { records ->
                val nowMs = System.currentTimeMillis()
                val activeList = SignalInboxLogic.activeSignals(records, nowMs)
                    .map { it.toSniperSignal(nowMs) }

                _uiState.update { state ->
                    val current = state.activeSignal
                    val nextActive = when {
                        current?.isManual == true -> current
                        current != null -> activeList.firstOrNull { it.id == current.id }
                            ?: activeList.firstOrNull()
                        else -> activeList.firstOrNull()
                    }
                    val calc = nextActive?.let {
                        compute(
                            balance = state.balance,
                            signal = it,
                            leverage = state.leverage,
                            riskPercent = state.riskPercent,
                            sizingMode = state.sizingMode,
                            fixedMarginUsdt = state.fixedMarginUsdt
                        )
                    }
                    val remaining = if (nextActive != null && !nextActive.isManual) {
                        ((nextActive.expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
                    } else {
                        0
                    }
                    state.copy(
                        activeSignals = activeList,
                        activeSignal = nextActive,
                        activeSignalCount = activeList.size,
                        remainingSeconds = remaining,
                        calculation = calc
                    )
                }
            }
        }
    }

    fun handleSelectionRequest(request: SignalSelectionRequest) {
        if (request.nonce <= lastHandledSelectionNonce) return
        lastHandledSelectionNonce = request.nonce
        when {
            !request.signalId.isNullOrBlank() -> selectActiveSignalById(request.signalId)
            !request.symbol.isNullOrBlank() -> selectActiveSignalBySymbol(request.symbol)
        }
    }

    fun selectActiveSignalById(signalId: String) {
        val nowMs = System.currentTimeMillis()
        val records = signalInboxStore.refresh(nowMs)
        val activeList = SignalInboxLogic.activeSignals(records, nowMs)
            .map { it.toSniperSignal(nowMs) }
        val target = activeList.firstOrNull { it.id == signalId } ?: return
        applySelectedActiveSignal(target, activeList, nowMs)
    }

    fun selectActiveSignalBySymbol(symbol: String) {
        val nowMs = System.currentTimeMillis()
        val records = signalInboxStore.refresh(nowMs)
        val activeList = SignalInboxLogic.activeSignals(records, nowMs)
            .map { it.toSniperSignal(nowMs) }
        val target = activeList.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
        if (target != null) {
            applySelectedActiveSignal(target, activeList, nowMs)
        } else {
            _uiState.update { state ->
                state.copy(
                    activeSignals = activeList,
                    activeSignalCount = activeList.size,
                    actionBanner = "${symbol.uppercase()} alert has expired. Select another active signal or tap a coin for Manual Trade.",
                    actionBannerIsError = false
                )
            }
        }
    }

    private fun applySelectedActiveSignal(
        target: SniperSignal,
        activeList: List<SniperSignal>,
        nowMs: Long
    ) {
        val remSec = ((target.expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
        _uiState.update { state ->
            val calc = compute(
                balance = state.balance,
                signal = target,
                leverage = state.leverage,
                riskPercent = state.riskPercent,
                sizingMode = state.sizingMode,
                fixedMarginUsdt = state.fixedMarginUsdt
            )
            state.copy(
                activeSignals = activeList,
                activeSignal = target,
                activeSignalCount = activeList.size,
                remainingSeconds = remSec,
                calculation = calc,
                actionBanner = null
            )
        }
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

    fun selectStrategyMode(mode: StrategyFilterMode) {
        if (riskSettingsStore.settings.value.strategyMode == mode) return
        riskSettingsStore.updateStrategyMode(mode)
    }

    fun openManualTrade(symbol: String) {
        val state = _uiState.value
        val scan = state.scanResults.firstOrNull { it.symbol == symbol }
        val livePrice = state.liveTickers[symbol]?.lastPrice
            ?: scan?.lastClose1h?.takeIf { it > 0.0 }
            ?: return

        val initialDirection = when (scan?.trend4h) {
            TrendBias.BEARISH -> TradeDirection.SHORT
            else -> TradeDirection.LONG
        }
        val manualSignal = buildManualSignal(
            symbol = symbol,
            entryPrice = livePrice,
            direction = initialDirection,
            atr14 = scan?.atr14_1h,
            slBasis = state.manualSlBasis,
            targetRr = state.manualTargetRr
        )
        _uiState.update { current ->
            current.copy(
                activeSignal = manualSignal,
                remainingSeconds = 0,
                calculation = compute(
                    balance = current.balance,
                    signal = manualSignal,
                    leverage = current.leverage,
                    riskPercent = current.riskPercent,
                    sizingMode = current.sizingMode,
                    fixedMarginUsdt = current.fixedMarginUsdt
                ),
                actionBanner = null
            )
        }
    }

    fun setSizingMode(mode: PositionSizingMode) {
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = state.riskPercent,
                    sizingMode = mode,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
            }
            state.copy(
                sizingMode = mode,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    fun selectFixedMarginPreset(amountUsdt: Double) {
        val text = if (amountUsdt % 1.0 == 0.0) amountUsdt.toInt().toString() else amountUsdt.toString()
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = state.riskPercent,
                    sizingMode = PositionSizingMode.FIXED_USDT,
                    fixedMarginUsdt = amountUsdt
                )
            }
            state.copy(
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginText = text,
                fixedMarginUsdt = amountUsdt,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    fun onFixedMarginTextChanged(raw: String) {
        val sanitized = sanitizeDecimalInput(raw)
        val parsed = sanitized.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = state.riskPercent,
                    sizingMode = PositionSizingMode.FIXED_USDT,
                    fixedMarginUsdt = parsed
                )
            }
            state.copy(
                sizingMode = PositionSizingMode.FIXED_USDT,
                fixedMarginText = sanitized,
                fixedMarginUsdt = parsed,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    private fun sanitizeDecimalInput(raw: String): String {
        val cleaned = raw.replace(',', '.')
        val sb = StringBuilder()
        var hasDot = false
        for (ch in cleaned) {
            if (ch.isDigit()) {
                sb.append(ch)
            } else if (ch == '.' && !hasDot) {
                hasDot = true
                sb.append(ch)
            }
        }
        return sb.toString().take(10)
    }

    fun setManualDirection(direction: TradeDirection) {
        updateActiveManualTrade(direction = direction)
    }

    fun setManualSlBasis(slBasis: ManualSlBasis) {
        updateActiveManualTrade(slBasis = slBasis)
    }

    fun setManualTargetRr(targetRr: Double) {
        updateActiveManualTrade(targetRr = targetRr)
    }

    fun closeManualTrade() {
        val nowMs = System.currentTimeMillis()
        val activeList = SignalInboxLogic.activeSignals(signalInboxStore.refresh(nowMs), nowMs)
            .map { it.toSniperSignal(nowMs) }
        val nextAuto = activeList.firstOrNull()
        _uiState.update { state ->
            val calc = nextAuto?.let { compute(state.balance, it, state.leverage, state.riskPercent) }
            state.copy(
                activeSignals = activeList,
                activeSignal = nextAuto,
                activeSignalCount = activeList.size,
                remainingSeconds = nextAuto?.expiresInSeconds ?: 0,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    private fun updateActiveManualTrade(
        direction: TradeDirection? = null,
        slBasis: ManualSlBasis? = null,
        targetRr: Double? = null
    ) {
        val state = _uiState.value
        val current = state.activeSignal ?: return
        if (!current.isManual) return

        val nextDir = direction ?: current.direction
        val nextSlBasis = slBasis ?: state.manualSlBasis
        val nextRr = targetRr ?: state.manualTargetRr
        val scan = state.scanResults.firstOrNull { it.symbol == current.symbol }
        val freshEntry = state.liveTickers[current.symbol]?.lastPrice ?: current.entryPrice

        val rebuilt = buildManualSignal(
            symbol = current.symbol,
            entryPrice = freshEntry,
            direction = nextDir,
            atr14 = scan?.atr14_1h,
            slBasis = nextSlBasis,
            targetRr = nextRr
        )
        _uiState.update {
            it.copy(
                activeSignal = rebuilt,
                manualSlBasis = nextSlBasis,
                manualTargetRr = nextRr,
                calculation = compute(
                    balance = it.balance,
                    signal = rebuilt,
                    leverage = it.leverage,
                    riskPercent = it.riskPercent,
                    sizingMode = it.sizingMode,
                    fixedMarginUsdt = it.fixedMarginUsdt
                ),
                actionBanner = null
            )
        }
    }

    private fun buildManualSignal(
        symbol: String,
        entryPrice: Double,
        direction: TradeDirection,
        atr14: Double?,
        slBasis: ManualSlBasis,
        targetRr: Double
    ): SniperSignal {
        val levels = StrategyEngine.buildManualTradeLevels(
            entryPrice = entryPrice,
            direction = direction,
            atr14 = atr14,
            slBasis = slBasis,
            targetRr = targetRr,
            symbol = symbol
        )
        val slBasisDisplay = if (levels.slFloorApplied && levels.appliedFloorPercent != null) {
            "ATR → Min ${"%.1f".format(java.util.Locale.US, levels.appliedFloorPercent)}% SL"
        } else {
            slBasis.label
        }
        return SniperSignal(
            id = "manual_${symbol}_${direction.name}",
            symbol = symbol,
            baseAsset = symbol.removeSuffix("USDT"),
            direction = direction,
            marginMode = "Isolated",
            strategyName = "Manual Trade ($slBasisDisplay • 1:${"%.1f".format(java.util.Locale.US, targetRr)})",
            entryPrice = entryPrice,
            stopLossPrice = levels.stopLossPrice,
            takeProfitPrice = levels.tp2Price,
            tp1Price = levels.tp1Price,
            tp2Price = levels.tp2Price,
            tp3Price = levels.tp3Price,
            expiresInSeconds = 0,
            isManual = true
        )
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
        var lastBtcAlignment = riskSettingsStore.settings.value.btcTrendAlignmentEnabled
        var lastEntryOrderType = riskSettingsStore.settings.value.entryOrderType
        viewModelScope.launch {
            riskSettingsStore.settings.collect { settings ->
                val modeChanged = settings.strategyMode != _uiState.value.strategyMode
                val btcAlignChanged = settings.btcTrendAlignmentEnabled != lastBtcAlignment
                val entryTypeChanged = settings.entryOrderType != lastEntryOrderType
                lastBtcAlignment = settings.btcTrendAlignmentEnabled
                lastEntryOrderType = settings.entryOrderType
                _uiState.update { state ->
                    val targetLev = settings.defaultLeverage.coerceIn(1, settings.maxLeverage)
                    val calc = state.activeSignal?.let {
                        compute(
                            balance = state.balance,
                            signal = it,
                            leverage = targetLev,
                            riskPercent = settings.defaultRiskPercent,
                            sizingMode = state.sizingMode,
                            fixedMarginUsdt = state.fixedMarginUsdt,
                            entryOrderType = settings.entryOrderType
                        )
                    }
                    state.copy(
                        strategyMode = settings.strategyMode,
                        entryOrderType = settings.entryOrderType,
                        riskPercent = settings.defaultRiskPercent,
                        leverage = targetLev,
                        calculation = calc
                    )
                }
                if (modeChanged || btcAlignChanged || entryTypeChanged) {
                    rejectedSignalKeys.clear()
                    scanMarket(manual = false)
                }
            }
        }
    }

    private fun refreshWalletBalance() {
        viewModelScope.launch {
            if (!bybitPrivateApiClient.hasCredentials()) {
                _uiState.update {
                    it.copy(
                        actionBanner = bybitPrivateApiClient.missingKeysResult().message,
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
                    rawWalletSnapshot = RawWalletSnapshot(
                        totalEquityUsdt = w.totalEquityUsdt,
                        availableUsdt = w.availableUsdt,
                        marginUsdt = w.marginUsdt,
                        unrealizedPnlUsdt = w.unrealizedPnlUsdt,
                        todayPnlPercent = pct
                    )
                    applyEffectiveBalance()
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update {
                        it.copy(actionBanner = res.message, actionBannerIsError = false)
                    }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            actionBanner = res.message,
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
                val nowMs = System.currentTimeMillis()
                val currentActiveList = _uiState.value.activeSignals
                val anyExpired = currentActiveList.any { !it.isManual && it.expiresAtMs > 0L && nowMs >= it.expiresAtMs }
                if (anyExpired) {
                    signalInboxStore.refresh(nowMs)
                } else if (currentActiveList.isNotEmpty()) {
                    _uiState.update { state ->
                        val refreshedChips = state.activeSignals.map { sig ->
                            if (!sig.isManual && sig.expiresAtMs > 0L) {
                                val rem = ((sig.expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
                                sig.copy(expiresInSeconds = rem)
                            } else {
                                sig
                            }
                        }
                        val sig = state.activeSignal
                        val nextRem = if (sig != null && !sig.isManual && sig.expiresAtMs > 0L) {
                            ((sig.expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
                        } else {
                            state.remainingSeconds
                        }
                        state.copy(
                            activeSignals = refreshedChips,
                            remainingSeconds = nextRem
                        )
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
        rejectedSignalKeys.clear()
        refreshWalletBalance()
        viewModelScope.launch {
            scanMarket(manual = true)
        }
    }

    private suspend fun scanMarket(manual: Boolean) {
        val symbolsToScan = watchlistStore.currentSymbols()
        val riskSettings = riskSettingsStore.settings.value
        val mode = riskSettings.strategyMode
        val enforceBtcAlignment = riskSettings.btcTrendAlignmentEnabled
        val entryInterval = if (mode == StrategyFilterMode.STRICT) KlineInterval.H1 else KlineInterval.M15
        val trendInterval = if (mode == StrategyFilterMode.STRICT) KlineInterval.H4 else KlineInterval.H1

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

        // Fetch BTCUSDT higher-timeframe trend klines at most ONCE per scan cycle (cached & reused if BTCUSDT is in Watchlist)
        val cachedBtcTrendResult: Result<List<Candle>>? = if (enforceBtcAlignment) {
            bybitMarketClient.fetchKlines("BTCUSDT", trendInterval, BybitMarketClient.DEFAULT_CANDLE_LIMIT)
        } else {
            null
        }
        val btcTrendBias: TrendBias? = cachedBtcTrendResult?.getOrNull()?.let { candles ->
            val closedBtcTrend = dropFormingCandle(candles, trendInterval, nowMs)
            StrategyEngine.evaluateTrendBias(closedBtcTrend, mode)
        }

        val concurrencyGate = Semaphore(permits = 4)

        val results = coroutineScope {
            symbolsToScan.map { symbol ->
                async {
                    concurrencyGate.withPermit {
                        val entryDeferred = async {
                            bybitMarketClient.fetchKlines(symbol, entryInterval, BybitMarketClient.DEFAULT_CANDLE_LIMIT)
                        }
                        val trendRes = if (symbol.equals("BTCUSDT", ignoreCase = true) && cachedBtcTrendResult != null) {
                            cachedBtcTrendResult
                        } else {
                            bybitMarketClient.fetchKlines(symbol, trendInterval, BybitMarketClient.DEFAULT_CANDLE_LIMIT)
                        }

                        val entryRes = entryDeferred.await()

                        if (entryRes.isFailure || trendRes.isFailure) {
                            val err = entryRes.exceptionOrNull()?.message
                                ?: trendRes.exceptionOrNull()?.message
                                ?: "Kline request failed"
                            synchronized(errors) { errors.add("$symbol: $err") }
                            return@withPermit null
                        }

                        val closedEntry = dropFormingCandle(entryRes.getOrDefault(emptyList()), entryInterval, nowMs)
                        val closedTrend = dropFormingCandle(trendRes.getOrDefault(emptyList()), trendInterval, nowMs)

                        strategyEngine.evaluatePairWithMode(
                            symbol = symbol,
                            entryCandles = closedEntry,
                            trendCandles = closedTrend,
                            mode = mode,
                            equityUsdt = evalEquity,
                            availableBalanceUsdt = evalAvail,
                            riskPercent = currentState.riskPercent,
                            leverage = currentState.leverage,
                            btcTrendBias = btcTrendBias,
                            enforceBtcAlignment = enforceBtcAlignment,
                            entryOrderType = riskSettings.entryOrderType,
                            nowMs = nowMs
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val foundSignals = results.mapNotNull { it.signal }
            .filterNot { sig -> rejectedSignalKeys.contains("${sig.symbol}_${sig.direction.name}") }

        val scanDoneMs = System.currentTimeMillis()
        if (foundSignals.isNotEmpty()) {
            val openPositionSymbols = resolveOpenPositionSymbols()
            foundSignals.forEach { sig ->
                signalInboxStore.recordSignalAndCheckPushAllowed(
                    signal = sig,
                    openPositionSymbols = openPositionSymbols,
                    nowMs = scanDoneMs
                )
            }
        }
        val latestRecords = signalInboxStore.refresh(scanDoneMs)
        val activeList = SignalInboxLogic.activeSignals(latestRecords, scanDoneMs)
            .map { it.toSniperSignal(scanDoneMs) }

        _uiState.update { state ->
            // Do not overwrite an open Manual Trade card during background periodic refresh
            val preserveManual = state.activeSignal?.isManual == true && !manual
            val currentAuto = state.activeSignal?.takeIf { !it.isManual }
            val nextActive = when {
                preserveManual -> state.activeSignal
                currentAuto != null -> activeList.firstOrNull { it.id == currentAuto.id }
                    ?: activeList.firstOrNull()
                else -> activeList.firstOrNull()
            }
            val calc = nextActive?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = state.riskPercent,
                    sizingMode = state.sizingMode,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
            }
            state.copy(
                isScanning = false,
                lastScanTimestampMs = scanDoneMs,
                lastScanError = if (results.isEmpty() && errors.isNotEmpty()) errors.first() else null,
                scanResults = results,
                activeSignals = activeList,
                activeSignal = nextActive,
                activeSignalCount = activeList.size,
                remainingSeconds = if (preserveManual) 0 else (nextActive?.expiresInSeconds ?: 0),
                calculation = calc
            )
        }
    }

    private suspend fun resolveOpenPositionSymbols(): Set<String> {
        if (bybitPrivateApiClient.hasCredentials()) {
            when (val openRes = bybitPrivateApiClient.getOpenPositions()) {
                is BybitApiResult.Success -> {
                    return SignalInboxLogic.extractOpenPositionSymbols(
                        openRes.data.map { it.symbol to it.sizeBase }
                    )
                }
                else -> Unit
            }
        }
        return runCatching {
            val activeMode = tradingModeStore.currentMode().storageValue
            val localOpen = tradeJournalDao.getPositionsByModeOnce(activeMode).filter { it.isOpen }
            SignalInboxLogic.extractOpenPositionSymbols(
                localOpen.map { it.symbol to it.sizeBase }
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

    private fun SignalHistoryRecord.toSniperSignal(nowMs: Long): SniperSignal {
        val dir = if (direction.equals("SHORT", ignoreCase = true)) {
            TradeDirection.SHORT
        } else {
            TradeDirection.LONG
        }
        return SniperSignal(
            id = id,
            symbol = symbol,
            baseAsset = baseAsset,
            direction = dir,
            strategyName = strategyName,
            entryPrice = entryPrice,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = tp2Price,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            expiresInSeconds = remainingSeconds(nowMs),
            expiresAtMs = expiresAtMs,
            isManual = false
        )
    }

    fun onLeverageChanged(newLeverage: Int) {
        val maxLev = riskSettingsStore.settings.value.maxLeverage
        val clamped = newLeverage.coerceIn(1, maxLev)
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = clamped,
                    riskPercent = state.riskPercent,
                    sizingMode = state.sizingMode,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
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

    fun setRiskPercent(newRisk: Double) {
        _uiState.update { state ->
            val calc = state.activeSignal?.let {
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = newRisk,
                    sizingMode = PositionSizingMode.RISK_PERCENT,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
            }
            state.copy(
                sizingMode = PositionSizingMode.RISK_PERCENT,
                riskPercent = newRisk,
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
                compute(
                    balance = state.balance,
                    signal = it,
                    leverage = state.leverage,
                    riskPercent = nextRisk,
                    sizingMode = PositionSizingMode.RISK_PERCENT,
                    fixedMarginUsdt = state.fixedMarginUsdt
                )
            }
            state.copy(
                sizingMode = PositionSizingMode.RISK_PERCENT,
                riskPercent = nextRisk,
                calculation = calc,
                actionBanner = null
            )
        }
    }

    fun rejectCurrentSignal() {
        val current = _uiState.value.activeSignal ?: return
        if (current.isManual) {
            closeManualTrade()
            return
        }
        val nowMs = System.currentTimeMillis()
        rejectedSignalKeys.add("${current.symbol}_${current.direction.name}")
        signalInboxStore.markRejected(current.id, nowMs)

        val activeList = SignalInboxLogic.activeSignals(signalInboxStore.refresh(nowMs), nowMs)
            .map { it.toSniperSignal(nowMs) }
        val nextSignal = activeList.firstOrNull()
        _uiState.update { state ->
            val calc = nextSignal?.let {
                compute(state.balance, it, state.leverage, state.riskPercent)
            }
            state.copy(
                activeSignals = activeList,
                activeSignal = nextSignal,
                activeSignalCount = activeList.size,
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
                    actionBanner = bybitPrivateApiClient.missingKeysResult().message,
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
                !calc.meetsExchangeMinimums -> calc.exchangeMinimumWarning ?: "Order blocked: below Bybit minimum order requirements."
                !calc.isFeeAcceptable -> calc.feeWarning ?: "Fee too high relative to risk"
                else -> "Order validation failed."
            }
            _uiState.update { it.copy(actionBanner = reason, actionBannerIsError = true) }
            return
        }

        // Strict double-tap / concurrent submit guard
        if (!orderSubmitLock.compareAndSet(false, true)) return

        val activeMode = tradingModeStore.currentMode()
        val entryType = riskSettingsStore.settings.value.entryOrderType
        val envTag = if (activeMode.isDemo) "Bybit Demo" else "Bybit Mainnet"
        val typeTag = if (entryType == EntryOrderType.LIMIT_MAKER) "Limit Maker" else "Market"
        _uiState.update {
            it.copy(
                isSubmittingOrder = true,
                actionBanner = "Submitting $typeTag ${signal.direction.name} ${signal.symbol} (${state.leverage}X Isolated) to $envTag…",
                actionBannerIsError = false
            )
        }

        viewModelScope.launch {
            try {
                val useMultiTp = riskSettingsStore.settings.value.autoMultiTpEnabled
                val result = bybitPrivateApiClient.openIsolatedPositionWithMultiTp(
                    symbol = signal.symbol,
                    direction = signal.direction,
                    leverage = state.leverage,
                    qtyBase = calc.positionSizeBase,
                    entryPrice = signal.entryPrice,
                    stopLossPrice = signal.stopLossPrice,
                    takeProfitPrice = signal.takeProfitPrice,
                    tp1Price = signal.tp1Price,
                    tp2Price = signal.tp2Price,
                    tp3Price = signal.tp3Price,
                    autoMultiTp = useMultiTp,
                    entryOrderType = entryType,
                    equityUsdt = state.balance.totalEquityUsdt,
                    availableBalanceUsdt = state.balance.availableUsdt,
                    riskPercent = calc.effectiveRiskPercent
                )

                when (result) {
                    is BybitApiResult.Success -> {
                        val exec = result.data
                        val now = System.currentTimeMillis()
                        val modeSuffix = if (activeMode.isDemo) " [DEMO]" else ""

                        if (exec.isPendingLimitEntry) {
                            // Maker Limit order is resting on the orderbook — do NOT insert an open position yet;
                            // save deferred Multi-TP plan so PositionSyncEngine places TP1/TP2/TP3 once filled.
                            pendingLimitOrderStore.upsertPlan(
                                PendingLimitOrderPlan(
                                    orderId = exec.orderId,
                                    orderLinkId = exec.orderLinkId,
                                    symbol = signal.symbol,
                                    baseAsset = signal.baseAsset,
                                    direction = signal.direction.name,
                                    leverage = state.leverage,
                                    limitPrice = exec.limitEntryPrice.takeIf { it > 0.0 } ?: signal.entryPrice,
                                    qtyBase = exec.executedQtyBase.takeIf { it > 0.0 } ?: calc.positionSizeBase,
                                    marginUsdt = calc.requiredMarginUsdt,
                                    stopLossPrice = signal.stopLossPrice ?: 0.0,
                                    tp1Price = signal.tp1Price,
                                    tp2Price = signal.tp2Price,
                                    tp3Price = signal.tp3Price,
                                    liquidationPrice = calc.liquidationPrice,
                                    riskPercent = calc.effectiveRiskPercent,
                                    riskAmountUsdt = calc.riskAmountUsdt,
                                    riskRewardRatio = calc.riskRewardRatio,
                                    autoMultiTpEnabled = useMultiTp,
                                    positionIdx = exec.resolvedPositionIdx,
                                    tradingMode = activeMode.storageValue,
                                    createdAtMs = now
                                )
                            )
                            if (!signal.isManual) {
                                signalInboxStore.markExecuted(signal.symbol, signal.direction.name, now)
                            }
                            val priceText = BybitPrivateApiClient.formatOrderPrice(
                                exec.limitEntryPrice.takeIf { it > 0.0 } ?: signal.entryPrice,
                                signal.symbol
                            )
                            val tpNote = if (useMultiTp) " • Auto TP išstatys užsipildžius" else ""
                            _uiState.update {
                                it.copy(
                                    actionBanner = "Limit (Maker) išstatytas$modeSuffix: ${signal.direction.name} ${signal.symbol} @ $$priceText$tpNote • Valdykite Positions skiltyje",
                                    actionBannerIsError = false
                                )
                            }
                            refreshWalletBalance()
                        } else {
                            val posEntity = PositionEntity(
                                id = exec.orderId,
                                symbol = signal.symbol,
                                baseAsset = signal.baseAsset,
                                direction = signal.direction.name,
                                leverage = state.leverage,
                                marginMode = "Isolated",
                                entryPrice = state.liveTickers[signal.symbol]?.lastPrice ?: signal.entryPrice,
                                sizeBase = exec.executedQtyBase.takeIf { it > 0.0 } ?: calc.positionSizeBase,
                                marginUsdt = calc.requiredMarginUsdt,
                                stopLossPrice = signal.stopLossPrice ?: 0.0,
                                tp1Price = signal.tp1Price,
                                tp2Price = signal.tp2Price,
                                tp3Price = signal.tp3Price,
                                liquidationPrice = calc.liquidationPrice,
                                riskPercent = calc.effectiveRiskPercent,
                                riskAmountUsdt = calc.riskAmountUsdt,
                                riskRewardRatio = calc.riskRewardRatio,
                                isOpen = true,
                                openedAtMs = now,
                                tradingMode = activeMode.storageValue,
                                autoMultiTpActive = exec.autoMultiTpActive,
                                initialSizeBase = exec.executedQtyBase.takeIf { it > 0.0 } ?: calc.positionSizeBase
                            )
                            tradeJournalDao.upsertPosition(posEntity)
                            if (!signal.isManual) {
                                signalInboxStore.markExecuted(signal.symbol, signal.direction.name, now)
                            }
                            val hasPartialTpFailure = exec.tpWarning != null
                            val tpSuffix = when {
                                hasPartialTpFailure ->
                                    " • ⚠ TP (${exec.placedTpOrderCount}/${exec.plannedTpOrderCount}): ${exec.tpWarning} (SL active)"
                                exec.autoMultiTpActive ->
                                    " • Auto TP (${exec.placedTpOrderCount}/${exec.plannedTpOrderCount} Limit)"
                                else -> ""
                            }
                            _uiState.update {
                                it.copy(
                                    actionBanner = "Order Executed$modeSuffix: ${signal.direction.name} ${signal.symbol} (${state.leverage}X Isolated)$tpSuffix • ID ${exec.orderId.take(10)}",
                                    actionBannerIsError = hasPartialTpFailure
                                )
                            }
                            refreshWalletBalance()
                        }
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
                                actionBanner = result.message,
                                actionBannerIsError = true
                            )
                        }
                    }
                }
            } finally {
                orderSubmitLock.set(false)
                _uiState.update { it.copy(isSubmittingOrder = false) }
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
                    takeProfitPrice = null,
                    direction = pos.direction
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
                if (res is BybitApiResult.Success) {
                    closedCount++
                    runCatching { bybitPrivateApiClient.cancelAllOrders(pos.symbol) }
                }
            }
            refreshWalletBalance()
            "Close All executed on $closedCount Bybit position(s) (open TP orders cancelled)."
        }
    }

    private fun executeOneTapAction(
        label: String,
        action: suspend (List<com.cftx.terminal.data.api.BybitOpenPosition>) -> String
    ) {
        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    actionBanner = bybitPrivateApiClient.missingKeysResult().message,
                    actionBannerIsError = true
                )
            }
            return
        }

        if (!orderSubmitLock.compareAndSet(false, true)) return

        val envTag = if (tradingModeStore.currentMode().isDemo) "Bybit Demo" else "Bybit Mainnet"
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmittingOrder = true,
                    actionBanner = "Executing $label on $envTag…",
                    actionBannerIsError = false
                )
            }
            try {
                when (val posRes = bybitPrivateApiClient.getOpenPositions()) {
                    is BybitApiResult.Success -> {
                        if (posRes.data.isEmpty()) {
                            _uiState.update {
                                it.copy(
                                    actionBanner = "$label: No open $envTag positions.",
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
            } finally {
                orderSubmitLock.set(false)
                _uiState.update { it.copy(isSubmittingOrder = false) }
            }
        }
    }

    private fun compute(
        balance: AccountBalanceSummary,
        signal: SniperSignal,
        leverage: Int,
        riskPercent: Double,
        sizingMode: PositionSizingMode = PositionSizingMode.RISK_PERCENT,
        fixedMarginUsdt: Double = 10.0,
        entryOrderType: EntryOrderType = riskSettingsStore.settings.value.entryOrderType
    ): IsolatedFuturesCalculation {
        val evalEquity = balance.totalEquityUsdt.takeIf { it > 0.0 } ?: 10_000.0
        val evalAvail = balance.availableUsdt.takeIf { it > 0.0 } ?: evalEquity
        val activeSizingMode = if (signal.isManual) sizingMode else PositionSizingMode.RISK_PERCENT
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
                maintenanceMarginRate = signal.maintenanceMarginRate,
                sizingMode = activeSizingMode,
                fixedMarginUsdt = fixedMarginUsdt,
                symbol = signal.symbol,
                entryOrderType = entryOrderType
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
        private val watchlistStore: WatchlistStore,
        private val signalInboxStore: SignalInboxStore,
        private val pendingLimitOrderStore: PendingLimitOrderStore,
        private val tradingModeStore: TradingModeStore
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
                watchlistStore = watchlistStore,
                signalInboxStore = signalInboxStore,
                pendingLimitOrderStore = pendingLimitOrderStore,
                tradingModeStore = tradingModeStore
            ) as T
        }
    }

    companion object {
        private const val AUTO_RESCAN_INTERVAL_MS = 60_000L
    }
}
