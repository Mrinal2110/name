package com.nameengine.recognition

import kotlin.math.sqrt

data class MatchResult(val score: Float, val accepted: Boolean, val reason: String = "")

/**
 * Template-based personalised wake word: VAD segment -> MFCC (CMN) -> DTW against enrolled templates
 * -> mean of the k nearest distances -> threshold. Templates are stored, not raw audio.
 */
class WakeWordEngine(
    val templates: List<Array<FloatArray>>,
    var threshold: Float,
    val k: Int = 3,
    val bandRatio: Float = 0.3f,
    /** Reject segments whose length is far outside the enrolled range before running DTW. */
    val minDurationRatio: Float = 0.6f,
    val maxDurationRatio: Float = 1.6f,
    val slideStride: Int = 5,
) {
    private val minLen = templates.minOfOrNull { it.size } ?: 0
    private val maxLen = templates.maxOfOrNull { it.size } ?: 0

    fun score(features: Array<FloatArray>): Float {
        val d = templates.map { DTWMatcher.distance(it, features, bandRatio) }.sorted()
        return d.take(minOf(k, d.size)).average().toFloat()
    }

    fun match(features: Array<FloatArray>): MatchResult {
        if (templates.isEmpty() || features.isEmpty()) return MatchResult(Float.POSITIVE_INFINITY, false, "empty")
        if (features.size < minLen * minDurationRatio) return MatchResult(Float.POSITIVE_INFINITY, false, "too short")
        if (features.size > maxLen * maxDurationRatio) {
            // The name was probably said inside other speech, so VAD returned one long segment.
            // Slide a window of typical template length over it (re-normalising each window).
            val win = templates.map { it.size }.average().toInt()
            var best = Float.POSITIVE_INFINITY
            var start = 0
            while (start + win <= features.size) {
                best = minOf(best, score(MFCCExtractor.normalize(features.copyOfRange(start, start + win))))
                start += slideStride
            }
            return MatchResult(best, best <= threshold, "sliding window")
        }
        val s = score(features)
        return MatchResult(s, s <= threshold)
    }
}

/** Turns raw recordings into templates and a calibrated threshold. */
class Enrollment(val pipeline: FeaturePipeline = FeaturePipeline()) {
    fun features(samples: FloatArray): Array<FloatArray> = pipeline.enrollmentFeatures(samples)

    data class Result(val templates: List<Array<FloatArray>>, val calibration: Calibration)

    /**
     * Full enrollment from raw takes (each 1–3 s with some silence around the name).
     * Leave-one-out positives are computed on the clean takes *and* on copies with white noise at
     * [augmentSnrDb], so the threshold reflects real-world calls rather than studio-clean repeats.
     */
    fun enroll(
        takes: List<FloatArray>,
        negatives: List<FloatArray>,
        augmentSnrDb: Float = 15f,
        /** Also store the noisy copies as templates (multi-condition templates). Doubles DTW cost. */
        noisyTemplates: Boolean = false,
        seed: Int = 1,
    ): Result {
        val templates = takes.map { features(it) }
        val rnd = kotlin.random.Random(seed)
        val noisy = takes.map { t ->
            val pad = pipeline.mfcc.sampleRate / 2
            val x = FloatArray(t.size + 2 * pad).also { t.copyInto(it, pad) }
            val g = EnergyVad.rms(t) / (0.577f * Math.pow(10.0, augmentSnrDb / 20.0).toFloat())
            for (i in x.indices) x[i] += (rnd.nextFloat() * 2 - 1) * g
            features(x)
        }
        if (!noisyTemplates) return Result(templates, calibrate(templates, negatives.map { features(it) }, extraPositives = noisy))
        // leave-one-TAKE-out: drop both the clean and noisy template of the probed take
        val all = templates + noisy
        val n = templates.size
        val negF = negatives.map { features(it) }
        fun loo(i: Int, probe: Array<FloatArray>) =
            WakeWordEngine(all.filterIndexed { j, _ -> j % n != i }, 0f).score(probe)
        val pos = (0 until n).flatMap { listOf(loo(it, templates[it]), loo(it, noisy[it])) }
        return Result(all, thresholdFrom(pos, negF.map { WakeWordEngine(all, 0f).score(it) }))
    }

    data class Calibration(
        val threshold: Float,
        val positiveScores: List<Float>,
        val negativeScores: List<Float>,
        val falseRejectRate: Float,
        val falseAcceptRate: Float,
        val method: String,
    )

    /**
     * Leave-one-out positives (each enrollment take scored against the others) plus negatives
     * (other names, similar-sounding words, background speech). Picks the threshold minimising
     * FRR + [falseAcceptCost] * FAR. When the classes separate, the threshold is placed at
     * [gapPosition] of the gap (LOO positives are optimistic: real calls score worse).
     * With no negatives, falls back to mean + 2.5 σ of positives.
     */
    fun calibrate(
        templates: List<Array<FloatArray>>,
        negatives: List<Array<FloatArray>>,
        k: Int = 3,
        falseAcceptCost: Float = 3f,
        gapPosition: Float = 0.5f,
        /** Optional augmented copies of each take (same order as [templates]), scored leave-one-out too. */
        extraPositives: List<Array<FloatArray>> = emptyList(),
    ): Calibration {
        require(templates.size >= 3) { "Need at least 3 enrollment samples" }
        fun loo(i: Int, probe: Array<FloatArray>) =
            WakeWordEngine(templates.filterIndexed { j, _ -> j != i }, 0f, k).score(probe)
        val pos = templates.indices.map { loo(it, templates[it]) } + extraPositives.indices.map { loo(it, extraPositives[it]) }
        val probe = WakeWordEngine(templates, 0f, k)
        return thresholdFrom(pos, negatives.map { probe.score(it) }, falseAcceptCost, gapPosition)
    }

    fun thresholdFrom(pos: List<Float>, neg: List<Float>, falseAcceptCost: Float = 3f, gapPosition: Float = 0.5f): Calibration {
        if (neg.isEmpty()) {
            val mean = pos.average(); val sd = sqrt(pos.map { (it - mean) * (it - mean) }.average())
            val th = (mean + 2.5 * sd).toFloat()
            return Calibration(th, pos, neg, pos.count { it > th }.toFloat() / pos.size, Float.NaN, "mean+2.5sd (no negatives)")
        }
        val maxPos = pos.max(); val minNeg = neg.min()
        if (maxPos < minNeg) {
            val th = maxPos + gapPosition * (minNeg - maxPos)
            return Calibration(th, pos, neg, 0f, 0f, "separable: ${(gapPosition * 100).toInt()}% into gap")
        }
        val candidates = (pos + neg).sorted()
        var best = candidates.first(); var bestCost = Float.POSITIVE_INFINITY
        for (i in candidates.indices) {
            // test midpoints between neighbouring scores so the threshold sits in a gap
            val t = if (i + 1 < candidates.size) (candidates[i] + candidates[i + 1]) / 2 else candidates[i]
            val frr = pos.count { it > t }.toFloat() / pos.size
            val far = neg.count { it <= t }.toFloat() / neg.size
            val cost = frr + falseAcceptCost * far
            if (cost < bestCost) { bestCost = cost; best = t }
        }
        return Calibration(
            best, pos, neg,
            pos.count { it > best }.toFloat() / pos.size,
            neg.count { it <= best }.toFloat() / neg.size,
            "min FRR + ${falseAcceptCost}×FAR",
        )
    }
}
