package com.cftx.terminal.ui.screens.positions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiPositionRemoteSource
import com.cftx.terminal.data.api.BybitApiResult
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitOpenOrder
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.api.PositionSyncEngine
import com.cftx.terminal.data.api.RoomLocalPositionStore
import com.cftx.terminal.data.local.DemoBalanceCalculator
import com.cftx.terminal.data.local.DemoBalanceConfig
import com.cftx.terminal.data.local.PendingLimitOrderPlan
import com.cftx.terminal.data.local.PendingLimitOrderStore
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.RawWalletSnapshot
import com.cftx.terminal.data.local.RiskSettingsStore
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradeJournalEntity
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.data.local.TradingModeStore
import com.cftx.terminal.ui.components.ChartPriceLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class PendingLimitOrderUi(
    val orderId: String,
    val symbol: String,
    val baseAsset: String,
    val direction: String,
    val leverage: Int?,
    val limitPrice: Double,
    val qtyBase: Double,
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val hasDeferredMultiTp: Boolean,
    val timeInForce: String
)

data class PositionsUiState(
    val tradingMode: TradingMode = TradingMode.LIVE,
    val isDemoCapActive: Boolean = false,
    val demoStartingBalanceUsdt: Double = DemoBalanceConfig.DEFAULT_DEMO_STARTING_BALANCE_USDT,
    val totalEquityUsdt: Double = 0.0,
    val walletAvailableUsdt: Double? = null,
    val walletMarginUsdt: Double? = null,
    val todayPnlPercent: Double = 0.0,
    val activePosition: PositionEntity? = null,
    val pendingLimitOrders: List<PendingLimitOrderUi> = emptyList(),
    val cancellingOrderId: String? = null,
    val chartSymbol: String = "BTCUSDT",
    val candles1h: List<Candle> = emptyList(),
    val liveUpdatedLastCandle: Candle? = null,
    val livePrice: Double? = null,
    val fundingRate: Double? = null,
    val fundingCountdown: String = "00:00:00",
    val isLoadingChart: Boolean = true,
    val isSyncingPositions: Boolean = false,
    val isMutatingPosition: Boolean = false,
    val chartError: String? = null,
    val selectedJournalTags: Set<String> = emptySet(),
    val journalNote: String = "",
    val journalSavedIndicator: Boolean = false,
    val showPartialEditDialog: Boolean = false,
    val showCloseConfirmDialog: Boolean = false,
    val statusBanner: String? = null,
    val statusBannerIsError: Boolean = false
) {
    val marginUsdt: Double
        get() = walletMarginUsdt ?: activePosition?.marginUsdt ?: 0.0

    val availableUsdt: Double
        get() = walletAvailableUsdt ?: (totalEquityUsdt - marginUsdt).coerceAtLeast(0.0)

    val unrealizedPnlUsdt: Double
        get() {
            val pos = activePosition ?: return 0.0
            val price = livePrice ?: pos.entryPrice
            return PositionsCalculations.calculateUnrealizedPnl(
                direction = pos.direction,
                entryPrice = pos.entryPrice,
                markPrice = price,
                sizeBase = pos.sizeBase
            )
        }

    val chartPriceLines: List<ChartPriceLine>
        get() {
            val pos = activePosition ?: return emptyList()
            return PositionsCalculations.buildChartPriceLines(pos)
        }
}

object PositionsCalculations {
    private const val EIGHT_HOURS_MS = 8L * 60L * 60L * 1_000L

    val AVAILABLE_JOURNAL_TAGS = listOf(
        "Trend Pullback",
        "High Momentum",
        "Key Support",
        "Entry Confirmed"
    )

    fun millisecondsUntilNextBybitFunding(nowUtcMs: Long): Long {
        val remainder = nowUtcMs % EIGHT_HOURS_MS
        val remaining = EIGHT_HOURS_MS - remainder
        return if (remaining == 0L) EIGHT_HOURS_MS else remaining
    }

    fun formatFundingCountdown(remainingMs: Long): String {
        val totalSeconds = (remainingMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun calculateUnrealizedPnl(
        direction: String,
        entryPrice: Double,
        markPrice: Double,
        sizeBase: Double
    ): Double {
        if (sizeBase <= 0.0 || entryPrice <= 0.0 || markPrice <= 0.0) return 0.0
        return if (direction.equals("LONG", ignoreCase = true)) {
            (markPrice - entryPrice) * sizeBase
        } else {
            (entryPrice - markPrice) * sizeBase
        }
    }

    fun calculatePercentMove(entryPrice: Double, targetPrice: Double): Double {
        if (entryPrice <= 0.0) return 0.0
        return ((targetPrice - entryPrice) / entryPrice) * 100.0
    }

    fun buildChartPriceLines(position: PositionEntity): List<ChartPriceLine> {
        val lines = mutableListOf<ChartPriceLine>()
        if (position.tp3Price > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.tp3Price,
                    title = "TAKE PROFIT 3 (TP3)",
                    hexColor = "#FBBF24",
                    lineStyle = ChartPriceLine.LINE_STYLE_DOTTED,
                    lineWidth = 1,
                    axisLabelTextColor = "#0F172A"
                )
            )
        }
        if (position.tp2Price > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.tp2Price,
                    title = "TAKE PROFIT 2 (TP2)",
                    hexColor = "#10B981",
                    lineStyle = ChartPriceLine.LINE_STYLE_DASHED,
                    lineWidth = 1,
                    axisLabelTextColor = "#0F172A"
                )
            )
        }
        if (position.tp1Price > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.tp1Price,
                    title = "TAKE PROFIT 1 (TP1)",
                    hexColor = "#6EE7B7",
                    lineStyle = ChartPriceLine.LINE_STYLE_DASHED,
                    lineWidth = 1,
                    axisLabelTextColor = "#0F172A"
                )
            )
        }
        if (position.entryPrice > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.entryPrice,
                    title = "ENTRY (${position.direction} ${position.leverage}x)",
                    hexColor = "#38BDF8",
                    lineStyle = ChartPriceLine.LINE_STYLE_SOLID,
                    lineWidth = 2,
                    axisLabelTextColor = "#0F172A"
                )
            )
        }
        if (position.stopLossPrice > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.stopLossPrice,
                    title = "STOP-LOSS (SL)",
                    hexColor = "#EF4444",
                    lineStyle = ChartPriceLine.LINE_STYLE_DASHED,
                    lineWidth = 2,
                    axisLabelTextColor = "#FFFFFF"
                )
            )
        }
        if (position.liquidationPrice > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.liquidationPrice,
                    title = "LIQUIDATION (LIQ)",
                    hexColor = "#F97316",
                    lineStyle = ChartPriceLine.LINE_STYLE_SOLID,
                    lineWidth = 2,
                    axisLabelTextColor = "#0F172A"
                )
            )
        }
        return lines
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PositionsViewModel(
    private val bybitPublicWebSocket: BybitPublicWebSocket,
    private val bybitMarketClient: BybitMarketClient,
    private val bybitPrivateApiClient: BybitPrivateApiClient,
    private val tradeJournalDao: TradeJournalDao,
    private val tradingModeStore: TradingModeStore,
    private val riskSettingsStore: RiskSettingsStore,
    private val pendingLimitOrderStore: PendingLimitOrderStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PositionsUiState(
            tradingMode = tradingModeStore.currentMode(),
            isDemoCapActive = tradingModeStore.currentMode().isDemo && tradingModeStore.currentDemoBalanceConfig().isEffective,
            demoStartingBalanceUsdt = tradingModeStore.currentDemoBalanceConfig().startingBalanceUsdt,
            fundingCountdown = PositionsCalculations.formatFundingCountdown(
                PositionsCalculations.millisecondsUntilNextBybitFunding(System.currentTimeMillis())
            )
        )
    )
    val uiState: StateFlow<PositionsUiState> = _uiState.asStateFlow()

    private var currentLoadedSymbol: String? = null
    private var currentJournalKey: String = DEFAULT_JOURNAL_KEY
    private var isScreenActive: Boolean = true
    private var rawWalletSnapshot = RawWalletSnapshot()
    private var cachedDemoClosedPositions: List<PositionEntity> = emptyList()
    private var cachedDemoOpenPositions: List<PositionEntity> = emptyList()
    private val syncMutex = Mutex()
    private val positionMutationLock = AtomicBoolean(false)
    private val positionSyncEngine = PositionSyncEngine(
        remoteSource = BybitApiPositionRemoteSource(bybitPrivateApiClient),
        localStore = RoomLocalPositionStore(tradeJournalDao),
        pendingPlanStore = pendingLimitOrderStore
    )

    init {
        bybitPublicWebSocket.connect()
        observeTradingModeChanges()
        observeDemoBalanceInputs()
        observeOpenPositions()
        observeLiveMarketStream()
        startFundingCountdownTicker()
        loadCandlesForSymbol("BTCUSDT")
        loadJournalForKey(DEFAULT_JOURNAL_KEY)
        applyEffectiveBalance()
        syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        startPeriodicPositionSync()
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
        _uiState.update { state ->
            state.copy(
                tradingMode = mode,
                isDemoCapActive = effective.isDemoCapActive,
                demoStartingBalanceUsdt = effective.demoStartingBalanceUsdt,
                totalEquityUsdt = effective.totalEquityUsdt,
                walletAvailableUsdt = effective.availableUsdt,
                walletMarginUsdt = effective.marginUsdt,
                todayPnlPercent = effective.pnlPercent
            )
        }
    }

    private fun observeTradingModeChanges() {
        viewModelScope.launch {
            tradingModeStore.mode.collect { mode ->
                val changed = mode != _uiState.value.tradingMode
                if (changed) {
                    rawWalletSnapshot = RawWalletSnapshot()
                    _uiState.update {
                        it.copy(
                            tradingMode = mode,
                            pendingLimitOrders = emptyList(),
                            statusBanner = null
                        )
                    }
                    applyEffectiveBalance()
                    syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
                } else {
                    _uiState.update { it.copy(tradingMode = mode) }
                }
            }
        }
    }

    fun setScreenActive(active: Boolean) {
        isScreenActive = active
        if (active) {
            syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    fun forceSyncNow() {
        loadCandlesForSymbol(_uiState.value.chartSymbol)
        syncAccountAndPositionsFromBybit(showFeedbackIfSynced = true)
    }

    private fun startPeriodicPositionSync() {
        viewModelScope.launch {
            while (isActive) {
                delay(POSITION_SYNC_INTERVAL_MS)
                if (isScreenActive && bybitPrivateApiClient.hasCredentials()) {
                    syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
                }
            }
        }
    }

    private fun syncAccountAndPositionsFromBybit(showFeedbackIfSynced: Boolean = false) {
        viewModelScope.launch {
            if (!bybitPrivateApiClient.hasCredentials()) {
                _uiState.update { state ->
                    state.copy(
                        pendingLimitOrders = emptyList(),
                        statusBanner = if (showFeedbackIfSynced) bybitPrivateApiClient.missingKeysResult().message else state.statusBanner,
                        statusBannerIsError = if (showFeedbackIfSynced) false else state.statusBannerIsError
                    )
                }
                return@launch
            }

            val activeMode = tradingModeStore.currentMode()
            syncMutex.withLock {
                _uiState.update { it.copy(isSyncingPositions = true) }
                try {
                    when (val walletRes = bybitPrivateApiClient.getWalletBalance()) {
                        is BybitApiResult.Success -> {
                            val w = walletRes.data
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
                        is BybitApiResult.ApiError -> {
                            if (showFeedbackIfSynced) {
                                _uiState.update {
                                    it.copy(
                                        statusBanner = "Bybit wallet sync: ${walletRes.message}",
                                        statusBannerIsError = true
                                    )
                                }
                            }
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update {
                                it.copy(statusBanner = walletRes.message, statusBannerIsError = false)
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> Unit
                    }

                    val report = positionSyncEngine.syncWithExchange(
                        equityUsdtHint = _uiState.value.totalEquityUsdt,
                        tradingMode = activeMode,
                        autoBreakevenAfterTp1Enabled = riskSettingsStore.settings.value.autoBreakevenAfterTp1Enabled
                    )
                    val savedPlans = pendingLimitOrderStore.getPlansForMode(activeMode)
                    val mergedPendingOrders = mergePendingOrders(report.pendingLimitOrders, savedPlans)
                    _uiState.update { it.copy(pendingLimitOrders = mergedPendingOrders) }

                    when {
                        report.closedOnExchange.isNotEmpty() ||
                            report.breakevenMoved.isNotEmpty() ||
                            report.deferredTpPlaced.isNotEmpty() -> {
                            val parts = buildList {
                                report.closedOnExchange.forEach { add(it.formatBanner()) }
                                report.deferredTpPlaced.forEach { add(it.formatBanner()) }
                                report.breakevenMoved.forEach { add(it.formatBanner()) }
                            }
                            val hasDeferredTpWarning = report.deferredTpPlaced.any { it.warning != null }
                            _uiState.update {
                                it.copy(
                                    statusBanner = parts.joinToString("\n"),
                                    statusBannerIsError = hasDeferredTpWarning
                                )
                            }
                        }
                        report.errorMessage != null -> {
                            if (showFeedbackIfSynced) {
                                _uiState.update {
                                    it.copy(
                                        statusBanner = "Bybit position sync: ${report.errorMessage}",
                                        statusBannerIsError = true
                                    )
                                }
                            }
                        }
                        showFeedbackIfSynced -> {
                            val envName = if (activeMode.isDemo) "Bybit Demo" else "Bybit Mainnet"
                            val msg = when {
                                report.syncedOpenCount == 0 && mergedPendingOrders.isNotEmpty() ->
                                    "Sinchronizuota su $envName: ${mergedPendingOrders.size} laukiantis Limit orderis."
                                report.syncedOpenCount == 0 ->
                                    "Sinchronizuota su $envName: atvirų pozicijų nėra."
                                else ->
                                    "Sinchronizuota su $envName: ${report.syncedOpenCount} aktyvi pozicija."
                            }
                            _uiState.update {
                                it.copy(
                                    statusBanner = msg,
                                    statusBannerIsError = false
                                )
                            }
                        }
                    }
                } finally {
                    _uiState.update { it.copy(isSyncingPositions = false) }
                }
            }
        }
    }

    private suspend fun recoverFromPositionZero110017Locked(pos: PositionEntity) {
        _uiState.update { it.copy(isSyncingPositions = true) }
        try {
            val report = positionSyncEngine.handlePositionZero110017(
                targetPosition = pos,
                equityUsdtHint = _uiState.value.totalEquityUsdt,
                tradingMode = tradingModeStore.currentMode()
            )
            val noticeText = if (report.closedOnExchange.isNotEmpty()) {
                report.closedOnExchange.joinToString("\n") { it.formatBanner() }
            } else {
                "${pos.symbol} pozicija jau uždaryta biržoje. Sąrašas ir History atnaujinti."
            }
            _uiState.update {
                it.copy(
                    statusBanner = noticeText,
                    statusBannerIsError = false
                )
            }
        } finally {
            _uiState.update { it.copy(isSyncingPositions = false) }
        }
    }

    private fun observeOpenPositions() {
        viewModelScope.launch {
            tradingModeStore.mode
                .flatMapLatest { mode ->
                    tradeJournalDao.observeOpenPositionsByMode(mode.storageValue)
                }
                .collect { openList ->
                val active = openList.firstOrNull()
                val symbol = active?.symbol ?: "BTCUSDT"
                val journalKey = active?.id ?: DEFAULT_JOURNAL_KEY

                _uiState.update { state ->
                    state.copy(
                        activePosition = active,
                        chartSymbol = symbol
                    )
                }

                if (symbol != currentLoadedSymbol) {
                    loadCandlesForSymbol(symbol)
                }
                if (journalKey != currentJournalKey) {
                    currentJournalKey = journalKey
                    loadJournalForKey(journalKey)
                }
            }
        }
    }

    private fun loadJournalForKey(positionKey: String) {
        viewModelScope.launch {
            val saved = tradeJournalDao.getJournalOnce(positionKey)
            _uiState.update { state ->
                state.copy(
                    selectedJournalTags = saved?.tagSet() ?: emptySet(),
                    journalNote = saved?.note ?: "",
                    journalSavedIndicator = saved != null
                )
            }
        }
    }

    private fun observeLiveMarketStream() {
        viewModelScope.launch {
            bybitPublicWebSocket.streamState.collect { stream ->
                val symbol = _uiState.value.chartSymbol
                val ticker = stream.tickers[symbol] ?: return@collect

                _uiState.update { state ->
                    val candles = state.candles1h
                    val updatedLast = if (candles.isNotEmpty()) {
                        val last = candles.last()
                        val currentRef = state.liveUpdatedLastCandle?.takeIf { it.openTimeMs == last.openTimeMs } ?: last
                        currentRef.copy(
                            close = ticker.lastPrice,
                            high = max(currentRef.high, ticker.lastPrice),
                            low = min(currentRef.low, ticker.lastPrice)
                        )
                    } else {
                        null
                    }

                    state.copy(
                        livePrice = ticker.lastPrice,
                        fundingRate = ticker.fundingRate,
                        liveUpdatedLastCandle = updatedLast
                    )
                }
            }
        }
    }

    private fun startFundingCountdownTicker() {
        viewModelScope.launch {
            while (isActive) {
                val remaining = PositionsCalculations.millisecondsUntilNextBybitFunding(System.currentTimeMillis())
                _uiState.update {
                    it.copy(fundingCountdown = PositionsCalculations.formatFundingCountdown(remaining))
                }
                delay(1_000L)
            }
        }
    }

    fun refreshChart() {
        forceSyncNow()
    }

    private fun loadCandlesForSymbol(symbol: String) {
        currentLoadedSymbol = symbol
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingChart = true, chartError = null) }
            val result = bybitMarketClient.fetchKlines(
                symbol = symbol,
                interval = KlineInterval.H1,
                limit = 120
            )
            result.onSuccess { candles ->
                val tickerPrice = bybitPublicWebSocket.streamState.value.tickers[symbol]?.lastPrice
                val last = candles.lastOrNull()?.let { c ->
                    if (tickerPrice != null) {
                        c.copy(
                            close = tickerPrice,
                            high = max(c.high, tickerPrice),
                            low = min(c.low, tickerPrice)
                        )
                    } else {
                        c
                    }
                }
                _uiState.update {
                    it.copy(
                        candles1h = candles,
                        liveUpdatedLastCandle = last,
                        livePrice = tickerPrice ?: candles.lastOrNull()?.close,
                        isLoadingChart = false,
                        chartError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingChart = false,
                        chartError = err.message ?: "Unable to load 1h klines"
                    )
                }
            }
        }
    }

    fun toggleJournalTag(tag: String) {
        val currentTags = _uiState.value.selectedJournalTags
        val nextTags = if (tag in currentTags) currentTags - tag else currentTags + tag
        val note = _uiState.value.journalNote
        _uiState.update {
            it.copy(selectedJournalTags = nextTags, journalSavedIndicator = true)
        }
        persistJournal(nextTags, note)
    }

    fun onJournalNoteChanged(note: String) {
        val tags = _uiState.value.selectedJournalTags
        _uiState.update {
            it.copy(journalNote = note, journalSavedIndicator = true)
        }
        persistJournal(tags, note)
    }

    private fun persistJournal(tags: Set<String>, note: String) {
        val state = _uiState.value
        val key = state.activePosition?.id ?: DEFAULT_JOURNAL_KEY
        val symbol = state.chartSymbol
        viewModelScope.launch {
            val encodedTags = TradeJournalEntity.encodeTags(tags)
            tradeJournalDao.upsertJournal(
                TradeJournalEntity(
                    positionKey = key,
                    symbol = symbol,
                    selectedTagsCsv = encodedTags,
                    note = note,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            state.activePosition?.let { pos ->
                tradeJournalDao.updatePosition(
                    pos.copy(journalTagsCsv = encodedTags, journalNote = note)
                )
            }
        }
    }

    fun moveSlToBreakeven() {
        val pos = _uiState.value.activePosition ?: return
        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(statusBanner = bybitPrivateApiClient.missingKeysResult().message, statusBannerIsError = true)
            }
            return
        }
        if (!positionMutationLock.compareAndSet(false, true)) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutatingPosition = true,
                    statusBanner = "Updating Stop-Loss to Breakeven…",
                    statusBannerIsError = false
                )
            }
            var triggerPostSync = false
            try {
                syncMutex.withLock {
                    val beSl = PositionSyncEngine.calculateBreakevenSlWithFeeBuffer(pos.entryPrice, pos.direction, pos.symbol)
                    when (
                        val res = bybitPrivateApiClient.setTradingStop(
                            symbol = pos.symbol,
                            stopLossPrice = beSl,
                            takeProfitPrice = null,
                            direction = pos.direction
                        )
                    ) {
                        is BybitApiResult.Success -> {
                            tradeJournalDao.updatePosition(pos.copy(stopLossPrice = beSl))
                            _uiState.update {
                                it.copy(
                                    statusBanner = "Bybit SL updated to Breakeven ($${BybitPrivateApiClient.formatOrderPrice(beSl, pos.symbol)}).",
                                    statusBannerIsError = false
                                )
                            }
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                        }
                        is BybitApiResult.ApiError -> {
                            if (BybitPrivateApiClient.isPositionZeroError(res.retCode, res.message)) {
                                recoverFromPositionZero110017Locked(pos)
                                triggerPostSync = true
                            } else {
                                _uiState.update {
                                    it.copy(statusBanner = "Bybit SL update failed: ${res.message}", statusBannerIsError = true)
                                }
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> {
                            _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                        }
                    }
                }
            } finally {
                positionMutationLock.set(false)
                _uiState.update { it.copy(isMutatingPosition = false) }
            }
            if (triggerPostSync) syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    fun openPartialEditDialog() {
        if (_uiState.value.activePosition == null || _uiState.value.isMutatingPosition) return
        _uiState.update { it.copy(showPartialEditDialog = true) }
    }

    fun dismissPartialEditDialog() {
        _uiState.update { it.copy(showPartialEditDialog = false) }
    }

    fun executePartialClose(percent: Int) {
        val pos = _uiState.value.activePosition ?: return
        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    showPartialEditDialog = false,
                    statusBanner = bybitPrivateApiClient.missingKeysResult().message,
                    statusBannerIsError = true
                )
            }
            return
        }
        if (!positionMutationLock.compareAndSet(false, true)) return

        val fraction = (percent.coerceIn(1, 99)) / 100.0
        val closeQty = pos.sizeBase * fraction
        val remainingFraction = 1.0 - fraction

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutatingPosition = true,
                    showPartialEditDialog = false,
                    statusBanner = "Submitting Partial Close ($percent%) reduce-only order…",
                    statusBannerIsError = false
                )
            }
            var triggerPostSync = false
            try {
                syncMutex.withLock {
                    when (
                        val res = bybitPrivateApiClient.closePositionMarket(
                            symbol = pos.symbol,
                            currentDirection = pos.direction,
                            qtyBase = closeQty
                        )
                    ) {
                        is BybitApiResult.Success -> {
                            val updated = pos.copy(
                                sizeBase = pos.sizeBase * remainingFraction,
                                marginUsdt = pos.marginUsdt * remainingFraction,
                                tp1Hit = if (percent >= 50) true else pos.tp1Hit
                            )
                            tradeJournalDao.updatePosition(updated)
                            _uiState.update {
                                it.copy(
                                    statusBanner = "Bybit Partial Close ($percent%) filled • ID ${res.data.take(10)}",
                                    statusBannerIsError = false
                                )
                            }
                            triggerPostSync = true
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                        }
                        is BybitApiResult.ApiError -> {
                            if (BybitPrivateApiClient.isPositionZeroError(res.retCode, res.message)) {
                                recoverFromPositionZero110017Locked(pos)
                                triggerPostSync = true
                            } else {
                                _uiState.update {
                                    it.copy(statusBanner = "Bybit Partial Close failed: ${res.message}", statusBannerIsError = true)
                                }
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> {
                            _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                        }
                    }
                }
            } finally {
                positionMutationLock.set(false)
                _uiState.update { it.copy(isMutatingPosition = false) }
            }
            if (triggerPostSync) syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    fun updateSlAndTpLevels(
        newSl: Double,
        newTp1: Double,
        newTp2: Double,
        newTp3: Double
    ) {
        val pos = _uiState.value.activePosition ?: return
        val isLong = pos.direction.equals("LONG", ignoreCase = true)
        val slValid = if (isLong) newSl > 0.0 && newSl < pos.entryPrice else newSl > pos.entryPrice
        val tpValid = if (isLong) newTp1 > pos.entryPrice && newTp2 >= newTp1 && newTp3 >= newTp2
        else newTp1 > 0.0 && newTp1 < pos.entryPrice && newTp2 <= newTp1 && newTp3 <= newTp2

        if (!slValid || !tpValid) {
            _uiState.update {
                it.copy(
                    statusBanner = "Invalid SL/TP price ordering for ${pos.direction} position.",
                    statusBannerIsError = true
                )
            }
            return
        }

        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    showPartialEditDialog = false,
                    statusBanner = bybitPrivateApiClient.missingKeysResult().message,
                    statusBannerIsError = true
                )
            }
            return
        }
        if (!positionMutationLock.compareAndSet(false, true)) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutatingPosition = true,
                    showPartialEditDialog = false,
                    statusBanner = "Updating SL/TP on Bybit…",
                    statusBannerIsError = false
                )
            }
            var triggerPostSync = false
            try {
                syncMutex.withLock {
                    when (
                        val res = bybitPrivateApiClient.setTradingStop(
                            symbol = pos.symbol,
                            stopLossPrice = newSl,
                            takeProfitPrice = newTp2,
                            direction = pos.direction
                        )
                    ) {
                        is BybitApiResult.Success -> {
                            val riskDist = abs(pos.entryPrice - newSl)
                            val newRr = if (riskDist > 0.0) abs(newTp2 - pos.entryPrice) / riskDist else pos.riskRewardRatio
                            val updated = pos.copy(
                                stopLossPrice = newSl,
                                tp1Price = newTp1,
                                tp2Price = newTp2,
                                tp3Price = newTp3,
                                riskRewardRatio = newRr
                            )
                            tradeJournalDao.updatePosition(updated)
                            _uiState.update {
                                it.copy(
                                    statusBanner = "Bybit SL & TP levels updated for ${pos.symbol}.",
                                    statusBannerIsError = false
                                )
                            }
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                        }
                        is BybitApiResult.ApiError -> {
                            if (BybitPrivateApiClient.isPositionZeroError(res.retCode, res.message)) {
                                recoverFromPositionZero110017Locked(pos)
                                triggerPostSync = true
                            } else {
                                _uiState.update {
                                    it.copy(statusBanner = "Bybit SL/TP edit failed: ${res.message}", statusBannerIsError = true)
                                }
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> {
                            _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                        }
                    }
                }
            } finally {
                positionMutationLock.set(false)
                _uiState.update { it.copy(isMutatingPosition = false) }
            }
            if (triggerPostSync) syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    fun requestClosePosition100() {
        if (_uiState.value.activePosition == null || _uiState.value.isMutatingPosition) return
        _uiState.update { it.copy(showCloseConfirmDialog = true) }
    }

    fun dismissCloseConfirmDialog() {
        _uiState.update { it.copy(showCloseConfirmDialog = false) }
    }

    fun confirmClosePosition100() {
        val state = _uiState.value
        val pos = state.activePosition ?: return

        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    showCloseConfirmDialog = false,
                    statusBanner = bybitPrivateApiClient.missingKeysResult().message,
                    statusBannerIsError = true
                )
            }
            return
        }
        if (!positionMutationLock.compareAndSet(false, true)) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutatingPosition = true,
                    showCloseConfirmDialog = false,
                    statusBanner = "Closing 100% ${pos.symbol}…",
                    statusBannerIsError = false
                )
            }
            var triggerPostSync = false
            try {
                // Hold syncMutex across the entire close + cancel-all + Room archive transaction
                // so 7s periodic sync cannot race and resurrect a ghost position.
                syncMutex.withLock {
                    when (
                        val res = bybitPrivateApiClient.closePositionMarket(
                            symbol = pos.symbol,
                            currentDirection = pos.direction,
                            qtyBase = pos.sizeBase
                        )
                    ) {
                        is BybitApiResult.Success -> {
                            runCatching { bybitPrivateApiClient.cancelAllOrders(pos.symbol) }
                            delay(350L)
                            val closedPnlRec = when (val pnlRes = bybitPrivateApiClient.getClosedPnl(pos.symbol, limit = 5)) {
                                is BybitApiResult.Success -> pnlRes.data.firstOrNull {
                                    it.symbol.equals(pos.symbol, ignoreCase = true)
                                }
                                else -> null
                            }
                            val exitPrice = closedPnlRec?.avgExitPrice?.takeIf { it > 0.0 }
                                ?: state.livePrice
                                ?: pos.entryPrice
                            val realizedPnl = closedPnlRec?.closedPnl ?: PositionsCalculations.calculateUnrealizedPnl(
                                direction = pos.direction,
                                entryPrice = pos.entryPrice,
                                markPrice = exitPrice,
                                sizeBase = pos.sizeBase
                            )
                            val realizedPct = if (pos.marginUsdt > 0.0) (realizedPnl / pos.marginUsdt) * 100.0 else 0.0
                            val grossPnl = PositionsCalculations.calculateUnrealizedPnl(
                                direction = pos.direction,
                                entryPrice = pos.entryPrice,
                                markPrice = exitPrice,
                                sizeBase = pos.sizeBase
                            )
                            val feeUsdt = if (closedPnlRec != null) {
                                (grossPnl - realizedPnl).coerceAtLeast(0.0)
                            } else {
                                (pos.sizeBase * exitPrice) * 0.00055
                            }
                            val closed = pos.copy(
                                isOpen = false,
                                closedAtMs = closedPnlRec?.updatedTimeMs?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                exitPrice = exitPrice,
                                realizedPnlUsdt = realizedPnl,
                                realizedPnlPercent = realizedPct,
                                feeUsdt = feeUsdt,
                                closeReason = "Manual Close (100%)",
                                journalTagsCsv = TradeJournalEntity.encodeTags(state.selectedJournalTags),
                                journalNote = state.journalNote
                            )
                            tradeJournalDao.updatePosition(closed)
                            _uiState.update {
                                it.copy(
                                    statusBanner = "Closed 100% ${pos.symbol} at $${"%.2f".format(Locale.US, exitPrice)} (PnL: ${if (realizedPnl >= 0) "+" else ""}${"%.2f".format(Locale.US, realizedPnl)} USDT) • Saved to History.",
                                    statusBannerIsError = false
                                )
                            }
                            triggerPostSync = true
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                        }
                        is BybitApiResult.ApiError -> {
                            if (BybitPrivateApiClient.isPositionZeroError(res.retCode, res.message)) {
                                recoverFromPositionZero110017Locked(pos)
                                triggerPostSync = true
                            } else {
                                _uiState.update {
                                    it.copy(statusBanner = "Bybit Close 100% failed: ${res.message}", statusBannerIsError = true)
                                }
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> {
                            _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                        }
                    }
                }
            } finally {
                positionMutationLock.set(false)
                _uiState.update { it.copy(isMutatingPosition = false) }
            }
            if (triggerPostSync) syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    fun cancelPendingLimitOrder(symbol: String, orderId: String) {
        if (!bybitPrivateApiClient.hasCredentials()) {
            _uiState.update {
                it.copy(
                    statusBanner = bybitPrivateApiClient.missingKeysResult().message,
                    statusBannerIsError = true
                )
            }
            return
        }
        if (!positionMutationLock.compareAndSet(false, true)) return

        viewModelScope.launch {
            var triggerPostSync = false
            _uiState.update {
                it.copy(
                    cancellingOrderId = orderId,
                    statusBanner = "Atšaukiamas Limit orderis $symbol…",
                    statusBannerIsError = false
                )
            }
            try {
                syncMutex.withLock {
                    when (val res = bybitPrivateApiClient.cancelOrder(symbol = symbol, orderId = orderId)) {
                        is BybitApiResult.Success -> {
                            pendingLimitOrderStore.removePlanByOrderId(orderId)
                            _uiState.update { state ->
                                state.copy(
                                    pendingLimitOrders = state.pendingLimitOrders.filterNot { it.orderId == orderId },
                                    statusBanner = "Limit orderis atšauktas ($symbol).",
                                    statusBannerIsError = false
                                )
                            }
                            triggerPostSync = true
                        }
                        is BybitApiResult.MissingApiKeys -> {
                            _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                        }
                        is BybitApiResult.ApiError -> {
                            _uiState.update {
                                it.copy(
                                    statusBanner = "Nepavyko atšaukti Limit orderio: ${res.message}",
                                    statusBannerIsError = true
                                )
                            }
                        }
                        is BybitApiResult.SafetyBlocked -> {
                            _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                        }
                    }
                }
            } finally {
                positionMutationLock.set(false)
                _uiState.update { it.copy(cancellingOrderId = null) }
            }
            if (triggerPostSync) syncAccountAndPositionsFromBybit(showFeedbackIfSynced = false)
        }
    }

    private fun mergePendingOrders(
        exchangeOrders: List<BybitOpenOrder>,
        savedPlans: List<PendingLimitOrderPlan>
    ): List<PendingLimitOrderUi> {
        val plansByOrderId = savedPlans.associateBy { it.orderId }
        val plansBySymDir = savedPlans.associateBy {
            "${it.symbol.uppercase(Locale.US)}_${it.direction.uppercase(Locale.US)}"
        }
        return exchangeOrders.map { order ->
            val key = "${order.symbol.uppercase(Locale.US)}_${order.direction.uppercase(Locale.US)}"
            val plan = plansByOrderId[order.orderId] ?: plansBySymDir[key]
            PendingLimitOrderUi(
                orderId = order.orderId,
                symbol = order.symbol,
                baseAsset = order.symbol.removeSuffix("USDT"),
                direction = order.direction,
                leverage = plan?.leverage,
                limitPrice = order.price,
                qtyBase = order.leavesQty.takeIf { it > 0.0 } ?: order.qty,
                stopLossPrice = order.stopLoss.takeIf { it > 0.0 } ?: (plan?.stopLossPrice ?: 0.0),
                tp1Price = plan?.tp1Price ?: 0.0,
                tp2Price = order.takeProfit.takeIf { it > 0.0 } ?: (plan?.tp2Price ?: 0.0),
                tp3Price = plan?.tp3Price ?: 0.0,
                hasDeferredMultiTp = plan?.autoMultiTpEnabled == true,
                timeInForce = order.timeInForce.ifBlank { "PostOnly" }
            )
        }
    }

    class Factory(
        private val bybitPublicWebSocket: BybitPublicWebSocket,
        private val bybitMarketClient: BybitMarketClient,
        private val bybitPrivateApiClient: BybitPrivateApiClient,
        private val tradeJournalDao: TradeJournalDao,
        private val tradingModeStore: TradingModeStore,
        private val riskSettingsStore: RiskSettingsStore,
        private val pendingLimitOrderStore: PendingLimitOrderStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PositionsViewModel(
                bybitPublicWebSocket = bybitPublicWebSocket,
                bybitMarketClient = bybitMarketClient,
                bybitPrivateApiClient = bybitPrivateApiClient,
                tradeJournalDao = tradeJournalDao,
                tradingModeStore = tradingModeStore,
                riskSettingsStore = riskSettingsStore,
                pendingLimitOrderStore = pendingLimitOrderStore
            ) as T
        }
    }

    companion object {
        private const val DEFAULT_JOURNAL_KEY = "BTCUSDT_DESK_JOURNAL"
        private const val POSITION_SYNC_INTERVAL_MS = 7_000L
    }
}
