package com.netpulse.pro.feature.lan

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.core.data.local.LanDeviceEntity
import com.netpulse.pro.core.data.local.SshProfileEntity
import com.netpulse.pro.core.model.SubnetInfo
import com.netpulse.pro.core.network.CidrCalculator
import com.netpulse.pro.core.network.DnsBenchmarkResult
import com.netpulse.pro.core.network.DnsEngine
import com.netpulse.pro.core.network.DnsRecordEntry
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LanSubTab(val label: String) {
    LAN_SCAN("Quét LAN"),
    ONVIF("Camera/IoT"),
    PORTS("Port Scan"),
    DNS("DNS"),
    WHOIS_SSL("Whois/SSL"),
    ADMIN("SSH/SNMP/WoL"),
    SUBNET("Subnet"),
    PCAP("PCAP")
}

data class LanUiState(
    val selectedTab: LanSubTab = LanSubTab.LAN_SCAN,
    // LAN Scan
    val isScanningLan: Boolean = false,
    val lanScanProgress: Float = 0f,
    val securityFindings: List<SecurityFinding> = emptyList(),
    // ONVIF / IoT
    val isDiscoveringIot: Boolean = false,
    val iotDevices: List<DiscoveredIotDevice> = emptyList(),
    // Port Scanner
    val portTarget: String = "",
    val customPortRange: String = "common",
    val isScanningPorts: Boolean = false,
    val portScanProgress: Float = 0f,
    val openPorts: List<OpenPortResult> = emptyList(),
    // DNS
    val dnsQuery: String = "google.com",
    val dnsType: String = "A",
    val dnsServer: String = "",
    val dnsElapsedMs: Long = 0,
    val dnsRecords: List<DnsRecordEntry> = emptyList(),
    val dnsBenchmarks: List<DnsBenchmarkResult> = emptyList(),
    val isRunningDns: Boolean = false,
    // Whois / SSL
    val whoisSslTarget: String = "cloudflare.com",
    val whoisOutput: String = "",
    val sslReport: HttpSslReport? = null,
    val isRunningWhoisSsl: Boolean = false,
    // SSH / SNMP / WoL
    val sshHost: String = "",
    val sshPort: String = "22",
    val sshUser: String = "admin",
    val sshPass: String = "",
    val sshConnected: Boolean = false,
    val sshOutput: String = "",
    val sshCommand: String = "",
    val snmpHost: String = "",
    val snmpCommunity: String = "public",
    val snmpOid: String = "1.3.6.1.2.1.1.1.0",
    val snmpResults: List<Pair<String, String>> = emptyList(),
    val snmpError: String? = null,
    val wolMac: String = "",
    val wolMessage: String? = null,
    // Subnet
    val subnetIp: String = "192.168.1.10",
    val subnetPrefix: Int = 24,
    val subnetInfo: SubnetInfo? = CidrCalculator.calculate("192.168.1.10", 24)
)

class LanViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetPulseApp
    private val dao = app.database.dao()
    private val assets = app.assetRepository
    private val provider = app.networkInfoProvider

    private val _state = MutableStateFlow(LanUiState())
    val state: StateFlow<LanUiState> = _state.asStateFlow()

    val lanDevices = dao.observeLanDevices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sshProfiles = dao.observeSshProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pcapState = PcapVpnService.captureState

    private var sshSession: SshClientSession? = null
    private var sshJob: Job? = null

    init {
        val info = provider.readLiveNetworkInfo(includeCachedWan = false)
        val gw = info.gatewayIp.takeIf { it != "—" } ?: "192.168.1.1"
        _state.update {
            it.copy(
                portTarget = gw,
                sshHost = gw,
                snmpHost = gw,
                subnetIp = info.localIp.takeIf { ip -> ip != "—" } ?: "192.168.1.10",
                subnetPrefix = info.prefixLength,
                subnetInfo = CidrCalculator.calculate(
                    info.localIp.takeIf { ip -> ip != "—" } ?: "192.168.1.10",
                    info.prefixLength
                )
            )
        }
    }

    fun selectTab(tab: LanSubTab) = _state.update { it.copy(selectedTab = tab) }

    // 16 & 17. LAN Scan + Snapshot + Router Security Audit
    fun scanLan() {
        if (_state.value.isScanningLan) return
        viewModelScope.launch {
            _state.update { it.copy(isScanningLan = true, lanScanProgress = 0f) }
            val info = provider.readLiveNetworkInfo(includeCachedWan = false)
            if (info.localIp == "—") {
                _state.update { it.copy(isScanningLan = false) }
                return@launch
            }
            val trusted = dao.getAllLanDevices().filter { it.isTrusted }.map { it.ip }.toSet()
            val devices = LanScannerEngine.scanSubnet(
                localIp = info.localIp,
                prefixLength = info.prefixLength,
                gatewayIp = info.gatewayIp,
                assetRepository = assets,
                previousTrustedIps = trusted
            ) { done, total ->
                _state.update { it.copy(lanScanProgress = done.toFloat() / total.coerceAtLeast(1)) }
            }
            dao.clearLanDevices()
            if (devices.isNotEmpty()) dao.upsertLanDevices(devices)
            val findings = LanScannerEngine.auditRouterSecurity(info.gatewayIp)
            _state.update { it.copy(isScanningLan = false, lanScanProgress = 1f, securityFindings = findings) }
        }
    }

    fun trustAllCurrentDevices() {
        viewModelScope.launch { dao.markAllLanDevicesTrusted() }
    }

    fun toggleDeviceTrust(device: LanDeviceEntity) {
        viewModelScope.launch { dao.setDeviceTrusted(device.ip, !device.isTrusted) }
    }

    // 18. ONVIF & SSDP
    fun discoverIot() {
        if (_state.value.isDiscoveringIot) return
        viewModelScope.launch {
            _state.update { it.copy(isDiscoveringIot = true, iotDevices = emptyList()) }
            val found = DiscoveryAndPortEngine.discoverOnvifAndSsdp()
            _state.update { it.copy(isDiscoveringIot = false, iotDevices = found) }
        }
    }

    // 19. Port Scanner
    fun updatePortTarget(v: String) = _state.update { it.copy(portTarget = v) }
    fun updateCustomPortRange(v: String) = _state.update { it.copy(customPortRange = v) }

    fun scanPorts(forceHost: String? = null) {
        val target = (forceHost ?: _state.value.portTarget).trim()
        if (target.isEmpty() || _state.value.isScanningPorts) return
        if (forceHost != null) {
            _state.update { it.copy(portTarget = forceHost, selectedTab = LanSubTab.PORTS) }
        }
        val ports = parsePortList(_state.value.customPortRange)
        viewModelScope.launch {
            _state.update { it.copy(isScanningPorts = true, portScanProgress = 0f, openPorts = emptyList()) }
            val results = DiscoveryAndPortEngine.scanPorts(target, ports, assets) { done, total ->
                _state.update { it.copy(portScanProgress = done.toFloat() / total.coerceAtLeast(1)) }
            }
            _state.update { it.copy(isScanningPorts = false, portScanProgress = 1f, openPorts = results) }
        }
    }

    private fun parsePortList(spec: String): List<Int> {
        val s = spec.trim().lowercase()
        if (s.isBlank() || s == "common") return DiscoveryAndPortEngine.COMMON_PORTS
        if (s == "top1000") return (1..1000).toList()
        val set = linkedSetOf<Int>()
        s.split(",").forEach { part ->
            val p = part.trim()
            if (p.contains("-")) {
                val bounds = p.split("-")
                val a = bounds.getOrNull(0)?.toIntOrNull()
                val b = bounds.getOrNull(1)?.toIntOrNull()
                if (a != null && b != null) {
                    for (i in a.coerceIn(1, 65535)..minOf(b.coerceIn(1, 65535), a + 2000)) {
                        set.add(i)
                    }
                }
            } else {
                p.toIntOrNull()?.takeIf { it in 1..65535 }?.let { set.add(it) }
            }
        }
        return if (set.isEmpty()) DiscoveryAndPortEngine.COMMON_PORTS else set.toList()
    }

    // 20. DNS
    fun updateDnsQuery(v: String) = _state.update { it.copy(dnsQuery = v) }
    fun updateDnsType(v: String) = _state.update { it.copy(dnsType = v) }
    fun updateDnsServer(v: String) = _state.update { it.copy(dnsServer = v) }

    fun runDnsLookup() {
        viewModelScope.launch {
            _state.update { it.copy(isRunningDns = true, dnsRecords = emptyList()) }
            val res = DnsEngine.lookup(_state.value.dnsQuery, _state.value.dnsType, _state.value.dnsServer.ifBlank { null })
            res.onSuccess { (entries, ms) ->
                _state.update { it.copy(isRunningDns = false, dnsRecords = entries, dnsElapsedMs = ms) }
            }.onFailure {
                _state.update { it.copy(isRunningDns = false, dnsElapsedMs = 0) }
            }
        }
    }

    fun runDnsBenchmark() {
        viewModelScope.launch {
            _state.update { it.copy(isRunningDns = true) }
            val ispDns = provider.readLiveNetworkInfo(includeCachedWan = false).dnsServers.firstOrNull()
            val results = DnsEngine.benchmark(ispDns)
            _state.update { it.copy(isRunningDns = false, dnsBenchmarks = results) }
        }
    }

    // 21. Whois & SSL
    fun updateWhoisSslTarget(v: String) = _state.update { it.copy(whoisSslTarget = v) }

    fun runWhois(forceTarget: String? = null) {
        val target = (forceTarget ?: _state.value.whoisSslTarget).trim()
        if (forceTarget != null) _state.update { it.copy(whoisSslTarget = forceTarget, selectedTab = LanSubTab.WHOIS_SSL) }
        viewModelScope.launch {
            _state.update { it.copy(isRunningWhoisSsl = true, whoisOutput = "Đang truy vấn WHOIS...") }
            val out = WhoisSslEngine.queryWhois(target)
            _state.update { it.copy(isRunningWhoisSsl = false, whoisOutput = out) }
        }
    }

    fun runSslInspect(forceTarget: String? = null) {
        val target = (forceTarget ?: _state.value.whoisSslTarget).trim()
        if (forceTarget != null) _state.update { it.copy(whoisSslTarget = forceTarget, selectedTab = LanSubTab.WHOIS_SSL) }
        viewModelScope.launch {
            _state.update { it.copy(isRunningWhoisSsl = true, sslReport = null) }
            val report = WhoisSslEngine.inspectHttpSsl(target)
            _state.update { it.copy(isRunningWhoisSsl = false, sslReport = report) }
        }
    }

    // 22. SSH
    fun updateSshHost(v: String) = _state.update { it.copy(sshHost = v) }
    fun updateSshPort(v: String) = _state.update { it.copy(sshPort = v) }
    fun updateSshUser(v: String) = _state.update { it.copy(sshUser = v) }
    fun updateSshPass(v: String) = _state.update { it.copy(sshPass = v) }
    fun updateSshCommand(v: String) = _state.update { it.copy(sshCommand = v) }

    fun pivotToSsh(host: String) = _state.update { it.copy(sshHost = host, selectedTab = LanSubTab.ADMIN) }
    fun pivotToSnmp(host: String) = _state.update { it.copy(snmpHost = host, selectedTab = LanSubTab.ADMIN) }
    fun pivotToWol(mac: String) = _state.update { it.copy(wolMac = mac, selectedTab = LanSubTab.ADMIN) }

    fun connectOrDisconnectSsh() {
        if (_state.value.sshConnected) {
            sshSession?.disconnect()
            sshJob?.cancel()
            _state.update { it.copy(sshConnected = false) }
            return
        }
        val s = _state.value
        val port = s.sshPort.toIntOrNull() ?: 22
        val session = SshClientSession()
        sshSession = session
        _state.update { it.copy(sshConnected = true, sshOutput = "Đang kết nối tới ${s.sshUser}@${s.sshHost}:$port...\n") }
        sshJob = viewModelScope.launch {
            dao.upsertSshProfile(
                SshProfileEntity(name = "${s.sshUser}@${s.sshHost}", host = s.sshHost, port = port, username = s.sshUser)
            )
            val res = session.connect(s.sshHost, port, s.sshUser, s.sshPass) { chunk ->
                _state.update { cur -> cur.copy(sshOutput = (cur.sshOutput + chunk).takeLast(6000)) }
            }
            res.onFailure { err ->
                _state.update { cur -> cur.copy(sshOutput = cur.sshOutput + "\n[Lỗi SSH: ${err.message}]\n") }
            }
            _state.update { it.copy(sshConnected = false) }
        }
    }

    fun sendSshRaw(raw: String) {
        viewModelScope.launch {
            sshSession?.sendCommand(raw)
        }
    }

    fun submitSshCommand() {
        val cmd = _state.value.sshCommand
        sendSshRaw(cmd + "\n")
        _state.update { it.copy(sshCommand = "") }
    }

    fun applySshProfile(profile: SshProfileEntity) {
        _state.update { it.copy(sshHost = profile.host, sshPort = profile.port.toString(), sshUser = profile.username) }
    }

    // SNMP
    fun updateSnmpHost(v: String) = _state.update { it.copy(snmpHost = v) }
    fun updateSnmpCommunity(v: String) = _state.update { it.copy(snmpCommunity = v) }
    fun updateSnmpOid(v: String) = _state.update { it.copy(snmpOid = v) }

    fun runSnmpGet() {
        viewModelScope.launch {
            _state.update { it.copy(snmpError = null, snmpResults = emptyList()) }
            val s = _state.value
            AdminToolsEngine.snmpGet(s.snmpHost, s.snmpCommunity, s.snmpOid)
                .onSuccess { rows -> _state.update { it.copy(snmpResults = rows) } }
                .onFailure { err -> _state.update { it.copy(snmpError = err.message) } }
        }
    }

    fun runSnmpWalk() {
        viewModelScope.launch {
            _state.update { it.copy(snmpError = null, snmpResults = emptyList()) }
            val s = _state.value
            AdminToolsEngine.snmpWalk(s.snmpHost, s.snmpCommunity, s.snmpOid)
                .onSuccess { rows -> _state.update { it.copy(snmpResults = rows) } }
                .onFailure { err -> _state.update { it.copy(snmpError = err.message) } }
        }
    }

    // Wake-on-LAN
    fun updateWolMac(v: String) = _state.update { it.copy(wolMac = v) }

    fun sendWol() {
        viewModelScope.launch {
            AdminToolsEngine.sendWakeOnLan(_state.value.wolMac)
                .onSuccess { msg -> _state.update { it.copy(wolMessage = msg) } }
                .onFailure { err -> _state.update { it.copy(wolMessage = "Lỗi: ${err.message}") } }
        }
    }

    // Subnet Calculator
    fun updateSubnet(ip: String, prefix: Int) {
        _state.update { it.copy(subnetIp = ip, subnetPrefix = prefix, subnetInfo = CidrCalculator.calculate(ip, prefix)) }
    }

    // PCAP Service control
    fun startPcapService() {
        val intent = Intent(app, PcapVpnService::class.java).apply { action = PcapVpnService.ACTION_START }
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopPcapService() {
        val intent = Intent(app, PcapVpnService::class.java).apply { action = PcapVpnService.ACTION_STOP }
        app.startService(intent)
    }

    override fun onCleared() {
        super.onCleared()
        sshSession?.disconnect()
        sshJob?.cancel()
    }
}
