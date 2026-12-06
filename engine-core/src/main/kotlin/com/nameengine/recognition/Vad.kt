package com.nameengine.recognition

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Energy VAD with an adaptive noise floor and hangover. Cheap enough for the ESP32 standby loop,
 * where it gates the more expensive MFCC + DTW stage. On device, run it on ESP-SR AFE output
 * (noise-suppressed) or replace with ESP-SR's own VAD; the segment contract stays the same.
 */
class EnergyVad(
    val sampleRate: Int = 16000,
    val frameMs: Int = 10,
    /** Speech if frame energy exceeds the noise floor by this many dB. */
    val marginDb: Float = 6f,
    /** Absolute floor so digital silence does not make every click "speech". */
    val minSpeechDb: Float = -55f,
    val minSpeechFrames: Int = 8,       // 80 ms to open
    val hangoverFrames: Int = 25,       // 250 ms of silence to close (names have short internal gaps)
    val maxSegmentFrames: Int = 250,    // 2.5 s cap: a wake call is short
    val padFrames: Int = 5,             // keep 50 ms either side
) {
    data class SegmentRange(val start: Int, val end: Int)   // sample indices, end exclusive

    val frameLen = sampleRate * frameMs / 1000

    fun frameDb(x: FloatArray, start: Int): Float {
        var e = 0.0
        for (i in start until start + frameLen) e += x[i] * x[i]
        return (10 * log10(max(e / frameLen, 1e-12))).toFloat()
    }

    fun segments(x: FloatArray): List<SegmentRange> {
        val n = x.size / frameLen
        if (n == 0) return emptyList()
        val db = FloatArray(n) { frameDb(x, it * frameLen) }
        // initial noise floor: 10th percentile of the first second (or the whole clip if shorter)
        var noise = db.copyOfRange(0, minOf(n, 100)).sorted()[minOf(n, 100) / 10]
        val out = mutableListOf<SegmentRange>()
        var inSpeech = false; var run = 0; var silence = 0; var segStart = 0
        for (f in 0 until n) {
            val speechy = db[f] > noise + marginDb && db[f] > minSpeechDb
            if (!speechy) noise = 0.97f * noise + 0.03f * db[f]   // track floor only in non-speech
            if (!inSpeech) {
                run = if (speechy) run + 1 else 0
                if (run >= minSpeechFrames) { inSpeech = true; segStart = f - run + 1; silence = 0 }
            } else {
                silence = if (speechy) 0 else silence + 1
                val len = f - segStart + 1
                if (silence >= hangoverFrames || len >= maxSegmentFrames || f == n - 1) {
                    val endF = if (silence >= hangoverFrames) f - silence + 1 else f + 1
                    out += SegmentRange(
                        max(0, segStart - padFrames) * frameLen,
                        minOf(n, endF + padFrames) * frameLen,
                    )
                    inSpeech = false; run = 0
                }
            }
        }
        return out
    }

    /** Return the longest voiced region, or the whole clip if none is found (used during enrollment). */
    fun trim(x: FloatArray): FloatArray {
        val seg = segments(x).maxByOrNull { it.end - it.start } ?: return x
        return x.copyOfRange(seg.start, seg.end)
    }

    companion object {
        fun rms(x: FloatArray): Float = sqrt(x.fold(0.0) { a, v -> a + v * v } / max(1, x.size)).toFloat()
    }
}
