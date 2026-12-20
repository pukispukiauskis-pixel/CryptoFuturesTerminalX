package com.cftx.terminal.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.data.local.BackupCodec
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.TradeJournalDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val allClosedTrades: List<PositionEntity> = emptyList(),
    val filteredTrades: List<PositionEntity> = emptyList(),
    val summary: HistoryPerformanceSummary = HistoryAnalytics.computeSummary(emptyList()),
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    val selectedPeriod: HistoryPeriod = HistoryPeriod.ALL,
    val symbolQuery: String = "",
    val expandedTradeId: String? = null,
    val exportFeedback: String? = null,
    val exportIsError: Boolean = false
)

class HistoryViewModel(
    private val tradeJournalDao: TradeJournalDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    init {
        observeClosedTrades()
    }

    private fun observeClosedTrades() {
        viewModelScope.launch {
            tradeJournalDao.observeClosedPositions().collect { closed ->
                _uiState.update { state ->
                    recompute(state.copy(allClosedTrades = closed))
                }
            }
        }
    }

    fun selectFilter(filter: HistoryFilter) {
        _uiState.update { state ->
            recompute(state.copy(selectedFilter = filter))
        }
    }

    fun selectPeriod(period: HistoryPeriod) {
        _uiState.update { state ->
            recompute(state.copy(selectedPeriod = period))
        }
    }

    fun onSymbolQueryChanged(query: String) {
        _uiState.update { state ->
            recompute(state.copy(symbolQuery = query))
        }
    }

    fun toggleTradeExpanded(tradeId: String) {
        _uiState.update { state ->
            val next = if (state.expandedTradeId == tradeId) null else tradeId
            state.copy(expandedTradeId = next)
        }
    }

    fun buildCsvPayload(): String {
        val trades = _uiState.value.allClosedTrades
        return BackupCodec.encodeHistoryCsv(trades)
    }

    fun onCsvExportResult(success: Boolean, message: String) {
        _uiState.update {
            it.copy(
                exportFeedback = message,
                exportIsError = !success
            )
        }
    }

    private fun recompute(state: HistoryUiState): HistoryUiState {
        val periodFiltered = HistoryAnalytics.filterTrades(
            trades = state.allClosedTrades,
            filter = HistoryFilter.ALL,
            symbolQuery = "",
            period = state.selectedPeriod
        )
        val visible = HistoryAnalytics.filterTrades(
            trades = state.allClosedTrades,
            filter = state.selectedFilter,
            symbolQuery = state.symbolQuery,
            period = state.selectedPeriod
        )
        return state.copy(
            filteredTrades = visible,
            summary = HistoryAnalytics.computeSummary(periodFiltered)
        )
    }

    class Factory(
        private val tradeJournalDao: TradeJournalDao
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(tradeJournalDao) as T
        }
    }
}
