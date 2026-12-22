package com.netpulse.pro.core.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NetPulseDao {
    // LAN Devices
    @Query("SELECT * FROM lan_devices ORDER BY isGateway DESC, ip ASC")
    fun observeLanDevices(): Flow<List<LanDeviceEntity>>

    @Query("SELECT * FROM lan_devices")
    suspend fun getAllLanDevices(): List<LanDeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLanDevices(devices: List<LanDeviceEntity>)

    @Query("UPDATE lan_devices SET isTrusted = 1")
    suspend fun markAllLanDevicesTrusted()

    @Query("UPDATE lan_devices SET isTrusted = :trusted WHERE ip = :ip")
    suspend fun setDeviceTrusted(ip: String, trusted: Boolean)

    @Query("DELETE FROM lan_devices")
    suspend fun clearLanDevices()

    // Project Sites
    @Query("SELECT * FROM project_sites ORDER BY updatedAtMs DESC")
    fun observeProjectSites(): Flow<List<ProjectSiteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSite(site: ProjectSiteEntity): Long

    @Update
    suspend fun updateSite(site: ProjectSiteEntity)

    @Delete
    suspend fun deleteSite(site: ProjectSiteEntity)

    // Audit Records
    @Query("SELECT * FROM audit_records ORDER BY createdAtMs DESC")
    fun observeAuditRecords(): Flow<List<AuditRecordEntity>>

    @Query("SELECT * FROM audit_records WHERE siteId = :siteId ORDER BY createdAtMs DESC")
    suspend fun getAuditsForSite(siteId: Long): List<AuditRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditRecord(record: AuditRecordEntity): Long

    @Delete
    suspend fun deleteAuditRecord(record: AuditRecordEntity)

    // Watched Hosts
    @Query("SELECT * FROM watched_hosts ORDER BY id ASC")
    fun observeWatchedHosts(): Flow<List<WatchedHostEntity>>

    @Query("SELECT * FROM watched_hosts WHERE isEnabled = 1")
    suspend fun getEnabledWatchedHosts(): List<WatchedHostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchedHost(host: WatchedHostEntity): Long

    @Update
    suspend fun updateWatchedHost(host: WatchedHostEntity)

    @Delete
    suspend fun deleteWatchedHost(host: WatchedHostEntity)

    // Host Events
    @Query("SELECT * FROM host_events ORDER BY timestampMs DESC LIMIT 200")
    fun observeHostEvents(): Flow<List<HostEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHostEvent(event: HostEventEntity)

    @Query("DELETE FROM host_events")
    suspend fun clearHostEvents()

    // SSH Profiles
    @Query("SELECT * FROM ssh_profiles ORDER BY lastUsedMs DESC")
    fun observeSshProfiles(): Flow<List<SshProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSshProfile(profile: SshProfileEntity)

    @Delete
    suspend fun deleteSshProfile(profile: SshProfileEntity)

    // Cell Logs
    @Query("SELECT * FROM cell_logs ORDER BY timestampMs DESC LIMIT 500")
    fun observeCellLogs(): Flow<List<CellLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCellLog(log: CellLogEntity)

    @Query("DELETE FROM cell_logs")
    suspend fun clearCellLogs()

    // Heatmap Samples
    @Query("SELECT * FROM heatmap_samples ORDER BY timestampMs ASC")
    fun observeHeatmapSamples(): Flow<List<HeatmapSampleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHeatmapSample(sample: HeatmapSampleEntity)

    @Query("DELETE FROM heatmap_samples")
    suspend fun clearHeatmapSamples()
}
