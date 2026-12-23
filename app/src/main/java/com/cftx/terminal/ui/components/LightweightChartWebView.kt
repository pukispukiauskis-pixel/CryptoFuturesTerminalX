package com.cftx.terminal.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.cftx.terminal.data.api.Candle
import com.cftx.terminal.ui.theme.CftxColors
import org.json.JSONArray
import org.json.JSONObject

data class ChartPriceLine(
    val price: Double,
    val title: String,
    val hexColor: String,
    val lineStyle: Int = LINE_STYLE_DASHED,
    val lineWidth: Int = 1,
    val axisLabelTextColor: String = "#0F172A"
) {
    companion object {
        const val LINE_STYLE_SOLID = 0
        const val LINE_STYLE_DASHED = 2
        const val LINE_STYLE_DOTTED = 3
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun LightweightChartWebView(
    candles: List<Candle>,
    latestCandle: Candle?,
    priceLines: List<ChartPriceLine>,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }

    val candlesJson = remember(candles) { encodeCandles(candles) }
    val priceLinesJson = remember(priceLines) { encodePriceLines(priceLines) }
    val latestCandleJson = remember(latestCandle) { latestCandle?.let { encodeSingleCandle(it) } }

    LaunchedEffect(pageReady, candlesJson, webViewRef) {
        if (pageReady && candles.isNotEmpty()) {
            webViewRef?.evaluateJavascript(
                "window.cftxSetCandles(${JSONObject.quote(candlesJson)});",
                null
            )
        }
    }

    LaunchedEffect(pageReady, latestCandleJson, webViewRef) {
        if (pageReady && latestCandleJson != null) {
            webViewRef?.evaluateJavascript(
                "window.cftxUpdateLastCandle(${JSONObject.quote(latestCandleJson)});",
                null
            )
        }
    }

    LaunchedEffect(pageReady, priceLinesJson, webViewRef) {
        if (pageReady) {
            webViewRef?.evaluateJavascript(
                "window.cftxSetPriceLines(${JSONObject.quote(priceLinesJson)});",
                null
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Box(
        modifier = modifier.background(CftxColors.Background)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    // Eliminate white flash before HTML renders
                    setBackgroundColor(AndroidColor.parseColor("#0B0E14"))
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = WebView.OVER_SCROLL_NEVER

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                    }

                    // Allow horizontal chart panning without stealing vertical scroll from parent column
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            pageReady = true
                        }
                    }

                    loadUrl("file:///android_asset/lightweight_chart.html")
                    webViewRef = this
                }
            }
        )
    }
}

private fun encodeCandles(candles: List<Candle>): String {
    val arr = JSONArray()
    candles.forEach { c ->
        arr.put(
            JSONObject().apply {
                put("time", c.openTimeMs / 1000L)
                put("open", c.open)
                put("high", c.high)
                put("low", c.low)
                put("close", c.close)
                put("volume", c.volume)
            }
        )
    }
    return arr.toString()
}

private fun encodeSingleCandle(c: Candle): String {
    return JSONObject().apply {
        put("time", c.openTimeMs / 1000L)
        put("open", c.open)
        put("high", c.high)
        put("low", c.low)
        put("close", c.close)
        put("volume", c.volume)
    }.toString()
}

private fun encodePriceLines(lines: List<ChartPriceLine>): String {
    val arr = JSONArray()
    lines.forEach { l ->
        arr.put(
            JSONObject().apply {
                put("price", l.price)
                put("title", l.title)
                put("color", l.hexColor)
                put("lineStyle", l.lineStyle)
                put("lineWidth", l.lineWidth)
                put("axisLabelTextColor", l.axisLabelTextColor)
            }
        )
    }
    return arr.toString()
}
