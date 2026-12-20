package com.cftx.terminal.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CftxDarkColorScheme = darkColorScheme(
    primary = CftxColors.AccentPurple,
    onPrimary = CftxColors.TextPrimary,
    primaryContainer = CftxColors.AccentPurpleDark,
    onPrimaryContainer = CftxColors.TextPrimary,
    secondary = CftxColors.LongGreen,
    onSecondary = CftxColors.Background,
    secondaryContainer = CftxColors.LongGreenSurface,
    onSecondaryContainer = CftxColors.LongGreen,
    tertiary = CftxColors.LiqOrange,
    onTertiary = CftxColors.Background,
    error = CftxColors.ShortRed,
    onError = CftxColors.TextPrimary,
    background = CftxColors.Background,
    onBackground = CftxColors.TextPrimary,
    surface = CftxColors.Card,
    onSurface = CftxColors.TextPrimary,
    surfaceVariant = CftxColors.CardElevated,
    onSurfaceVariant = CftxColors.TextSecondary,
    outline = CftxColors.Border,
    outlineVariant = CftxColors.BorderSubtle
)

@Composable
fun CftxTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CftxDarkColorScheme,
        typography = CftxTypography,
        content = content
    )
}
