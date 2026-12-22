package com.netpulse.pro.feature.rf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.pro.core.data.local.CellLogEntity
import com.netpulse.pro.core.data.local.HeatmapSampleEntity
import com.netpulse.pro.core.model.CellRadioInfo
import com.netpulse.pro.core.model.RoamingEvent
import com.netpulse.pro.core.network.IdwHeatmapEngine
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.theme.signalColorForRssi
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.KeyValueRow
import com.netpulse.pro.core.ui.MetricChip
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CellularMonitorView(
    cells: List<CellRadioInfo>,
    isLogging: Boolean,
    logs: List<CellLogEntity>,
    onToggleLogging: () -> Unit,
    onClearLogs: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlukeCard {
            SectionHeader(
                title = "Sóng di động 4G LTE / 5G NR",
                subtitle = "Đọc trực tiếp từ TelephonyManager • ${cells.size} trạm phát"
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onToggleLogging,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLogging) SignalRed else CyanAccent,
                        contentColor = BgDark
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(if (isLogging) Icons.Default.Stop else Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isLogging) "Dừng ghi log BTS" else "Ghi tuyến BTS + GPS", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onClearLogs, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.Delete, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = "Đã lưu ${logs.size} mẫu trạm BTS trong Room DB.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (cells.isEmpty()) {
            FlukeCard {
                Text(
                    "Không đọc được CellInfo. Hãy kiểm tra SIM đang hoạt động, quyền Vị trí và quyền Điện thoại.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        } else {
            cells.forEach { cell ->
                FlukeCard(borderColor = if (cell.isRegistered) CyanAccent.copy(alpha = 0.55f) else BorderDark) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CellTower, null, tint = if (cell.isRegistered) CyanAccent else TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(cell.operator, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 14.sp)
                                Text(
                                    "${cell.band} • PCI ${cell.pci} • ${if (cell.type == "NR") "gNB" else "eNB"} ${cell.enbOrGnb}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        StatusPill(
                            text = if (cell.isRegistered) "${cell.networkBadge} • SERVING" else "LÂN CẬN",
                            color = if (cell.isRegistered) SignalGreen else TextMuted
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricChip("RSRP", cell.rsrpDbm?.let { "$it dBm" } ?: "—", Modifier.weight(1f), cell.rsrpDbm?.let { signalColorForRssi(it + 30) } ?: TextMuted)
                        MetricChip("RSRQ", cell.rsrqDb?.let { "$it dB" } ?: "—", Modifier.weight(1f))
                        MetricChip("SINR", cell.sinrDb?.let { "$it dB" } ?: "—", Modifier.weight(1f), CyanAccent)
                    }
                    Spacer(Modifier.height(6.dp))
                    KeyValueRow("MCC / MNC / TAC", "${cell.mcc}-${cell.mnc} / ${cell.tac}")
                    KeyValueRow("Cell ID / Sector", "${cell.ci} / #${cell.sector}")
                }
            }
        }
    }
}

@Composable
fun RoamingMonitorView(
    isMonitoring: Boolean,
    currentBssid: String,
    currentRssi: Int,
    currentPingMs: Double?,
    lostCount: Int,
    events: List<RoamingEvent>,
    onToggleMonitor: () -> Unit
) {
    val sdf = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlukeCard(borderColor = if (isMonitoring) CyanAccent.copy(alpha = 0.55f) else BorderDark) {
            SectionHeader(
                title = "Kiểm tra chuyển vùng Mesh (Roaming)",
                subtitle = "Theo dõi BSSID/RSSI chu kỳ 500ms song song Ping liên tục"
            )
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricChip("RSSI", if (currentRssi > -120) "$currentRssi dBm" else "—", Modifier.weight(1f), signalColorForRssi(currentRssi))
                MetricChip("Ping", currentPingMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "Timeout", Modifier.weight(1f), if (currentPingMs != null) CyanAccent else SignalRed)
                MetricChip("Mất gói", "$lostCount", Modifier.weight(1f), if (lostCount > 0) SignalRed else SignalGreen)
            }
            Spacer(Modifier.height(6.dp))
            KeyValueRow("BSSID hiện tại", currentBssid)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onToggleMonitor,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isMonitoring) SignalRed else CyanAccent,
                    contentColor = BgDark
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(if (isMonitoring) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(if (isMonitoring) "Dừng theo dõi Roaming" else "Bắt đầu theo dõi Handover", fontWeight = FontWeight.Bold)
            }
        }

        FlukeCard {
            SectionHeader(title = "Nhật ký Handover (${events.size})")
            Spacer(Modifier.height(6.dp))
            if (events.isEmpty()) {
                Text(
                    "Chưa ghi nhận lần chuyển AP nào. Hãy đi bộ giữa các node Wi-Fi Mesh khi đang bật theo dõi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            } else {
                events.forEach { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceVariantDark)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            MonoText("${ev.fromBssid} → ${ev.toBssid}", fontSize = 11.sp, color = CyanAccent, fontWeight = FontWeight.Bold)
                            Text(
                                "${sdf.format(Date(ev.timestampMs))} • ${ev.fromRssi} → ${ev.toRssi} dBm",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        StatusPill(
                            text = "${ev.downtimeMs}ms / ${ev.lostPackets} pkt",
                            color = if (ev.lostPackets == 0) SignalGreen else if (ev.lostPackets <= 2) SignalYellow else SignalRed
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HeatmapView(
    imageUri: String?,
    samples: List<HeatmapSampleEntity>,
    lastTapStatus: String?,
    onImagePicked: (String) -> Unit,
    onTapPoint: (Float, Float) -> Unit,
    onClearSamples: () -> Unit
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { onImagePicked(it.toString()) }
    }

    val floorplanBitmap = remember(imageUri) {
        imageUri?.let {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(it))?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }
    }

    val heatmapBitmap = remember(samples) {
        if (samples.isEmpty()) return@remember null
        val gridW = 64
        val gridH = 48
        val pixels = IdwHeatmapEngine.buildGrid(gridW, gridH, samples, alpha = 155)
        Bitmap.createBitmap(pixels, gridW, gridH, Bitmap.Config.ARGB_8888)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlukeCard {
            SectionHeader(
                title = "Bản đồ nhiệt mặt bằng (IDW)",
                subtitle = "Nạp ảnh sơ đồ • Chạm trực tiếp lên vị trí đứng để đo RSSI thật"
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { picker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Image, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Chọn ảnh mặt bằng", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onClearSamples, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.Delete, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Xóa (${samples.size})", fontSize = 11.sp, color = TextSecondary)
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0A0F18))
                    .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (size.width > 0 && size.height > 0) {
                                onTapPoint(offset.x / size.width.toFloat(), offset.y / size.height.toFloat())
                            }
                        }
                    }
            ) {
                if (floorplanBitmap != null) {
                    Image(
                        bitmap = floorplanBitmap.asImageBitmap(),
                        contentDescription = "Sơ đồ mặt bằng",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Subtle grid background when no floorplan image selected yet
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 32.dp.toPx()
                        var x = step
                        while (x < size.width) {
                            drawLine(BorderDark, Offset(x, 0f), Offset(x, size.height), 1f)
                            x += step
                        }
                        var y = step
                        while (y < size.height) {
                            drawLine(BorderDark, Offset(0f, y), Offset(size.width, y), 1f)
                            y += step
                        }
                    }
                }

                // IDW Overlay
                heatmapBitmap?.let { bmp ->
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstSize = IntSize(size.width.toInt(), size.height.toInt())
                        )
                    }
                }

                // Sample pins
                Canvas(modifier = Modifier.fillMaxSize()) {
                    samples.forEach { s ->
                        val p = Offset(s.xFraction * size.width, s.yFraction * size.height)
                        drawCircle(Color.Black, radius = 9f, center = p)
                        drawCircle(signalColorForRssi(s.rssiDbm), radius = 6f, center = p)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = lastTapStatus ?: "Mẹo: Chạm vào mặt bằng ít nhất 3 điểm để nội suy lớp phủ nhiệt xanh – vàng – đỏ.",
                style = MaterialTheme.typography.bodySmall,
                color = CyanAccent
            )
        }
    }
}
