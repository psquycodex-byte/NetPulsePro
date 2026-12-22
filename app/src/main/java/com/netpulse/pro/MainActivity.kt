package com.netpulse.pro

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.netpulse.pro.core.model.CrossToolAction
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.CyanContainer
import com.netpulse.pro.core.theme.NetPulseProTheme
import com.netpulse.pro.core.theme.SurfaceDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.ui.CrossToolBottomSheet
import com.netpulse.pro.core.ui.CrossToolBus
import com.netpulse.pro.core.ui.MainTab
import com.netpulse.pro.feature.dashboard.DashboardScreen
import com.netpulse.pro.feature.lan.LanScreen
import com.netpulse.pro.feature.projects.ProjectsScreen
import com.netpulse.pro.feature.rf.RfAnalyzerScreen
import com.netpulse.pro.feature.speed.SpeedScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NetPulseProTheme {
                NetPulseRootApp()
            }
        }
    }
}

@Composable
private fun NetPulseRootApp() {
    val context = LocalContext.current
    var currentTab by remember { mutableStateOf(MainTab.DASHBOARD) }
    var crossToolTarget by remember { mutableStateOf<CrossToolTarget?>(null) }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // ViewModels poll real permission state dynamically
    }

    LaunchedEffect(Unit) {
        permLauncher.launch(requiredPermissions)
    }

    val handleCrossToolAction: (CrossToolAction) -> Unit = { action ->
        when (action) {
            is CrossToolAction.OpenWeb -> {
                val url = if (action.host.startsWith("http")) action.host else "http://${action.host}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }
            is CrossToolAction.SignalMeter -> {
                CrossToolBus.emit(action)
                currentTab = MainTab.RF
            }
            is CrossToolAction.Ping, is CrossToolAction.Traceroute -> {
                CrossToolBus.emit(action)
                currentTab = MainTab.SPEED
            }
            is CrossToolAction.PortScan,
            is CrossToolAction.Whois,
            is CrossToolAction.SslHttp,
            is CrossToolAction.Ssh,
            is CrossToolAction.Snmp,
            is CrossToolAction.WakeOnLan -> {
                CrossToolBus.emit(action)
                currentTab = MainTab.LAN
            }
        }
    }

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = {
                            Text(
                                tab.label,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = CyanAccent,
                            selectedTextColor = CyanAccent,
                            indicatorColor = CyanContainer,
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                MainTab.DASHBOARD -> DashboardScreen(
                    onRequestPermissions = { permLauncher.launch(requiredPermissions) },
                    onOpenCrossTool = { crossToolTarget = it }
                )
                MainTab.RF -> RfAnalyzerScreen(
                    onRequestPermissions = { permLauncher.launch(requiredPermissions) },
                    onOpenCrossTool = { crossToolTarget = it }
                )
                MainTab.SPEED -> SpeedScreen(
                    onOpenCrossTool = { crossToolTarget = it }
                )
                MainTab.LAN -> LanScreen(
                    onOpenCrossTool = { crossToolTarget = it }
                )
                MainTab.PROJECTS -> ProjectsScreen()
            }
        }
    }

    crossToolTarget?.let { target ->
        CrossToolBottomSheet(
            target = target,
            onDismiss = { crossToolTarget = null },
            onSelectAction = handleCrossToolAction
        )
    }
}
