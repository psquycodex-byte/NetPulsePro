package com.netpulse.pro

import android.app.Application
import com.netpulse.pro.core.data.AssetRepository
import com.netpulse.pro.core.data.local.NetPulseDatabase
import com.netpulse.pro.core.network.NetworkInfoProvider
import org.osmdroid.config.Configuration

class NetPulseApp : Application() {

    lateinit var database: NetPulseDatabase
        private set

    lateinit var assetRepository: AssetRepository
        private set

    lateinit var networkInfoProvider: NetworkInfoProvider
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = NetPulseDatabase.getInstance(this)
        assetRepository = AssetRepository(this)
        networkInfoProvider = NetworkInfoProvider(this, assetRepository)

        // Configure OSMDroid user agent for tile requests
        runCatching {
            Configuration.getInstance().userAgentValue = packageName
        }
    }

    companion object {
        lateinit var instance: NetPulseApp
            private set
    }
}
