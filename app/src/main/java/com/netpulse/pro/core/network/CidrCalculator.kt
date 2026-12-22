package com.netpulse.pro.core.network

import com.netpulse.pro.core.model.SubnetInfo
import java.net.InetAddress

object CidrCalculator {

    fun calculate(ipInput: String, prefixInput: Int): SubnetInfo? {
        val parts = ipInput.trim().split(".")
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull() ?: return null }
        if (octets.any { it !in 0..255 }) return null
        val prefix = prefixInput.coerceIn(0, 32)

        val ipInt = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
        val maskInt = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val wildcardInt = maskInt.inv()
        val networkInt = ipInt and maskInt
        val broadcastInt = networkInt or wildcardInt

        val totalAddresses = 1L shl (32 - prefix)
        val usableHosts = when (prefix) {
            32 -> 1L
            31 -> 2L
            else -> (totalAddresses - 2L).coerceAtLeast(0L)
        }
        val firstUsable = when (prefix) {
            32, 31 -> networkInt
            else -> networkInt + 1
        }
        val lastUsable = when (prefix) {
            32, 31 -> broadcastInt
            else -> broadcastInt - 1
        }

        val ipClass = when (octets[0]) {
            in 1..126 -> "A"
            127 -> "Loopback"
            in 128..191 -> "B"
            in 192..223 -> "C"
            in 224..239 -> "D (Multicast)"
            else -> "E (Reserved)"
        }

        return SubnetInfo(
            ip = intToIp(ipInt),
            prefixLength = prefix,
            subnetMask = intToIp(maskInt),
            wildcardMask = intToIp(wildcardInt),
            networkAddress = intToIp(networkInt),
            broadcastAddress = intToIp(broadcastInt),
            firstUsableHost = intToIp(firstUsable),
            lastUsableHost = intToIp(lastUsable),
            totalAddresses = totalAddresses,
            usableHosts = usableHosts,
            ipClass = ipClass,
            binaryMask = (31 downTo 0).joinToString("") { bit ->
                val b = if (((maskInt ushr bit) and 1) == 1) "1" else "0"
                if (bit % 8 == 0 && bit != 0) "$b." else b
            }
        )
    }

    fun ipToInt(ip: String): Int? {
        val parts = ip.trim().split(".")
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull() ?: return null }
        if (octets.any { it !in 0..255 }) return null
        return (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
    }

    fun intToIp(value: Int): String {
        return "${(value ushr 24) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 8) and 0xFF}.${value and 0xFF}"
    }

    fun subnetMaskToPrefix(mask: String): Int {
        val maskInt = ipToInt(mask) ?: return 24
        return Integer.bitCount(maskInt)
    }

    fun prefixToSubnetMask(prefix: Int): String {
        val p = prefix.coerceIn(0, 32)
        val maskInt = if (p == 0) 0 else (-1 shl (32 - p))
        return intToIp(maskInt)
    }

    /**
     * Generates host IPs to scan inside the given subnet (capped at maxHosts for /16 or bigger).
     */
    fun enumerateHosts(ip: String, prefix: Int, maxHosts: Int = 254): List<String> {
        val effectivePrefix = prefix.coerceAtLeast(22)
        val info = calculate(ip, effectivePrefix) ?: return emptyList()
        val start = (ipToInt(info.firstUsableHost) ?: return emptyList()).toLong() and 0xFFFFFFFFL
        val end = (ipToInt(info.lastUsableHost) ?: return emptyList()).toLong() and 0xFFFFFFFFL
        val list = ArrayList<String>(minOf((end - start + 1).toInt(), maxHosts))
        var current = start
        while (current <= end && list.size < maxHosts) {
            list.add(intToIp(current.toInt()))
            current++
        }
        return list
    }

    fun isValidIpv4(ip: String): Boolean = ipToInt(ip) != null

    fun isPrivateIpv4(ip: String): Boolean {
        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return false
        return addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress
    }

    fun intToIpLittleEndian(ipAddress: Int): String {
        return "${ipAddress and 0xFF}.${(ipAddress shr 8) and 0xFF}.${(ipAddress shr 16) and 0xFF}.${(ipAddress shr 24) and 0xFF}"
    }
}
