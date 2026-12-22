package com.netpulse.pro.core.model

enum class WifiBand(val label: String) {
    ALL("Tất cả"),
    BAND_2_4("2.4 GHz"),
    BAND_5("5 GHz"),
    BAND_6("6 GHz")
}

data class LiveNetworkInfo(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val isWifiEnabled: Boolean = false,
    val isLocationEnabled: Boolean = false,
    val isCellular: Boolean = false,
    val ssid: String = "Không kết nối",
    val bssid: String = "—",
    val rssi: Int = -127,
    val frequencyMhz: Int = 0,
    val channel: Int = 0,
    val channelWidthMhz: Int = 20,
    val wifiStandard: String = "—",
    val linkSpeedTxMbps: Int = 0,
    val linkSpeedRxMbps: Int = 0,
    val localIp: String = "—",
    val subnetMask: String = "—",
    val prefixLength: Int = 24,
    val gatewayIp: String = "—",
    val dnsServers: List<String> = emptyList(),
    val wanIp: String = "—",
    val ispName: String = "—",
    val asn: String = "—",
    val isOfflineFallback: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class WifiApInfo(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    val centerFreq0Mhz: Int,
    val channel: Int,
    val channelWidthMhz: Int,
    val band: WifiBand,
    val standard: String,
    val capabilities: String,
    val vendor: String,
    val isCurrent: Boolean = false,
    val isRttResponder: Boolean = false,
    val estimatedDistanceMeters: Double = 0.0,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ChannelScore(
    val channel: Int,
    val band: WifiBand,
    val frequencyMhz: Int,
    val apCount: Int,
    val overlappingCount: Int,
    val maxRssiDbm: Int,
    val scoreStars: Double,
    val congestionRatio: Float
)

data class HopLatency(
    val label: String,
    val host: String,
    val rttMs: Double?,
    val lossPercent: Double,
    val status: HopStatus
)

enum class HopStatus {
    GOOD, WARN, BAD, UNKNOWN, CHECKING
}

data class PingSample(
    val seq: Int,
    val host: String,
    val rttMs: Double?,
    val ttl: Int?,
    val timestampMs: Long = System.currentTimeMillis(),
    val usedFallbackTcp: Boolean = false
)

data class PingStats(
    val host: String,
    val transmitted: Int = 0,
    val received: Int = 0,
    val minMs: Double = 0.0,
    val avgMs: Double = 0.0,
    val maxMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val lossPercent: Double = 0.0,
    val samples: List<PingSample> = emptyList()
)

data class CellRadioInfo(
    val type: String, // LTE, NR, WCDMA, GSM
    val isRegistered: Boolean,
    val operator: String,
    val mcc: String,
    val mnc: String,
    val band: String,
    val earfcnOrNrarfcn: Int,
    val pci: Int,
    val tac: Int,
    val ci: Long,
    val enbOrGnb: Long,
    val sector: Int,
    val rsrpDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?,
    val networkBadge: String, // 4G, 4G+, 5G NSA, 5G SA
    val timestampMs: Long = System.currentTimeMillis()
)

data class RoamingEvent(
    val id: Long = System.currentTimeMillis(),
    val fromBssid: String,
    val toBssid: String,
    val fromRssi: Int,
    val toRssi: Int,
    val lostPackets: Int,
    val downtimeMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

data class PortServiceInfo(
    val port: Int,
    val name: String,
    val risk: String,
    val desc: String
)

data class AutoAuditStepResult(
    val id: String,
    val title: String,
    val detail: String,
    val score: Int,
    val maxScore: Int,
    val passed: Boolean
)

data class AutoAuditReport(
    val totalScore: Int,
    val steps: List<AutoAuditStepResult>,
    val recommendations: List<String>,
    val timestampMs: Long = System.currentTimeMillis(),
    val ssid: String = "",
    val bssid: String = "",
    val wanIp: String = "",
    val ispName: String = ""
)

data class CrossToolTarget(
    val value: String,
    val label: String = value,
    val isBssid: Boolean = false,
    val isIp: Boolean = false,
    val isDomain: Boolean = false,
    val mac: String? = null
)

sealed class CrossToolAction {
    data class Ping(val host: String) : CrossToolAction()
    data class PortScan(val host: String) : CrossToolAction()
    data class Traceroute(val host: String) : CrossToolAction()
    data class Whois(val target: String) : CrossToolAction()
    data class SslHttp(val target: String) : CrossToolAction()
    data class Ssh(val host: String) : CrossToolAction()
    data class Snmp(val host: String) : CrossToolAction()
    data class WakeOnLan(val mac: String) : CrossToolAction()
    data class OpenWeb(val host: String) : CrossToolAction()
    data class SignalMeter(val bssid: String) : CrossToolAction()
}

data class SubnetInfo(
    val ip: String,
    val prefixLength: Int,
    val subnetMask: String,
    val wildcardMask: String,
    val networkAddress: String,
    val broadcastAddress: String,
    val firstUsableHost: String,
    val lastUsableHost: String,
    val totalAddresses: Long,
    val usableHosts: Long,
    val ipClass: String,
    val binaryMask: String
)
