package com.nameengine

import com.nameengine.eval.Evaluation
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * End-to-end check on synthetic eSpeak fixtures (run tools/gen_fixtures.sh first; skipped otherwise).
 * Thresholds here are regression guards for the pipeline, not accuracy claims for real voices.
 */
class EvaluationTest {
    @Test fun `same-voice recognition on synthetic fixtures`() {
        val dir = File(System.getProperty("fixtures.dir") ?: "tests/fixtures")
        assumeTrue(File(dir, "negatives").isDirectory, "fixtures missing: run tools/gen_fixtures.sh")
        val rows = Evaluation(dir).run()
        println(Evaluation.table(rows))
        for (r in rows.filter { it.condition.startsWith("same voice") }) {
            assertTrue(r.far <= 0.05f, "FAR too high: $r")
            if (r.condition.endsWith("clean") || r.condition.endsWith("20 dB")) assertTrue(r.frr <= 0.1f, "FRR too high: $r")
        }
    }
}
