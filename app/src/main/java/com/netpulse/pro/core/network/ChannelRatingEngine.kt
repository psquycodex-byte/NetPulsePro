package com.netpulse.pro.core.network

import com.netpulse.pro.core.model.ChannelScore
import com.netpulse.pro.core.model.WifiApInfo
import com.netpulse.pro.core.model.WifiBand
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

object ChannelRatingEngine {

    val CHANNELS_2_4 = (1..13).toList()
    val CHANNELS_5 = listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144, 149, 153, 157, 161, 165)
    val CHANNELS_6 = listOf(1, 5, 9, 13, 17, 21, 25, 29, 33, 37, 41, 45, 49, 53, 57, 61, 65, 69, 73, 77, 81, 85, 89, 93)

    fun frequencyToChannel(freqMhz: Int): Int = when {
        freqMhz in 2412..2472 -> (freqMhz - 2407) / 5
        freqMhz == 2484 -> 14
        freqMhz in 5170..5885 -> (freqMhz - 5000) / 5
        freqMhz in 5955..7115 -> (freqMhz - 5950) / 5
        else -> 0
    }

    fun channelToFrequency(channel: Int, band: WifiBand): Int = when (band) {
        WifiBand.BAND_2_4 -> if (channel == 14) 2484 else 2407 + channel * 5
        WifiBand.BAND_5 -> 5000 + channel * 5
        WifiBand.BAND_6 -> 5950 + channel * 5
        WifiBand.ALL -> 2407 + channel * 5
    }

    fun frequencyToBand(freqMhz: Int): WifiBand = when {
        freqMhz in 2400..2500 -> WifiBand.BAND_2_4
        freqMhz in 5000..5900 -> WifiBand.BAND_5
        freqMhz in 5925..7125 -> WifiBand.BAND_6
        else -> WifiBand.BAND_2_4
    }

    /**
     * Free Space Path Loss (FSPL) approximate distance estimation in meters.
     */
    fun estimateDistanceMeters(rssiDbm: Int, freqMhz: Int): Double {
        if (freqMhz <= 0 || rssiDbm >= 0) return 0.0
        val exp = (27.55 - (20.0 * log10(freqMhz.toDouble())) + abs(rssiDbm)) / 20.0
        return 10.0.pow(exp).coerceIn(0.2, 200.0)
    }

    fun rateChannels(aps: List<WifiApInfo>, band: WifiBand): List<ChannelScore> {
        val candidateChannels = when (band) {
            WifiBand.BAND_2_4 -> CHANNELS_2_4
            WifiBand.BAND_5 -> CHANNELS_5
            WifiBand.BAND_6 -> CHANNELS_6
            WifiBand.ALL -> CHANNELS_2_4 + CHANNELS_5
        }
        val filtered = if (band == WifiBand.ALL) aps else aps.filter { it.band == band }

        return candidateChannels.map { ch ->
            val targetBand = if (band == WifiBand.ALL) {
                if (ch <= 14) WifiBand.BAND_2_4 else WifiBand.BAND_5
            } else band
            val targetFreq = channelToFrequency(ch, targetBand)
            var penalty = 0.0
            var sameChannelCount = 0
            var overlappingCount = 0
            var maxRssi = -110

            for (ap in filtered) {
                if (ap.isCurrent) continue
                val apCenter = if (ap.centerFreq0Mhz > 0) ap.centerFreq0Mhz else ap.frequencyMhz
                val apHalfWidth = if (targetBand == WifiBand.BAND_2_4 && ap.channelWidthMhz <= 20) 11.0 else (ap.channelWidthMhz.coerceAtLeast(20) / 2.0)
                val targetHalfWidth = if (targetBand == WifiBand.BAND_2_4) 11.0 else 10.0
                val diff = abs(targetFreq - apCenter).toDouble()
                val overlapSpan = apHalfWidth + targetHalfWidth - diff

                // Normalized signal strength factor (strongly penalizes APs above -65 dBm)
                val rssiNorm = ((ap.rssi + 95).coerceIn(0, 65) / 65.0)
                val powerWeight = rssiNorm * rssiNorm // quadratic mirrors logarithmic dBm impact

                if (ap.channel == ch) {
                    sameChannelCount++
                    maxRssi = maxOf(maxRssi, ap.rssi)
                    penalty += 0.9 + powerWeight * 3.0
                } else if (overlapSpan > 0.0) {
                    overlappingCount++
                    maxRssi = maxOf(maxRssi, ap.rssi)
                    val overlapRatio = (overlapSpan / (targetHalfWidth * 2.0)).coerceIn(0.0, 1.0)
                    // Adjacent channel interference (ACI) on 2.4 GHz corrupts OFDM frames worse than CCI
                    val aciFactor = if (targetBand == WifiBand.BAND_2_4) 1.55 else 0.95
                    penalty += overlapRatio * (0.45 + powerWeight * 2.8) * aciFactor
                }
            }

            // Slight preference for non-overlapping 1, 6, 11 on 2.4 GHz
            if (targetBand == WifiBand.BAND_2_4 && ch !in listOf(1, 6, 11)) {
                penalty += 0.45
            }

            val stars = (5.0 - penalty * 0.68).coerceIn(0.5, 5.0)
            val congestion = (penalty / 7.5).toFloat().coerceIn(0f, 1f)

            ChannelScore(
                channel = ch,
                band = targetBand,
                frequencyMhz = targetFreq,
                apCount = sameChannelCount,
                overlappingCount = overlappingCount,
                maxRssiDbm = if (sameChannelCount + overlappingCount == 0) -100 else maxRssi,
                scoreStars = (stars * 10.0).toInt() / 10.0,
                congestionRatio = congestion
            )
        }
    }

    fun recommendBestChannel(aps: List<WifiApInfo>, band: WifiBand): ChannelScore? {
        val scores = rateChannels(aps, band)
        return when (band) {
            WifiBand.BAND_2_4 -> scores.filter { it.channel in listOf(1, 6, 11) }.maxByOrNull { it.scoreStars }
                ?: scores.maxByOrNull { it.scoreStars }
            else -> scores.maxByOrNull { it.scoreStars }
        }
    }
}
