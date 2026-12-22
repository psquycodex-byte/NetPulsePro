package com.netpulse.pro.feature.lan

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netpulse.pro.core.model.CrossToolAction
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.MonoFont
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.ui.CompactActionButton
import com.netpulse.pro.core.ui.CrossToolBus
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.KeyValueRow
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.StatusPill
import java.io.File
import java.util.Locale

@Composable
fun LanScreen(
    onOpenCrossTool: (CrossToolTarget) -> Unit,
    vm: LanViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val devices by vm.lanDevices.collectAsState()
    val sshProfiles by vm.sshProfiles.collectAsState()
    val pcap by vm.pcapState.collectAsState()
    val pendingAction by CrossToolBus.pendingAction.collectAsState()
    val context = LocalContext.current

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            vm.startPcapService()
        }
    }

    LaunchedEffect(pendingAction) {
        when (val action = pendingAction) {
            is CrossToolAction.PortScan -> { vm.scanPorts(action.host); CrossToolBus.consume() }
            is CrossToolAction.Whois -> { vm.runWhois(action.target); CrossToolBus.consume() }
            is CrossToolAction.SslHttp -> { vm.runSslInspect(action.target); CrossToolBus.consume() }
            is CrossToolAction.Ssh -> { vm.pivotToSsh(action.host); CrossToolBus.consume() }
            is CrossToolAction.Snmp -> { vm.pivotToSnmp(action.host); CrossToolBus.consume() }
            is CrossToolAction.WakeOnLan -> { vm.pivotToWol(action.mac); CrossToolBus.consume() }
            else -> {}
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDark),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column {
                Text("QUÉT LAN & QUẢN TRỊ", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("LAN • ONVIF • Port Scan • DNS • Whois/SSL • SSH/SNMP/WoL • PCAP", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LanSubTab.entries.forEach { tab ->
                    CompactActionButton(
                        label = tab.label,
                        selected = state.selectedTab == tab,
                        onClick = { vm.selectTab(tab) }
                    )
                }
            }
        }

        when (state.selectedTab) {
            LanSubTab.LAN_SCAN -> {
                item {
                    FlukeCard {
                        SectionHeader(
                            title = "Quét thiết bị LAN & Nhận diện hãng (OUI)",
                            subtitle = "Song song Semaphore(64) • ICMP + TCP + NetBIOS + ARP"
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.scanLan() },
                                enabled = !state.isScanningLan,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(if (state.isScanningLan) "Đang quét ${(state.lanScanProgress * 100).toInt()}%..." else "Quét mạng LAN", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = { vm.trustAllCurrentDevices() }, shape = RoundedCornerShape(8.dp)) {
                                Icon(Icons.Default.VerifiedUser, null, tint = SignalGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Lưu tin cậy", fontSize = 11.sp, color = SignalGreen)
                            }
                        }
                        if (state.isScanningLan) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { state.lanScanProgress },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = CyanAccent,
                                trackColor = SurfaceVariantDark
                            )
                        }
                    }
                }
                if (state.securityFindings.isNotEmpty()) {
                    item {
                        FlukeCard(borderColor = SignalYellow.copy(alpha = 0.5f)) {
                            SectionHeader(title = "Kiểm tra bảo mật Gateway & UPnP")
                            Spacer(Modifier.height(6.dp))
                            state.securityFindings.forEach { f ->
                                val col = when (f.severity) {
                                    "CRITICAL", "HIGH" -> SignalRed
                                    "MEDIUM" -> SignalYellow
                                    else -> SignalGreen
                                }
                                Row(modifier = Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Default.Warning, null, tint = col, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Column {
                                        Text("${f.title} [${f.severity}]", color = col, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Text(f.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
                items(devices, key = { it.ip }) { dev ->
                    val borderCol = when {
                        !dev.isTrusted -> SignalRed
                        dev.isGateway -> CyanAccent.copy(alpha = 0.6f)
                        else -> BorderDark
                    }
                    FlukeCard(
                        borderColor = borderCol,
                        onClick = {
                            onOpenCrossTool(
                                CrossToolTarget(
                                    value = dev.ip,
                                    label = dev.hostname.ifBlank { dev.ip },
                                    isIp = true,
                                    mac = dev.mac.takeIf { it != "—" }
                                )
                            )
                        }
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Devices, null, tint = if (!dev.isTrusted) SignalRed else CyanAccent)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    MonoText(dev.ip, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (!dev.isTrusted) SignalRed else TextPrimary)
                                    if (dev.hostname.isNotBlank()) {
                                        Text(dev.hostname, fontSize = 12.sp, color = TextPrimary)
                                    }
                                    MonoText("${dev.mac} • ${dev.vendor}", fontSize = 10.sp, color = TextSecondary)
                                    if (dev.openPorts.isNotBlank()) {
                                        MonoText("Ports: ${dev.openPorts}", fontSize = 10.sp, color = CyanAccent)
                                    }
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                if (dev.isGateway) StatusPill("GATEWAY", CyanAccent)
                                else if (!dev.isTrusted) StatusPill("THIẾT BỊ LẠ", SignalRed)
                                else StatusPill("TIN CẬY", SignalGreen)
                                if (dev.rttMs >= 0) {
                                    Spacer(Modifier.height(4.dp))
                                    MonoText(String.format(Locale.US, "%.1f ms", dev.rttMs), fontSize = 10.sp, color = TextMuted)
                                }
                            }
                        }
                    }
                }
            }

            LanSubTab.ONVIF -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Dò Camera IP (ONVIF) & IoT (SSDP)", subtitle = "Multicast 239.255.255.250:3702 & 1900")
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.discoverIot() },
                            enabled = !state.isDiscoveringIot,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isDiscoveringIot) "Đang gửi gói multicast..." else "Quét Camera ONVIF / IoT", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                items(state.iotDevices) { dev ->
                    FlukeCard(onClick = { onOpenCrossTool(CrossToolTarget(dev.ip, dev.title, isIp = true)) }) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dev.title, fontWeight = FontWeight.Bold, color = TextPrimary, modifier = Modifier.weight(1f))
                            StatusPill(dev.type, if (dev.type.contains("ONVIF")) CyanAccent else SignalGreen)
                        }
                        MonoText(dev.ip, fontSize = 12.sp, color = CyanAccent)
                        Text(dev.locationOrUrl, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }

            LanSubTab.PORTS -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Fast TCP Port Scanner (NIO)", subtitle = "Quét song song + đọc Banner + tra bảng dịch vụ offline")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.portTarget,
                            onValueChange = vm::updatePortTarget,
                            label = { Text("IP / Hostname mục tiêu", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = state.customPortRange,
                            onValueChange = vm::updateCustomPortRange,
                            label = { Text("Dải cổng (common | top1000 | 80,443,8000-8090)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.scanPorts() },
                            enabled = !state.isScanningPorts,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(if (state.isScanningPorts) "Đang quét ${(state.portScanProgress * 100).toInt()}%..." else "Quét cổng mở", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                items(state.openPorts, key = { it.port }) { p ->
                    val col = when (p.service.risk) {
                        "CRITICAL", "HIGH" -> SignalRed
                        "MEDIUM" -> SignalYellow
                        else -> SignalGreen
                    }
                    FlukeCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MonoText("TCP ${p.port} — ${p.service.name}", fontSize = 13.sp, color = CyanAccent, fontWeight = FontWeight.Bold)
                            StatusPill(p.service.risk, col)
                        }
                        if (p.service.desc.isNotBlank()) Text(p.service.desc, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        if (p.banner.isNotBlank()) MonoText("Banner: ${p.banner}", fontSize = 10.sp, color = TextPrimary)
                    }
                }
            }

            LanSubTab.DNS -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "DNS Lookup & Benchmark (dnsjava)")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.dnsQuery,
                            onValueChange = vm::updateDnsQuery,
                            label = { Text("Domain hoặc IP (cho PTR)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("A", "AAAA", "CNAME", "MX", "TXT", "NS", "PTR").forEach { t ->
                                CompactActionButton(label = t, selected = state.dnsType == t, onClick = { vm.updateDnsType(t) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.runDnsLookup() },
                                enabled = !state.isRunningDns,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("Tra bản ghi", fontWeight = FontWeight.Bold) }
                            OutlinedButton(onClick = { vm.runDnsBenchmark() }, enabled = !state.isRunningDns, shape = RoundedCornerShape(8.dp)) {
                                Text("Benchmark", color = CyanAccent)
                            }
                        }
                        if (state.dnsRecords.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Kết quả (${state.dnsElapsedMs} ms):", fontSize = 11.sp, color = SignalGreen, fontWeight = FontWeight.Bold)
                            state.dnsRecords.forEach { rec ->
                                KeyValueRow("${rec.type} (TTL ${rec.ttl})", rec.value)
                            }
                        }
                        if (state.dnsBenchmarks.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("Bảng xếp hạng DNS nhanh nhất:", fontSize = 11.sp, color = CyanAccent, fontWeight = FontWeight.Bold)
                            state.dnsBenchmarks.forEach { b ->
                                KeyValueRow(
                                    "${b.name} (${b.serverIp})",
                                    b.avgMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "Timeout",
                                    valueColor = if (b == state.dnsBenchmarks.first()) SignalGreen else TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            LanSubTab.WHOIS_SSL -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Whois (TCP 43 / RDAP) & HTTP/SSL Inspector")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.whoisSslTarget,
                            onValueChange = vm::updateWhoisSslTarget,
                            label = { Text("Domain / IP / URL", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.runWhois() },
                                enabled = !state.isRunningWhoisSsl,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("Tra Whois", fontWeight = FontWeight.Bold) }
                            OutlinedButton(onClick = { vm.runSslInspect() }, enabled = !state.isRunningWhoisSsl, modifier = Modifier.weight(1f), shape = RoundedCornerShape(8.dp)) {
                                Text("Kiểm tra SSL/HTTP", color = CyanAccent)
                            }
                        }
                        state.sslReport?.let { r ->
                            Spacer(Modifier.height(10.dp))
                            if (r.error != null) {
                                Text("Lỗi: ${r.error}", color = SignalRed, style = MaterialTheme.typography.bodySmall)
                            } else {
                                KeyValueRow("HTTP Status", "${r.statusCode}")
                                KeyValueRow("Cipher Suite", r.tlsProtocol)
                                KeyValueRow("Issuer", r.certIssuer)
                                KeyValueRow("Hạn chứng chỉ", "${r.certValidTo} (${r.certDaysLeft} ngày)")
                                if (r.certSans.isNotEmpty()) {
                                    Text("SAN: ${r.certSans.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                            }
                        }
                        if (state.whoisOutput.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF070A10))
                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Text(state.whoisOutput.take(2600), fontFamily = MonoFont, fontSize = 10.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }

            LanSubTab.ADMIN -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "SSH Terminal (JSch)")
                        Spacer(Modifier.height(6.dp))
                        if (sshProfiles.isNotEmpty()) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                sshProfiles.take(4).forEach { prof ->
                                    CompactActionButton(label = prof.name, onClick = { vm.applySshProfile(prof) })
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(state.sshHost, vm::updateSshHost, label = { Text("Host", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(2f))
                            OutlinedTextField(state.sshPort, vm::updateSshPort, label = { Text("Port", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(0.8f))
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(state.sshUser, vm::updateSshUser, label = { Text("User", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(state.sshPass, vm::updateSshPass, label = { Text("Password", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.connectOrDisconnectSsh() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = if (state.sshConnected) SignalRed else CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) { Text(if (state.sshConnected) "Ngắt SSH" else "Kết nối SSH", fontWeight = FontWeight.Bold) }
                        if (state.sshOutput.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier.fillMaxWidth().height(160.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF05080D))
                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                            ) {
                                Text(state.sshOutput, fontFamily = MonoFont, fontSize = 10.sp, color = SignalGreen)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(state.sshCommand, vm::updateSshCommand, label = { Text("Lệnh SSH", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                Button(onClick = { vm.submitSshCommand() }, shape = RoundedCornerShape(8.dp)) { Text("Gửi") }
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CompactActionButton("Ctrl+C", onClick = { vm.sendSshRaw("\u0003") })
                                CompactActionButton("Tab", onClick = { vm.sendSshRaw("\t") })
                                CompactActionButton("↑", onClick = { vm.sendSshRaw("\u001b[A") })
                                CompactActionButton("↓", onClick = { vm.sendSshRaw("\u001b[B") })
                            }
                        }
                    }
                }
                item {
                    FlukeCard {
                        SectionHeader(title = "SNMP Get / Walk (SNMP4J v1/v2c)")
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(state.snmpHost, vm::updateSnmpHost, label = { Text("Host IP", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1.5f))
                            OutlinedTextField(state.snmpCommunity, vm::updateSnmpCommunity, label = { Text("Community", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(state.snmpOid, vm::updateSnmpOid, label = { Text("OID", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AdminToolsEngine.SNMP_PRESET_OIDS.forEach { (label, oid) ->
                                CompactActionButton(label, onClick = { vm.updateSnmpOid(oid) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.runSnmpGet() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark), shape = RoundedCornerShape(8.dp)) { Text("SNMP Get") }
                            OutlinedButton(onClick = { vm.runSnmpWalk() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(8.dp)) { Text("SNMP Walk", color = CyanAccent) }
                        }
                        state.snmpError?.let { Text(it, color = SignalRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                        state.snmpResults.forEach { (oid, value) ->
                            KeyValueRow(oid, value)
                        }
                    }
                }
                item {
                    FlukeCard {
                        SectionHeader(title = "Wake-on-LAN (Magic Packet UDP 9)")
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(state.wolMac, vm::updateWolMac, label = { Text("Địa chỉ MAC (VD: AA:BB:CC:DD:EE:FF)", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.sendWol() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = SignalGreen, contentColor = BgDark), shape = RoundedCornerShape(8.dp)) {
                            Text("Gửi gói Wake-on-LAN", fontWeight = FontWeight.Bold)
                        }
                        state.wolMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CyanAccent, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
            }

            LanSubTab.SUBNET -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Máy tính Subnet / CIDR")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.subnetIp,
                            onValueChange = { vm.updateSubnet(it, state.subnetPrefix) },
                            label = { Text("Địa chỉ IPv4", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Prefix: /${state.subnetPrefix}", color = CyanAccent, fontFamily = MonoFont, fontWeight = FontWeight.Bold)
                        Slider(
                            value = state.subnetPrefix.toFloat(),
                            onValueChange = { vm.updateSubnet(state.subnetIp, it.toInt()) },
                            valueRange = 8f..32f
                        )
                        state.subnetInfo?.let { si ->
                            KeyValueRow("Subnet Mask", si.subnetMask)
                            KeyValueRow("Wildcard Mask", si.wildcardMask)
                            KeyValueRow("Network Address", "${si.networkAddress}/${si.prefixLength}")
                            KeyValueRow("Broadcast", si.broadcastAddress)
                            KeyValueRow("Host đầu – cuối", "${si.firstUsableHost} → ${si.lastUsableHost}")
                            KeyValueRow("Tổng IP / Host dùng", "${si.totalAddresses} / ${si.usableHosts}")
                            KeyValueRow("Lớp mạng", si.ipClass)
                            Spacer(Modifier.height(4.dp))
                            MonoText(si.binaryMask, fontSize = 10.sp, color = TextMuted)
                        }
                    }
                }
            }

            LanSubTab.PCAP -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Bắt gói tin không Root (.pcap)", subtitle = "VpnService an toàn • Xuất định dạng đọc trực tiếp trên Wireshark")
                        Spacer(Modifier.height(8.dp))
                        Text(pcap.statusMessage, style = MaterialTheme.typography.bodySmall, color = CyanAccent)
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (pcap.isCapturing) {
                                        vm.stopPcapService()
                                    } else {
                                        val prep = VpnService.prepare(context)
                                        if (prep != null) vpnLauncher.launch(prep) else vm.startPcapService()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (pcap.isCapturing) SignalRed else CyanAccent, contentColor = BgDark),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(if (pcap.isCapturing) "Dừng ghi PCAP" else "Bắt đầu ghi PCAP", fontWeight = FontWeight.Bold)
                            }
                            if (!pcap.lastFilePath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        val f = File(pcap.lastFilePath)
                                        if (f.exists()) {
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/octet-stream"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(send, "Chia sẻ file PCAP"))
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Share, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        KeyValueRow("Số gói đã ghi", "${pcap.packetCount}")
                        KeyValueRow("Dung lượng", "${pcap.totalBytes} bytes")
                    }
                }
                items(pcap.recentPackets) { pkt ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(SurfaceVariantDark).padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MonoText("${pkt.time} [${pkt.protocol}] ${pkt.src} → ${pkt.dst}", fontSize = 10.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        MonoText("${pkt.length}B", fontSize = 10.sp, color = CyanAccent)
                    }
                }
            }
        }
    }
}
