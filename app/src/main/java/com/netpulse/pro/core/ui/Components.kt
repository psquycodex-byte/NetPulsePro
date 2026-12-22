package com.netpulse.pro.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.MonoFont
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.SurfaceDark
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.theme.signalColorForRssi

@Composable
fun FlukeCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderDark,
    backgroundColor: Color = SurfaceDark,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val clickableMod = if (onClick != null) modifier.clickable { onClick() } else modifier
    Surface(
        modifier = clickableMod.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            content = content
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = CyanAccent,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    fontSize: TextUnit = 13.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    maxLines: Int = 1
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontFamily = MonoFont,
        fontSize = fontSize,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontFamily = MonoFont,
            fontFeatureSettings = "tnum"
        )
    )
}

@Composable
fun MetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
    onClick: (() -> Unit)? = null
) {
    val mod = if (onClick != null) modifier.clickable { onClick() } else modifier
    Column(
        modifier = mod
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = TextMuted, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        MonoText(text = value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SignalBadge(rssi: Int) {
    val col = signalColorForRssi(rssi)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(col.copy(alpha = 0.14f))
            .border(1.dp, col.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(col)
        )
        Spacer(Modifier.width(5.dp))
        MonoText(text = "$rssi dBm", color = col, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = MonoFont,
            maxLines = 1
        )
    }
}

@Composable
fun ActionGuidanceCard(
    icon: ImageVector,
    title: String,
    message: String,
    buttonLabel: String,
    accentColor: Color = SignalYellow,
    onAction: () -> Unit
) {
    FlukeCard(
        borderColor = accentColor.copy(alpha = 0.55f),
        backgroundColor = accentColor.copy(alpha = 0.08f)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accentColor,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = BgDark
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(buttonLabel, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun WifiThrottlingWarningCard(onOpenDevSettings: () -> Unit) {
    ActionGuidanceCard(
        icon = Icons.Default.Warning,
        title = "Wi-Fi Scan Throttling đang bật",
        message = "Android giới hạn quét Wi-Fi 4 lần / 2 phút. Tắt 'Hạn chế quét Wi-Fi' trong Tùy chọn nhà phát triển để đo sóng và dò kênh thời gian thực mượt hơn.",
        buttonLabel = "Mở Tùy chọn nhà phát triển",
        accentColor = SignalYellow,
        onAction = onOpenDevSettings
    )
}

@Composable
fun MissingPermissionCard(
    onRequestPermissions: () -> Unit
) {
    ActionGuidanceCard(
        icon = Icons.Default.LocationOff,
        title = "Cần cấp quyền Vị trí & Wi-Fi",
        message = "Android yêu cầu quyền Vị trí chính xác để đọc SSID, BSSID, kết quả quét kênh Wi-Fi và thông số sóng 4G/5G.",
        buttonLabel = "Cấp quyền ngay",
        accentColor = CyanAccent,
        onAction = onRequestPermissions
    )
}

@Composable
fun WifiDisabledCard(onOpenWifiSettings: () -> Unit) {
    ActionGuidanceCard(
        icon = Icons.Default.WifiOff,
        title = "Wi-Fi đang tắt",
        message = "Hãy bật Wi-Fi để đo cường độ sóng, phân tích phổ kênh, quét mạng LAN và thực hiện Auto-Audit.",
        buttonLabel = "Mở Cài đặt Wi-Fi",
        accentColor = SignalRed,
        onAction = onOpenWifiSettings
    )
}

@Composable
fun GpsDisabledCard(onOpenLocationSettings: () -> Unit) {
    ActionGuidanceCard(
        icon = Icons.Default.Settings,
        title = "Dịch vụ Vị trí (GPS) đang tắt",
        message = "Bật GPS để Android trả về tên Wi-Fi (SSID), danh sách Access Point lân cận và tọa độ trạm BTS.",
        buttonLabel = "Mở Cài đặt Vị trí",
        accentColor = SignalYellow,
        onAction = onOpenLocationSettings
    )
}

@Composable
fun KeyValueRow(
    key: String,
    value: String,
    valueColor: Color = TextPrimary,
    onValueClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onValueClick != null) Modifier.clickable { onValueClick() } else Modifier)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.width(8.dp))
        MonoText(
            text = value,
            color = if (onValueClick != null) CyanAccent else valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun CompactActionButton(
    label: String,
    icon: ImageVector? = null,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    if (selected) {
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
            shape = RoundedCornerShape(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            border = BorderStroke(1.dp, BorderDark),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
            shape = RoundedCornerShape(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, fontSize = 12.sp, maxLines = 1)
        }
    }
}
