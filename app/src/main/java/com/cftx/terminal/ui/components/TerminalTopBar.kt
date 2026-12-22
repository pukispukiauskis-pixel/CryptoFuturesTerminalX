package com.cftx.terminal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cftx.terminal.data.api.WsConnectionStatus
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun TerminalTopBar(
    hasNotificationDot: Boolean,
    onNotificationClick: () -> Unit,
    wsStatus: WsConnectionStatus = WsConnectionStatus.CONNECTED,
    latencyMs: Long? = null,
    tradingMode: TradingMode = TradingMode.LIVE,
    onToggleTradingMode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDemo = tradingMode == TradingMode.DEMO
    val (dotColor, bgColor, borderColor, textColor) = if (isDemo) {
        Quad(
            CftxColors.LiqOrange,
            CftxColors.LiqOrange.copy(alpha = 0.22f),
            CftxColors.LiqOrange,
            CftxColors.LiqOrange
        )
    } else {
        when (wsStatus) {
            WsConnectionStatus.CONNECTED -> Quad(
                CftxColors.LongGreen,
                CftxColors.LongGreenSurface,
                CftxColors.LongGreenBorder,
                CftxColors.LongGreen
            )
            WsConnectionStatus.CONNECTING -> Quad(
                CftxColors.LiqOrange,
                CftxColors.LiqOrangeSurface,
                CftxColors.LiqOrange.copy(alpha = 0.45f),
                CftxColors.LiqOrange
            )
            WsConnectionStatus.DISCONNECTED -> Quad(
                CftxColors.ShortRed,
                CftxColors.ShortRedSurface,
                CftxColors.ShortRed.copy(alpha = 0.45f),
                CftxColors.ShortRed
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CftxColors.Background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CftxLogo(
                    size = 38.dp,
                    softEdgeBlend = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(verticalArrangement = Arrangement.Center) {
                    Text(
                        text = "CRYPTO FUTURES",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        lineHeight = 14.sp
                    )
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = CftxColors.TextPrimary)) {
                                append("TERMINAL ")
                            }
                            withStyle(SpanStyle(color = CftxColors.AccentPurple)) {
                                append("X")
                            }
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Interactive BYBIT MAINNET (green) / BYBIT DEMO (bright orange) mode toggle badge
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(bgColor)
                        .border(
                            width = if (isDemo) 1.3.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(50)
                        )
                        .clickable(onClick = onToggleTradingMode)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val envLabel = if (isDemo) "BYBIT DEMO" else "BYBIT MAINNET"
                    val pillText = if (wsStatus == WsConnectionStatus.CONNECTED && latencyMs != null) {
                        "$envLabel • ${latencyMs}ms"
                    } else {
                        envLabel
                    }
                    Text(
                        text = pillText,
                        color = textColor,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onNotificationClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "Terminal Notifications",
                        tint = CftxColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    if (hasNotificationDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(CftxColors.LiqOrange)
                        )
                    }
                }
            }
        }
        if (isDemo) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CftxColors.LiqOrange.copy(alpha = 0.16f))
                    .clickable(onClick = onToggleTradingMode)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "BYBIT DEMO ACTIVE • api-demo.bybit.com",
                    color = CftxColors.LiqOrange,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
                Text(
                    text = "TAP TO SWITCH →",
                    color = CftxColors.LiqOrange,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = if (isDemo) CftxColors.LiqOrange.copy(alpha = 0.65f) else CftxColors.Border
        )
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
