package com.netpulse.pro.feature.rf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.pro.core.model.WifiApInfo
import com.netpulse.pro.core.model.WifiBand
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.GraphPalette
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.theme.signalColorForRssi
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ChannelGraphCanvas(
    aps: List<WifiApInfo>,
    band: WifiBand,
    modifier: Modifier = Modifier
) {
    val filtered = if (band == WifiBand.ALL) aps else aps.filter { it.band == band }
    val (minFreq, maxFreq) = when (band) {
        WifiBand.BAND_2_4 -> 2400f to 2484f
        WifiBand.BAND_5 -> 5150f to 5885f
        WifiBand.BAND_6 -> 5925f to 6450f
        WifiBand.ALL -> 2400f to 2484f
    }

    val minDbm = -100f
    val maxDbm = -25f

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF070A10))
            .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        val leftPad = 34.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = size.width - leftPad
        val plotH = size.height - bottomPad

        val textPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#64748B")
            textSize = 9.sp.toPx()
            isAntiAlias = true
        }

        // Horizontal dBm grid
        listOf(-30, -50, -70, -90).forEach { dbm ->
            val y = plotH * (1f - (dbm - minDbm) / (maxDbm - minDbm))
            drawLine(BorderDark, Offset(leftPad, y), Offset(size.width, y), strokeWidth = 1f)
            drawContext.canvas.nativeCanvas.drawText("$dbm", 2f, y + 4f, textPaint)
        }

        // Channel labels
        val labels = when (band) {
            WifiBand.BAND_2_4, WifiBand.ALL -> listOf(1 to 2412f, 6 to 2437f, 11 to 2462f, 13 to 2472f)
            WifiBand.BAND_5 -> listOf(36 to 5180f, 52 to 5260f, 100 to 5500f, 149 to 5745f, 165 to 5825f)
            WifiBand.BAND_6 -> listOf(1 to 5955f, 33 to 6115f, 65 to 6275f, 93 to 6415f)
        }
        labels.forEach { (ch, freq) ->
            val x = leftPad + ((freq - minFreq) / (maxFreq - minFreq)) * plotW
            drawLine(BorderDark.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, plotH), strokeWidth = 1f)
            drawContext.canvas.nativeCanvas.drawText("$ch", x - 6f, size.height - 2f, textPaint)
        }

        // Draw parabolic curves for each AP
        filtered.take(18).forEachIndexed { idx, ap ->
            val color = if (ap.isCurrent) CyanAccent else GraphPalette[idx % GraphPalette.size]
            val center = (if (ap.centerFreq0Mhz > 0) ap.centerFreq0Mhz else ap.frequencyMhz).toFloat()
            val halfW = (ap.channelWidthMhz.coerceAtLeast(20) / 2f)
            val startX = leftPad + (((center - halfW) - minFreq) / (maxFreq - minFreq)) * plotW
            val endX = leftPad + (((center + halfW) - minFreq) / (maxFreq - minFreq)) * plotW
            val peakX = leftPad + ((center - minFreq) / (maxFreq - minFreq)) * plotW
            val clampedRssi = ap.rssi.toFloat().coerceIn(minDbm, maxDbm)
            val peakY = plotH * (1f - (clampedRssi - minDbm) / (maxDbm - minDbm))

            val path = Path().apply {
                moveTo(startX.coerceIn(leftPad, size.width), plotH)
                quadraticTo(peakX.coerceIn(leftPad, size.width), peakY - (plotH - peakY) * 0.45f, endX.coerceIn(leftPad, size.width), plotH)
            }
            drawPath(path, color.copy(alpha = if (ap.isCurrent) 0.25f else 0.10f))
            drawPath(path, color, style = Stroke(width = if (ap.isCurrent) 3.5f else 2f))

            val labelPaint = android.graphics.Paint().apply {
                this.color = android.graphics.Color.rgb(
                    (color.red * 255).toInt(),
                    (color.green * 255).toInt(),
                    (color.blue * 255).toInt()
                )
                textSize = 9.sp.toPx()
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
            }
            drawContext.canvas.nativeCanvas.drawText(
                ap.ssid.take(10),
                peakX.coerceIn(leftPad + 20f, size.width - 20f),
                (peakY - 4f).coerceAtLeast(12f),
                labelPaint
            )
        }
    }
}

@Composable
fun TimeGraphCanvas(
    series: Map<String, List<Pair<Long, Int>>>,
    aps: List<WifiApInfo>,
    modifier: Modifier = Modifier
) {
    val apByBssid = aps.associateBy { it.bssid }
    val minDbm = -100f
    val maxDbm = -25f

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF070A10))
                .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            val leftPad = 34.dp.toPx()
            val plotW = size.width - leftPad
            val plotH = size.height

            val textPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#64748B")
                textSize = 9.sp.toPx()
                isAntiAlias = true
            }

            listOf(-30, -50, -70, -90).forEach { dbm ->
                val y = plotH * (1f - (dbm - minDbm) / (maxDbm - minDbm))
                drawLine(BorderDark, Offset(leftPad, y), Offset(size.width, y), strokeWidth = 1f)
                drawContext.canvas.nativeCanvas.drawText("$dbm", 2f, y + 4f, textPaint)
            }

            series.entries.take(8).forEachIndexed { idx, (bssid, pts) ->
                if (pts.size < 2) return@forEachIndexed
                val isCurrent = apByBssid[bssid]?.isCurrent == true
                val color = if (isCurrent) CyanAccent else GraphPalette[idx % GraphPalette.size]
                val path = Path()
                val stepX = plotW / 59f
                val offsetIndex = (60 - pts.size).coerceAtLeast(0)
                pts.forEachIndexed { pIdx, (_, rssi) ->
                    val x = leftPad + (offsetIndex + pIdx) * stepX
                    val y = plotH * (1f - (rssi.toFloat().coerceIn(minDbm, maxDbm) - minDbm) / (maxDbm - minDbm))
                    if (pIdx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = if (isCurrent) 3.5f else 2f))
            }
        }
        Spacer(Modifier.height(8.dp))
        // Legend
        series.entries.take(6).forEachIndexed { idx, (bssid, pts) ->
            val ap = apByBssid[bssid]
            val col = if (ap?.isCurrent == true) CyanAccent else GraphPalette[idx % GraphPalette.size]
            val lastRssi = pts.lastOrNull()?.second ?: -100
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(col))
                    Spacer(Modifier.width(6.dp))
                    Text(ap?.ssid ?: bssid, fontSize = 12.sp, color = TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    MonoText(bssid, fontSize = 10.sp, color = TextMuted)
                }
                MonoText("$lastRssi dBm", fontSize = 12.sp, color = col, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun SignalMeterView(
    targetAp: WifiApInfo?,
    beepEnabled: Boolean,
    rttSupported: Boolean,
    rttDistanceMeters: Double?,
    onToggleBeep: () -> Unit,
    onRunRtt: () -> Unit
) {
    val rssi = targetAp?.rssi ?: -100
    val norm = ((rssi + 100f) / 70f).coerceIn(0f, 1f)
    val gaugeColor = signalColorForRssi(rssi)

    FlukeCard {
        SectionHeader(
            title = "Đồng hồ kim dò nguồn phát",
            subtitle = targetAp?.let { "${it.ssid} • ${it.bssid}" } ?: "Chưa có Access Point mục tiêu"
        )
        Spacer(Modifier.height(10.dp))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(240.dp, 150.dp)) {
                val strokeW = 20.dp.toPx()
                val arcSize = Size(size.width - strokeW, (size.width - strokeW))
                val topLeft = Offset(strokeW / 2f, 12.dp.toPx())

                // Background arc segments
                drawArc(SignalRed.copy(0.28f), 180f, 60f, false, topLeft, arcSize, style = Stroke(strokeW, cap = StrokeCap.Butt))
                drawArc(SignalYellow.copy(0.28f), 240f, 60f, false, topLeft, arcSize, style = Stroke(strokeW, cap = StrokeCap.Butt))
                drawArc(SignalGreen.copy(0.28f), 300f, 60f, false, topLeft, arcSize, style = Stroke(strokeW, cap = StrokeCap.Butt))

                // Active sweep
                drawArc(gaugeColor, 180f, norm * 180f, false, topLeft, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))

                // Needle
                val cx = size.width / 2f
                val cy = topLeft.y + arcSize.height / 2f
                val needleLen = arcSize.width / 2f - 10.dp.toPx()
                val angleRad = Math.toRadians((180f + norm * 180f).toDouble())
                val ex = cx + (needleLen * cos(angleRad)).toFloat()
                val ey = cy + (needleLen * sin(angleRad)).toFloat()
                drawLine(Color.White, Offset(cx, cy), Offset(ex, ey), strokeWidth = 5f, cap = StrokeCap.Round)
                drawCircle(CyanAccent, radius = 9.dp.toPx(), center = Offset(cx, cy))
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            MonoText(
                text = if (targetAp != null) "$rssi dBm" else "— dBm",
                color = gaugeColor,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold
            )
            val fspl = targetAp?.estimatedDistanceMeters ?: 0.0
            MonoText(
                text = "Khoảng cách ước tính (FSPL): ~${String.format(Locale.US, "%.1f", fspl)} m",
                color = TextSecondary,
                fontSize = 12.sp
            )
            if (rttSupported) {
                MonoText(
                    text = if (rttDistanceMeters != null) "802.11mc RTT: ${String.format(Locale.US, "%.2f", rttDistanceMeters)} m"
                    else if (targetAp?.isRttResponder == true) "AP hỗ trợ 802.11mc RTT"
                    else "Máy có RTT (AP này không bật 802.11mc)",
                    color = CyanAccent,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onToggleBeep,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (beepEnabled) SignalRed else CyanAccent,
                    contentColor = BgDark
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(if (beepEnabled) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (beepEnabled) "Tắt tiếng bíp" else "Bật tiếng bíp dò AP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            if (rttSupported && targetAp?.isRttResponder == true) {
                OutlinedButton(onClick = onRunRtt, shape = RoundedCornerShape(8.dp)) {
                    Text("Đo RTT", color = CyanAccent, fontSize = 12.sp)
                }
            }
        }
    }
}
