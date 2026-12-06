package com.nameengine

import com.nameengine.profile.NameProfile
import com.nameengine.profile.TemplateCodec
import com.nameengine.recognition.DTWMatcher
import com.nameengine.recognition.EnergyVad
import com.nameengine.recognition.Fft
import com.nameengine.recognition.MFCCExtractor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RecognitionTest {
    private fun tone(hz: Double, n: Int, amp: Float = 0.3f) = FloatArray(n) { (amp * sin(2 * PI * hz * it / 16000)).toFloat() }

    @Test fun `fft matches naive dft`() {
        val rnd = Random(3)
        val x = FloatArray(64) { rnd.nextFloat() - 0.5f }
        val re = x.copyOf(); val im = FloatArray(64)
        Fft.fft(re, im)
        for (k in 0 until 64) {
            var r = 0.0; var i = 0.0
            for (n in 0 until 64) { r += x[n] * cos(2 * PI * k * n / 64); i -= x[n] * sin(2 * PI * k * n / 64) }
            assertTrue(abs(r - re[k]) < 1e-4 && abs(i - im[k]) < 1e-4, "bin $k")
        }
    }

    @Test fun `mfcc frame count and dimension`() {
        val m = MFCCExtractor()
        val f = m.extract(tone(440.0, 16000))
        assertEquals(98, f.size)          // 1 + (16000 - 400) / 160
        assertEquals(12, f[0].size)       // 13 coefficients minus c0
    }

    @Test fun `dtw is zero for identical and tolerates tempo change better than a different sound`() {
        val m = MFCCExtractor()
        fun sweep(f0: Double, f1: Double, n: Int) = FloatArray(n) { i ->
            val t = i / 16000.0; val dur = n / 16000.0
            (0.3 * sin(2 * PI * (f0 * t + (f1 - f0) * t * t / (2 * dur)))).toFloat()
        }
        val a = MFCCExtractor.normalize(m.extract(sweep(300.0, 2000.0, 12000)))
        val aSlow = MFCCExtractor.normalize(m.extract(sweep(300.0, 2000.0, 15600)))   // same sound, 30 % slower
        val b = MFCCExtractor.normalize(m.extract(sweep(2000.0, 300.0, 12000)))       // reversed sweep
        assertEquals(0f, DTWMatcher.distance(a, a), 1e-6f)
        assertTrue(DTWMatcher.distance(a, aSlow) < DTWMatcher.distance(a, b),
            "stretched ${DTWMatcher.distance(a, aSlow)} vs different ${DTWMatcher.distance(a, b)}")
        assertEquals(DTWMatcher.distance(a, b), DTWMatcher.distance(b, a), 1e-4f)
    }

    @Test fun `vad finds a burst between silences`() {
        val rnd = Random(5)
        val x = FloatArray(48000) { (rnd.nextFloat() - 0.5f) * 0.002f }
        tone(300.0, 8000).forEachIndexed { i, v -> x[16000 + i] += v }
        val segs = EnergyVad().segments(x)
        assertEquals(1, segs.size)
        assertTrue(abs(segs[0].start - 16000) < 1600 && abs(segs[0].end - 24000) < 1600, segs.toString())
    }

    @Test fun `template codec round trips and detects corruption`() {
        val rnd = Random(1)
        val ts = List(3) { Array(40 + it) { FloatArray(12) { rnd.nextFloat() } } }
        val bytes = TemplateCodec.encode(ts, 12.5f, k = 3, bandRatio = 0.3f)
        val d = TemplateCodec.decode(bytes)
        assertEquals(12.5f, d.threshold); assertEquals(3, d.k); assertEquals(3, d.templates.size)
        assertTrue(d.templates[2][41].contentEquals(ts[2][41]))
        bytes[30] = (bytes[30] + 1).toByte()
        assertFailsWith<IllegalArgumentException> { TemplateCodec.decode(bytes) }
    }

    @Test fun `profile json has the agreed fields`() {
        val j = NameProfile(displayName = "Mrinal", pronunciationId = 0, phones = "m r i N aa l", ipa = "mɾɪ.ˈɳaːl",
            espeak = "[[mrIn.'a:l]]", stressedSyllable = 1).toJson()
        for (k in listOf("\"profile_version\": 1", "\"algorithm\": \"MFCC_DTW\"", "\"threshold\": null", "\"enrollment_complete\": false"))
            assertTrue(k in j, k)
    }
}
