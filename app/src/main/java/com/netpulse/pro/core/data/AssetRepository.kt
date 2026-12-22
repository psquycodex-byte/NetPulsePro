package com.netpulse.pro.core.data

import android.content.Context
import com.netpulse.pro.core.model.PortServiceInfo
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

class AssetRepository(private val context: Context) {

    @Volatile
    private var ouiMap: Map<String, String>? = null

    @Volatile
    private var portMap: Map<Int, PortServiceInfo>? = null

    fun loadOuiMap(): Map<String, String> {
        ouiMap?.let { return it }
        val result = HashMap<String, String>(512)
        runCatching {
            context.assets.open("oui_vendors.csv").use { stream ->
                BufferedReader(InputStreamReader(stream)).useLines { lines ->
                    lines.drop(1).forEach { line ->
                        val idx = line.indexOf(',')
                        if (idx > 0) {
                            val prefix = normalizeMacPrefix(line.substring(0, idx).trim())
                            val vendor = line.substring(idx + 1).trim()
                            if (prefix.length == 6 && vendor.isNotEmpty()) {
                                result[prefix] = vendor
                            }
                        }
                    }
                }
            }
        }
        ouiMap = result
        return result
    }

    fun lookupVendor(macOrBssid: String?): String {
        if (macOrBssid.isNullOrBlank()) return "Không rõ"
        val clean = normalizeMacPrefix(macOrBssid)
        if (clean.length < 6) return "Không rõ"
        // Check locally administered MAC (randomized MAC address)
        val firstByte = clean.substring(0, 2).toIntOrNull(16)
        val vendor = loadOuiMap()[clean]
        if (vendor != null) return vendor
        if (firstByte != null && (firstByte and 0x02) != 0) {
            return "MAC ngẫu nhiên (Riêng tư)"
        }
        return "Không rõ"
    }

    fun loadPortServices(): Map<Int, PortServiceInfo> {
        portMap?.let { return it }
        val result = HashMap<Int, PortServiceInfo>(128)
        runCatching {
            val jsonStr = context.assets.open("port_services.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonStr)
            root.keys().forEach { key ->
                val port = key.toIntOrNull() ?: return@forEach
                val obj = root.getJSONObject(key)
                result[port] = PortServiceInfo(
                    port = port,
                    name = obj.optString("name", "TCP-$port"),
                    risk = obj.optString("risk", "LOW"),
                    desc = obj.optString("desc", "")
                )
            }
        }
        portMap = result
        return result
    }

    fun lookupPort(port: Int): PortServiceInfo {
        return loadPortServices()[port] ?: PortServiceInfo(
            port = port,
            name = "Port $port",
            risk = "LOW",
            desc = "Cổng TCP không rõ dịch vụ"
        )
    }

    companion object {
        fun normalizeMacPrefix(mac: String): String {
            return mac.replace(":", "")
                .replace("-", "")
                .replace(".", "")
                .uppercase(Locale.ROOT)
                .take(6)
        }

        fun lookupVendorFromMap(ouiMap: Map<String, String>, mac: String): String {
            val clean = normalizeMacPrefix(mac)
            if (clean.length < 6) return "Không rõ"
            ouiMap[clean]?.let { return it }
            val firstByte = clean.substring(0, 2).toIntOrNull(16)
            if (firstByte != null && (firstByte and 0x02) != 0) {
                return "MAC ngẫu nhiên (Riêng tư)"
            }
            return "Không rõ"
        }
    }
}
