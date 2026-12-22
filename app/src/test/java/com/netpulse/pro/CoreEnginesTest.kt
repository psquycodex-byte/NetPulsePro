package com.netpulse.pro

import com.netpulse.pro.core.data.AssetRepository
import com.netpulse.pro.core.data.local.HeatmapSampleEntity
import com.netpulse.pro.core.model.WifiApInfo
import com.netpulse.pro.core.model.WifiBand
import com.netpulse.pro.core.network.ChannelRatingEngine
import com.netpulse.pro.core.network.CidrCalculator
import com.netpulse.pro.core.network.IdwHeatmapEngine
import com.netpulse.pro.core.network.PingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreEnginesTest {

    @Test
    fun cidrCalculator_standardClassC() {
        val info = CidrCalculator.calculate("192.168.1.42", 24)
        assertNotNull(info)
        info!!
        assertEquals("255.255.255.0", info.subnetMask)
        assertEquals("192.168.1.0", info.networkAddress)
        assertEquals("192.168.1.255", info.broadcastAddress)
        assertEquals("192.168.1.1", info.firstUsableHost)
        assertEquals("192.168.1.254", info.lastUsableHost)
        assertEquals(254L, info.usableHosts)
        assertEquals("C", info.ipClass)
    }

    @Test
    fun cidrCalculator_invalidIpReturnsNull() {
        assertNull(CidrCalculator.calculate("999.1.1.1", 24))
    }

    @Test
    fun ouiLookup_vendorAndRandomizedMac() {
        val map = mapOf(
            "000C42" to "MikroTik",
            "1868CB" to "Hikvision Digital"
        )
        assertEquals("MikroTik", AssetRepository.lookupVendorFromMap(map, "00:0c:42:aa:bb:cc"))
        assertEquals("Hikvision Digital", AssetRepository.lookupVendorFromMap(map, "18-68-CB-11-22-33"))
        assertEquals("MAC ngẫu nhiên (Riêng tư)", AssetRepository.lookupVendorFromMap(map, "DA:11:22:33:44:55"))
    }

    @Test
    fun channelRating_prefersCleanChannel() {
        val aps = listOf(
            WifiApInfo("Busy1", "AA:00:00:00:00:01", -45, 2412, 2412, 1, 20, WifiBand.BAND_2_4, "Wi-Fi 6", "", "TP-Link"),
            WifiApInfo("Busy2", "AA:00:00:00:00:02", -48, 2412, 2412, 1, 20, WifiBand.BAND_2_4, "Wi-Fi 6", "", "TP-Link"),
            WifiApInfo("Mid6", "AA:00:00:00:00:03", -55, 2437, 2437, 6, 20, WifiBand.BAND_2_4, "Wi-Fi 5", "", "Asus")
        )
        val best = ChannelRatingEngine.recommendBestChannel(aps, WifiBand.BAND_2_4)
        assertNotNull(best)
        assertEquals(11, best!!.channel)
        assertTrue(best.scoreStars >= 4.0)
    }

    @Test
    fun idwHeatmap_exactAndInterpolated() {
        val samples = listOf(
            HeatmapSampleEntity(xFraction = 0.2f, yFraction = 0.2f, rssiDbm = -45, ssid = "A", bssid = "01"),
            HeatmapSampleEntity(xFraction = 0.8f, yFraction = 0.8f, rssiDbm = -85, ssid = "A", bssid = "01")
        )
        val exact = IdwHeatmapEngine.interpolateRssi(0.2f, 0.2f, samples)
        assertNotNull(exact)
        assertEquals(-45f, exact!!, 0.1f)

        val mid = IdwHeatmapEngine.interpolateRssi(0.5f, 0.5f, samples)
        assertNotNull(mid)
        assertEquals(-65f, mid!!, 0.5f)
    }

    @Test
    fun pingParser_extractsRttAndTtl() {
        val line = "64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=14.6 ms"
        val sample = PingEngine.parsePingLine(line, seq = 1, host = "1.1.1.1")
        assertNotNull(sample)
        assertEquals(14.6, sample!!.rttMs!!, 0.001)
        assertEquals(57, sample.ttl)
    }
}
