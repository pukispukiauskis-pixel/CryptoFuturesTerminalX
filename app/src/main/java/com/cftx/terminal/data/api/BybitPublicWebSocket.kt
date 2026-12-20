package com.cftx.terminal.data.api

import com.cftx.terminal.data.local.WatchlistLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.min

enum class WsConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class LiveTicker(
    val symbol: String,
    val lastPrice: Double,
    val price24hPcnt: Double = 0.0,
    val markPrice: Double = 0.0,
    val fundingRate: Double = 0.0,
    val updatedAtMs: Long = 0L
)

data class MarketStreamState(
    val status: WsConnectionStatus = WsConnectionStatus.DISCONNECTED,
    val latencyMs: Long? = null,
    val tickers: Map<String, LiveTicker> = emptyMap(),
    val lastError: String? = null
)

/**
 * Public Bybit V5 Linear Perpetual WebSocket client (wss://stream.bybit.com/v5/public/linear).
 * Supports dynamic Watchlist subscriptions (chunked to Bybit's 10-topic frame limit),
 * 20s heartbeat ping with RTT latency tracking, and exponential backoff reconnect.
 */
class BybitPublicWebSocket(
    private val wsUrl: String = DEFAULT_WS_URL,
    initialSymbols: List<String> = WatchlistLogic.DEFAULT_WATCHLIST,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _streamState = MutableStateFlow(MarketStreamState())
    val streamState: StateFlow<MarketStreamState> = _streamState.asStateFlow()

    @Volatile
    private var subscribedSymbols: Set<String> = initialSymbols.map { it.uppercase() }.toSet()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var manuallyDisconnected = false

    @Volatile
    private var lastPingSentMs: Long = 0L

    private var reconnectAttempt = 0
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    @Synchronized
    fun updateSymbols(newSymbols: List<String>) {
        val target = newSymbols.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        if (target.isEmpty() || target == subscribedSymbols) return

        val toSubscribe = (target - subscribedSymbols).toList()
        val toUnsubscribe = (subscribedSymbols - target).toList()
        subscribedSymbols = target

        val activeWs = webSocket
        if (activeWs != null && _streamState.value.status == WsConnectionStatus.CONNECTED) {
            sendTopicBatch(activeWs, op = "unsubscribe", symbols = toUnsubscribe)
            sendTopicBatch(activeWs, op = "subscribe", symbols = toSubscribe)
        }
    }

    @Synchronized
    fun connect() {
        if (webSocket != null && _streamState.value.status != WsConnectionStatus.DISCONNECTED) {
            return
        }
        manuallyDisconnected = false
        reconnectJob?.cancel()
        openSocket()
    }

    @Synchronized
    fun disconnect() {
        manuallyDisconnected = true
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        webSocket?.close(1000, "Terminal closed")
        webSocket = null
        _streamState.update {
            it.copy(status = WsConnectionStatus.DISCONNECTED)
        }
    }

    private fun openSocket() {
        _streamState.update { it.copy(status = WsConnectionStatus.CONNECTING, lastError = null) }

        val request = Request.Builder()
            .url(wsUrl)
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                _streamState.update {
                    it.copy(status = WsConnectionStatus.CONNECTED, lastError = null)
                }
                sendTopicBatch(webSocket, op = "subscribe", symbols = subscribedSymbols.toList())
                startHeartbeat(webSocket)
                sendPing(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onConnectionLost(webSocket, reason.ifBlank { "WebSocket closed ($code)" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onConnectionLost(webSocket, t.message ?: "WebSocket connection failed")
            }
        })
    }

    private fun sendTopicBatch(ws: WebSocket, op: String, symbols: List<String>) {
        if (symbols.isEmpty()) return
        // Bybit V5 linear public WebSocket accepts up to 10 args per subscribe/unsubscribe message
        symbols.chunked(MAX_ARGS_PER_FRAME).forEach { chunk ->
            val args = JSONArray().apply {
                chunk.forEach { symbol -> put("tickers.$symbol") }
            }
            val payload = JSONObject().apply {
                put("op", op)
                put("args", args)
            }
            ws.send(payload.toString())
        }
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && webSocket === ws) {
                delay(HEARTBEAT_INTERVAL_MS)
                sendPing(ws)
            }
        }
    }

    private fun sendPing(ws: WebSocket) {
        lastPingSentMs = System.currentTimeMillis()
        val pingPayload = JSONObject().apply {
            put("op", "ping")
        }
        ws.send(pingPayload.toString())
    }

    private fun handleMessage(raw: String) {
        runCatching {
            val json = JSONObject(raw)

            val op = json.optString("op", "")
            val retMsg = json.optString("ret_msg", "")
            if (op == "pong" || retMsg.equals("pong", ignoreCase = true)) {
                if (lastPingSentMs > 0L) {
                    val rtt = (System.currentTimeMillis() - lastPingSentMs).coerceAtLeast(1L)
                    _streamState.update { it.copy(latencyMs = rtt, status = WsConnectionStatus.CONNECTED) }
                }
                return
            }

            val topic = json.optString("topic", "")
            if (!topic.startsWith("tickers.")) return
            val data = json.optJSONObject("data") ?: return

            val symbol = data.optString("symbol", topic.removePrefix("tickers."))
            if (symbol.isBlank()) return

            _streamState.update { state ->
                val existing = state.tickers[symbol]
                val lastPrice = data.optDoubleOrNull("lastPrice") ?: existing?.lastPrice ?: return@update state
                val pcnt24h = data.optDoubleOrNull("price24hPcnt") ?: existing?.price24hPcnt ?: 0.0
                val markPrice = data.optDoubleOrNull("markPrice") ?: existing?.markPrice ?: lastPrice
                val fundingRate = data.optDoubleOrNull("fundingRate") ?: existing?.fundingRate ?: 0.0

                val updatedTicker = LiveTicker(
                    symbol = symbol,
                    lastPrice = lastPrice,
                    price24hPcnt = pcnt24h,
                    markPrice = markPrice,
                    fundingRate = fundingRate,
                    updatedAtMs = System.currentTimeMillis()
                )
                state.copy(
                    status = WsConnectionStatus.CONNECTED,
                    tickers = state.tickers + (symbol to updatedTicker)
                )
            }
        }
    }

    private fun onConnectionLost(failedSocket: WebSocket, reason: String) {
        if (webSocket !== failedSocket) return
        heartbeatJob?.cancel()
        webSocket = null

        _streamState.update {
            it.copy(
                status = WsConnectionStatus.DISCONNECTED,
                lastError = reason
            )
        }

        if (!manuallyDisconnected) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val exponent = min(reconnectAttempt, 5)
            val delayMs = min(INITIAL_BACKOFF_MS * (1L shl exponent), MAX_BACKOFF_MS)
            reconnectAttempt++
            delay(delayMs)
            if (!manuallyDisconnected && isActive) {
                openSocket()
            }
        }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val raw = optString(key, "").trim()
        if (raw.isEmpty()) return null
        return raw.toDoubleOrNull()
    }

    companion object {
        const val DEFAULT_WS_URL = "wss://stream.bybit.com/v5/public/linear"
        val DEFAULT_SYMBOLS = WatchlistLogic.DEFAULT_WATCHLIST
        private const val MAX_ARGS_PER_FRAME = 10
        private const val HEARTBEAT_INTERVAL_MS = 20_000L
        private const val INITIAL_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
