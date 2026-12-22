package com.cftx.terminal.ui.screens.positions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.api.BybitApiResult
import com.cftx.terminal.data.api.BybitMarketClient
import com.cftx.terminal.data.api.BybitOpenPosition
import com.cftx.terminal.data.api.BybitPrivateApiClient
import com.cftx.terminal.data.api.BybitPublicWebSocket
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.data.api.KlineInterval
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradeJournalEntity
import com.cftx.terminal.ui.components.ChartPriceLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class PositionsUiState(
    val totalEquityUsdt: Double = 0.0,
    val walletAvailableUsdt: Double? = null,
    val walletMarginUsdt: Double? = null,
    val todayPnlPercent: Double = 0.0,
    val activePosition: PositionEntity? = null,
    val chartSymbol: String = "BTCUSDT",
    val candles1h: List<Candle> = emptyList(),
    val liveUpdatedLastCandle: Candle? = null,
    val livePrice: Double? = null,
    val fundingRate: Double? = null,
    val fundingCountdown: String = "00:00:00",
    val isLoadingChart: Boolean = true,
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
                    hexColor = "#8B5CF6",
                    lineStyle = ChartPriceLine.LINE_STYLE_DOTTED,
                    lineWidth = 1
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
                    lineWidth = 1
                )
            )
        }
        if (position.tp1Price > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.tp1Price,
                    title = "TAKE PROFIT 1 (TP1)",
                    hexColor = "#10B981",
                    lineStyle = ChartPriceLine.LINE_STYLE_DASHED,
                    lineWidth = 1
                )
            )
        }
        if (position.entryPrice > 0.0) {
            lines.add(
                ChartPriceLine(
                    price = position.entryPrice,
                    title = "ENTRY (${position.direction} ${position.leverage}x)",
                    hexColor = "#22D3EE",
                    lineStyle = ChartPriceLine.LINE_STYLE_SOLID,
                    lineWidth = 2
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
                    lineWidth = 2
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
                    lineWidth = 2
                )
            )
        }
        return lines
    }
}

class PositionsViewModel(
    private val bybitPublicWebSocket: BybitPublicWebSocket,
    private val bybitMarketClient: BybitMarketClient,
    private val bybitPrivateApiClient: BybitPrivateApiClient,
    private val tradeJournalDao: TradeJournalDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PositionsUiState(
            fundingCountdown = PositionsCalculations.formatFundingCountdown(
                PositionsCalculations.millisecondsUntilNextBybitFunding(System.currentTimeMillis())
            )
        )
    )
    val uiState: StateFlow<PositionsUiState> = _uiState.asStateFlow()

    private var currentLoadedSymbol: String? = null
    private var currentJournalKey: String = DEFAULT_JOURNAL_KEY

    init {
        bybitPublicWebSocket.connect()
        observeOpenPositions()
        observeLiveMarketStream()
        startFundingCountdownTicker()
        loadCandlesForSymbol("BTCUSDT")
        loadJournalForKey(DEFAULT_JOURNAL_KEY)
        syncAccountAndPositionsFromBybit()
    }

    private fun syncAccountAndPositionsFromBybit() {
        viewModelScope.launch {
            if (!bybitPrivateApiClient.hasCredentials()) {
                _uiState.update {
                    it.copy(
                        statusBanner = "Connect Bybit API keys in Settings",
                        statusBannerIsError = false
                    )
                }
                return@launch
            }

            when (val walletRes = bybitPrivateApiClient.getWalletBalance()) {
                is BybitApiResult.Success -> {
                    val w = walletRes.data
                    val pct = if (w.totalEquityUsdt > 0.0) {
                        (w.unrealizedPnlUsdt / w.totalEquityUsdt) * 100.0
                    } else {
                        0.0
                    }
                    _uiState.update {
                        it.copy(
                            totalEquityUsdt = w.totalEquityUsdt,
                            walletAvailableUsdt = w.availableUsdt,
                            walletMarginUsdt = w.marginUsdt,
                            todayPnlPercent = pct
                        )
                    }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            statusBanner = "Bybit wallet sync: ${walletRes.message}",
                            statusBannerIsError = true
                        )
                    }
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update {
                        it.copy(statusBanner = walletRes.message, statusBannerIsError = false)
                    }
                }
                is BybitApiResult.SafetyBlocked -> Unit
            }

            when (val posRes = bybitPrivateApiClient.getOpenPositions()) {
                is BybitApiResult.Success -> {
                    val remoteOpen = posRes.data
                    if (remoteOpen.isNotEmpty()) {
                        val existingOpen = _uiState.value.activePosition
                        val first = remoteOpen.first()
                        val merged = mapBybitPositionToEntity(first, existingOpen)
                        tradeJournalDao.upsertPosition(merged)
                    }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            statusBanner = "Bybit position sync: ${posRes.message}",
                            statusBannerIsError = true
                        )
                    }
                }
                is BybitApiResult.MissingApiKeys, is BybitApiResult.SafetyBlocked -> Unit
            }
        }
    }

    private fun mapBybitPositionToEntity(
        remote: BybitOpenPosition,
        existing: PositionEntity?
    ): PositionEntity {
        val isLong = remote.direction.equals("LONG", ignoreCase = true)
        val sl = if (remote.stopLossPrice > 0.0) remote.stopLossPrice else existing?.stopLossPrice ?: 0.0
        val tp2 = if (remote.takeProfitPrice > 0.0) remote.takeProfitPrice else existing?.tp2Price ?: 0.0
        val riskDist = if (sl > 0.0) abs(remote.entryPrice - sl) else remote.entryPrice * 0.02
        val tp1 = existing?.tp1Price?.takeIf { it > 0.0 }
            ?: if (isLong) remote.entryPrice + riskDist * 1.5 else (remote.entryPrice - riskDist * 1.5).coerceAtLeast(0.0)
        val tp3 = existing?.tp3Price?.takeIf { it > 0.0 }
            ?: if (isLong) remote.entryPrice + riskDist * 4.0 else (remote.entryPrice - riskDist * 4.0).coerceAtLeast(0.0)
        val rr = if (riskDist > 0.0 && tp2 > 0.0) abs(tp2 - remote.entryPrice) / riskDist else (existing?.riskRewardRatio ?: 2.5)
        val riskUsdt = riskDist * remote.sizeBase
        val equity = _uiState.value.totalEquityUsdt.takeIf { it > 0.0 } ?: 10_000.0
        val riskPct = (riskUsdt / equity) * 100.0

        return PositionEntity(
            id = existing?.takeIf { it.symbol == remote.symbol && it.isOpen }?.id
                ?: "bybit_${remote.symbol}_${remote.direction}",
            symbol = remote.symbol,
            baseAsset = remote.baseAsset,
            direction = remote.direction,
            leverage = remote.leverage,
            marginMode = remote.marginMode,
            entryPrice = remote.entryPrice,
            sizeBase = remote.sizeBase,
            marginUsdt = remote.marginUsdt,
            stopLossPrice = sl,
            tp1Price = tp1,
            tp2Price = tp2,
            tp3Price = tp3,
            liquidationPrice = remote.liquidationPrice,
            riskPercent = riskPct,
            riskAmountUsdt = riskUsdt,
            riskRewardRatio = rr,
            tp1Hit = existing?.tp1Hit ?: false,
            trailingActive = existing?.trailingActive ?: false,
            isOpen = true,
            openedAtMs = existing?.openedAtMs ?: System.currentTimeMillis(),
            journalTagsCsv = existing?.journalTagsCsv ?: "",
            journalNote = existing?.journalNote ?: ""
        )
    }

    private fun observeOpenPositions() {
        viewModelScope.launch {
            tradeJournalDao.observeOpenPositions().collect { openList ->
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
        loadCandlesForSymbol(_uiState.value.chartSymbol)
        syncAccountAndPositionsFromBybit()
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
                it.copy(statusBanner = "Connect Bybit API keys in Settings", statusBannerIsError = true)
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(statusBanner = "Updating Stop-Loss to Breakeven on Bybit Mainnet…", statusBannerIsError = false)
            }
            when (
                val res = bybitPrivateApiClient.setTradingStop(
                    symbol = pos.symbol,
                    stopLossPrice = pos.entryPrice,
                    takeProfitPrice = null,
                    direction = pos.direction
                )
            ) {
                is BybitApiResult.Success -> {
                    tradeJournalDao.updatePosition(pos.copy(stopLossPrice = pos.entryPrice))
                    _uiState.update {
                        it.copy(
                            statusBanner = "Bybit SL updated to Breakeven ($${"%.2f".format(Locale.US, pos.entryPrice)}).",
                            statusBannerIsError = false
                        )
                    }
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(statusBanner = "Bybit SL update failed: ${res.message}", statusBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                }
            }
        }
    }

    fun openPartialEditDialog() {
        if (_uiState.value.activePosition == null) return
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
                    statusBanner = "Connect Bybit API keys in Settings",
                    statusBannerIsError = true
                )
            }
            return
        }

        val fraction = (percent.coerceIn(1, 99)) / 100.0
        val closeQty = pos.sizeBase * fraction
        val remainingFraction = 1.0 - fraction

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showPartialEditDialog = false,
                    statusBanner = "Submitting Partial Close ($percent%) reduce-only order to Bybit Mainnet…",
                    statusBannerIsError = false
                )
            }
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
                    syncAccountAndPositionsFromBybit()
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(statusBanner = "Bybit Partial Close failed: ${res.message}", statusBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                }
            }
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
                    statusBanner = "Connect Bybit API keys in Settings",
                    statusBannerIsError = true
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showPartialEditDialog = false,
                    statusBanner = "Updating SL/TP on Bybit Mainnet…",
                    statusBannerIsError = false
                )
            }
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
                    _uiState.update {
                        it.copy(statusBanner = "Bybit SL/TP edit failed: ${res.message}", statusBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                }
            }
        }
    }

    fun requestClosePosition100() {
        if (_uiState.value.activePosition == null) return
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
                    statusBanner = "Connect Bybit API keys in Settings",
                    statusBannerIsError = true
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showCloseConfirmDialog = false,
                    statusBanner = "Closing 100% ${pos.symbol} on Bybit Mainnet…",
                    statusBannerIsError = false
                )
            }

            when (
                val res = bybitPrivateApiClient.closePositionMarket(
                    symbol = pos.symbol,
                    currentDirection = pos.direction,
                    qtyBase = pos.sizeBase
                )
            ) {
                is BybitApiResult.Success -> {
                    val exitPrice = state.livePrice ?: pos.entryPrice
                    val realizedPnl = PositionsCalculations.calculateUnrealizedPnl(
                        direction = pos.direction,
                        entryPrice = pos.entryPrice,
                        markPrice = exitPrice,
                        sizeBase = pos.sizeBase
                    )
                    val realizedPct = if (pos.marginUsdt > 0.0) (realizedPnl / pos.marginUsdt) * 100.0 else 0.0
                    val estimatedFee = (pos.sizeBase * exitPrice) * 0.00055
                    val closed = pos.copy(
                        isOpen = false,
                        closedAtMs = System.currentTimeMillis(),
                        exitPrice = exitPrice,
                        realizedPnlUsdt = realizedPnl,
                        realizedPnlPercent = realizedPct,
                        feeUsdt = estimatedFee,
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
                    syncAccountAndPositionsFromBybit()
                }
                is BybitApiResult.MissingApiKeys -> {
                    _uiState.update { it.copy(statusBanner = res.message, statusBannerIsError = true) }
                }
                is BybitApiResult.ApiError -> {
                    _uiState.update {
                        it.copy(statusBanner = "Bybit Close 100% failed: ${res.message}", statusBannerIsError = true)
                    }
                }
                is BybitApiResult.SafetyBlocked -> {
                    _uiState.update { it.copy(statusBanner = res.reason, statusBannerIsError = true) }
                }
            }
        }
    }

    class Factory(
        private val bybitPublicWebSocket: BybitPublicWebSocket,
        private val bybitMarketClient: BybitMarketClient,
        private val bybitPrivateApiClient: BybitPrivateApiClient,
        private val tradeJournalDao: TradeJournalDao
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PositionsViewModel(
                bybitPublicWebSocket = bybitPublicWebSocket,
                bybitMarketClient = bybitMarketClient,
                bybitPrivateApiClient = bybitPrivateApiClient,
                tradeJournalDao = tradeJournalDao
            ) as T
        }
    }

    companion object {
        private const val DEFAULT_JOURNAL_KEY = "BTCUSDT_DESK_JOURNAL"
    }
}
