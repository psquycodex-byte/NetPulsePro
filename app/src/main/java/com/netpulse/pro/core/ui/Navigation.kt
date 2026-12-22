package com.netpulse.pro.core.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.ui.graphics.vector.ImageVector
import com.netpulse.pro.core.model.CrossToolAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Tổng quan", Icons.Default.Dashboard),
    RF("rf", "Đo sóng RF", Icons.Default.WifiFind),
    SPEED("speed", "Tốc độ", Icons.Default.Speed),
    LAN("lan", "LAN & QT", Icons.Default.Lan),
    PROJECTS("projects", "Công trình", Icons.Default.FolderCopy)
}

/**
 * Coordinates cross-tool handoff requests across the 5 main tabs.
 */
object CrossToolBus {
    private val _pendingAction = MutableStateFlow<CrossToolAction?>(null)
    val pendingAction: StateFlow<CrossToolAction?> = _pendingAction.asStateFlow()

    fun emit(action: CrossToolAction) {
        _pendingAction.value = action
    }

    fun consume() {
        _pendingAction.value = null
    }
}
