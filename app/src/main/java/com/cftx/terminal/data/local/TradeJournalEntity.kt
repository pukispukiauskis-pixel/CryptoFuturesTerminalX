package com.cftx.terminal.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trade_journal")
data class TradeJournalEntity(
    @PrimaryKey
    val positionKey: String,
    val symbol: String,
    val selectedTagsCsv: String,
    val note: String,
    val updatedAtMs: Long
) {
    fun tagSet(): Set<String> {
        if (selectedTagsCsv.isBlank()) return emptySet()
        return selectedTagsCsv.split("|").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    companion object {
        fun encodeTags(tags: Set<String>): String = tags.sorted().joinToString("|")
    }
}

@Entity(tableName = "positions")
data class PositionEntity(
    @PrimaryKey
    val id: String,
    val symbol: String,
    val baseAsset: String,
    val direction: String,
    val leverage: Int,
    val marginMode: String = "Isolated",
    val entryPrice: Double,
    val sizeBase: Double,
    val marginUsdt: Double,
    val stopLossPrice: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val tp3Price: Double,
    val liquidationPrice: Double,
    val riskPercent: Double,
    val riskAmountUsdt: Double,
    val riskRewardRatio: Double,
    val tp1Hit: Boolean = false,
    val trailingActive: Boolean = false,
    val isOpen: Boolean = true,
    val openedAtMs: Long,
    val closedAtMs: Long? = null,
    val exitPrice: Double? = null,
    val realizedPnlUsdt: Double? = null,
    val realizedPnlPercent: Double? = null,
    val feeUsdt: Double = 0.0,
    val closeReason: String? = null,
    val journalTagsCsv: String = "",
    val journalNote: String = "",
    val tradingMode: String = "LIVE",
    val autoMultiTpActive: Boolean = false,
    val initialSizeBase: Double = 0.0
)
