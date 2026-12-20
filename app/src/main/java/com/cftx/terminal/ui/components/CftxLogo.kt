package com.cftx.terminal.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cftx.terminal.R
import com.cftx.terminal.ui.theme.CftxColors

/**
 * Renders logo_x.jpg with either seamless radial edge fade (hero splash/login)
 * or compact rounded badge framing (top bar).
 */
@Composable
fun CftxLogo(
    size: Dp,
    modifier: Modifier = Modifier,
    softEdgeBlend: Boolean = true,
    showAmbientGlow: Boolean = false
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (showAmbientGlow) {
            Box(
                modifier = Modifier
                    .size(size * 1.25f)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                CftxColors.AccentPurple.copy(alpha = 0.28f),
                                CftxColors.LiqOrange.copy(alpha = 0.10f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        val imageModifier = if (softEdgeBlend) {
            Modifier
                .size(size)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.radialGradient(
                            0.0f to Color.Black,
                            0.62f to Color.Black,
                            0.94f to Color.Transparent,
                            1.0f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        } else {
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
        }

        Image(
            painter = painterResource(id = R.drawable.logo_x),
            contentDescription = "Crypto Futures Terminal X Logo",
            contentScale = ContentScale.Crop,
            modifier = imageModifier
        )
    }
}
