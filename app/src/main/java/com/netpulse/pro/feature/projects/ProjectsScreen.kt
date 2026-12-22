package com.netpulse.pro.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.theme.scoreColor
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectsScreen(
    vm: ProjectsViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val hosts by vm.watchedHosts.collectAsState()
    val events by vm.hostEvents.collectAsState()
    val sites by vm.sites.collectAsState()
    val audits by vm.audits.collectAsState()
    val lanDevices by vm.lanDevices.collectAsState()
    val context = LocalContext.current
    val sdf = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    var newHostName by remember { mutableStateOf("") }
    var newHostTarget by remember { mutableStateOf("") }
    var newSiteName by remember { mutableStateOf("") }
    var newCustomer by remember { mutableStateOf("") }
    var newAddress by remember { mutableStateOf("") }
    var newTech by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDark),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column {
                Text("CÔNG TRÌNH, GIÁM SÁT & BÁO CÁO", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Host Watcher 24/7 • Hồ sơ khách hàng • Xuất PDF / CSV", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        // Feature 24: Host Watcher 24/7
        item {
            FlukeCard(borderColor = if (state.isWatcherRunning) SignalGreen.copy(alpha = 0.5f) else com.netpulse.pro.core.theme.BorderDark) {
                SectionHeader(
                    title = "Giám sát 24/7 (Host Watcher)",
                    subtitle = "ForegroundService (dataSync) • Đẩy cảnh báo ngay khi rớt mạng"
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.toggleWatcherService() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isWatcherRunning) SignalRed else SignalGreen,
                        contentColor = BgDark
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(if (state.isWatcherRunning) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isWatcherRunning) "Dừng giám sát nền" else "Bật Host Watcher 24/7", fontWeight = FontWeight.Bold)
                }
                state.statusMessage?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = CyanAccent)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newHostName, { newHostName = it }, label = { Text("Tên", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(newHostTarget, { newHostTarget = it }, label = { Text("IP/Domain", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1.4f))
                    IconButton(onClick = {
                        vm.addWatchedHost(newHostName, newHostTarget, "PING", 30)
                        newHostName = ""
                        newHostTarget = ""
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Thêm Host", tint = CyanAccent)
                    }
                }
            }
        }

        items(hosts, key = { it.id }) { h ->
            FlukeCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(h.name, fontWeight = FontWeight.Bold, color = TextPrimary)
                        MonoText("${h.target} • mỗi ${h.intervalSec}s", fontSize = 11.sp, color = TextSecondary)
                        h.lastRttMs?.let { MonoText("RTT: ${String.format(Locale.US, "%.1f ms", it)}", fontSize = 10.sp, color = CyanAccent) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = when (h.lastStatusUp) {
                                true -> "UP"
                                false -> "DOWN"
                                null -> "CHỜ"
                            },
                            color = when (h.lastStatusUp) {
                                true -> SignalGreen
                                false -> SignalRed
                                null -> TextMuted
                            }
                        )
                        IconButton(onClick = { vm.deleteWatchedHost(h) }) {
                            Icon(Icons.Default.Delete, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Feature 25: Project Sites & PDF/CSV Export
        item {
            FlukeCard(borderColor = CyanAccent.copy(alpha = 0.4f)) {
                SectionHeader(title = "Xuất báo cáo nghiệm thu", subtitle = "${audits.size} biên bản Audit/Speedtest • ${lanDevices.size} thiết bị LAN")
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val file = ReportExporter.exportPdfReport(context, sites.firstOrNull(), audits, lanDevices)
                            ReportExporter.shareFile(context, file, "application/pdf", "Chia sẻ báo cáo PDF")
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Xuất PDF", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val file = ReportExporter.exportLanCsv(context, lanDevices)
                            ReportExporter.shareFile(context, file, "text/csv", "Chia sẻ CSV thiết bị LAN")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.TableChart, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Xuất CSV LAN", color = CyanAccent, fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            FlukeCard {
                SectionHeader(title = "Tạo hồ sơ công trình mới")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(newSiteName, { newSiteName = it }, label = { Text("Tên công trình / trạm", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(newCustomer, { newCustomer = it }, label = { Text("Khách hàng", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(newTech, { newTech = it }, label = { Text("Kỹ thuật viên", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(newAddress, { newAddress = it }, label = { Text("Địa chỉ", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        vm.addSite(newSiteName, newCustomer, newAddress, newTech)
                        newSiteName = ""; newCustomer = ""; newAddress = ""; newTech = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                    shape = RoundedCornerShape(8.dp)
                ) { Text("Lưu hồ sơ công trình", fontWeight = FontWeight.Bold) }
            }
        }

        items(sites, key = { it.id }) { s ->
            FlukeCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("${s.customer} • ${s.technician}", style = MaterialTheme.typography.bodySmall, color = CyanAccent)
                        if (s.address.isNotBlank()) Text(s.address, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    IconButton(onClick = { vm.deleteSite(s) }) {
                        Icon(Icons.Default.Delete, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (audits.isNotEmpty()) {
            item { SectionHeader(title = "Lịch sử Auto-Audit & Speedtest") }
            items(audits.take(10), key = { it.id }) { a ->
                FlukeCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(a.ssid.ifBlank { "Mạng" }, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text("${sdf.format(Date(a.createdAtMs))} • ${a.ispName}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            if (a.downloadMbps > 0) {
                                MonoText("DL ${String.format(Locale.US, "%.1f", a.downloadMbps)} / UL ${String.format(Locale.US, "%.1f", a.uploadMbps)} Mbps • Bloat ${a.bufferbloatGrade}", fontSize = 10.sp, color = CyanAccent)
                            }
                        }
                        MonoText("${a.score}/100", color = scoreColor(a.score), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (events.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Nhật ký sự kiện Up/Down",
                    trailing = {
                        IconButton(onClick = { vm.clearHostEvents() }) {
                            Icon(Icons.Default.Delete, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                )
            }
            items(events.take(15), key = { it.id }) { ev ->
                FlukeCard(borderColor = if (ev.isUp) SignalGreen.copy(0.4f) else SignalRed.copy(0.5f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(ev.message, fontSize = 12.sp, color = if (ev.isUp) SignalGreen else SignalRed, modifier = Modifier.weight(1f))
                        MonoText(sdf.format(Date(ev.timestampMs)), fontSize = 10.sp, color = TextMuted)
                    }
                }
            }
        }
    }
}
