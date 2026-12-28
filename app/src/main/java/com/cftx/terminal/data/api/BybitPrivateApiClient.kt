package com.cftx.terminal.data.api

import com.cftx.terminal.BuildConfig
import com.cftx.terminal.data.local.RiskSettings
import com.cftx.terminal.data.local.SecureVault
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.domain.engine.IsolatedFuturesInput
import com.cftx.terminal.domain.engine.MultiTpPlanner
import com.cftx.terminal.domain.engine.RiskCalculations
import com.cftx.terminal.domain.engine.TradeDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class BybitCredentials(
    val apiKey: String,
    val apiSecret: String
)

fun interface CredentialsProvider {
    fun getCredentials(): BybitCredentials?
}

class SecureVaultCredentialsProvider(
    private val secureVault: SecureVault,
    private val tradingModeProvider: () -> TradingMode = { TradingMode.LIVE }
) : CredentialsProvider {
    override fun getCredentials(): BybitCredentials? {
        val mode = tradingModeProvider()
        val key = secureVault.getApiKeyFor(mode)?.trim()
        val secret = secureVault.getApiSecretFor(mode)?.trim()
        if (key.isNullOrEmpty() || secret.isNullOrEmpty()) return null
        return BybitCredentials(apiKey = key, apiSecret = secret)
    }
}

data class ResolvedBybitEnvironment(
    val mode: TradingMode,
    val baseUrl: String,
    val credentials: BybitCredentials?
)

/**
 * Pure environment resolver selecting the exact endpoint URL and API key pair for LIVE vs DEMO.
 */
object BybitEnvironmentRouter {
    fun resolve(
        mode: TradingMode,
        liveCredentials: BybitCredentials?,
        demoCredentials: BybitCredentials?
    ): ResolvedBybitEnvironment {
        return ResolvedBybitEnvironment(
            mode = mode,
            baseUrl = mode.baseUrl,
            credentials = if (mode == TradingMode.DEMO) demoCredentials else liveCredentials
        )
    }
}

data class WalletBalanceSnapshot(
    val totalEquityUsdt: Double,
    val availableUsdt: Double,
    val marginUsdt: Double,
    val unrealizedPnlUsdt: Double
)

data class BybitOpenPosition(
    val symbol: String,
    val baseAsset: String,
    val direction: String,
    val sizeBase: Double,
    val entryPrice: Double,
    val leverage: Int,
    val marginMode: String,
    val marginUsdt: Double,
    val liquidationPrice: Double,
    val stopLossPrice: Double,
    val takeProfitPrice: Double,
    val unrealizedPnlUsdt: Double
)

data class BybitClosedPnlRecord(
    val orderId: String,
    val symbol: String,
    val side: String,
    val qty: Double,
    val avgEntryPrice: Double,
    val avgExitPrice: Double,
    val closedPnl: Double,
    val leverage: Int,
    val updatedTimeMs: Long,
    val createdTimeMs: Long
)

data class BybitOpenOrder(
    val orderId: String,
    val orderLinkId: String,
    val symbol: String,
    val side: String,
    val direction: String,
    val orderType: String,
    val price: Double,
    val qty: Double,
    val leavesQty: Double,
    val timeInForce: String,
    val reduceOnly: Boolean,
    val orderStatus: String,
    val positionIdx: Int,
    val stopLoss: Double,
    val takeProfit: Double,
    val createdTimeMs: Long
)

data class MultiTpPlacementResult(
    val placedCount: Int,
    val plannedCount: Int,
    val warning: String? = null
)

data class OpenPositionExecutionResult(
    val orderId: String,
    val orderLinkId: String = "",
    val placedTpOrderCount: Int = 0,
    val plannedTpOrderCount: Int = 0,
    val autoMultiTpActive: Boolean = false,
    val executedQtyBase: Double = 0.0,
    val tpWarning: String? = null,
    val isPendingLimitEntry: Boolean = false,
    val limitEntryPrice: Double = 0.0,
    val resolvedPositionIdx: Int = 0
)

sealed interface BybitApiResult<out T> {
    data class Success<T>(val data: T) : BybitApiResult<T>
    data class MissingApiKeys(
        val message: String = "Connect Bybit API keys in Settings"
    ) : BybitApiResult<Nothing>
    data class SafetyBlocked(val reason: String) : BybitApiResult<Nothing>
    data class ApiError(
        val retCode: Int? = null,
        val message: String,
        val endpoint: String? = null
    ) : BybitApiResult<Nothing>
}

/**
 * Pure Bybit V5 HMAC-SHA256 signing utility.
 * GET:  timestamp + apiKey + recvWindow + queryString
 * POST: timestamp + apiKey + recvWindow + jsonBody
 */
object BybitV5Signer {

    const val DEFAULT_RECV_WINDOW = "5000"

    fun signGet(
        timestampMs: String,
        apiKey: String,
        apiSecret: String,
        queryString: String,
        recvWindow: String = DEFAULT_RECV_WINDOW
    ): String {
        val preSign = "$timestampMs$apiKey$recvWindow$queryString"
        return hmacSha256Hex(apiSecret, preSign)
    }

    fun signPost(
        timestampMs: String,
        apiKey: String,
        apiSecret: String,
        jsonBody: String,
        recvWindow: String = DEFAULT_RECV_WINDOW
    ): String {
        val preSign = "$timestampMs$apiKey$recvWindow$jsonBody"
        return hmacSha256Hex(apiSecret, preSign)
    }

    private fun hmacSha256Hex(secret: String, payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

/**
 * Authenticated Bybit V5 Mainnet Linear Perpetual client (https://api.bybit.com).
 * Credentials are read strictly from SecureVault (never logged).
 */
class BybitPrivateApiClient(
    private val credentialsProvider: CredentialsProvider,
    private val riskSettingsProvider: () -> RiskSettings,
    private val baseUrl: String = BuildConfig.BYBIT_MAINNET_BASE_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val tradingModeProvider: () -> TradingMode = { TradingMode.LIVE },
    private val baseUrlProvider: (() -> String)? = null
) {
    private data class RequestContext(
        val mode: TradingMode,
        val baseUrl: String,
        val creds: BybitCredentials
    )

    @Volatile
    private var serverTimeOffsetMs: Long = 0L

    fun currentTradingMode(): TradingMode = tradingModeProvider()

    fun resolveBaseUrl(): String = baseUrlProvider?.invoke() ?: baseUrl

    /**
     * Atomically captures (mode, baseUrl, credentials) at the start of an API operation so
     * a mid-flight DEMO <-> LIVE switch can never send DEMO keys to api.bybit.com or vice versa.
     */
    private fun captureRequestContext(): RequestContext? {
        val mode = tradingModeProvider()
        val url = baseUrlProvider?.invoke() ?: baseUrl
        val creds = credentialsProvider.getCredentials() ?: return null
        return RequestContext(mode = mode, baseUrl = url, creds = creds)
    }

    fun missingKeysResult(): BybitApiResult.MissingApiKeys {
        val label = if (currentTradingMode() == TradingMode.DEMO) {
            "Connect Bybit Demo API keys in Settings"
        } else {
            "Connect Bybit API keys in Settings"
        }
        return BybitApiResult.MissingApiKeys(label)
    }

    fun hasCredentials(): Boolean = credentialsProvider.getCredentials() != null

    /**
     * GET /v5/account/wallet-balance?accountType=UNIFIED
     */
    suspend fun getWalletBalance(): BybitApiResult<WalletBalanceSnapshot> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val query = "accountType=UNIFIED"
        val response = executeSignedGet("/v5/account/wallet-balance", query, ctx)
        when (response) {
            is BybitApiResult.Success -> parseWalletBalance(response.data)
            is BybitApiResult.ApiError -> response
            is BybitApiResult.MissingApiKeys -> response
            is BybitApiResult.SafetyBlocked -> response
        }
    }

    /**
     * GET /v5/position/list?category=linear&settleCoin=USDT
     */
    suspend fun getOpenPositions(): BybitApiResult<List<BybitOpenPosition>> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val query = "category=linear&settleCoin=USDT"
        val response = executeSignedGet("/v5/position/list", query, ctx)
        when (response) {
            is BybitApiResult.Success -> parseOpenPositions(response.data)
            is BybitApiResult.ApiError -> response
            is BybitApiResult.MissingApiKeys -> response
            is BybitApiResult.SafetyBlocked -> response
        }
    }

    /**
     * GET /v5/position/closed-pnl?category=linear&symbol=<SYMBOL>&limit=5
     */
    suspend fun getClosedPnl(
        symbol: String,
        limit: Int = 5
    ): BybitApiResult<List<BybitClosedPnlRecord>> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val cleanSymbol = symbol.trim().uppercase(Locale.US)
        val clampedLimit = limit.coerceIn(1, 50)
        val query = "category=linear&symbol=$cleanSymbol&limit=$clampedLimit"
        val response = executeSignedGet("/v5/position/closed-pnl", query, ctx)
        when (response) {
            is BybitApiResult.Success -> parseClosedPnl(response.data)
            is BybitApiResult.ApiError -> response
            is BybitApiResult.MissingApiKeys -> response
            is BybitApiResult.SafetyBlocked -> response
        }
    }

    /**
     * GET /v5/order/realtime?category=linear&settleCoin=USDT (or symbol=<SYMBOL>)
     * Fetches active Limit/Conditional orders on Bybit (both Pending Limit entries and reduceOnly TP orders).
     */
    suspend fun getOpenOrders(
        symbol: String? = null
    ): BybitApiResult<List<BybitOpenOrder>> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val query = if (!symbol.isNullOrBlank()) {
            val cleanSymbol = symbol.trim().uppercase(Locale.US)
            "category=linear&symbol=$cleanSymbol&openOnly=0&limit=50"
        } else {
            "category=linear&settleCoin=USDT&openOnly=0&limit=50"
        }
        val response = executeSignedGet("/v5/order/realtime", query, ctx)
        when (response) {
            is BybitApiResult.Success -> parseOpenOrders(response.data)
            is BybitApiResult.ApiError -> response
            is BybitApiResult.MissingApiKeys -> response
            is BybitApiResult.SafetyBlocked -> response
        }
    }

    /**
     * POST /v5/order/cancel
     * Cancels a specific active order (e.g. an unfilled Pending Limit Maker entry order).
     */
    suspend fun cancelOrder(
        symbol: String,
        orderId: String
    ): BybitApiResult<Unit> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val cleanSymbol = symbol.trim().uppercase(Locale.US)
        val cleanOrderId = orderId.trim()
        if (cleanSymbol.isEmpty() || cleanOrderId.isEmpty()) {
            return@withContext BybitApiResult.ApiError(message = "Invalid symbol or orderId for cancellation.")
        }

        val body = JSONObject().apply {
            put("category", "linear")
            put("symbol", cleanSymbol)
            put("orderId", cleanOrderId)
        }.toString()

        when (
            val res = executeSignedPost(
                path = "/v5/order/cancel",
                jsonBody = body,
                ctx = ctx,
                acceptedRetCodes = setOf(0, RET_CODE_ORDER_NOT_EXISTS)
            )
        ) {
            is BybitApiResult.Success -> BybitApiResult.Success(Unit)
            is BybitApiResult.ApiError -> res
            is BybitApiResult.MissingApiKeys -> res
            is BybitApiResult.SafetyBlocked -> res
        }
    }

    /**
     * Places deferred 3-part reduceOnly Limit TP orders (50% / 30% / 20% or automatic fallback)
     * for an already-open position (e.g. after a Limit Maker entry fills on Bybit).
     */
    suspend fun placeMultiTpOrders(
        symbol: String,
        direction: TradeDirection,
        totalQtyBase: Double,
        tp1Price: Double,
        tp2Price: Double,
        tp3Price: Double,
        qtyStepOverride: Double? = null,
        minOrderQtyOverride: Double? = null
    ): MultiTpPlacementResult = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext MultiTpPlacementResult(0, 0, missingKeysResult().message)

        val plan = MultiTpPlanner.buildPlan(
            symbol = symbol,
            totalQtyBase = totalQtyBase,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            tp3Price = tp3Price,
            qtyStep = qtyStepOverride ?: MultiTpPlanner.qtyStepForSymbol(symbol),
            minOrderQty = minOrderQtyOverride ?: RiskCalculations.minOrderQtyForSymbol(symbol)
        )
        if (plan.legs.isEmpty()) {
            return@withContext MultiTpPlacementResult(0, 0, null)
        }
        placeMultiTpLegsWithContext(
            symbol = symbol,
            direction = direction,
            plan = plan,
            ctx = ctx,
            preferredPositionIdx = null
        )
    }

    /**
     * Prepares Isolated margin mode and selected leverage prior to opening an order.
     */
    suspend fun enforceIsolatedAndLeverage(
        symbol: String,
        leverage: Int
    ): BybitApiResult<Unit> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()
        enforceIsolatedAndLeverageWithContext(symbol, leverage, ctx)
    }

    private fun enforceIsolatedAndLeverageWithContext(
        symbol: String,
        leverage: Int,
        ctx: RequestContext
    ): BybitApiResult<Unit> {
        val levStr = leverage.coerceIn(1, 50).toString()

        // Step 1: Set UTA account margin mode to ISOLATED_MARGIN
        val utaMarginBody = JSONObject().apply {
            put("setMarginMode", "ISOLATED_MARGIN")
        }.toString()

        val marginRes = executeSignedPost(
            path = "/v5/account/set-margin-mode",
            jsonBody = utaMarginBody,
            ctx = ctx,
            acceptedRetCodes = setOf(0, RET_CODE_MARGIN_MODE_NOT_MODIFIED)
        )
        if (marginRes is BybitApiResult.ApiError) {
            if (isFatalAuthOrRateError(marginRes.retCode)) {
                return marginRes
            }
            logPreOrderWarning("/v5/account/set-margin-mode", marginRes.retCode, marginRes.message)
        } else if (marginRes is BybitApiResult.MissingApiKeys || marginRes is BybitApiResult.SafetyBlocked) {
            return marginRes
        }

        // Step 2: Set symbol leverage (safely skips 110043 "not modified" and 100028 on UTA)
        val levBody = JSONObject().apply {
            put("category", "linear")
            put("symbol", symbol)
            put("buyLeverage", levStr)
            put("sellLeverage", levStr)
        }.toString()

        val levRes = executeSignedPost(
            path = "/v5/position/set-leverage",
            jsonBody = levBody,
            ctx = ctx,
            acceptedRetCodes = setOf(0, RET_CODE_LEVERAGE_NOT_MODIFIED)
        )
        return when (levRes) {
            is BybitApiResult.Success -> BybitApiResult.Success(Unit)
            is BybitApiResult.ApiError -> {
                if (levRes.retCode == RET_CODE_UNIFIED_FORBIDDEN ||
                    isNonFatalLeverageError(levRes.retCode, levRes.message)
                ) {
                    logPreOrderWarning("/v5/position/set-leverage", levRes.retCode, levRes.message)
                    BybitApiResult.Success(Unit)
                } else {
                    levRes
                }
            }
            is BybitApiResult.MissingApiKeys -> levRes
            is BybitApiResult.SafetyBlocked -> levRes
        }
    }

    /**
     * Opens a new Isolated linear perpetual position with mandatory Stop-Loss & Take-Profit.
     * Enforces RiskSettingsStore liquidation/SL guards BEFORE any network request.
     * Legacy helper returning the entry orderId; delegates to [openIsolatedPositionWithMultiTp].
     */
    suspend fun openIsolatedPosition(
        symbol: String,
        direction: TradeDirection,
        leverage: Int,
        qtyBase: Double,
        entryPrice: Double,
        stopLossPrice: Double?,
        takeProfitPrice: Double,
        equityUsdt: Double,
        availableBalanceUsdt: Double,
        riskPercent: Double
    ): BybitApiResult<String> {
        return when (
            val outcome = openIsolatedPositionWithMultiTp(
                symbol = symbol,
                direction = direction,
                leverage = leverage,
                qtyBase = qtyBase,
                entryPrice = entryPrice,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = takeProfitPrice,
                tp1Price = 0.0,
                tp2Price = takeProfitPrice,
                tp3Price = 0.0,
                autoMultiTp = false,
                entryOrderType = EntryOrderType.MARKET,
                equityUsdt = equityUsdt,
                availableBalanceUsdt = availableBalanceUsdt,
                riskPercent = riskPercent
            )
        ) {
            is BybitApiResult.Success -> BybitApiResult.Success(outcome.data.orderId)
            is BybitApiResult.ApiError -> outcome
            is BybitApiResult.MissingApiKeys -> outcome
            is BybitApiResult.SafetyBlocked -> outcome
        }
    }

    /**
     * Opens an Isolated linear perpetual position with optional Automatic 3-Part Take-Profit:
     * - When [entryOrderType] is [EntryOrderType.LIMIT_MAKER]:
     *   1) Sends `orderType = "Limit"`, `timeInForce = "PostOnly"` quantized safely by tickSize
     *      (FLOOR for LONG, CEILING for SHORT), with mandatory `stopLoss` and unique `orderLinkId`.
     *   2) Does NOT immediately place the 3 `reduceOnly` TP orders (deferred until position fills
     *      and is detected by `PositionSyncEngine`).
     * - When [entryOrderType] is [EntryOrderType.MARKET]:
     *   1) Sends Market `IOC` entry with mandatory `stopLoss` (and omits full `takeProfit` when Multi-TP is enabled).
     *   2) Immediately places up to 3 `reduceOnly = true` Limit TP orders (50% / 30% / 20%).
     */
    suspend fun openIsolatedPositionWithMultiTp(
        symbol: String,
        direction: TradeDirection,
        leverage: Int,
        qtyBase: Double,
        entryPrice: Double,
        stopLossPrice: Double?,
        takeProfitPrice: Double,
        tp1Price: Double,
        tp2Price: Double,
        tp3Price: Double,
        autoMultiTp: Boolean = riskSettingsProvider().autoMultiTpEnabled,
        entryOrderType: EntryOrderType = riskSettingsProvider().entryOrderType,
        equityUsdt: Double,
        availableBalanceUsdt: Double,
        riskPercent: Double,
        qtyStepOverride: Double? = null,
        minOrderQtyOverride: Double? = null
    ): BybitApiResult<OpenPositionExecutionResult> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val riskSettings = riskSettingsProvider()
        val safetyError = validateOrderSafety(
            direction = direction,
            leverage = leverage,
            qtyBase = qtyBase,
            entryPrice = entryPrice,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = takeProfitPrice,
            equityUsdt = equityUsdt,
            availableBalanceUsdt = availableBalanceUsdt,
            riskPercent = riskPercent,
            riskSettings = riskSettings,
            symbol = symbol,
            entryOrderType = entryOrderType
        )
        if (safetyError != null) {
            return@withContext BybitApiResult.SafetyBlocked(safetyError)
        }

        val slPrice = stopLossPrice!!
        val setupResult = enforceIsolatedAndLeverageWithContext(symbol, leverage, ctx)
        if (setupResult !is BybitApiResult.Success) {
            return@withContext when (setupResult) {
                is BybitApiResult.ApiError -> setupResult
                is BybitApiResult.MissingApiKeys -> setupResult
                is BybitApiResult.SafetyBlocked -> setupResult
                is BybitApiResult.Success -> BybitApiResult.ApiError(message = "Unexpected state")
            }
        }

        val effectiveTp2 = if (tp2Price > 0.0) tp2Price else takeProfitPrice
        val useMultiTp = autoMultiTp && tp1Price > 0.0 && effectiveTp2 > 0.0 && tp3Price > 0.0
        val multiTpPlan = if (useMultiTp) {
            MultiTpPlanner.buildPlan(
                symbol = symbol,
                totalQtyBase = qtyBase,
                tp1Price = tp1Price,
                tp2Price = effectiveTp2,
                tp3Price = tp3Price,
                qtyStep = qtyStepOverride ?: MultiTpPlanner.qtyStepForSymbol(symbol),
                minOrderQty = minOrderQtyOverride ?: RiskCalculations.minOrderQtyForSymbol(symbol)
            )
        } else {
            null
        }
        val entryQtyFormatted = multiTpPlan?.totalQtyFormatted?.takeIf { multiTpPlan.totalQtyBase > 0.0 }
            ?: formatOrderQty(symbol, qtyBase)
        val executedQtyBase = multiTpPlan?.totalQtyBase?.takeIf { it > 0.0 } ?: qtyBase

        val isMakerLimit = entryOrderType == EntryOrderType.LIMIT_MAKER
        val makerPrice = if (isMakerLimit) {
            quantizeMakerEntryPrice(entryPrice, direction, symbol)
        } else {
            entryPrice
        }
        val makerPriceFormatted = if (isMakerLimit) {
            formatOrderPrice(makerPrice, symbol, makerRoundingMode(direction))
        } else {
            ""
        }

        val side = if (direction == TradeDirection.LONG) "Buy" else "Sell"
        val hedgePositionIdx = hedgePositionIdxFor(direction.name)
        val entryLinkId = generateOrderLinkId(if (isMakerLimit) "lmk" else "ent")
        val (res, resolvedPositionIdx) = executePostWithPositionIdxTracking(
            path = "/v5/order/create",
            ctx = ctx,
            hedgePositionIdx = hedgePositionIdx
        ) { positionIdx ->
            JSONObject().apply {
                put("category", "linear")
                put("symbol", symbol)
                put("side", side)
                if (isMakerLimit) {
                    put("orderType", "Limit")
                    put("price", makerPriceFormatted)
                    put("timeInForce", "PostOnly")
                } else {
                    put("orderType", "Market")
                    put("timeInForce", "IOC")
                }
                put("qty", entryQtyFormatted)
                put("stopLoss", formatOrderPrice(slPrice, symbol))
                if (!useMultiTp) {
                    put("takeProfit", formatOrderPrice(takeProfitPrice, symbol))
                }
                put("tpslMode", "Full")
                put("positionIdx", positionIdx)
                put("orderLinkId", "${entryLinkId}_$positionIdx".take(36))
            }.toString()
        }

        when (res) {
            is BybitApiResult.Success -> {
                val orderId = res.data.optJSONObject("result")?.optString("orderId", "").orEmpty()
                    .ifBlank { "SUBMITTED" }
                val finalOrderLinkId = "${entryLinkId}_$resolvedPositionIdx".take(36)

                // For Limit (Maker) entries, NEVER place reduceOnly TP orders until the position fills on Bybit!
                if (isMakerLimit) {
                    return@withContext BybitApiResult.Success(
                        OpenPositionExecutionResult(
                            orderId = orderId,
                            orderLinkId = finalOrderLinkId,
                            placedTpOrderCount = 0,
                            plannedTpOrderCount = if (useMultiTp) multiTpPlan?.legs?.size ?: 0 else 0,
                            autoMultiTpActive = false,
                            executedQtyBase = executedQtyBase,
                            isPendingLimitEntry = true,
                            limitEntryPrice = makerPrice,
                            resolvedPositionIdx = resolvedPositionIdx
                        )
                    )
                }

                if (!useMultiTp || multiTpPlan == null || multiTpPlan.legs.isEmpty()) {
                    return@withContext BybitApiResult.Success(
                        OpenPositionExecutionResult(
                            orderId = orderId,
                            orderLinkId = finalOrderLinkId,
                            placedTpOrderCount = 0,
                            plannedTpOrderCount = 0,
                            autoMultiTpActive = false,
                            executedQtyBase = executedQtyBase,
                            resolvedPositionIdx = resolvedPositionIdx
                        )
                    )
                }

                // Market entry: immediately place separate reduceOnly Limit TP orders
                val tpOutcome = placeMultiTpLegsWithContext(
                    symbol = symbol,
                    direction = direction,
                    plan = multiTpPlan,
                    ctx = ctx,
                    preferredPositionIdx = resolvedPositionIdx
                )

                BybitApiResult.Success(
                    OpenPositionExecutionResult(
                        orderId = orderId,
                        orderLinkId = finalOrderLinkId,
                        placedTpOrderCount = tpOutcome.placedCount,
                        plannedTpOrderCount = tpOutcome.plannedCount,
                        autoMultiTpActive = tpOutcome.placedCount > 0,
                        executedQtyBase = executedQtyBase,
                        tpWarning = tpOutcome.warning,
                        resolvedPositionIdx = resolvedPositionIdx
                    )
                )
            }
            is BybitApiResult.ApiError -> {
                if (isMakerLimit && isPostOnlyRejectedError(res.retCode, res.message)) {
                    BybitApiResult.ApiError(
                        retCode = res.retCode,
                        endpoint = res.endpoint,
                        message = "PostOnly Limit atmestas: kaina jau pabėgo nuo įėjimo lygio. Atnaujinkite kainą arba pasirinkite Market."
                    )
                } else {
                    res
                }
            }
            is BybitApiResult.MissingApiKeys -> res
            is BybitApiResult.SafetyBlocked -> res
        }
    }

    private fun placeMultiTpLegsWithContext(
        symbol: String,
        direction: TradeDirection,
        plan: com.cftx.terminal.domain.engine.MultiTpPlan,
        ctx: RequestContext,
        preferredPositionIdx: Int?
    ): MultiTpPlacementResult {
        val closeSide = if (direction == TradeDirection.LONG) "Sell" else "Buy"
        val hedgePositionIdx = hedgePositionIdxFor(direction.name)
        var resolvedIdx = preferredPositionIdx
        var placedCount = 0
        val failedLabels = mutableListOf<String>()

        for ((index, leg) in plan.legs.withIndex()) {
            val legLinkBase = generateOrderLinkId("tp${index + 1}")
            val tpRes = if (resolvedIdx != null) {
                val tpBody = JSONObject().apply {
                    put("category", "linear")
                    put("symbol", symbol)
                    put("side", closeSide)
                    put("orderType", "Limit")
                    put("qty", leg.qtyFormatted)
                    put("price", formatOrderPrice(leg.price, symbol))
                    put("timeInForce", "GTC")
                    put("reduceOnly", true)
                    put("positionIdx", resolvedIdx)
                    put("orderLinkId", legLinkBase)
                }.toString()
                executeSignedPost(path = "/v5/order/create", jsonBody = tpBody, ctx = ctx)
            } else {
                val (trackedRes, usedIdx) = executePostWithPositionIdxTracking(
                    path = "/v5/order/create",
                    ctx = ctx,
                    hedgePositionIdx = hedgePositionIdx
                ) { positionIdx ->
                    JSONObject().apply {
                        put("category", "linear")
                        put("symbol", symbol)
                        put("side", closeSide)
                        put("orderType", "Limit")
                        put("qty", leg.qtyFormatted)
                        put("price", formatOrderPrice(leg.price, symbol))
                        put("timeInForce", "GTC")
                        put("reduceOnly", true)
                        put("positionIdx", positionIdx)
                        put("orderLinkId", "${legLinkBase}_$positionIdx".take(36))
                    }.toString()
                }
                if (trackedRes is BybitApiResult.Success) {
                    resolvedIdx = usedIdx
                }
                trackedRes
            }

            if (tpRes is BybitApiResult.Success) {
                placedCount++
            } else if (tpRes is BybitApiResult.ApiError) {
                logPreOrderWarning("/v5/order/create (${leg.label})", tpRes.retCode, tpRes.message)
                failedLabels.add("${leg.label} (${tpRes.retCode ?: "err"})")
            }
        }

        val warningSummary = if (failedLabels.isNotEmpty()) {
            "Failed ${failedLabels.joinToString(", ")}"
        } else {
            null
        }
        return MultiTpPlacementResult(
            placedCount = placedCount,
            plannedCount = plan.legs.size,
            warning = warningSummary
        )
    }

    /**
     * Cancels all active conditional / limit orders (including hanging reduceOnly TP orders)
     * for [symbol] on Bybit V5 Linear Perpetuals.
     * POST /v5/order/cancel-all
     */
    suspend fun cancelAllOrders(symbol: String): BybitApiResult<Unit> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        val body = JSONObject().apply {
            put("category", "linear")
            put("symbol", symbol.trim().uppercase(Locale.US))
        }.toString()

        when (val res = executeSignedPost(path = "/v5/order/cancel-all", jsonBody = body, ctx = ctx)) {
            is BybitApiResult.Success -> BybitApiResult.Success(Unit)
            is BybitApiResult.ApiError -> res
            is BybitApiResult.MissingApiKeys -> res
            is BybitApiResult.SafetyBlocked -> res
        }
    }

    /**
     * Reduce-only market close for partial close (25% / 50% / 75%) or full close (100%).
     * POST /v5/order/create with reduceOnly = true and unique orderLinkId.
     */
    suspend fun closePositionMarket(
        symbol: String,
        currentDirection: String,
        qtyBase: Double
    ): BybitApiResult<String> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        if (qtyBase <= 0.0) {
            return@withContext BybitApiResult.ApiError(message = "Close quantity must be positive.")
        }

        val closeSide = if (currentDirection.equals("LONG", ignoreCase = true)) "Sell" else "Buy"
        val hedgePositionIdx = hedgePositionIdxFor(currentDirection)
        val closeLinkId = generateOrderLinkId("cls")
        val res = executePostWithPositionIdxFallback(
            path = "/v5/order/create",
            ctx = ctx,
            hedgePositionIdx = hedgePositionIdx
        ) { positionIdx ->
            JSONObject().apply {
                put("category", "linear")
                put("symbol", symbol)
                put("side", closeSide)
                put("orderType", "Market")
                put("qty", formatOrderQty(symbol, qtyBase))
                put("timeInForce", "IOC")
                put("reduceOnly", true)
                put("closeOnTrigger", true)
                put("positionIdx", positionIdx)
                put("orderLinkId", "${closeLinkId}_$positionIdx".take(36))
            }.toString()
        }

        when (res) {
            is BybitApiResult.Success -> {
                val orderId = res.data.optJSONObject("result")?.optString("orderId", "").orEmpty()
                BybitApiResult.Success(orderId.ifBlank { "CLOSED" })
            }
            is BybitApiResult.ApiError -> res
            is BybitApiResult.MissingApiKeys -> res
            is BybitApiResult.SafetyBlocked -> res
        }
    }

    /**
     * Updates Stop-Loss and/or Take-Profit on an open linear position (SL -> Breakeven, Edit SL/TP).
     * POST /v5/position/trading-stop
     */
    suspend fun setTradingStop(
        symbol: String,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        direction: String? = null
    ): BybitApiResult<Unit> = withContext(Dispatchers.IO) {
        val ctx = captureRequestContext()
            ?: return@withContext missingKeysResult()

        if (stopLossPrice == null && takeProfitPrice == null) {
            return@withContext BybitApiResult.ApiError(message = "Specify Stop-Loss or Take-Profit price.")
        }

        val accepted = setOf(0, RET_CODE_TRADING_STOP_NOT_MODIFIED)
        val buildBody: (Int) -> String = { positionIdx ->
            JSONObject().apply {
                put("category", "linear")
                put("symbol", symbol)
                put("tpslMode", "Full")
                put("positionIdx", positionIdx)
                stopLossPrice?.let { put("stopLoss", formatOrderPrice(it, symbol)) }
                takeProfitPrice?.let { put("takeProfit", formatOrderPrice(it, symbol)) }
            }.toString()
        }

        val res = if (!direction.isNullOrBlank()) {
            executePostWithPositionIdxFallback(
                path = "/v5/position/trading-stop",
                ctx = ctx,
                hedgePositionIdx = hedgePositionIdxFor(direction),
                acceptedRetCodes = accepted,
                bodyBuilder = buildBody
            )
        } else {
            val first = executeSignedPost("/v5/position/trading-stop", buildBody(0), ctx, accepted)
            if (first is BybitApiResult.ApiError && isPositionIdxMismatchError(first.retCode, first.message)) {
                val tryLong = executeSignedPost("/v5/position/trading-stop", buildBody(1), ctx, accepted)
                if (tryLong is BybitApiResult.Success) {
                    tryLong
                } else {
                    executeSignedPost("/v5/position/trading-stop", buildBody(2), ctx, accepted)
                }
            } else {
                first
            }
        }

        when (res) {
            is BybitApiResult.Success -> BybitApiResult.Success(Unit)
            is BybitApiResult.ApiError -> res
            is BybitApiResult.MissingApiKeys -> res
            is BybitApiResult.SafetyBlocked -> res
        }
    }

    private fun executePostWithPositionIdxFallback(
        path: String,
        ctx: RequestContext,
        hedgePositionIdx: Int,
        acceptedRetCodes: Set<Int> = setOf(0),
        bodyBuilder: (positionIdx: Int) -> String
    ): BybitApiResult<JSONObject> {
        return executePostWithPositionIdxTracking(
            path = path,
            ctx = ctx,
            hedgePositionIdx = hedgePositionIdx,
            acceptedRetCodes = acceptedRetCodes,
            bodyBuilder = bodyBuilder
        ).first
    }

    private fun executePostWithPositionIdxTracking(
        path: String,
        ctx: RequestContext,
        hedgePositionIdx: Int,
        acceptedRetCodes: Set<Int> = setOf(0),
        bodyBuilder: (positionIdx: Int) -> String
    ): Pair<BybitApiResult<JSONObject>, Int> {
        val oneWayResult = executeSignedPost(
            path = path,
            jsonBody = bodyBuilder(0),
            ctx = ctx,
            acceptedRetCodes = acceptedRetCodes
        )
        if (oneWayResult is BybitApiResult.ApiError &&
            isPositionIdxMismatchError(oneWayResult.retCode, oneWayResult.message)
        ) {
            logPreOrderWarning(
                path = path,
                retCode = oneWayResult.retCode,
                message = "One-Way positionIdx=0 rejected; retrying Hedge Mode positionIdx=$hedgePositionIdx"
            )
            val hedgeResult = executeSignedPost(
                path = path,
                jsonBody = bodyBuilder(hedgePositionIdx),
                ctx = ctx,
                acceptedRetCodes = acceptedRetCodes
            )
            return hedgeResult to hedgePositionIdx
        }
        return oneWayResult to 0
    }

    private fun executeSignedGet(
        path: String,
        queryString: String,
        ctx: RequestContext,
        allowTimeSyncRetry: Boolean = true
    ): BybitApiResult<JSONObject> {
        val timestamp = (System.currentTimeMillis() + serverTimeOffsetMs).toString()
        val signature = BybitV5Signer.signGet(
            timestampMs = timestamp,
            apiKey = ctx.creds.apiKey,
            apiSecret = ctx.creds.apiSecret,
            queryString = queryString
        )

        val url = if (queryString.isNotBlank()) "${ctx.baseUrl}$path?$queryString" else "${ctx.baseUrl}$path"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("X-BAPI-API-KEY", ctx.creds.apiKey)
            .header("X-BAPI-TIMESTAMP", timestamp)
            .header("X-BAPI-RECV-WINDOW", BybitV5Signer.DEFAULT_RECV_WINDOW)
            .header("X-BAPI-SIGN", signature)
            .build()

        val result = executeRequest(request, path = path, acceptedRetCodes = setOf(0))
        if (allowTimeSyncRetry &&
            result is BybitApiResult.ApiError &&
            result.retCode == RET_CODE_INVALID_TIMESTAMP &&
            syncServerTimeOffset(ctx.baseUrl)
        ) {
            return executeSignedGet(path, queryString, ctx, allowTimeSyncRetry = false)
        }
        return result
    }

    private fun executeSignedPost(
        path: String,
        jsonBody: String,
        ctx: RequestContext,
        acceptedRetCodes: Set<Int> = setOf(0),
        allowTimeSyncRetry: Boolean = true
    ): BybitApiResult<JSONObject> {
        val timestamp = (System.currentTimeMillis() + serverTimeOffsetMs).toString()
        val signature = BybitV5Signer.signPost(
            timestampMs = timestamp,
            apiKey = ctx.creds.apiKey,
            apiSecret = ctx.creds.apiSecret,
            jsonBody = jsonBody
        )

        val request = Request.Builder()
            .url("${ctx.baseUrl}$path")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .header("X-BAPI-API-KEY", ctx.creds.apiKey)
            .header("X-BAPI-TIMESTAMP", timestamp)
            .header("X-BAPI-RECV-WINDOW", BybitV5Signer.DEFAULT_RECV_WINDOW)
            .header("X-BAPI-SIGN", signature)
            .build()

        val result = executeRequest(request, path = path, acceptedRetCodes = acceptedRetCodes)
        if (allowTimeSyncRetry &&
            result is BybitApiResult.ApiError &&
            result.retCode == RET_CODE_INVALID_TIMESTAMP &&
            syncServerTimeOffset(ctx.baseUrl)
        ) {
            return executeSignedPost(path, jsonBody, ctx, acceptedRetCodes, allowTimeSyncRetry = false)
        }
        return result
    }

    /**
     * Queries public GET /v5/market/time to calibrate device clock drift on Bybit code 10002.
     */
    private fun syncServerTimeOffset(activeBaseUrl: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url("$activeBaseUrl/v5/market/time")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return false
                val json = JSONObject(raw)
                val serverSec = json.optJSONObject("result")?.optString("timeSecond")?.toLongOrNull()
                val serverTimeMs = json.optLong("time", 0L).takeIf { it > 0L }
                    ?: serverSec?.times(1_000L)
                    ?: return false
                serverTimeOffsetMs = serverTimeMs - System.currentTimeMillis()
                true
            }
        }.getOrDefault(false)
    }

    private fun executeRequest(
        request: Request,
        path: String,
        acceptedRetCodes: Set<Int>
    ): BybitApiResult<JSONObject> {
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.code == 429) {
                    return BybitApiResult.ApiError(
                        retCode = 429,
                        message = "Bybit Error [$path]: Rate limit exceeded (HTTP 429). Retry shortly.",
                        endpoint = path
                    )
                }
                if (!response.isSuccessful) {
                    return BybitApiResult.ApiError(
                        retCode = response.code,
                        message = "Bybit Error [$path]: HTTP ${response.code}",
                        endpoint = path
                    )
                }
                if (rawBody.isBlank()) {
                    return BybitApiResult.ApiError(
                        retCode = -1,
                        message = "Bybit Error [$path]: Empty response body",
                        endpoint = path
                    )
                }
                val json = JSONObject(rawBody)
                val retCode = json.optInt("retCode", -1)
                if (retCode !in acceptedRetCodes) {
                    val retMsg = json.optString("retMsg", "Bybit request rejected").ifBlank { "Bybit error $retCode" }
                    return BybitApiResult.ApiError(
                        retCode = retCode,
                        message = "Bybit Error [$path]: $retMsg (code $retCode)",
                        endpoint = path
                    )
                }
                BybitApiResult.Success(json)
            }
        }.getOrElse { ex ->
            BybitApiResult.ApiError(
                message = "Bybit Error [$path]: ${ex.message ?: "Network error"}",
                endpoint = path
            )
        }
    }

    private fun logPreOrderWarning(path: String, retCode: Int?, message: String) {
        // Never logs API keys, secrets, or signatures — only endpoint path and non-fatal retCode
        runCatching {
            android.util.Log.w("CftxBybitApi", "Non-fatal pre-order warning [$path] retCode=$retCode: $message")
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val RET_CODE_PARAM_ERROR = 10001
        const val RET_CODE_INVALID_TIMESTAMP = 10002
        const val RET_CODE_UNIFIED_FORBIDDEN = 100028
        const val RET_CODE_ORDER_NOT_EXISTS = 110001
        const val RET_CODE_POSITION_ZERO = 110017
        const val RET_CODE_MARGIN_MODE_NOT_MODIFIED = 110026
        const val RET_CODE_LEVERAGE_NOT_MODIFIED = 110043
        const val RET_CODE_POST_ONLY_REJECTED = 110054
        const val RET_CODE_POST_ONLY_CROSS = 110073
        private const val RET_CODE_TRADING_STOP_NOT_MODIFIED = 34040

        fun isPostOnlyRejectedError(retCode: Int?, message: String? = null): Boolean {
            if (retCode == RET_CODE_POST_ONLY_REJECTED || retCode == RET_CODE_POST_ONLY_CROSS) return true
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("post only") ||
                lower.contains("postonly") ||
                lower.contains("ec_postonly") ||
                lower.contains("take liquidity") ||
                lower.contains("immediately match") ||
                lower.contains("would cross")
        }

        fun makerRoundingMode(direction: TradeDirection): RoundingMode {
            return if (direction == TradeDirection.LONG) RoundingMode.FLOOR else RoundingMode.CEILING
        }

        fun quantizeMakerEntryPrice(
            price: Double,
            direction: TradeDirection,
            symbol: String
        ): Double {
            return quantizePriceToTick(price, symbol, makerRoundingMode(direction))
        }

        internal fun generateOrderLinkId(prefix: String): String {
            val shortRand = UUID.randomUUID().toString().replace("-", "").take(8)
            return "cftx_${prefix}_${System.currentTimeMillis()}_$shortRand".take(36)
        }

        fun isPositionZeroError(retCode: Int?, message: String? = null): Boolean {
            if (retCode == RET_CODE_POSITION_ZERO) return true
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("current position is zero")
        }

        internal fun hedgePositionIdxFor(direction: String): Int {
            return if (direction.equals("SHORT", ignoreCase = true) ||
                direction.equals("Sell", ignoreCase = true)
            ) {
                2
            } else {
                1
            }
        }

        internal fun isPositionIdxMismatchError(retCode: Int?, message: String?): Boolean {
            if (retCode != RET_CODE_PARAM_ERROR) return false
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("position idx not match position mode")
        }

        private val FATAL_AUTH_AND_RATE_CODES = setOf(
            10003, // Invalid api_key
            10004, // Invalid sign
            10005, // Permission denied
            10006, // Too many visits / rate limit
            10010, // Unmatched IP
            33004  // API key expired
        )

        internal fun isFatalAuthOrRateError(retCode: Int?): Boolean {
            return retCode != null && retCode in FATAL_AUTH_AND_RATE_CODES
        }

        internal fun isNonFatalMarginModeError(retCode: Int?, message: String? = null): Boolean {
            if (retCode == 0 || retCode == RET_CODE_UNIFIED_FORBIDDEN || retCode == RET_CODE_MARGIN_MODE_NOT_MODIFIED) {
                return true
            }
            if (isFatalAuthOrRateError(retCode)) return false
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("unified account") ||
                lower.contains("already") ||
                lower.contains("not modified") ||
                lower.contains("isolated")
        }

        internal fun isNonFatalLeverageError(retCode: Int?, message: String? = null): Boolean {
            if (retCode == 0 || retCode == RET_CODE_LEVERAGE_NOT_MODIFIED) return true
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("not modified")
        }

        /**
         * Mandatory pre-trade safety validation enforcing RiskSettingsStore + RiskCalculations.
         * Returns null when safe to execute, or a human-readable block reason.
         */
        fun validateOrderSafety(
            direction: TradeDirection,
            leverage: Int,
            qtyBase: Double,
            entryPrice: Double,
            stopLossPrice: Double?,
            takeProfitPrice: Double,
            equityUsdt: Double,
            availableBalanceUsdt: Double,
            riskPercent: Double,
            riskSettings: RiskSettings,
            symbol: String = "",
            entryOrderType: EntryOrderType = riskSettings.entryOrderType
        ): String? {
            if (qtyBase <= 0.0 || entryPrice <= 0.0) {
                return "Order blocked: invalid position size or entry price."
            }
            if (leverage > riskSettings.maxLeverage) {
                return "Order blocked: ${leverage}X exceeds Max Leverage limit (${riskSettings.maxLeverage}X in Settings)."
            }
            if (!RiskCalculations.isStopLossValid(entryPrice, stopLossPrice, direction)) {
                return "Order blocked: mandatory Stop-Loss is missing or invalid."
            }

            val quantizedQty = if (symbol.isNotBlank() && qtyBase > 0.0) {
                val step = MultiTpPlanner.qtyStepForSymbol(symbol)
                if (step > 0.0) kotlin.math.floor((qtyBase + 1e-12) / step) * step else qtyBase
            } else {
                qtyBase
            }
            val effectiveQty = if (quantizedQty > 0.0) quantizedQty else qtyBase
            val notional = effectiveQty * entryPrice
            if (notional < RiskCalculations.BYBIT_MIN_NOTIONAL_USDT) {
                return "Order blocked: notional ($${"%.2f".format(Locale.US, notional)}) is below Bybit $${"%.0f".format(Locale.US, RiskCalculations.BYBIT_MIN_NOTIONAL_USDT)} minimum."
            }
            val minQty = RiskCalculations.minOrderQtyForSymbol(symbol)
            if (minQty > 0.0 && effectiveQty < minQty - 1e-12) {
                return "Order blocked: qty ($effectiveQty) is below Bybit minOrderQty ($minQty) for $symbol."
            }
            val requiredMargin = notional / leverage.coerceAtLeast(1).toDouble()
            if (availableBalanceUsdt > 0.0 && requiredMargin > availableBalanceUsdt) {
                return "Order blocked: required margin ($${"%.2f".format(Locale.US, requiredMargin)}) exceeds available balance."
            }

            val slDist = kotlin.math.abs(entryPrice - (stopLossPrice ?: entryPrice))
            val actualRiskAmount = effectiveQty * slDist
            val feeEstimate = RiskCalculations.calculateFeeEstimate(
                notionalValueUsdt = notional,
                riskAmountUsdt = actualRiskAmount,
                entryOrderType = entryOrderType
            )
            if (!feeEstimate.isFeeAcceptable) {
                return "Order blocked: ${feeEstimate.feeWarning ?: "Fee too high relative to risk"}."
            }

            val eval = RiskCalculations.evaluateIsolatedTrade(
                IsolatedFuturesInput(
                    equityUsdt = equityUsdt,
                    availableBalanceUsdt = availableBalanceUsdt,
                    riskPercent = riskPercent,
                    entryPrice = entryPrice,
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = takeProfitPrice,
                    leverage = leverage,
                    direction = direction,
                    symbol = symbol,
                    entryOrderType = entryOrderType
                )
            )
            if (riskSettings.blockUnsafeLiquidation && !eval.isLiquidationSafe) {
                return "Order blocked: liquidation price ($${"%.2f".format(Locale.US, eval.liquidationPrice)}) is closer than Stop-Loss."
            }
            return null
        }

        internal fun parseWalletBalance(json: JSONObject): BybitApiResult<WalletBalanceSnapshot> {
            return runCatching {
                val list = json.optJSONObject("result")?.optJSONArray("list")
                val account = list?.optJSONObject(0)
                    ?: return BybitApiResult.ApiError(message = "Empty Bybit UNIFIED wallet response.")

                val totalEquity = account.optString("totalEquity").toDoubleOrNull() ?: 0.0
                val totalAvail = account.optString("totalAvailableBalance").toDoubleOrNull()
                    ?: findUsdtAvailable(account)
                val totalMargin = account.optString("totalInitialMargin").toDoubleOrNull()
                    ?: (totalEquity - totalAvail).coerceAtLeast(0.0)
                val perpUpl = account.optString("totalPerpUPL").toDoubleOrNull() ?: 0.0

                BybitApiResult.Success(
                    WalletBalanceSnapshot(
                        totalEquityUsdt = totalEquity,
                        availableUsdt = totalAvail,
                        marginUsdt = totalMargin,
                        unrealizedPnlUsdt = perpUpl
                    )
                )
            }.getOrElse { ex ->
                BybitApiResult.ApiError(message = "Failed to parse wallet balance: ${ex.message}")
            }
        }

        private fun findUsdtAvailable(account: JSONObject): Double {
            val coins = account.optJSONArray("coin") ?: return 0.0
            for (i in 0 until coins.length()) {
                val c = coins.optJSONObject(i) ?: continue
                if (c.optString("coin").equals("USDT", ignoreCase = true)) {
                    return c.optString("availableToWithdraw").toDoubleOrNull()
                        ?: c.optString("walletBalance").toDoubleOrNull()
                        ?: 0.0
                }
            }
            return 0.0
        }

        internal fun parseOpenPositions(json: JSONObject): BybitApiResult<List<BybitOpenPosition>> {
            return runCatching {
                val list = json.optJSONObject("result")?.optJSONArray("list")
                    ?: return BybitApiResult.Success(emptyList())

                val result = mutableListOf<BybitOpenPosition>()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val size = o.optString("size").toDoubleOrNull() ?: 0.0
                    if (size <= 0.0) continue

                    val symbol = o.optString("symbol")
                    val rawSide = o.optString("side")
                    val direction = if (rawSide.equals("Sell", ignoreCase = true)) "SHORT" else "LONG"
                    val entryPrice = o.optString("avgPrice").toDoubleOrNull() ?: 0.0
                    val leverage = o.optString("leverage").toDoubleOrNull()?.toInt() ?: 1
                    val tradeMode = o.optInt("tradeMode", 1)
                    val marginMode = if (tradeMode == 1) "Isolated" else "Cross"
                    val marginUsdt = o.optString("positionIM").toDoubleOrNull()
                        ?: if (leverage > 0) (size * entryPrice) / leverage else 0.0
                    val liqPrice = o.optString("liqPrice").toDoubleOrNull() ?: 0.0
                    val slPrice = o.optString("stopLoss").toDoubleOrNull() ?: 0.0
                    val tpPrice = o.optString("takeProfit").toDoubleOrNull() ?: 0.0
                    val upl = o.optString("unrealisedPnl").toDoubleOrNull() ?: 0.0

                    result.add(
                        BybitOpenPosition(
                            symbol = symbol,
                            baseAsset = symbol.removeSuffix("USDT"),
                            direction = direction,
                            sizeBase = size,
                            entryPrice = entryPrice,
                            leverage = leverage,
                            marginMode = marginMode,
                            marginUsdt = marginUsdt,
                            liquidationPrice = liqPrice,
                            stopLossPrice = slPrice,
                            takeProfitPrice = tpPrice,
                            unrealizedPnlUsdt = upl
                        )
                    )
                }
                BybitApiResult.Success(result)
            }.getOrElse { ex ->
                BybitApiResult.ApiError(message = "Failed to parse open positions: ${ex.message}")
            }
        }

        internal fun parseClosedPnl(json: JSONObject): BybitApiResult<List<BybitClosedPnlRecord>> {
            return runCatching {
                val list = json.optJSONObject("result")?.optJSONArray("list")
                    ?: return BybitApiResult.Success(emptyList())

                val result = mutableListOf<BybitClosedPnlRecord>()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val symbol = o.optString("symbol").trim()
                    if (symbol.isEmpty()) continue

                    val orderId = o.optString("orderId")
                    val side = o.optString("side")
                    val qty = o.optString("qty").toDoubleOrNull()
                        ?: o.optString("closedSize").toDoubleOrNull()
                        ?: 0.0
                    val avgEntryPrice = o.optString("avgEntryPrice").toDoubleOrNull() ?: 0.0
                    val avgExitPrice = o.optString("avgExitPrice").toDoubleOrNull() ?: 0.0
                    val closedPnl = o.optString("closedPnl").toDoubleOrNull() ?: 0.0
                    val leverage = o.optString("leverage").toDoubleOrNull()?.toInt() ?: 1
                    val updatedTimeMs = o.optString("updatedTime").toLongOrNull() ?: 0L
                    val createdTimeMs = o.optString("createdTime").toLongOrNull() ?: updatedTimeMs

                    result.add(
                        BybitClosedPnlRecord(
                            orderId = orderId,
                            symbol = symbol,
                            side = side,
                            qty = qty,
                            avgEntryPrice = avgEntryPrice,
                            avgExitPrice = avgExitPrice,
                            closedPnl = closedPnl,
                            leverage = leverage,
                            updatedTimeMs = updatedTimeMs,
                            createdTimeMs = createdTimeMs
                        )
                    )
                }
                BybitApiResult.Success(result.sortedByDescending { it.updatedTimeMs })
            }.getOrElse { ex ->
                BybitApiResult.ApiError(message = "Failed to parse closed PnL: ${ex.message}")
            }
        }

        internal fun parseOpenOrders(json: JSONObject): BybitApiResult<List<BybitOpenOrder>> {
            return runCatching {
                val list = json.optJSONObject("result")?.optJSONArray("list")
                    ?: return BybitApiResult.Success(emptyList())

                val activeStatuses = setOf("New", "PartiallyFilled", "Untriggered")
                val result = mutableListOf<BybitOpenOrder>()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val orderId = o.optString("orderId").trim()
                    val symbol = o.optString("symbol").trim()
                    val status = o.optString("orderStatus").trim()
                    if (orderId.isEmpty() || symbol.isEmpty()) continue
                    if (status.isNotEmpty() && activeStatuses.none { it.equals(status, ignoreCase = true) }) {
                        continue
                    }

                    val side = o.optString("side")
                    val reduceOnly = o.optBoolean("reduceOnly", false)
                    val direction = when {
                        side.equals("Buy", ignoreCase = true) -> "LONG"
                        side.equals("Sell", ignoreCase = true) -> "SHORT"
                        else -> "LONG"
                    }
                    val qty = o.optString("qty").toDoubleOrNull() ?: 0.0
                    val leavesQty = o.optString("leavesQty").toDoubleOrNull() ?: qty
                    val price = o.optString("price").toDoubleOrNull() ?: 0.0
                    val stopLoss = o.optString("stopLoss").toDoubleOrNull() ?: 0.0
                    val takeProfit = o.optString("takeProfit").toDoubleOrNull() ?: 0.0
                    val positionIdx = o.optInt("positionIdx", 0)
                    val createdTimeMs = o.optString("createdTime").toLongOrNull() ?: 0L

                    result.add(
                        BybitOpenOrder(
                            orderId = orderId,
                            orderLinkId = o.optString("orderLinkId"),
                            symbol = symbol,
                            side = side,
                            direction = direction,
                            orderType = o.optString("orderType"),
                            price = price,
                            qty = qty,
                            leavesQty = leavesQty,
                            timeInForce = o.optString("timeInForce"),
                            reduceOnly = reduceOnly,
                            orderStatus = status,
                            positionIdx = positionIdx,
                            stopLoss = stopLoss,
                            takeProfit = takeProfit,
                            createdTimeMs = createdTimeMs
                        )
                    )
                }
                BybitApiResult.Success(result.sortedByDescending { it.createdTimeMs })
            }.getOrElse { ex ->
                BybitApiResult.ApiError(message = "Failed to parse open orders: ${ex.message}")
            }
        }

        internal fun isPriceAlreadyPastStopError(retCode: Int?, message: String?): Boolean {
            if (retCode == RET_CODE_TRADING_STOP_NOT_MODIFIED) return true
            val lower = message?.lowercase(Locale.US).orEmpty()
            return lower.contains("less than base_price") ||
                lower.contains("greater than base_price") ||
                lower.contains("less than mark") ||
                lower.contains("greater than mark") ||
                lower.contains("less than last") ||
                lower.contains("greater than last") ||
                lower.contains("not modified") ||
                lower.contains("sl trigger price")
        }

        internal fun tickSizeForSymbol(symbol: String, price: Double): Double {
            val norm = symbol.trim().uppercase(Locale.US)
            return when {
                norm.startsWith("BTC") -> 0.1
                norm.startsWith("ETH") || norm.startsWith("BNB") || norm.startsWith("SOL") || norm.startsWith("AVAX") -> 0.01
                norm.startsWith("LINK") -> 0.001
                norm.startsWith("XRP") || norm.startsWith("SUI") || norm.startsWith("ADA") -> 0.0001
                norm.startsWith("DOGE") -> 0.00001
                price >= 1000.0 -> 0.1
                price >= 10.0 -> 0.01
                price >= 1.0 -> 0.001
                price >= 0.1 -> 0.0001
                else -> 0.00001
            }
        }

        internal fun quantizePriceToTick(
            price: Double,
            symbol: String = "",
            roundingMode: RoundingMode = RoundingMode.HALF_UP
        ): Double {
            if (price <= 0.0 || price.isNaN() || price.isInfinite()) return 0.0
            val tick = tickSizeForSymbol(symbol, price)
            val tickBd = BigDecimal.valueOf(tick)
            val steps = BigDecimal.valueOf(price).divide(tickBd, 0, roundingMode)
            return steps.multiply(tickBd).toDouble()
        }

        internal fun formatOrderQty(symbol: String, qty: Double): String {
            return when {
                symbol.startsWith("BTC", ignoreCase = true) -> String.format(Locale.US, "%.3f", qty.coerceAtLeast(0.001))
                symbol.startsWith("ETH", ignoreCase = true) -> String.format(Locale.US, "%.2f", qty.coerceAtLeast(0.01))
                else -> String.format(Locale.US, "%.1f", qty.coerceAtLeast(0.1))
            }
        }

        internal fun formatOrderPrice(
            price: Double,
            symbol: String = "",
            roundingMode: RoundingMode = RoundingMode.HALF_UP
        ): String {
            if (price <= 0.0 || price.isNaN() || price.isInfinite()) return "0"
            val tick = tickSizeForSymbol(symbol, price)
            val tickBd = BigDecimal.valueOf(tick)
            val scale = tickBd.stripTrailingZeros().scale().coerceAtLeast(0)
            val quantized = BigDecimal.valueOf(price)
                .divide(tickBd, 0, roundingMode)
                .multiply(tickBd)
                .setScale(scale, roundingMode)
            return quantized.toPlainString()
        }
    }
}
