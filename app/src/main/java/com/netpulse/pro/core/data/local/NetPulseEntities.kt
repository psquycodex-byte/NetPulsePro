package com.netpulse.pro.core.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "lan_devices")
data class LanDeviceEntity(
    @PrimaryKey val ip: String,
    val mac: String = "—",
    val hostname: String = "",
    val vendor: String = "Không rõ",
    val openPorts: String = "",
    val isTrusted: Boolean = false,
    val isGateway: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val rttMs: Double = -1.0
)

@Entity(tableName = "project_sites")
data class ProjectSiteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val customer: String,
    val address: String,
    val technician: String,
    val notes: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_records")
data class AuditRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteId: Long? = null,
    val ssid: String,
    val bssid: String,
    val wanIp: String,
    val ispName: String,
    val score: Int,
    val summaryJson: String,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val idlePingMs: Double = 0.0,
    val loadedPingMs: Double = 0.0,
    val bufferbloatGrade: String = "—",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "watched_hosts")
data class WatchedHostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val target: String, // IP, domain or URL
    val mode: String = "PING", // PING or HTTP
    val intervalSec: Int = 30,
    val isEnabled: Boolean = true,
    val lastStatusUp: Boolean? = null,
    val lastRttMs: Double? = null,
    val lastCheckedMs: Long = 0L,
    val consecutiveFailures: Int = 0
)

@Entity(tableName = "host_events")
data class HostEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hostId: Long,
    val hostName: String,
    val target: String,
    val isUp: Boolean,
    val rttMs: Double?,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ssh_profiles")
data class SshProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val lastUsedMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "cell_logs")
data class CellLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val networkType: String,
    val badge: String,
    val operator: String,
    val band: String,
    val pci: Int,
    val enbOrGnb: Long,
    val rsrpDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "heatmap_samples")
data class HeatmapSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteId: Long? = null,
    val xFraction: Float,
    val yFraction: Float,
    val rssiDbm: Int,
    val ssid: String,
    val bssid: String,
    val timestampMs: Long = System.currentTimeMillis()
)
