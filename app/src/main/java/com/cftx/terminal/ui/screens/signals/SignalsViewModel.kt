package com.cftx.terminal.ui.screens.signals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cftx.terminal.domain.engine.IsolatedFuturesCalculation
import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val expiresInSeconds: Int,
    val maintenanceMarginRate: Double = RiskCalculations.BYBIT_TIER1_MMR
)

data class SignalsUiState(
    val balance: AccountBalanceSummary = AccountBalanceSummary(),
    val activeSignal: SniperSignal,
    val remainingSeconds: Int,
    val leverage: Int = 10,
    val riskPercent: Double = 1.0,
    val calculation: IsolatedFuturesCalculation,
    val actionBanner: String? = null,
    val actionBannerIsError: Boolean = false
)

class SignalsViewModel : ViewModel() {

    private val signalQueue = listOf(
        SniperSignal(
            id = "sig_btc_1",
            symbol = "BTCUSDT",
            baseAsset = "BTC",
            direction = TradeDirection.LONG,
            strategyName = "Trend + Pullback (1h)",
            entryPrice = 90_450.00,
            stopLossPrice = 88_640.00,
            takeProfitPrice = 94_070.00,
            expiresInSeconds = 14 * 60 + 32
        ),
        SniperSignal(
            id = "sig_eth_2",
            symbol = "ETHUSDT",
            baseAsset = "ETH",
            direction = TradeDirection.SHORT,
            strategyName = "Liquidity Sweep + Reversal (15m)",
            entryPrice = 3_240.00,
            stopLossPrice = 3_304.80,
            takeProfitPrice = 3_078.00,
            expiresInSeconds = 9 * 60 + 45
        ),
        SniperSignal(
            id = "sig_sol_3",
            symbol = "SOLUSDT",
            baseAsset = "SOL",
            direction = TradeDirection.LONG,
            strategyName = "EMA50 Breakout + Retest (1h)",
            entryPrice = 198.50,
            stopLossPrice = 194.53,
            takeProfitPrice = 208.42,
            expiresInSeconds = 18 * 60 + 15
        )
    )

    private var currentSignalIndex = 0
    private val riskPresets = listOf(0.5, 1.0, 1.5, 2.0)

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<SignalsUiState> = _uiState.asStateFlow()

    init {
        startExpiryTicker()
    }

    private fun createInitialState(): SignalsUiState {
        val balance = AccountBalanceSummary()
        val signal = signalQueue[currentSignalIndex]
        val leverage = 10
        val riskPercent = 1.0
        return SignalsUiState(
            balance = balance,
            activeSignal = signal,
            remainingSeconds = signal.expiresInSeconds,
            leverage = leverage,
            riskPercent = riskPercent,
            calculation = compute(balance, signal, leverage, riskPercent)
        )
    }

    private fun startExpiryTicker() {
        viewModelScope.launch {
            while (true) {
                delay(1_000L)
                _uiState.update { state ->
                    if (state.remainingSeconds > 0) {
                        state.copy(remainingSeconds = state.remainingSeconds - 1)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun onLeverageChanged(newLeverage: Int) {
        val clamped = newLeverage.coerceIn(1, 50)
        _uiState.update { state ->
            state.copy(
                leverage = clamped,
                calculation = compute(state.balance, state.activeSignal, clamped, state.riskPercent),
                actionBanner = null
            )
        }
    }

    fun cycleRiskPercent() {
        _uiState.update { state ->
            val currentIdx = riskPresets.indexOfFirst { it == state.riskPercent }
            val nextRisk = riskPresets[(currentIdx + 1) % riskPresets.size]
            state.copy(
                riskPercent = nextRisk,
                calculation = compute(state.balance, state.activeSignal, state.leverage, nextRisk),
                actionBanner = null
            )
        }
    }

    fun rejectCurrentSignal() {
        val rejectedSymbol = _uiState.value.activeSignal.symbol
        currentSignalIndex = (currentSignalIndex + 1) % signalQueue.size
        val nextSignal = signalQueue[currentSignalIndex]
        _uiState.update { state ->
            state.copy(
                activeSignal = nextSignal,
                remainingSeconds = nextSignal.expiresInSeconds,
                calculation = compute(state.balance, nextSignal, state.leverage, state.riskPercent),
                actionBanner = "$rejectedSymbol signal rejected. Loaded next setup: ${nextSignal.symbol}.",
                actionBannerIsError = false
            )
        }
    }

    fun confirmCurrentSignal() {
        val state = _uiState.value
        val calc = state.calculation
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
        val dirLabel = state.activeSignal.direction.name
        val summary = "Queued $dirLabel ${state.activeSignal.symbol} (${state.leverage}X Isolated) • Margin $${"%.2f".format(calc.requiredMarginUsdt)} USDT"

        _uiState.update {
            it.copy(
                balance = updatedBalance,
                calculation = compute(updatedBalance, it.activeSignal, it.leverage, it.riskPercent),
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
            state.copy(
                balance = releasedBalance,
                calculation = compute(releasedBalance, state.activeSignal, state.leverage, state.riskPercent),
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
}
