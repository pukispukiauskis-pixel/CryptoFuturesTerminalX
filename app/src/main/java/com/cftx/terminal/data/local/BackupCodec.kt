package com.cftx.terminal.data.local

import com.cftx.terminal.domain.engine.EntryOrderType
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TerminalBackupPayload(
    val riskSettings: RiskSettings,
    val positions: List<PositionEntity>,
    val journals: List<TradeJournalEntity>
)

/**
 * Pure CSV & JSON serialization for Trade History and Settings backups.
 * Strictly excludes Bybit API keys or any SecureVault secrets.
 */
object BackupCodec {

    private const val BACKUP_SCHEMA_VERSION = 1

    fun encodeHistoryCsv(closedPositions: List<PositionEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "id,symbol,direction,leverage,margin_mode,entry_price,exit_price,size_base,margin_usdt,realized_pnl_usdt,realized_pnl_percent,fee_usdt,close_reason,opened_utc,closed_utc,journal_tags,journal_note"
        )
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        closedPositions.forEach { p ->
            val openedStr = df.format(Date(p.openedAtMs))
            val closedStr = p.closedAtMs?.let { df.format(Date(it)) } ?: ""
            val tagsReadable = p.journalTagsCsv.replace("|", "; ")
            sb.appendLine(
                listOf(
                    csvCell(p.id),
                    csvCell(p.symbol),
                    csvCell(p.direction),
                    p.leverage.toString(),
                    csvCell(p.marginMode),
                    String.format(Locale.US, "%.4f", p.entryPrice),
                    p.exitPrice?.let { String.format(Locale.US, "%.4f", it) } ?: "",
                    String.format(Locale.US, "%.6f", p.sizeBase),
                    String.format(Locale.US, "%.2f", p.marginUsdt),
                    p.realizedPnlUsdt?.let { String.format(Locale.US, "%.2f", it) } ?: "0.00",
                    p.realizedPnlPercent?.let { String.format(Locale.US, "%.2f", it) } ?: "0.00",
                    String.format(Locale.US, "%.4f", p.feeUsdt),
                    csvCell(p.closeReason ?: "MANUAL"),
                    csvCell(openedStr),
                    csvCell(closedStr),
                    csvCell(tagsReadable),
                    csvCell(p.journalNote)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun encodeJsonBackup(
        positions: List<PositionEntity>,
        journals: List<TradeJournalEntity>,
        riskSettings: RiskSettings,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("app", "Crypto Futures Terminal X")
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAtMs", exportedAtMs)
            put(
                "riskSettings",
                JSONObject().apply {
                    put("defaultRiskPercent", riskSettings.defaultRiskPercent)
                    put("defaultLeverage", riskSettings.defaultLeverage)
                    put("maxLeverage", riskSettings.maxLeverage)
                    put("marginMode", "Isolated")
                    put("blockUnsafeLiquidation", riskSettings.blockUnsafeLiquidation)
                    put("strategyMode", riskSettings.strategyMode.name)
                    put("autoMultiTpEnabled", riskSettings.autoMultiTpEnabled)
                    put("autoBreakevenAfterTp1Enabled", riskSettings.autoBreakevenAfterTp1Enabled)
                    put("btcTrendAlignmentEnabled", riskSettings.btcTrendAlignmentEnabled)
                    put("entryOrderType", riskSettings.entryOrderType.name)
                }
            )
            put(
                "positions",
                JSONArray().apply {
                    positions.forEach { p ->
                        put(
                            JSONObject().apply {
                                put("id", p.id)
                                put("symbol", p.symbol)
                                put("baseAsset", p.baseAsset)
                                put("direction", p.direction)
                                put("leverage", p.leverage)
                                put("marginMode", p.marginMode)
                                put("entryPrice", p.entryPrice)
                                put("sizeBase", p.sizeBase)
                                put("marginUsdt", p.marginUsdt)
                                put("stopLossPrice", p.stopLossPrice)
                                put("tp1Price", p.tp1Price)
                                put("tp2Price", p.tp2Price)
                                put("tp3Price", p.tp3Price)
                                put("liquidationPrice", p.liquidationPrice)
                                put("riskPercent", p.riskPercent)
                                put("riskAmountUsdt", p.riskAmountUsdt)
                                put("riskRewardRatio", p.riskRewardRatio)
                                put("tp1Hit", p.tp1Hit)
                                put("trailingActive", p.trailingActive)
                                put("isOpen", p.isOpen)
                                put("openedAtMs", p.openedAtMs)
                                p.closedAtMs?.let { put("closedAtMs", it) }
                                p.exitPrice?.let { put("exitPrice", it) }
                                p.realizedPnlUsdt?.let { put("realizedPnlUsdt", it) }
                                p.realizedPnlPercent?.let { put("realizedPnlPercent", it) }
                                put("feeUsdt", p.feeUsdt)
                                p.closeReason?.let { put("closeReason", it) }
                                put("journalTagsCsv", p.journalTagsCsv)
                                put("journalNote", p.journalNote)
                                put("tradingMode", p.tradingMode)
                                put("autoMultiTpActive", p.autoMultiTpActive)
                                put("initialSizeBase", p.initialSizeBase)
                            }
                        )
                    }
                }
            )
            put(
                "journals",
                JSONArray().apply {
                    journals.forEach { j ->
                        put(
                            JSONObject().apply {
                                put("positionKey", j.positionKey)
                                put("symbol", j.symbol)
                                put("selectedTagsCsv", j.selectedTagsCsv)
                                put("note", j.note)
                                put("updatedAtMs", j.updatedAtMs)
                            }
                        )
                    }
                }
            )
        }
        return root.toString(2)
    }

    fun decodeJsonBackup(jsonText: String): Result<TerminalBackupPayload> = runCatching {
        val root = JSONObject(jsonText)
        val version = root.optInt("schemaVersion", 0)
        if (version <= 0) {
            error("Invalid CFT X backup file (missing schemaVersion).")
        }

        val rsObj = root.optJSONObject("riskSettings")
        val riskSettings = if (rsObj != null) {
            val maxLev = rsObj.optInt("maxLeverage", 20).coerceIn(1, 50)
            RiskSettings(
                defaultRiskPercent = rsObj.optDouble("defaultRiskPercent", 1.0),
                defaultLeverage = rsObj.optInt("defaultLeverage", 10).coerceIn(1, maxLev),
                maxLeverage = maxLev,
                marginMode = "Isolated",
                blockUnsafeLiquidation = rsObj.optBoolean("blockUnsafeLiquidation", true),
                strategyMode = StrategyFilterMode.fromStored(rsObj.optString("strategyMode", "")),
                autoMultiTpEnabled = rsObj.optBoolean("autoMultiTpEnabled", true),
                autoBreakevenAfterTp1Enabled = rsObj.optBoolean("autoBreakevenAfterTp1Enabled", true),
                btcTrendAlignmentEnabled = rsObj.optBoolean("btcTrendAlignmentEnabled", true),
                entryOrderType = EntryOrderType.fromStored(rsObj.optString("entryOrderType", ""))
            )
        } else {
            RiskSettings()
        }

        val positions = mutableListOf<PositionEntity>()
        val posArr = root.optJSONArray("positions")
        if (posArr != null) {
            for (i in 0 until posArr.length()) {
                val o = posArr.optJSONObject(i) ?: continue
                positions.add(
                    PositionEntity(
                        id = o.getString("id"),
                        symbol = o.getString("symbol"),
                        baseAsset = o.optString("baseAsset", o.getString("symbol").removeSuffix("USDT")),
                        direction = o.getString("direction"),
                        leverage = o.optInt("leverage", 10),
                        marginMode = o.optString("marginMode", "Isolated"),
                        entryPrice = o.optDouble("entryPrice", 0.0),
                        sizeBase = o.optDouble("sizeBase", 0.0),
                        marginUsdt = o.optDouble("marginUsdt", 0.0),
                        stopLossPrice = o.optDouble("stopLossPrice", 0.0),
                        tp1Price = o.optDouble("tp1Price", 0.0),
                        tp2Price = o.optDouble("tp2Price", 0.0),
                        tp3Price = o.optDouble("tp3Price", 0.0),
                        liquidationPrice = o.optDouble("liquidationPrice", 0.0),
                        riskPercent = o.optDouble("riskPercent", 1.0),
                        riskAmountUsdt = o.optDouble("riskAmountUsdt", 0.0),
                        riskRewardRatio = o.optDouble("riskRewardRatio", 0.0),
                        tp1Hit = o.optBoolean("tp1Hit", false),
                        trailingActive = o.optBoolean("trailingActive", false),
                        isOpen = o.optBoolean("isOpen", false),
                        openedAtMs = o.optLong("openedAtMs", 0L),
                        closedAtMs = if (o.has("closedAtMs") && !o.isNull("closedAtMs")) o.getLong("closedAtMs") else null,
                        exitPrice = if (o.has("exitPrice") && !o.isNull("exitPrice")) o.getDouble("exitPrice") else null,
                        realizedPnlUsdt = if (o.has("realizedPnlUsdt") && !o.isNull("realizedPnlUsdt")) o.getDouble("realizedPnlUsdt") else null,
                        realizedPnlPercent = if (o.has("realizedPnlPercent") && !o.isNull("realizedPnlPercent")) o.getDouble("realizedPnlPercent") else null,
                        feeUsdt = o.optDouble("feeUsdt", 0.0),
                        closeReason = if (o.has("closeReason") && !o.isNull("closeReason")) o.getString("closeReason") else null,
                        journalTagsCsv = o.optString("journalTagsCsv", ""),
                        journalNote = o.optString("journalNote", ""),
                        tradingMode = TradingMode.fromStored(o.optString("tradingMode", "LIVE")).storageValue,
                        autoMultiTpActive = o.optBoolean("autoMultiTpActive", false),
                        initialSizeBase = o.optDouble("initialSizeBase", 0.0)
                    )
                )
            }
        }

        val journals = mutableListOf<TradeJournalEntity>()
        val jArr = root.optJSONArray("journals")
        if (jArr != null) {
            for (i in 0 until jArr.length()) {
                val o = jArr.optJSONObject(i) ?: continue
                journals.add(
                    TradeJournalEntity(
                        positionKey = o.getString("positionKey"),
                        symbol = o.optString("symbol", "BTCUSDT"),
                        selectedTagsCsv = o.optString("selectedTagsCsv", ""),
                        note = o.optString("note", ""),
                        updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                    )
                )
            }
        }

        TerminalBackupPayload(
            riskSettings = riskSettings,
            positions = positions,
            journals = journals
        )
    }

    private fun csvCell(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
