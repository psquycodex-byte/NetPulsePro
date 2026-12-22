package com.netpulse.pro.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val NetPulseDarkScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = BgDark,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanAccent,
    secondary = SignalGreen,
    onSecondary = BgDark,
    tertiary = SignalYellow,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = TextSecondary,
    outline = BorderDark,
    outlineVariant = BorderDark,
    error = SignalRed,
    onError = BgDark
)

@Composable
fun NetPulseProTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NetPulseDarkScheme,
        typography = NetPulseTypography,
        content = content
    )
}
