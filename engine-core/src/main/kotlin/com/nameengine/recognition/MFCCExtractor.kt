package com.nameengine.recognition

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * MFCC front end. The firmware port (firmware/.../mfcc.cpp) implements exactly the same steps and
 * constants, and the host test checks both produce matching features for the same audio.
 *
 * Steps: pre-emphasis -> 25 ms Hamming frames every 10 ms -> 512-pt FFT power spectrum ->
 * 26 triangular mel filters (20 Hz .. 7600 Hz) -> log -> DCT-II (13 coeffs, orthonormal) ->
 * sinusoidal liftering (L=22). Cepstral mean normalisation is applied per utterance by [normalize].
 */
class MFCCExtractor(
    val sampleRate: Int = 16000,
    val frameMs: Int = 25,
    val hopMs: Int = 10,
    val numCoeffs: Int = 13,
    val numFilters: Int = 26,
    val fftSize: Int = 512,
    val lowHz: Double = 20.0,
    val highHz: Double = 7600.0,
    val preEmphasis: Float = 0.97f,
    val lifter: Int = 22,
    /**
     * Log compression floor relative to the utterance's loudest frame (dB). Clamps the low-energy
     * mel bins that noise fills in, so clean templates and noisy calls look alike. null = off.
     */
    val dynamicRangeDb: Float? = 30f,
    /** Drop c0 (overall loudness); DTW then compares spectral shape only. */
    val dropC0: Boolean = true,
) {
    /** Number of values per output frame. */
    val dim get() = if (dropC0) numCoeffs - 1 else numCoeffs
    val frameLen = sampleRate * frameMs / 1000
    val hopLen = sampleRate * hopMs / 1000

    private val window = FloatArray(frameLen) { (0.54 - 0.46 * cos(2 * PI * it / (frameLen - 1))).toFloat() }
    private val melBank: Array<FloatArray> = buildMelBank()
    private val dct: Array<FloatArray> = Array(numCoeffs) { k ->
        val scale = if (k == 0) sqrt(1.0 / numFilters) else sqrt(2.0 / numFilters)
        FloatArray(numFilters) { n -> (scale * cos(PI * k * (n + 0.5) / numFilters)).toFloat() }
    }
    private val lift = FloatArray(numCoeffs) { if (lifter <= 0) 1f else (1 + lifter / 2.0 * sin(PI * it / lifter)).toFloat() }

    private fun hzToMel(hz: Double) = 2595.0 * log10(1 + hz / 700.0)
    private fun melToHz(mel: Double) = 700.0 * (10.0.pow(mel / 2595.0) - 1)

    private fun buildMelBank(): Array<FloatArray> {
        val bins = fftSize / 2 + 1
        val lo = hzToMel(lowHz); val hi = hzToMel(highHz)
        val pts = DoubleArray(numFilters + 2) { melToHz(lo + (hi - lo) * it / (numFilters + 1)) * fftSize / sampleRate }
        return Array(numFilters) { m ->
            val l = pts[m]; val c = pts[m + 1]; val r = pts[m + 2]
            FloatArray(bins) { b ->
                val x = b.toDouble()
                when {
                    x <= l || x >= r -> 0f
                    x <= c -> ((x - l) / (c - l)).toFloat()
                    else -> ((r - x) / (r - c)).toFloat()
                }
            }
        }
    }

    fun numFrames(numSamples: Int) = if (numSamples < frameLen) 0 else 1 + (numSamples - frameLen) / hopLen

    /** Mel filterbank energies [frames][numFilters] (linear power). */
    fun melEnergies(samples: FloatArray): Array<FloatArray> {
        val n = numFrames(samples.size)
        val re = FloatArray(fftSize); val im = FloatArray(fftSize)
        val power = FloatArray(fftSize / 2 + 1)
        return Array(n) { f ->
            val start = f * hopLen
            re.fill(0f); im.fill(0f)
            for (i in 0 until frameLen) {
                val s = samples[start + i]
                val prev = if (start + i > 0) samples[start + i - 1] else 0f
                re[i] = (s - preEmphasis * prev) * window[i]
            }
            Fft.fft(re, im)
            for (b in power.indices) power[b] = (re[b] * re[b] + im[b] * im[b]) / fftSize
            FloatArray(numFilters) { m ->
                var e = 0f
                val w = melBank[m]
                for (b in power.indices) if (w[b] != 0f) e += w[b] * power[b]
                e
            }
        }
    }

    /**
     * Cepstra from mel energies. [noise] (per-band noise power, e.g. averaged over VAD non-speech
     * frames) is subtracted first — magnitude spectral subtraction in the mel domain.
     */
    fun cepstra(mel: Array<FloatArray>, noise: FloatArray? = null): Array<FloatArray> {
        val clean = if (noise == null) mel else Array(mel.size) { t ->
            FloatArray(numFilters) { m -> max(mel[t][m] - noise[m], 0.05f * mel[t][m]) }
        }
        var floor = 1e-10f
        if (dynamicRangeDb != null && clean.isNotEmpty()) {
            val peak = clean.maxOf { fr -> fr.average().toFloat() }
            floor = max(floor, peak * 10f.pow(-dynamicRangeDb / 10f))
        }
        val logMel = FloatArray(numFilters)
        val first = if (dropC0) 1 else 0
        return Array(clean.size) { t ->
            for (m in 0 until numFilters) logMel[m] = ln(clean[t][m] + floor)
            FloatArray(numCoeffs - first) { kk ->
                val k = kk + first
                var acc = 0f
                for (m in 0 until numFilters) acc += dct[k][m] * logMel[m]
                acc * lift[k]
            }
        }
    }

    /** MFCC matrix [frames][dim] (not mean-normalised; see [normalize]). */
    fun extract(samples: FloatArray, noise: FloatArray? = null): Array<FloatArray> = cepstra(melEnergies(samples), noise)

    companion object {
        /** Cepstral mean normalisation (removes channel/microphone colouring). */
        fun normalize(feats: Array<FloatArray>): Array<FloatArray> {
            if (feats.isEmpty()) return feats
            val d = feats[0].size
            val mean = FloatArray(d)
            for (f in feats) for (i in 0 until d) mean[i] += f[i]
            for (i in 0 until d) mean[i] /= feats.size
            return Array(feats.size) { t -> FloatArray(d) { i -> feats[t][i] - mean[i] } }
        }
    }
}

/** In-place iterative radix-2 FFT. Mirrors the firmware fallback when ESP-DSP is unavailable. */
object Fft {
    fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        require(n and (n - 1) == 0) { "FFT size must be a power of two" }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
