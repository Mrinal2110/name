package com.nameengine.eval

import com.nameengine.audio.Wav
import com.nameengine.recognition.EnergyVad
import com.nameengine.recognition.Enrollment
import com.nameengine.recognition.FeaturePipeline
import com.nameengine.recognition.WakeWordEngine
import java.io.File
import kotlin.math.pow
import kotlin.random.Random

/**
 * Offline evaluation harness for the MFCC + DTW recogniser.
 * Layout: DIR/TARGET/enroll/ and DIR/TARGET/positive/ hold WAVs of the name; DIR/negatives/ holds other words.
 * Negatives whose file name ends in _0 are used for calibration, the rest for testing.
 */
class Evaluation(
    private val dir: File,
    private val seed: Int = 7,
    private val pipeline: FeaturePipeline = FeaturePipeline(),
) {
    private val enrollment = Enrollment(pipeline)
    private val vad = pipeline.vad

    data class Row(val target: String, val condition: String, val frr: Float, val far: Float,
                   val positives: Int, val negatives: Int, val threshold: Float)

    fun load(f: File): FloatArray {
        val a = Wav.read(f)
        return Wav.resample(a.samples, a.sampleRate, 16000)
    }

    /** Pads with 400 ms of noise each side and mixes noise at [snrDb] relative to the speech RMS. */
    fun corrupt(x: FloatArray, noise: (Int) -> FloatArray, snrDb: Float?): FloatArray {
        val pad = 6400
        val out = FloatArray(x.size + 2 * pad)
        x.copyInto(out, pad)
        if (snrDb == null) return out
        val n = noise(out.size)
        val gain = EnergyVad.rms(x) / (EnergyVad.rms(n).coerceAtLeast(1e-9f) * 10f.pow(snrDb / 20f))
        for (i in out.indices) out[i] += n[i] * gain
        return out
    }

    /** Runs the device-style path: VAD over the whole clip, MFCC+DTW on every segment, accept if any segment matches. */
    fun detect(engine: WakeWordEngine, clip: FloatArray): Boolean = bestScore(engine, clip) <= engine.threshold

    /** Lowest (best) score over all VAD segments; +Inf when no segment passes the duration gate. */
    fun bestScore(engine: WakeWordEngine, clip: FloatArray): Float =
        pipeline.process(clip).minOfOrNull { engine.match(it.features).score } ?: Float.POSITIVE_INFINITY

    var verbose = System.getenv("EVAL_VERBOSE") != null

    fun run(): List<Row> {
        val rnd = Random(seed)
        val negFiles = File(dir, "negatives").listFiles { f -> f.extension == "wav" }!!.sortedBy { it.name }
        val negAudio = negFiles.associateWith { load(it) }
        val babbleSrc = negAudio.values.toList()
        val white: (Int) -> FloatArray = { n -> FloatArray(n) { (rnd.nextFloat() * 2 - 1) } }
        val babble: (Int) -> FloatArray = { n ->
            val out = FloatArray(n)
            repeat(3) {
                val s = babbleSrc[rnd.nextInt(babbleSrc.size)]
                val off = rnd.nextInt(n)
                for (i in s.indices) out[(off + i) % n] += s[i]
            }
            out
        }
        val conditions = listOf<Triple<String, (Int) -> FloatArray, Float?>>(
            Triple("clean", white, null),
            Triple("white 20 dB", white, 20f),
            Triple("white 10 dB", white, 10f),
            Triple("babble 10 dB", babble, 10f),
        )
        val rows = mutableListOf<Row>()
        val targets = dir.listFiles { f -> f.isDirectory && File(f, "enroll").isDirectory }!!.sortedBy { it.name }
        for (t in targets) {
            val takes = File(t, "enroll").listFiles()!!.sortedBy { it.name }.map { load(it) }
            val otherTargets = targets.filter { it != t }.flatMap { File(it, "positive_same").listFiles()!!.toList() }
            val calibNeg = negFiles.filter { it.nameWithoutExtension.endsWith("_0") }
            val testNeg = negFiles.filter { !it.nameWithoutExtension.endsWith("_0") } + otherTargets
            val enrolled = enrollment.enroll(takes, calibNeg.map { negAudio.getValue(it) })
            val templates = enrolled.templates
            val cal = enrolled.calibration
            val engine = WakeWordEngine(templates, cal.threshold)
            val negatives = testNeg.map { negAudio[it] ?: load(it) }
            for (posDir in listOf("positive_same", "positive_other")) {
            val positives = File(t, posDir).listFiles()!!.sortedBy { it.name }.map { load(it) }
            val label = if (posDir == "positive_same") "same voice" else "other voices"
            if (verbose) println("${t.name}: LOO pos=${cal.positiveScores.map { "%.1f".format(it) }} calNeg=${cal.negativeScores.sorted().take(6).map { "%.1f".format(it) }}")
            for ((name, noise, snr) in conditions) {
                if (verbose) {
                    println("  $name pos=" + positives.map { "%.1f".format(bestScore(engine, corrupt(it, noise, snr))) })
                    println("  $name segs=" + positives.map { c -> val cc = corrupt(c, noise, snr); pipeline.process(cc).map { "${it.features.size}:" + engine.match(it.features).reason } })
                    println("  $name tmplLens=" + templates.map { it.size })
                    println("  $name neg(min5)=" + testNeg.zip(negatives).map { (f, a) -> f.name to bestScore(engine, corrupt(a, noise, snr)) }.sortedBy { it.second }.take(4).map { "${it.first}=${"%.1f".format(it.second)}" })
                }
                val fr = positives.count { !detect(engine, corrupt(it, noise, snr)) }
                val fa = negatives.count { detect(engine, corrupt(it, noise, snr)) }
                rows += Row(t.name, "$label, $name", fr.toFloat() / positives.size, fa.toFloat() / negatives.size,
                    positives.size, negatives.size, cal.threshold)
            }
            }
        }
        return rows
    }

    companion object {
        fun table(rows: List<Row>): String = buildString {
            appendLine("| Target | Condition | Missed (FRR) | False accepts (FAR) | Pos | Neg | Threshold |")
            appendLine("|---|---|---|---|---|---|---|")
            rows.forEach {
                appendLine("| ${it.target} | ${it.condition} | ${"%.0f".format(it.frr * 100)}% | ${"%.1f".format(it.far * 100)}% | ${it.positives} | ${it.negatives} | ${"%.3f".format(it.threshold)} |")
            }
        }
    }
}
