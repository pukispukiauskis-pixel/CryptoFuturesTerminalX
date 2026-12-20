package com.cftx.terminal.ui.screens.splash

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.BuildConfig
import com.cftx.terminal.ui.components.CftxLogo
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun SplashScreen(
    viewModel: SplashViewModel,
    onBootComplete: (latencyMs: Long?, mainnetReachable: Boolean) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val animatedProgress by animateFloatAsState(
        targetValue = uiState.progress,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "splash_progress"
    )

    LaunchedEffect(uiState.isReady) {
        if (uiState.isReady) {
            onBootComplete(uiState.latencyMs, uiState.mainnetReachable)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CftxColors.Background)
    ) {
        // Subtle architectural grid + purple/amber atmospheric glow matching splash.jpg
        SplashGridBackground(modifier = Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // Center hero: X Logo + CRYPTO FUTURES TERMINAL X + Subtitle
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CftxLogo(
                    size = 196.dp,
                    softEdgeBlend = true,
                    showAmbientGlow = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "CRYPTO",
                    color = CftxColors.TextPrimary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.0.sp,
                    lineHeight = 38.sp
                )
                Text(
                    text = "FUTURES",
                    color = CftxColors.TextPrimary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.0.sp,
                    lineHeight = 38.sp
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
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.4.sp,
                    lineHeight = 34.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "WHERE FUTURES MEET LEVERAGE",
                    color = CftxColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.4.sp,
                    textAlign = TextAlign.Center
                )
            }

            // Bottom loading bar + footer version
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GlowingSplashProgressBar(
                    progress = animatedProgress,
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .height(10.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = uiState.statusText,
                    color = CftxColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.9.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(42.dp))

                Text(
                    text = "BYBIT MAINNET • v${BuildConfig.VERSION_NAME}",
                    color = CftxColors.TextSecondary.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.0.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun SplashGridBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val gridSpacing = 38.dp.toPx()
        val lineColor = CftxColors.Border.copy(alpha = 0.30f)

        var x = 0f
        while (x <= size.width) {
            drawLine(
                color = lineColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f
            )
            x += gridSpacing
        }

        var y = 0f
        while (y <= size.height) {
            drawLine(
                color = lineColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
            y += gridSpacing
        }

        // Top-right warm amber mist
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CftxColors.LiqOrange.copy(alpha = 0.13f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.88f, size.height * 0.16f),
                radius = size.width * 0.65f
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.88f, size.height * 0.16f)
        )

        // Bottom-left deep violet mist
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CftxColors.AccentPurple.copy(alpha = 0.22f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.12f, size.height * 0.88f),
                radius = size.width * 0.72f
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.12f, size.height * 0.88f)
        )

        // Bottom-right subtle warm mist
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CftxColors.LiqOrange.copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.92f, size.height * 0.90f),
                radius = size.width * 0.55f
            ),
            radius = size.width * 0.55f,
            center = Offset(size.width * 0.92f, size.height * 0.90f)
        )
    }
}

@Composable
private fun GlowingSplashProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0.02f, 1f)
    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(CftxColors.CardElevated)
                .border(0.8.dp, CftxColors.Border, RoundedCornerShape(50))
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val barHeight = 4.dp.toPx()
            val topY = (size.height - barHeight) / 2f
            val fillWidth = (size.width * clamped).coerceAtLeast(barHeight)

            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        CftxColors.AccentPurple,
                        CftxColors.LiqOrange
                    ),
                    startX = 0f,
                    endX = fillWidth
                ),
                topLeft = Offset(0f, topY),
                size = Size(fillWidth, barHeight),
                cornerRadius = CornerRadius(barHeight, barHeight)
            )

            // Glowing leading orb
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFE4B5),
                        CftxColors.LiqOrange.copy(alpha = 0.55f),
                        Color.Transparent
                    ),
                    center = Offset(fillWidth, size.height / 2f),
                    radius = 9.dp.toPx()
                ),
                radius = 9.dp.toPx(),
                center = Offset(fillWidth, size.height / 2f)
            )
            drawCircle(
                color = Color(0xFFFFF4DC),
                radius = 2.6.dp.toPx(),
                center = Offset(fillWidth, size.height / 2f)
            )
        }
    }
}
