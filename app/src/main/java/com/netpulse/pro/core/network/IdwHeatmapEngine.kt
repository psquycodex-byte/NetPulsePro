package com.netpulse.pro.core.network

import com.netpulse.pro.core.data.local.HeatmapSampleEntity
import kotlin.math.pow
import kotlin.math.sqrt

object IdwHeatmapEngine {

    /**
     * Inverse Distance Weighting (IDW) interpolation for RSSI dBm at normalized point (x, y).
     */
    fun interpolateRssi(
        x: Float,
        y: Float,
        samples: List<HeatmapSampleEntity>,
        power: Double = 2.0
    ): Float? {
        if (samples.isEmpty()) return null
        var weightedSum = 0.0
        var weightTotal = 0.0

        for (s in samples) {
            val dx = (x - s.xFraction).toDouble()
            val dy = (y - s.yFraction).toDouble()
            val dist = sqrt(dx * dx + dy * dy)
            if (dist < 0.0005) return s.rssiDbm.toFloat()
            val w = 1.0 / dist.pow(power)
            weightedSum += w * s.rssiDbm
            weightTotal += w
        }
        return if (weightTotal > 0.0) (weightedSum / weightTotal).toFloat() else null
    }

    /**
     * Computes an ARGB color matrix for rendering a floorplan heatmap overlay.
     */
    fun buildGrid(
        width: Int,
        height: Int,
        samples: List<HeatmapSampleEntity>,
        power: Double = 2.0,
        alpha: Int = 145
    ): IntArray {
        val pixels = IntArray(width * height)
        if (samples.isEmpty()) return pixels

        for (row in 0 until height) {
            val y = (row + 0.5f) / height.toFloat()
            for (col in 0 until width) {
                val x = (col + 0.5f) / width.toFloat()
                val rssi = interpolateRssi(x, y, samples, power) ?: continue
                pixels[row * width + col] = rssiToArgb(rssi, alpha)
            }
        }
        return pixels
    }

    fun rssiToArgb(rssi: Float, alpha: Int = 150): Int {
        // -40 dBm (strong green) -> -67 dBm (yellow) -> -85 dBm (red)
        val norm = ((rssi + 88f) / 48f).coerceIn(0f, 1f)
        val r: Int
        val g: Int
        val b: Int
        if (norm >= 0.5f) {
            val t = (norm - 0.5f) * 2f // 0 -> yellow, 1 -> green
            r = ((1f - t) * 255f).toInt().coerceIn(0, 255)
            g = 230
            b = (t * 80f).toInt().coerceIn(0, 255)
        } else {
            val t = norm * 2f // 0 -> red, 1 -> yellow
            r = 255
            g = (t * 215f + 20f).toInt().coerceIn(0, 255)
            b = 40
        }
        return (alpha.coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b
    }
}
