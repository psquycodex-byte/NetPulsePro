package com.netpulse.pro.core.theme

import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B0F17)
val SurfaceDark = Color(0xFF131A26)
val SurfaceVariantDark = Color(0xFF192232)
val BorderDark = Color(0xFF1E293B)
val CyanAccent = Color(0xFF00E5FF)
val CyanDim = Color(0xFF00B8D4)
val CyanContainer = Color(0xFF082E3A)

val SignalGreen = Color(0xFF00E676)
val SignalYellow = Color(0xFFFFD600)
val SignalOrange = Color(0xFFFF9100)
val SignalRed = Color(0xFFFF5252)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

val GraphPalette = listOf(
    Color(0xFF00E5FF),
    Color(0xFF00E676),
    Color(0xFFFFD600),
    Color(0xFFFF6E40),
    Color(0xFFB388FF),
    Color(0xFF40C4FF),
    Color(0xFFFF4081),
    Color(0xFF69F0AE),
    Color(0xFFFFAB40),
    Color(0xFF80D8FF),
    Color(0xFFEA80FC),
    Color(0xFFC6FF00)
)

fun signalColorForRssi(rssi: Int): Color = when {
    rssi > -55 -> SignalGreen
    rssi >= -70 -> SignalYellow
    rssi >= -75 -> SignalOrange
    else -> SignalRed
}

fun signalLabelForRssi(rssi: Int): String = when {
    rssi > -55 -> "Rất mạnh"
    rssi >= -65 -> "Tốt"
    rssi >= -70 -> "Khá"
    rssi >= -75 -> "Trung bình"
    else -> "Yếu"
}

fun scoreColor(score: Int): Color = when {
    score >= 80 -> SignalGreen
    score >= 55 -> SignalYellow
    else -> SignalRed
}
