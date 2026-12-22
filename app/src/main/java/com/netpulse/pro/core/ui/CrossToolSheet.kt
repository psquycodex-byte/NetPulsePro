package com.netpulse.pro.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.pro.core.model.CrossToolAction
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.SurfaceDark
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary

private data class SheetToolItem(
    val title: String,
    val icon: ImageVector,
    val action: CrossToolAction
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrossToolBottomSheet(
    target: CrossToolTarget,
    onDismiss: () -> Unit,
    onSelectAction: (CrossToolAction) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val value = target.value
    val mac = target.mac ?: if (target.isBssid) value else ""

    val items = buildList {
        if (!target.isBssid) {
            add(SheetToolItem("Ping", Icons.Default.NetworkPing, CrossToolAction.Ping(value)))
            add(SheetToolItem("Quét Port", Icons.Default.Radar, CrossToolAction.PortScan(value)))
            add(SheetToolItem("Traceroute", Icons.Default.Route, CrossToolAction.Traceroute(value)))
            add(SheetToolItem("Whois", Icons.Default.Dns, CrossToolAction.Whois(value)))
            add(SheetToolItem("SSL / HTTP", Icons.Default.Security, CrossToolAction.SslHttp(value)))
            add(SheetToolItem("SSH", Icons.Default.Terminal, CrossToolAction.Ssh(value)))
            add(SheetToolItem("SNMP", Icons.Default.Lan, CrossToolAction.Snmp(value)))
            add(SheetToolItem("Mở Web", Icons.Default.OpenInBrowser, CrossToolAction.OpenWeb(value)))
        }
        if (mac.isNotBlank() && mac != "—") {
            add(SheetToolItem("Wake-on-LAN", Icons.Default.PowerSettingsNew, CrossToolAction.WakeOnLan(mac)))
        }
        if (target.isBssid || mac.isNotBlank()) {
            add(SheetToolItem("Đồng hồ bíp", Icons.Default.GraphicEq, CrossToolAction.SignalMeter(if (target.isBssid) value else mac)))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "THAO TÁC NHANH",
                style = MaterialTheme.typography.labelMedium,
                color = CyanAccent,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            MonoText(
                text = target.label,
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            if (target.label != target.value) {
                MonoText(text = target.value, color = TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(items) { item ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceVariantDark)
                            .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                            .clickable {
                                onDismiss()
                                onSelectAction(item.action)
                            }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = CyanAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.title,
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}
