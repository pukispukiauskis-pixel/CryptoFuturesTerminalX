package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.PendingLimitOrderPlan
import com.cftx.terminal.data.local.PendingLimitPlanStore
import com.cftx.terminal.data.local.PositionEntity
import com.cftx.terminal.data.local.TradeJournalDao
import com.cftx.terminal.data.local.TradeJournalEntity
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.domain.engine.TradeDirection
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs

/**
 * Abstraction for Bybit V5 position & closed-PnL endpoints to allow deterministic unit testing.
 */
interface BybitPositionRemoteSource {
    fun hasCredentials(): Boolean
    suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>>
    suspend fun getClosedPnl(symbol: String, limit: Int = 5): BybitApiResult<List<BybitClosedPnlRecord>>
    suspend fun getOpenOrders(symbol: String? = null): BybitApiResult<List<BybitOpenOrder>> =
        BybitApiResult.Success(emptyList())
    suspend fun placeDeferredMultiTp(
        symbol: String,
        direction: String,
        totalQtyBase: Double,
        tp1Price: Double,
        tp2Price: Double,
        tp3Price: Double
    ): MultiTpPlacementResult = MultiTpPlacementResult(0, 0, null)
    suspend fun cancelAllOrders(symbol: String): BybitApiResult<Unit> = BybitApiResult.Success(Unit)
    suspend fun setTradingStop(
        symbol: String,
        stopLossPrice: Double,
        direction: String
    ): BybitApiResult<Unit> = BybitApiResult.Success(Unit)
}

class BybitApiPositionRemoteSource(
    private val client: BybitPrivateApiClient
) : BybitPositionRemoteSource {
    override fun hasCredentials(): Boolean = client.hasCredentials()
    override suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>> = client.getOpenPositions()
    override suspend fun getClosedPnl(symbol: String, limit: Int): BybitApiResult<List<BybitClosedPnlRecord>> =
        client.getClosedPnl(symbol = symbol, limit = limit)
    override suspend fun getOpenOrders(symbol: String?): BybitApiResult<List<BybitOpenOrder>> =
        client.getOpenOrders(symbol = symbol)
    override suspend fun placeDeferredMultiTp(
        symbol: String,
        direction: String,
        totalQtyBase: Double,
        tp1Price: Double,
        tp2Price: Double,
        tp3Price: Double
    ): MultiTpPlacementResult {
        val dir = if (direction.equals("SHORT", ignoreCase = true)) TradeDirection.SHORT else TradeDirection.LONG
        return client.placeMultiTpOrders(
            symbol = symbol,
            direction = dir,
            totalQtyBase = totalQtyBase,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price
        )
    }
    override suspend fun cancelAllOrders(symbol: String): BybitApiResult<Unit> =
        client.cancelAllOrders(symbol = symbol)
    override suspend fun setTradingStop(
        symbol: String,
        stopLossPrice: Double,
        direction: String
    ): BybitApiResult<Unit> = client.setTradingStop(
        symbol = symbol,
        stopLossPrice = stopLossPrice,
        takeProfitPrice = null,
        direction = direction
    )
}

/**
 * Abstraction over Room DAO for position persistence so reconciliation can be unit tested on JVM.
 */
interface LocalPositionStore {
    suspend fun getAllPositionsOnce(): List<PositionEntity>
    suspend fun getJournalOnce(positionKey: String): TradeJournalEntity?
    suspend fun upsertPosition(position: PositionEntity)
    suspend fun updatePosition(position: PositionEntity)
}

class RoomLocalPositionStore(
    private val dao: TradeJournalDao
) : LocalPositionStore {
    override suspend fun getAllPositionsOnce(): List<PositionEntity> = dao.getAllPositionsOnce()
    override suspend fun getJournalOnce(positionKey: String): TradeJournalEntity? = dao.getJournalOnce(positionKey)
    override suspend fun upsertPosition(position: PositionEntity) = dao.upsertPosition(position)
    override suspend fun updatePosition(position: PositionEntity) = dao.updatePosition(position)
}

data class ExchangeClosedNotice(
    val symbol: String,
    val direction: String,
    val exitPrice: Double,
    val realizedPnlUsdt: Double,
    val closeReason: String
) {
    fun formatBanner(): String {
        val sign = if (realizedPnlUsdt >= 0.0) "+" else ""
        val pnlFormatted = String.format(Locale.US, "%s%.2f USDT", sign, realizedPnlUsdt)
        return "$symbol pozicija uždaryta biržoje ($closeReason): $pnlFormatted"
    }
}

data class AutoBreakevenNotice(
    val symbol: String,
    val direction: String,
    val breakevenStopLoss: Double,
    val skippedReason: String? = null
) {
    fun formatBanner(): String {
        if (!skippedReason.isNullOrBlank()) {
            return "$symbol TP1 suveikė ($skippedReason)"
        }
        val priceFormatted = BybitPrivateApiClient.formatOrderPrice(breakevenStopLoss, symbol)
        return "$symbol TP1 suveikė → SL automatiškai perkeltas į Breakeven ($$priceFormatted)"
    }
}

data class DeferredTpPlacedNotice(
    val symbol: String,
    val direction: String,
    val placedCount: Int,
    val plannedCount: Int,
    val warning: String? = null
) {
    fun formatBanner(): String {
        return if (!warning.isNullOrBlank()) {
            "$symbol Limit užsipildė → Auto TP ($placedCount/$plannedCount): $warning"
        } else {
            "$symbol Limit užsipildė → Auto Multi-TP ($placedCount/$plannedCount Limit) išstatyti biržoje"
        }
    }
}

data class PositionSyncReport(
    val syncedOpenCount: Int,
    val closedOnExchange: List<ExchangeClosedNotice> = emptyList(),
    val breakevenMoved: List<AutoBreakevenNotice> = emptyList(),
    val deferredTpPlaced: List<DeferredTpPlacedNotice> = emptyList(),
    val pendingLimitOrders: List<BybitOpenOrder> = emptyList(),
    val errorMessage: String? = null,
    val missingCredentials: Boolean = false
)

/**
 * Single Source of Truth reconciler:
 * - Fetches live open positions (`size > 0`) from Bybit `/v5/position/list`.
 * - Fetches live open Limit orders from `/v5/order/realtime` for Pending Limit management and deferred Multi-TP.
 * - Immediately removes any locally tracked open position missing from Bybit (or with `size == 0`).
 * - Pulls exact realized exit price & net PnL from Bybit `/v5/position/closed-pnl` and records it in History.
 * - Places deferred 3-part Auto Multi-TP orders once a Pending Limit (Maker) entry fills on Bybit.
 * - Upserts all live Bybit open positions into local Room storage.
 */
class PositionSyncEngine(
    private val remoteSource: BybitPositionRemoteSource,
    private val localStore: LocalPositionStore,
    private val pendingPlanStore: PendingLimitPlanStore? = null
) {

    suspend fun syncWithExchange(
        equityUsdtHint: Double = 0.0,
        nowMs: Long = System.currentTimeMillis(),
        tradingMode: TradingMode = TradingMode.LIVE,
        autoBreakevenAfterTp1Enabled: Boolean = true
    ): PositionSyncReport {
        if (!remoteSource.hasCredentials()) {
            return PositionSyncReport(
                syncedOpenCount = 0,
                missingCredentials = true
            )
        }

        val remoteResult = remoteSource.getOpenPositions()
        val liveRemotePositions = when (remoteResult) {
            is BybitApiResult.Success -> remoteResult.data.filter { it.sizeBase > 0.0 }
            is BybitApiResult.MissingApiKeys -> {
                return PositionSyncReport(syncedOpenCount = 0, missingCredentials = true)
            }
            is BybitApiResult.ApiError -> {
                return PositionSyncReport(syncedOpenCount = 0, errorMessage = remoteResult.message)
            }
            is BybitApiResult.SafetyBlocked -> {
                return PositionSyncReport(syncedOpenCount = 0, errorMessage = remoteResult.reason)
            }
        }

        val localOpenPositions = localStore.getAllPositionsOnce().filter {
            it.isOpen && it.tradingMode.equals(tradingMode.storageValue, ignoreCase = true)
        }
        val remoteByKey = liveRemotePositions.associateBy { positionKey(it.symbol, it.direction) }
        val localByKey = localOpenPositions.associateBy { positionKey(it.symbol, it.direction) }

        val openOrdersResult = runCatching { remoteSource.getOpenOrders() }.getOrNull()
        val allOpenOrders = (openOrdersResult as? BybitApiResult.Success)?.data.orEmpty()
        val openOrdersFetchedCleanly = openOrdersResult is BybitApiResult.Success
        val pendingEntryOrders = allOpenOrders.filter {
            !it.reduceOnly && it.orderType.equals("Limit", ignoreCase = true)
        }
        // Key active reduceOnly TP Limit orders by (symbol, closedPositionDirection) so Hedge Mode LONG & SHORT never collide
        val activeTpOrderKeys = allOpenOrders
            .filter { it.reduceOnly && it.orderType.equals("Limit", ignoreCase = true) }
            .map { order ->
                val targetDirection = if (order.side.equals("Sell", ignoreCase = true)) "LONG" else "SHORT"
                positionKey(order.symbol, targetDirection)
            }
            .toSet()

        val savedPendingPlans = pendingPlanStore?.getPlansForMode(tradingMode).orEmpty()
        val pendingPlansByKey = savedPendingPlans.associateBy { positionKey(it.symbol, it.direction) }

        val closedNotices = mutableListOf<ExchangeClosedNotice>()
        val breakevenNotices = mutableListOf<AutoBreakevenNotice>()
        val deferredTpNotices = mutableListOf<DeferredTpPlacedNotice>()

        // 1. Any local open position absent from live Bybit open list (or size == 0) is already closed on exchange
        for (localPos in localOpenPositions) {
            val key = positionKey(localPos.symbol, localPos.direction)
            if (!remoteByKey.containsKey(key)) {
                val notice = archiveClosedPositionFromExchange(localPos, nowMs)
                closedNotices.add(notice)
            }
        }

        // 2. Upsert all live Bybit open positions, place deferred Multi-TP for fully filled Maker entries,
        //    and detect TP1 ~45-55% size drop for Auto SL -> Breakeven.
        for (remote in liveRemotePositions) {
            val key = positionKey(remote.symbol, remote.direction)
            val existing = localByKey[key]
            val pendingPlan = pendingPlansByKey[key]
            var effectiveRemote = remote
            var markTp1Hit = existing?.tp1Hit ?: false
            var autoMultiTpActiveOverride: Boolean? = null

            // Check whether a Maker Limit entry order for this position is still partially filling on the book.
            // While stillFilling == true, hold off deferred Multi-TP and keep the pending plan intact so the
            // remaining unfilled tail is NEVER left without TP coverage and initialSizeBase tracks full fill.
            val stillFillingLimitEntry = openOrdersFetchedCleanly && pendingPlan != null &&
                pendingEntryOrders.any { order ->
                    order.orderId == pendingPlan.orderId ||
                        (pendingPlan.orderLinkId.isNotBlank() && order.orderLinkId == pendingPlan.orderLinkId) ||
                        positionKey(order.symbol, order.direction) == key
                }

            // Deferred Auto Multi-TP: ONLY execute after /v5/order/realtime succeeded cleanly AND the entry
            // Limit order is no longer resting (fully filled or remainder cancelled), and no reduceOnly TP orders exist.
            if (pendingPlan != null && openOrdersFetchedCleanly && !stillFillingLimitEntry) {
                val alreadyHasExchangeTps = key in activeTpOrderKeys
                val alreadyMarkedActive = existing?.autoMultiTpActive == true
                if (pendingPlan.autoMultiTpEnabled &&
                    !alreadyHasExchangeTps &&
                    !alreadyMarkedActive &&
                    pendingPlan.tp1Price > 0.0 &&
                    pendingPlan.tp2Price > 0.0 &&
                    pendingPlan.tp3Price > 0.0
                ) {
                    val tpOutcome = remoteSource.placeDeferredMultiTp(
                        symbol = remote.symbol,
                        direction = remote.direction,
                        totalQtyBase = remote.sizeBase,
                        tp1Price = pendingPlan.tp1Price,
                        tp2Price = pendingPlan.tp2Price,
                        tp3Price = pendingPlan.tp3Price
                    )
                    autoMultiTpActiveOverride = tpOutcome.placedCount > 0
                    deferredTpNotices.add(
                        DeferredTpPlacedNotice(
                            symbol = remote.symbol,
                            direction = remote.direction,
                            placedCount = tpOutcome.placedCount,
                            plannedCount = tpOutcome.plannedCount,
                            warning = tpOutcome.warning
                        )
                    )
                } else if (alreadyHasExchangeTps) {
                    autoMultiTpActiveOverride = true
                }
                pendingPlanStore?.removePlan(remote.symbol, remote.direction, tradingMode)
            }

            if (autoBreakevenAfterTp1Enabled && !stillFillingLimitEntry && existing != null && !existing.tp1Hit) {
                val referenceInitial = existing.initialSizeBase.takeIf { it > 0.0 } ?: existing.sizeBase
                if (isTp1ReductionDetected(referenceInitial, remote.sizeBase)) {
                    val beSl = calculateBreakevenSlWithFeeBuffer(
                        entryPrice = remote.entryPrice,
                        direction = remote.direction,
                        symbol = remote.symbol
                    )
                    val tickTol = BybitPrivateApiClient.tickSizeForSymbol(remote.symbol, remote.entryPrice) * 0.5
                    val isLong = remote.direction.equals("LONG", ignoreCase = true)
                    val alreadyProtected = if (isLong) {
                        remote.stopLossPrice >= beSl - tickTol
                    } else {
                        remote.stopLossPrice > 0.0 && remote.stopLossPrice <= beSl + tickTol
                    }
                    if (!alreadyProtected && beSl > 0.0) {
                        val stopRes = remoteSource.setTradingStop(
                            symbol = remote.symbol,
                            stopLossPrice = beSl,
                            direction = remote.direction
                        )
                        when (stopRes) {
                            is BybitApiResult.Success -> {
                                markTp1Hit = true
                                effectiveRemote = remote.copy(stopLossPrice = beSl)
                                breakevenNotices.add(
                                    AutoBreakevenNotice(
                                        symbol = remote.symbol,
                                        direction = remote.direction,
                                        breakevenStopLoss = beSl
                                    )
                                )
                            }
                            is BybitApiResult.ApiError -> {
                                // If price already retraced past breakeven (or position is zero / stop unchanged),
                                // mark tp1Hit=true so sync never spams /v5/position/trading-stop every 7 seconds.
                                if (BybitPrivateApiClient.isPriceAlreadyPastStopError(stopRes.retCode, stopRes.message) ||
                                    BybitPrivateApiClient.isPositionZeroError(stopRes.retCode, stopRes.message)
                                ) {
                                    markTp1Hit = true
                                    breakevenNotices.add(
                                        AutoBreakevenNotice(
                                            symbol = remote.symbol,
                                            direction = remote.direction,
                                            breakevenStopLoss = beSl,
                                            skippedReason = "kaina jau prakirto Breakeven — esamas SL paliktas"
                                        )
                                    )
                                }
                            }
                            else -> Unit
                        }
                    } else {
                        // Already protected at or beyond breakeven — set flag to prevent any future calls
                        markTp1Hit = true
                    }
                }
            }

            val merged = mapRemoteToEntity(
                remote = effectiveRemote,
                existing = existing,
                pendingPlan = pendingPlan,
                equityUsdtHint = equityUsdtHint,
                nowMs = nowMs,
                tradingMode = tradingMode,
                tp1HitOverride = markTp1Hit,
                autoMultiTpActiveOverride = autoMultiTpActiveOverride
            )
            localStore.upsertPosition(merged)
        }

        // 3. Prune stale local pending Limit plans that are neither open orders nor open positions on Bybit
        if (openOrdersFetchedCleanly && pendingPlanStore != null) {
            val livePendingIds = pendingEntryOrders.map { it.orderId }.toSet()
            for (plan in savedPendingPlans) {
                val key = positionKey(plan.symbol, plan.direction)
                val stillOpenOrder = plan.orderId in livePendingIds
                val alreadyOpenedPosition = remoteByKey.containsKey(key)
                val pastGraceWindow = nowMs - plan.createdAtMs > PENDING_PLAN_PRUNE_GRACE_MS
                if (!stillOpenOrder && !alreadyOpenedPosition && pastGraceWindow) {
                    pendingPlanStore.removePlanByOrderId(plan.orderId)
                }
            }
        }

        return PositionSyncReport(
            syncedOpenCount = liveRemotePositions.size,
            closedOnExchange = closedNotices,
            breakevenMoved = breakevenNotices,
            deferredTpPlaced = deferredTpNotices,
            pendingLimitOrders = pendingEntryOrders
        )
    }

    /**
     * Handles Bybit error 110017 ("current position is zero"):
     * triggers full `/v5/position/list` + `/v5/position/closed-pnl` sync and guarantees
     * that [targetPosition] is cleared from active Positions and archived in History.
     */
    suspend fun handlePositionZero110017(
        targetPosition: PositionEntity,
        equityUsdtHint: Double = 0.0,
        nowMs: Long = System.currentTimeMillis(),
        tradingMode: TradingMode = TradingMode.fromStored(targetPosition.tradingMode)
    ): PositionSyncReport {
        val syncReport = syncWithExchange(
            equityUsdtHint = equityUsdtHint,
            nowMs = nowMs,
            tradingMode = tradingMode
        )
        val stillLocalOpen = localStore.getAllPositionsOnce().firstOrNull {
            it.id == targetPosition.id && it.isOpen
        }
        return if (stillLocalOpen != null) {
            val notice = archiveClosedPositionFromExchange(stillLocalOpen, nowMs)
            syncReport.copy(
                closedOnExchange = syncReport.closedOnExchange + notice,
                errorMessage = null
            )
        } else {
            syncReport
        }
    }

    private suspend fun archiveClosedPositionFromExchange(
        localPos: PositionEntity,
        nowMs: Long
    ): ExchangeClosedNotice {
        // Cancel any hanging reduceOnly TP Limit orders left on Bybit after SL/manual exchange close
        runCatching { remoteSource.cancelAllOrders(localPos.symbol) }

        val closedPnlList = when (val res = remoteSource.getClosedPnl(localPos.symbol, limit = 5)) {
            is BybitApiResult.Success -> res.data
            else -> emptyList()
        }

        val matchedRecord = pickBestClosedPnlRecord(localPos, closedPnlList)
        val savedJournal = localStore.getJournalOnce(localPos.id)

        val exitPrice = matchedRecord?.avgExitPrice?.takeIf { it > 0.0 }
            ?: localPos.exitPrice?.takeIf { it > 0.0 }
            ?: localPos.entryPrice
        val realizedPnl = matchedRecord?.closedPnl ?: 0.0
        val closedAtMs = matchedRecord?.updatedTimeMs?.takeIf { it > 0L } ?: nowMs
        val entryForCalc = matchedRecord?.avgEntryPrice?.takeIf { it > 0.0 } ?: localPos.entryPrice
        val qtyForCalc = matchedRecord?.qty?.takeIf { it > 0.0 } ?: localPos.sizeBase

        val grossPnl = if (localPos.direction.equals("LONG", ignoreCase = true)) {
            (exitPrice - entryForCalc) * qtyForCalc
        } else {
            (entryForCalc - exitPrice) * qtyForCalc
        }
        val impliedFee = if (matchedRecord != null) {
            (grossPnl - realizedPnl).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val realizedPct = if (localPos.marginUsdt > 0.0) {
            (realizedPnl / localPos.marginUsdt) * 100.0
        } else {
            0.0
        }
        val closeReason = inferCloseReason(localPos, exitPrice, realizedPnl)

        val tagsCsv = savedJournal?.selectedTagsCsv?.takeIf { it.isNotBlank() } ?: localPos.journalTagsCsv
        val note = savedJournal?.note?.takeIf { it.isNotBlank() } ?: localPos.journalNote

        val archived = localPos.copy(
            isOpen = false,
            closedAtMs = closedAtMs,
            exitPrice = exitPrice,
            realizedPnlUsdt = realizedPnl,
            realizedPnlPercent = realizedPct,
            feeUsdt = impliedFee,
            closeReason = closeReason,
            journalTagsCsv = tagsCsv,
            journalNote = note
        )
        localStore.updatePosition(archived)

        return ExchangeClosedNotice(
            symbol = localPos.symbol,
            direction = localPos.direction,
            exitPrice = exitPrice,
            realizedPnlUsdt = realizedPnl,
            closeReason = closeReason
        )
    }

    private fun pickBestClosedPnlRecord(
        localPos: PositionEntity,
        records: List<BybitClosedPnlRecord>
    ): BybitClosedPnlRecord? {
        if (records.isEmpty()) return null
        val sorted = records.sortedByDescending { it.updatedTimeMs }
        // Closing side on Bybit: closing a LONG is a "Sell", closing a SHORT is a "Buy"
        val expectedClosingSide = if (localPos.direction.equals("LONG", ignoreCase = true)) "Sell" else "Buy"
        val recentThreshold = localPos.openedAtMs - 120_000L

        return sorted.firstOrNull {
            it.symbol.equals(localPos.symbol, ignoreCase = true) &&
                it.side.equals(expectedClosingSide, ignoreCase = true) &&
                (it.updatedTimeMs == 0L || it.updatedTimeMs >= recentThreshold)
        } ?: sorted.firstOrNull {
            it.symbol.equals(localPos.symbol, ignoreCase = true) &&
                (it.updatedTimeMs == 0L || it.updatedTimeMs >= recentThreshold)
        } ?: sorted.firstOrNull {
            it.symbol.equals(localPos.symbol, ignoreCase = true)
        } ?: sorted.first()
    }

    private fun inferCloseReason(
        pos: PositionEntity,
        exitPrice: Double,
        realizedPnl: Double
    ): String {
        if (exitPrice <= 0.0) return "SL/TP"

        val sl = pos.stopLossPrice
        if (sl > 0.0) {
            val slTol = abs(sl) * 0.004
            if (abs(exitPrice - sl) <= slTol) {
                return if (abs(sl - pos.entryPrice) <= abs(pos.entryPrice) * 0.0015) "BREAKEVEN" else "SL"
            }
        }
        val tp3 = pos.tp3Price
        if (tp3 > 0.0 && abs(exitPrice - tp3) <= abs(tp3) * 0.004) return "TP3"
        val tp2 = pos.tp2Price
        if (tp2 > 0.0 && abs(exitPrice - tp2) <= abs(tp2) * 0.004) return "TP2"
        val tp1 = pos.tp1Price
        if (tp1 > 0.0 && abs(exitPrice - tp1) <= abs(tp1) * 0.004) return "TP1"

        return when {
            realizedPnl < 0.0 && sl > 0.0 -> "SL/TP"
            realizedPnl > 0.0 && (tp1 > 0.0 || tp2 > 0.0 || tp3 > 0.0) -> "SL/TP"
            else -> "SL/TP"
        }
    }

    private fun mapRemoteToEntity(
        remote: BybitOpenPosition,
        existing: PositionEntity?,
        pendingPlan: PendingLimitOrderPlan?,
        equityUsdtHint: Double,
        nowMs: Long,
        tradingMode: TradingMode,
        tp1HitOverride: Boolean = existing?.tp1Hit ?: false,
        autoMultiTpActiveOverride: Boolean? = null
    ): PositionEntity {
        val isLong = remote.direction.equals("LONG", ignoreCase = true)
        val sl = when {
            remote.stopLossPrice > 0.0 -> remote.stopLossPrice
            existing?.stopLossPrice?.let { it > 0.0 } == true -> existing.stopLossPrice
            pendingPlan?.stopLossPrice?.let { it > 0.0 } == true -> pendingPlan.stopLossPrice
            else -> 0.0
        }
        val tp2 = when {
            remote.takeProfitPrice > 0.0 -> remote.takeProfitPrice
            existing?.tp2Price?.let { it > 0.0 } == true -> existing.tp2Price
            pendingPlan?.tp2Price?.let { it > 0.0 } == true -> pendingPlan.tp2Price
            else -> 0.0
        }
        val riskDist = if (sl > 0.0) abs(remote.entryPrice - sl) else remote.entryPrice * 0.02
        val tp1 = existing?.tp1Price?.takeIf { it > 0.0 }
            ?: pendingPlan?.tp1Price?.takeIf { it > 0.0 }
            ?: if (isLong) remote.entryPrice + riskDist * 1.5 else (remote.entryPrice - riskDist * 1.5).coerceAtLeast(0.0)
        val tp3 = existing?.tp3Price?.takeIf { it > 0.0 }
            ?: pendingPlan?.tp3Price?.takeIf { it > 0.0 }
            ?: if (isLong) remote.entryPrice + riskDist * 4.0 else (remote.entryPrice - riskDist * 4.0).coerceAtLeast(0.0)
        val rr = if (riskDist > 0.0 && tp2 > 0.0) {
            abs(tp2 - remote.entryPrice) / riskDist
        } else {
            existing?.riskRewardRatio ?: pendingPlan?.riskRewardRatio ?: 2.5
        }
        val riskUsdt = riskDist * remote.sizeBase
        val equity = equityUsdtHint.takeIf { it > 0.0 } ?: 10_000.0
        val riskPct = (riskUsdt / equity) * 100.0
            val preservedInitialSize = maxOf(
                existing?.initialSizeBase?.takeIf { it > 0.0 } ?: 0.0,
                existing?.sizeBase?.takeIf { it > 0.0 } ?: 0.0,
                remote.sizeBase
            )

        return PositionEntity(
            id = existing?.takeIf {
                it.symbol.equals(remote.symbol, ignoreCase = true) &&
                    it.isOpen &&
                    it.tradingMode.equals(tradingMode.storageValue, ignoreCase = true)
            }?.id ?: "bybit_${tradingMode.storageValue}_${remote.symbol}_${remote.direction}",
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
            tp1Hit = tp1HitOverride,
            trailingActive = existing?.trailingActive ?: false,
            isOpen = true,
            openedAtMs = existing?.openedAtMs ?: nowMs,
            journalTagsCsv = existing?.journalTagsCsv ?: "",
            journalNote = existing?.journalNote ?: "",
            tradingMode = tradingMode.storageValue,
            autoMultiTpActive = autoMultiTpActiveOverride ?: existing?.autoMultiTpActive ?: false,
            initialSizeBase = preservedInitialSize
        )
    }

    private fun positionKey(symbol: String, direction: String): String {
        return "${symbol.trim().uppercase(Locale.US)}_${direction.trim().uppercase(Locale.US)}"
    }

    companion object {
        const val BREAKEVEN_FEE_BUFFER_RATIO = 0.001 // ±0.1% fee buffer
        const val TP1_REDUCTION_MIN_RATIO = 0.42
        const val TP1_REDUCTION_MAX_RATIO = 0.58
        private const val PENDING_PLAN_PRUNE_GRACE_MS = 15_000L

        fun isTp1ReductionDetected(initialSizeBase: Double, currentSizeBase: Double): Boolean {
            if (initialSizeBase <= 0.0 || currentSizeBase <= 0.0 || currentSizeBase >= initialSizeBase) return false
            val reduction = (initialSizeBase - currentSizeBase) / initialSizeBase
            return reduction in TP1_REDUCTION_MIN_RATIO..TP1_REDUCTION_MAX_RATIO
        }

        fun calculateBreakevenSlWithFeeBuffer(
            entryPrice: Double,
            direction: String,
            symbol: String = ""
        ): Double {
            if (entryPrice <= 0.0) return 0.0
            val isLong = direction.equals("LONG", ignoreCase = true)
            val raw = if (isLong) {
                entryPrice * (1.0 + BREAKEVEN_FEE_BUFFER_RATIO)
            } else {
                entryPrice * (1.0 - BREAKEVEN_FEE_BUFFER_RATIO)
            }
            val rounding = if (isLong) RoundingMode.CEILING else RoundingMode.FLOOR
            return BybitPrivateApiClient.quantizePriceToTick(raw, symbol = symbol, roundingMode = rounding)
        }
    }
}
