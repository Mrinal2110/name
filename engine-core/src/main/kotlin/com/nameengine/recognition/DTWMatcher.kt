package com.nameengine.recognition

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Dynamic Time Warping with a Sakoe-Chiba band and two rolling rows (O(m) memory),
 * so the same code fits the ESP32 (see firmware dtw.cpp).
 */
object DTWMatcher {
    fun frameDistance(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) { val d = a[i] - b[i]; s += d * d }
        return sqrt(s)
    }

    /**
     * Path-length-normalised DTW distance. [bandRatio] limits warping to a fraction of the longer
     * sequence (0.3 ≈ ±30 % tempo change). Returns +Inf if the band makes alignment impossible.
     */
    fun distance(a: Array<FloatArray>, b: Array<FloatArray>, bandRatio: Float = 0.3f): Float {
        require(a.isNotEmpty() && b.isNotEmpty())
        val n = a.size; val m = b.size
        val band = max(abs(n - m), (bandRatio * max(n, m)).toInt()) + 1
        val inf = Float.POSITIVE_INFINITY
        var prev = FloatArray(m + 1) { inf }; var cur = FloatArray(m + 1) { inf }
        prev[0] = 0f
        for (i in 1..n) {
            cur.fill(inf)
            // centre of the band follows the diagonal scaled to the two lengths
            val centre = (i.toLong() * m / n).toInt()
            val lo = max(1, centre - band); val hi = minOf(m, centre + band)
            for (j in lo..hi) {
                val cost = frameDistance(a[i - 1], b[j - 1])
                cur[j] = cost + minOf(prev[j], cur[j - 1], prev[j - 1])
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[m] / (n + m)
    }
}
