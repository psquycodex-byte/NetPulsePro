package com.netpulse.pro.core.network

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.netpulse.pro.core.data.AssetRepository
import com.netpulse.pro.core.model.LiveNetworkInfo
import com.netpulse.pro.core.model.WifiApInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

class NetworkInfoProvider(
    private val context: Context,
    private val assetRepository: AssetRepository
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedWanInfo: Triple<String, String, String>? = null // ip, isp, asn

    @Volatile
    private var cachedWanTimeMs: Long = 0L

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasNearbyWifiPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun isLocationEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    fun isWifiEnabled(): Boolean = runCatching { wifiManager.isWifiEnabled }.getOrDefault(false)

    fun isScanThrottleEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { wifiManager.isScanThrottleEnabled }.getOrDefault(true)
        } else {
            true
        }
    }

    @Suppress("DEPRECATION")
    fun readLiveNetworkInfo(includeCachedWan: Boolean = true): LiveNetworkInfo {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val linkProps: LinkProperties? = activeNetwork?.let { connectivityManager.getLinkProperties(it) }

        val isConnected = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        val wifiInfo: WifiInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (caps?.transportInfo as? WifiInfo) ?: runCatching { wifiManager.connectionInfo }.getOrNull()
        } else {
            runCatching { wifiManager.connectionInfo }.getOrNull()
        }

        val dhcpInfo = runCatching { wifiManager.dhcpInfo }.getOrNull()

        var ssid = "Không kết nối"
        var bssid = "—"
        var rssi = -127
        var freqMhz = 0
        var channel = 0
        var channelWidth = 20
        var wifiStd = "—"
        var txSpeed = 0
        var rxSpeed = 0

        if (isWifi && wifiInfo != null) {
            val rawSsid = wifiInfo.ssid?.removePrefix("\"")?.removeSuffix("\"")
            ssid = when {
                rawSsid.isNullOrBlank() || rawSsid == "<unknown ssid>" -> {
                    if (!hasLocationPermission() || !isLocationEnabled()) "Cần quyền Vị trí/GPS" else "Wi-Fi (Ẩn SSID)"
                }
                else -> rawSsid
            }
            val rawBssid = wifiInfo.bssid
            bssid = if (rawBssid.isNullOrBlank() || rawBssid == "02:00:00:00:00:00") "—" else rawBssid.uppercase()
            rssi = wifiInfo.rssi
            freqMhz = wifiInfo.frequency
            channel = ChannelRatingEngine.frequencyToChannel(freqMhz)
            txSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wifiInfo.txLinkSpeedMbps.takeIf { it > 0 } ?: wifiInfo.linkSpeed
            } else wifiInfo.linkSpeed
            rxSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wifiInfo.rxLinkSpeedMbps.takeIf { it > 0 } ?: wifiInfo.linkSpeed
            } else wifiInfo.linkSpeed

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wifiStd = when (wifiInfo.wifiStandard) {
                    ScanResult.WIFI_STANDARD_LEGACY -> "Wi-Fi 1/2/3 (a/b/g)"
                    ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4 (802.11n)"
                    ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5 (802.11ac)"
                    ScanResult.WIFI_STANDARD_11AX -> if (freqMhz >= 5925) "Wi-Fi 6E (802.11ax)" else "Wi-Fi 6 (802.11ax)"
                    ScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7 (802.11be)"
                    else -> "802.11"
                }
            } else {
                wifiStd = if (freqMhz >= 5000) "Wi-Fi 5+ (5 GHz)" else "Wi-Fi 4 (2.4 GHz)"
            }

            // Try getting current channel width from scanResults matching BSSID
            runCatching {
                val matching = wifiManager.scanResults.firstOrNull { it.BSSID.equals(bssid, ignoreCase = true) }
                if (matching != null) {
                    channelWidth = scanResultWidthMhz(matching)
                }
            }
        } else if (isCellular) {
            ssid = "Mạng di động (4G/5G)"
        }

        // Local IP & prefix from LinkProperties (fallback NetworkInterface)
        var localIp = "—"
        var prefixLen = 24
        linkProps?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.let { la ->
            localIp = la.address.hostAddress ?: "—"
            prefixLen = la.prefixLength
        }
        if (localIp == "—") {
            localIp = getLocalIpv4Fallback() ?: "—"
        }

        val subnetMask = if (localIp != "—") CidrCalculator.prefixToSubnetMask(prefixLen) else "—"

        // Gateway from LinkProperties routes or DhcpInfo
        var gateway = "—"
        linkProps?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.let { route ->
            gateway = route.gateway?.hostAddress ?: "—"
        }
        if (gateway == "—" && dhcpInfo != null && dhcpInfo.gateway != 0) {
            gateway = CidrCalculator.intToIpLittleEndian(dhcpInfo.gateway)
        }

        // DNS servers
        val dnsList = linkProps?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.filter { it.isNotBlank() }
            ?: buildList {
                if (dhcpInfo != null) {
                    if (dhcpInfo.dns1 != 0) add(CidrCalculator.intToIpLittleEndian(dhcpInfo.dns1))
                    if (dhcpInfo.dns2 != 0) add(CidrCalculator.intToIpLittleEndian(dhcpInfo.dns2))
                }
            }

        val wan = if (includeCachedWan) cachedWanInfo else null

        return LiveNetworkInfo(
            isConnected = isConnected,
            isWifi = isWifi,
            isWifiEnabled = isWifiEnabled(),
            isLocationEnabled = isLocationEnabled(),
            isCellular = isCellular,
            ssid = ssid,
            bssid = bssid,
            rssi = rssi,
            frequencyMhz = freqMhz,
            channel = channel,
            channelWidthMhz = channelWidth,
            wifiStandard = wifiStd,
            linkSpeedTxMbps = txSpeed,
            linkSpeedRxMbps = rxSpeed,
            localIp = localIp,
            subnetMask = subnetMask,
            prefixLength = prefixLen,
            gatewayIp = gateway,
            dnsServers = dnsList,
            wanIp = wan?.first ?: if (isConnected) "Đang lấy..." else "Offline",
            ispName = wan?.second ?: if (isConnected) "—" else "Không có Internet",
            asn = wan?.third ?: "—",
            isOfflineFallback = !isConnected,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun fetchWanInfo(forceRefresh: Boolean = false): Triple<String, String, String>? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && cachedWanInfo != null && (now - cachedWanTimeMs) < 60_000L) {
                return@withContext cachedWanInfo
            }

            // Primary: ipwho.is (HTTPS, no key)
            val fromIpWho = runCatching {
                val req = Request.Builder().url("https://ipwho.is/").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    val json = JSONObject(body)
                    if (!json.optBoolean("success", true)) return@use null
                    val ip = json.optString("ip").takeIf { it.isNotBlank() } ?: return@use null
                    val conn = json.optJSONObject("connection")
                    val isp = conn?.optString("isp")?.takeIf { it.isNotBlank() }
                        ?: conn?.optString("org").orEmpty().ifBlank { "Không rõ ISP" }
                    val asn = conn?.optInt("asn", 0)?.takeIf { it > 0 }?.let { "AS$it" } ?: "—"
                    Triple(ip, isp, asn)
                }
            }.getOrNull()

            if (fromIpWho != null) {
                cachedWanInfo = fromIpWho
                cachedWanTimeMs = now
                return@withContext fromIpWho
            }

            // Fallback: api.ipify.org
            val fromIpify = runCatching {
                val req = Request.Builder().url("https://api.ipify.org?format=json").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val ip = JSONObject(resp.body?.string() ?: return@use null).optString("ip")
                    if (ip.isBlank()) null else Triple(ip, "Không rõ ISP", "—")
                }
            }.getOrNull()

            if (fromIpify != null) {
                cachedWanInfo = fromIpify
                cachedWanTimeMs = now
            }
            fromIpify
        }

    @Suppress("DEPRECATION")
    fun triggerWifiScan(): Boolean {
        return runCatching { wifiManager.startScan() }.getOrDefault(false)
    }

    fun getCurrentScanResults(currentBssid: String? = null): List<WifiApInfo> {
        if (!hasLocationPermission()) return emptyList()
        val raw = runCatching { wifiManager.scanResults }.getOrDefault(emptyList())
        val activeBssid = currentBssid ?: readLiveNetworkInfo(includeCachedWan = false).bssid
        return raw.mapNotNull { sr ->
            val bssid = sr.BSSID?.uppercase() ?: return@mapNotNull null
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sr.wifiSsid?.toString()?.removePrefix("\"")?.removeSuffix("\"")?.ifBlank { "<Mạng ẩn>" } ?: "<Mạng ẩn>"
            } else {
                @Suppress("DEPRECATION")
                sr.SSID?.ifBlank { "<Mạng ẩn>" } ?: "<Mạng ẩn>"
            }
            val freq = sr.frequency
            val band = ChannelRatingEngine.frequencyToBand(freq)
            val width = scanResultWidthMhz(sr)
            val centerFreq0 = if (sr.centerFreq0 > 0) sr.centerFreq0 else freq
            val standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                when (sr.wifiStandard) {
                    ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4"
                    ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5"
                    ScanResult.WIFI_STANDARD_11AX -> if (freq >= 5925) "Wi-Fi 6E" else "Wi-Fi 6"
                    ScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7"
                    else -> "Legacy"
                }
            } else if (freq >= 5000) "Wi-Fi 5" else "Wi-Fi 4"

            WifiApInfo(
                ssid = ssid,
                bssid = bssid,
                rssi = sr.level,
                frequencyMhz = freq,
                centerFreq0Mhz = centerFreq0,
                channel = ChannelRatingEngine.frequencyToChannel(freq),
                channelWidthMhz = width,
                band = band,
                standard = standard,
                capabilities = sr.capabilities ?: "",
                vendor = assetRepository.lookupVendor(bssid),
                isCurrent = bssid.equals(activeBssid, ignoreCase = true),
                isRttResponder = sr.is80211mcResponder,
                estimatedDistanceMeters = ChannelRatingEngine.estimateDistanceMeters(sr.level, freq),
                timestampMs = System.currentTimeMillis()
            )
        }.sortedByDescending { it.rssi }
    }

    /**
     * Observes Wi-Fi scan results using Android 14-16 safe RECEIVER_NOT_EXPORTED registration.
     */
    fun observeScanResults(): Flow<List<WifiApInfo>> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                    trySend(getCurrentScanResults())
                }
            }
        }
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        // Emit immediately with currently cached OS results
        trySend(getCurrentScanResults())
        triggerWifiScan()

        awaitClose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun scanResultWidthMhz(sr: ScanResult): Int {
        return when (sr.channelWidth) {
            ScanResult.CHANNEL_WIDTH_20MHZ -> 20
            ScanResult.CHANNEL_WIDTH_40MHZ -> 40
            ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            ScanResult.CHANNEL_WIDTH_160MHZ,
            ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sr.channelWidth == ScanResult.CHANNEL_WIDTH_320MHZ) {
                320
            } else 20
        }
    }

    private fun getLocalIpv4Fallback(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
