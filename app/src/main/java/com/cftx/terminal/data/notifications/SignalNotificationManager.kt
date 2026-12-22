package com.cftx.terminal.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cftx.terminal.MainActivity
import com.cftx.terminal.R
import com.cftx.terminal.data.local.SignalInboxLogic
import com.cftx.terminal.domain.engine.StrategySignal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

class SignalNotificationManager(private val context: Context) {

    fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Bybit Mainnet 1h/4h Trend + Pullback entry signal alerts"
            enableVibration(true)
            vibrationPattern = VIBRATION_PATTERN
            setSound(soundUri, audioAttributes)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showSignalNotification(signal: StrategySignal): Boolean {
        if (!hasNotificationPermission()) return false
        ensureChannel()

        val title = "${signal.symbol} ${signal.direction.name} • ${signal.strategyName}"
        val summary = "Entry: $${fmt(signal.entryPrice)} | SL: $${fmt(signal.stopLossPrice)} | TP: $${fmt(signal.tp2Price)} | R:R 1:${"%.1f".format(Locale.US, signal.primaryRiskReward)}"
        val expanded = buildString {
            appendLine("Entry: $${fmt(signal.entryPrice)}")
            appendLine("Stop-Loss: $${fmt(signal.stopLossPrice)}")
            appendLine("TP1 (1:1.5): $${fmt(signal.tp1Price)} • TP2 (1:2.5): $${fmt(signal.tp2Price)} • TP3 (1:4.0): $${fmt(signal.tp3Price)}")
            append("R:R 1:${"%.1f".format(Locale.US, signal.primaryRiskReward)} • ADX(4h): ${"%.1f".format(Locale.US, signal.adx4h)} • RSI(1h): ${"%.1f".format(Locale.US, signal.rsi14)}")
        }

        val notificationId = SignalInboxLogic.notificationIdForSymbol(signal.symbol)
        postNotification(
            notificationId = notificationId,
            title = title,
            summary = summary,
            expandedText = expanded,
            symbol = signal.symbol
        )
        return true
    }

    fun showTestNotification(): Boolean {
        if (!hasNotificationPermission()) return false
        ensureChannel()

        postNotification(
            notificationId = TEST_NOTIFICATION_ID,
            title = "CFT X Signal Alerts Ready",
            summary = "BTCUSDT LONG • Entry: $90,450.00 | SL: $88,640.00 | TP: $94,975.00 | R:R 1:2.5",
            expandedText = "Background 15m Watchlist scanner notifications are active with sound & vibration.\nTap to open the Signals screen immediately."
        )
        return true
    }

    private fun postNotification(
        notificationId: Int,
        title: String,
        summary: String,
        expandedText: String,
        symbol: String? = null
    ) {
        val openSignalsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("cftx://signal/${symbol ?: "ALL"}")
            putExtra(EXTRA_OPEN_TAB, TAB_SIGNALS)
            if (!symbol.isNullOrBlank()) {
                putExtra(EXTRA_SIGNAL_SYMBOL, symbol)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openSignalsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(soundUri)
            .setVibrate(VIBRATION_PATTERN)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    private fun fmt(value: Double): String {
        val symbols = DecimalFormatSymbols(Locale.US)
        val pattern = if (value >= 100.0 || value == 0.0) "#,##0.00" else "#,##0.000"
        return DecimalFormat(pattern, symbols).format(value)
    }

    companion object {
        const val CHANNEL_ID = "cftx_trade_signals"
        private const val CHANNEL_NAME = "CFT X Trade Signals"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_SIGNAL_SYMBOL = "extra_signal_symbol"
        const val TAB_SIGNALS = "SIGNALS"
        private const val TEST_NOTIFICATION_ID = 900_001
        private val VIBRATION_PATTERN = longArrayOf(0L, 220L, 140L, 220L)
    }
}
