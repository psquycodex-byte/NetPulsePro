package com.netpulse.pro.feature.lan

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.snmp4j.CommunityTarget
import org.snmp4j.PDU
import org.snmp4j.Snmp
import org.snmp4j.mp.SnmpConstants
import org.snmp4j.smi.GenericAddress
import org.snmp4j.smi.OID
import org.snmp4j.smi.OctetString
import org.snmp4j.smi.VariableBinding
import org.snmp4j.transport.DefaultUdpTransportMapping
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Properties

object AdminToolsEngine {

    /**
     * Sends a real Wake-on-LAN Magic Packet to UDP port 9 (broadcast).
     */
    suspend fun sendWakeOnLan(macAddress: String, broadcastIp: String = "255.255.255.255", port: Int = 9): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanHex = macAddress.replace(":", "").replace("-", "").replace(".", "").trim()
                require(cleanHex.length == 12) { "Địa chỉ MAC không hợp lệ (cần 12 ký tự hex)." }
                val macBytes = ByteArray(6) { i ->
                    cleanHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                val packet = ByteArray(6 + 16 * 6)
                for (i in 0 until 6) packet[i] = 0xFF.toByte()
                for (i in 1..16) System.arraycopy(macBytes, 0, packet, i * 6, 6)

                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val addr = InetAddress.getByName(broadcastIp.ifBlank { "255.255.255.255" })
                    sock.send(DatagramPacket(packet, packet.size, addr, port))
                }
                "Đã gửi Magic Packet (102 bytes) tới $macAddress qua $broadcastIp:$port"
            }
        }

    /**
     * Real SNMP v1/v2c GET using SNMP4J.
     */
    suspend fun snmpGet(
        host: String,
        community: String = "public",
        oidStr: String = "1.3.6.1.2.1.1.1.0",
        versionV2c: Boolean = true
    ): Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val transport = DefaultUdpTransportMapping()
            val snmp = Snmp(transport)
            transport.listen()
            try {
                val target = CommunityTarget().apply {
                    setCommunity(OctetString(community))
                    address = GenericAddress.parse("udp:${host.trim()}/161")
                    retries = 1
                    timeout = 2500
                    version = if (versionV2c) SnmpConstants.version2c else SnmpConstants.version1
                }
                val pdu = PDU().apply {
                    add(VariableBinding(OID(oidStr.trim())))
                    type = PDU.GET
                }
                val response = snmp.get(pdu, target)?.response
                    ?: throw IllegalStateException("Timeout: thiết bị không phản hồi SNMP (UDP 161).")
                if (response.errorStatus != PDU.noError) {
                    throw IllegalStateException("SNMP Error: ${response.errorStatusText}")
                }
                response.variableBindings.map { it.oid.toString() to it.variable.toString() }
            } finally {
                runCatching { snmp.close() }
                runCatching { transport.close() }
            }
        }
    }

    /**
     * Real SNMP Walk (GETNEXT loop capped at maxRows).
     */
    suspend fun snmpWalk(
        host: String,
        community: String = "public",
        rootOidStr: String = "1.3.6.1.2.1.1",
        maxRows: Int = 25
    ): Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val transport = DefaultUdpTransportMapping()
            val snmp = Snmp(transport)
            transport.listen()
            val out = mutableListOf<Pair<String, String>>()
            try {
                val target = CommunityTarget().apply {
                    setCommunity(OctetString(community))
                    address = GenericAddress.parse("udp:${host.trim()}/161")
                    retries = 1
                    timeout = 2000
                    version = SnmpConstants.version2c
                }
                val rootOid = OID(rootOidStr.trim())
                var currentOid = rootOid
                repeat(maxRows) {
                    val pdu = PDU().apply {
                        add(VariableBinding(currentOid))
                        type = PDU.GETNEXT
                    }
                    val resp = snmp.send(pdu, target)?.response ?: return@repeat
                    val vb = resp.variableBindings.firstOrNull() ?: return@repeat
                    if (!vb.oid.startsWith(rootOid)) return@repeat
                    out.add(vb.oid.toString() to vb.variable.toString())
                    currentOid = vb.oid
                }
                out
            } finally {
                runCatching { snmp.close() }
                runCatching { transport.close() }
            }
        }
    }

    val SNMP_PRESET_OIDS = listOf(
        "sysDescr" to "1.3.6.1.2.1.1.1.0",
        "sysUpTime" to "1.3.6.1.2.1.1.3.0",
        "sysName" to "1.3.6.1.2.1.1.5.0",
        "ifNumber" to "1.3.6.1.2.1.2.1.0",
        "System Walk" to "1.3.6.1.2.1.1"
    )
}

/**
 * Interactive SSH Shell wrapper using JSch.
 */
class SshClientSession {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var output: OutputStream? = null

    suspend fun connect(
        host: String,
        port: Int,
        username: String,
        password: String,
        onOutput: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val jsch = JSch()
            val s = jsch.getSession(username.trim(), host.trim(), port)
            s.setPassword(password)
            val config = Properties().apply { put("StrictHostKeyChecking", "no") }
            s.setConfig(config)
            s.connect(7000)
            val ch = s.openChannel("shell") as ChannelShell
            val input: InputStream = ch.inputStream
            output = ch.outputStream
            ch.connect(5000)
            session = s
            channel = ch

            onOutput("[Kết nối SSH thành công tới $username@$host:$port]\n")
            val buf = ByteArray(4096)
            while (ch.isConnected && !ch.isClosed) {
                if (input.available() > 0) {
                    val read = input.read(buf)
                    if (read > 0) {
                        val clean = stripAnsi(String(buf, 0, read, Charsets.UTF_8))
                        onOutput(clean)
                    }
                } else {
                    Thread.sleep(60)
                }
            }
            onOutput("\n[Phiên SSH đã đóng]\n")
        }
    }

    suspend fun sendCommand(raw: String) = withContext(Dispatchers.IO) {
        runCatching {
            output?.write(raw.toByteArray(Charsets.UTF_8))
            output?.flush()
        }
    }

    fun disconnect() {
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        channel = null
        session = null
        output = null
    }

    private fun stripAnsi(input: String): String =
        input.replace(Regex("\u001B\\[[;\\d]*[ -/]*[@-~]"), "")
}
