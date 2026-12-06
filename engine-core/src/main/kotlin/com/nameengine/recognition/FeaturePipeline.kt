package com.nameengine.recognition

/**
 * Clip -> VAD segments -> MFCC features, with the noise spectrum estimated from the frames the VAD
 * marks as non-speech. This is the exact path the firmware runs (wake_word.cpp), so enrollment
 * and detection see identically processed features.
 */
class FeaturePipeline(
    val mfcc: MFCCExtractor = MFCCExtractor(),
    val vad: EnergyVad = EnergyVad(mfcc.sampleRate),
    val spectralSubtraction: Boolean = true,
) {
    data class SegmentFeatures(val startSample: Int, val endSample: Int, val features: Array<FloatArray>)

    fun process(clip: FloatArray): List<SegmentFeatures> {
        val segs = vad.segments(clip)
        if (segs.isEmpty()) return emptyList()
        val mel = mfcc.melEnergies(clip)
        val hop = mfcc.hopLen
        val noise = if (!spectralSubtraction) null else {
            val speech = BooleanArray(mel.size)
            for (s in segs) for (f in (s.start / hop).coerceAtMost(mel.size) until (s.end / hop).coerceAtMost(mel.size)) speech[f] = true
            val idx = mel.indices.filter { !speech[it] }
            if (idx.size < 10) null else FloatArray(mfcc.numFilters) { m -> idx.sumOf { mel[it][m].toDouble() }.toFloat() / idx.size }
        }
        return segs.mapNotNull { s ->
            val a = s.start / hop
            val b = ((s.end - mfcc.frameLen) / hop + 1).coerceAtMost(mel.size)
            if (b - a < 5) null
            else SegmentFeatures(s.start, s.end, MFCCExtractor.normalize(mfcc.cepstra(mel.copyOfRange(a, b), noise)))
        }
    }

    /** Longest segment's features (enrollment takes contain one utterance plus silence). */
    fun enrollmentFeatures(clip: FloatArray): Array<FloatArray> =
        process(clip).maxByOrNull { it.features.size }?.features
            ?: MFCCExtractor.normalize(mfcc.extract(clip))
}
