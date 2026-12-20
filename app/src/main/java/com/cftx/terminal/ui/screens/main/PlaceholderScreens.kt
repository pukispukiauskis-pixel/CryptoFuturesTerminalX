package com.cftx.terminal.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun SignalsPlaceholderScreen(modifier: Modifier = Modifier) {
    ModulePlaceholderView(
        icon = Icons.Outlined.Bolt,
        accentColor = CftxColors.AccentPurple,
        badge = "SNIPER MODULE",
        title = "Signals Engine",
        subtitle = "Bybit Mainnet USDT perpetual signal stream, single-focus execution card, dynamic leverage & liquidation guard will be connected in the next phase.",
        modifier = modifier
    )
}

@Composable
fun PositionsPlaceholderScreen(modifier: Modifier = Modifier) {
    ModulePlaceholderView(
        icon = Icons.Outlined.Layers,
        accentColor = CftxColors.LongGreen,
        badge = "LIVE EXECUTION",
        title = "Positions Pro",
        subtitle = "Active Bybit Mainnet positions, interactive TP1/TP2/TP3 & Stop-Loss chart levels, funding tracker, and one-tap breakeven controls will be activated here.",
        modifier = modifier
    )
}

@Composable
fun HistoryPlaceholderScreen(modifier: Modifier = Modifier) {
    ModulePlaceholderView(
        icon = Icons.Outlined.History,
        accentColor = CftxColors.LiqOrange,
        badge = "PERFORMANCE ANALYTICS",
        title = "Trade History & Analytics",
        subtitle = "Closed Bybit Mainnet trade ledger, equity curve, Sharpe/Sortino metrics, leverage distribution, and execution tags will appear here.",
        modifier = modifier
    )
}

@Composable
private fun ModulePlaceholderView(
    icon: ImageVector,
    accentColor: Color,
    badge: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CftxColors.Card)
                .border(1.dp, CftxColors.Border, RoundedCornerShape(18.dp))
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f))
                    .border(1.dp, accentColor.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = badge,
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = title,
                color = CftxColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = subtitle,
                color = CftxColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
