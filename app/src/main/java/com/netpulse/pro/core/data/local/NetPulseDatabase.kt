package com.netpulse.pro.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LanDeviceEntity::class,
        ProjectSiteEntity::class,
        AuditRecordEntity::class,
        WatchedHostEntity::class,
        HostEventEntity::class,
        SshProfileEntity::class,
        CellLogEntity::class,
        HeatmapSampleEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NetPulseDatabase : RoomDatabase() {
    abstract fun dao(): NetPulseDao

    companion object {
        @Volatile
        private var INSTANCE: NetPulseDatabase? = null

        fun getInstance(context: Context): NetPulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NetPulseDatabase::class.java,
                    "netpulse_pro.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
