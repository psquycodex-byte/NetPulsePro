package com.netpulse.pro.feature.dashboard

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.model.HopStatus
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
import com.netpulse.pro.core.theme.scoreColor
import com.netpulse.pro.core.theme.signalColorForRssi
import com.netpulse.pro.core.theme.signalLabelForRssi
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.GpsDisabledCard
import com.netpulse.pro.core.ui.KeyValueRow
import com.netpulse.pro.core.ui.MetricChip
import com.netpulse.pro.core.ui.MissingPermissionCard
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.SignalBadge
import com.netpulse.pro.core.ui.StatusPill
import com.netpulse.pro.core.ui.WifiDisabledCard
import com.netpulse.pro.core.ui.WifiThrottlingWarningCard
import java.util.Locale

@Composable
fun DashboardScreen(
    onRequestPermissions: () -> Unit,
    onOpenCrossTool: (CrossToolTarget) -> Unit,
    vm: DashboardViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val info = state.netInfo
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "NETPULSE PRO",
                        color = CyanAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "Trạm chẩn đoán mạng hiện trường",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(onClick = { vm.refreshWanAndHops() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Làm mới", tint = CyanAccent)
                }
            }
        }

        // Guidance cards for real hardware state
        if (!state.hasLocationPerm) {
            item { MissingPermissionCard(onRequestPermissions = onRequestPermissions) }
        } else if (!info.isLocationEnabled) {
            item {
                GpsDisabledCard(onOpenLocationSettings = {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                })
            }
        }
        if (!info.isWifiEnabled) {
            item {
                WifiDisabledCard(onOpenWifiSettings = {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                })
            }
        }
        if (state.isThrottleEnabled) {
            item {
                WifiThrottlingWarningCard(onOpenDevSettings = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }
                })
            }
        }

        // Feature 1: Live Network Telemetry Card
        item {
            FlukeCard(borderColor = if (info.isWifi) CyanAccent.copy(alpha = 0.45f) else BorderDark) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = if (info.isWifi) signalColorForRssi(info.rssi) else TextMuted,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = info.ssid,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (info.isWifi) "${info.wifiStandard} • ${signalLabelForRssi(info.rssi)}"
                                else if (info.isCellular) "Kết nối 4G/5G di động"
                                else "Ngoại tuyến",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    if (info.isWifi && info.rssi > -120) {
                        SignalBadge(info.rssi)
                    } else {
                        StatusPill(
                            text = if (info.isConnected) "ONLINE" else "OFFLINE",
                            color = if (info.isConnected) SignalGreen else SignalRed
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricChip(
                        label = "Kênh / Băng thông",
                        value = if (info.channel > 0) "CH ${info.channel} (${info.channelWidthMhz}M)" else "—",
                        modifier = Modifier.weight(1f)
                    )
                    MetricChip(
                        label = "Tần số",
                        value = if (info.frequencyMhz > 0) "${info.frequencyMhz} MHz" else "—",
                        modifier = Modifier.weight(1f)
                    )
                    MetricChip(
                        label = "Tx / Rx",
                        value = if (info.linkSpeedTxMbps > 0) "${info.linkSpeedTxMbps}/${info.linkSpeedRxMbps}" else "—",
                        valueColor = CyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(10.dp))
                KeyValueRow(
                    key = "BSSID",
                    value = info.bssid,
                    onValueClick = if (info.bssid != "—") {
                        { onOpenCrossTool(CrossToolTarget(info.bssid, info.ssid, isBssid = true, mac = info.bssid)) }
                    } else null
                )
                KeyValueRow(
                    key = "IP LAN / Subnet",
                    value = if (info.localIp != "—") "${info.localIp}/${info.prefixLength}" else "—",
                    onValueClick = if (info.localIp != "—") {
                        { onOpenCrossTool(CrossToolTarget(info.localIp, "IP máy (${info.localIp})", isIp = true)) }
                    } else null
                )
                KeyValueRow(
                    key = "Gateway",
                    value = info.gatewayIp,
                    onValueClick = if (info.gatewayIp != "—") {
                        { onOpenCrossTool(CrossToolTarget(info.gatewayIp, "Gateway (${info.gatewayIp})", isIp = true)) }
                    } else null
                )
                KeyValueRow(
                    key = "DNS",
                    value = if (info.dnsServers.isNotEmpty()) info.dnsServers.joinToString(", ") else "—",
                    onValueClick = if (info.dnsServers.isNotEmpty()) {
                        { onOpenCrossTool(CrossToolTarget(info.dnsServers.first(), "DNS (${info.dnsServers.first()})", isIp = true)) }
                    } else null
                )
                KeyValueRow(
                    key = "IP WAN",
                    value = info.wanIp,
                    onValueClick = if (info.wanIp.contains('.')) {
                        { onOpenCrossTool(CrossToolTarget(info.wanIp, "WAN IP (${info.ispName})", isIp = true)) }
                    } else null
                )
                KeyValueRow(key = "ISP / ASN", value = "${info.ispName} (${info.asn})")
            }
        }

        // Feature 2: 3-Hop Parallel Latency Visualizer
        item {
            FlukeCard {
                SectionHeader(
                    title = "Độ trễ 3 chặng trực quan",
                    subtitle = "Điện thoại → Gateway → Hop 2 ISP → 1.1.1.1",
                    trailing = {
                        OutlinedButton(
                            onClick = { vm.checkThreeHopLatency() },
                            enabled = !state.isCheckingHops,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (state.isCheckingHops) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = CyanAccent
                                )
                            } else {
                                Text("Đo lại", fontSize = 11.sp, color = CyanAccent)
                            }
                        }
                    }
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    state.hops.forEachIndexed { idx, hop ->
                        val col = when (hop.status) {
                            HopStatus.GOOD -> SignalGreen
                            HopStatus.WARN -> SignalYellow
                            HopStatus.BAD -> SignalRed
                            else -> TextMuted
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceVariantDark)
                                .border(1.dp, col.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .clickable(enabled = hop.host != "—") {
                                    onOpenCrossTool(CrossToolTarget(hop.host, hop.label, isIp = true))
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(col)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(hop.label, fontSize = 10.sp, color = TextSecondary, maxLines = 1)
                            MonoText(
                                text = hop.rttMs?.let { String.format(Locale.US, "%.1fms", it) } ?: "Timeout",
                                color = col,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            MonoText(
                                text = hop.host,
                                color = TextMuted,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                        if (idx < state.hops.lastIndex) {
                            Icon(
                                imageVector = Icons.Default.ArrowForward,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        // Feature 3: Auto-Audit 1-Tap (60s)
        item {
            FlukeCard(borderColor = CyanAccent.copy(alpha = 0.35f)) {
                SectionHeader(
                    title = "Auto-Audit 1 chạm",
                    subtitle = "5 bài test thật: Nhiễu kênh • Ping • DNS • Speedtest • Bảo mật Router"
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { vm.runAutoAudit() },
                    enabled = !state.isAuditing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (state.isAuditing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = BgDark
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Đang kiểm tra (${state.auditProgressStep}/5)...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Chạy Auto-Audit ngay", fontWeight = FontWeight.Bold)
                    }
                }

                if (state.isAuditing) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.auditProgressStep / 5f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = CyanAccent,
                        trackColor = SurfaceVariantDark
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(state.auditProgressLabel, style = MaterialTheme.typography.bodySmall, color = CyanAccent)
                }

                state.lastAudit?.let { report ->
                    Spacer(Modifier.height(14.dp))
                    val sColor = scoreColor(report.totalScore)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(sColor.copy(alpha = 0.1f))
                            .border(1.dp, sColor.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("ĐIỂM CHẤT LƯỢNG MẠNG", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Bold)
                            Text(
                                text = when {
                                    report.totalScore >= 85 -> "Xuất sắc — Đạt chuẩn nghiệm thu"
                                    report.totalScore >= 65 -> "Khá — Có thể tối ưu thêm"
                                    else -> "Cần xử lý lỗi mạng"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = sColor
                            )
                        }
                        MonoText(
                            text = "${report.totalScore}/100",
                            color = sColor,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    report.steps.forEach { step ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (step.passed) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (step.passed) SignalGreen else SignalYellow,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(top = 2.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(step.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                    MonoText(
                                        text = "${step.score}/${step.maxScore}",
                                        fontSize = 11.sp,
                                        color = if (step.passed) SignalGreen else SignalYellow
                                    )
                                }
                                Text(step.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Khuyến nghị kỹ thuật:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CyanAccent)
                    report.recommendations.forEach { rec ->
                        Text("• $rec", style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.padding(top = 2.dp))
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { vm.saveLastAuditToRoom() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Save, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Lưu kết quả vào Hồ sơ công trình", color = CyanAccent, fontSize = 12.sp)
                    }
                    state.savedMessage?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = SignalGreen)
                    }
                }
            }
        }
    }
}
