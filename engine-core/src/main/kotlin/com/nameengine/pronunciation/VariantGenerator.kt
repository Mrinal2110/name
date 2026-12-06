package com.nameengine.pronunciation

import kotlin.math.ln
import kotlin.math.min

/**
 * Pronunciation dictionary. Format (UTF-8 TSV, '#' comments):
 *   name<TAB>phones<TAB>stressed-syllable-index[<TAB>note]
 *   mrinal	m r i N aa l	1	मृणाल
 */
class NameDictionary(private val entries: Map<String, List<Pair<List<Phone>, Int>>>) {
    fun lookup(name: String): List<Pair<List<Phone>, Int>> = entries[normalize(name)].orEmpty()
    val size get() = entries.size

    companion object {
        fun normalize(name: String) = name.lowercase().filter { it.isLetter() }

        fun parse(tsv: String): NameDictionary {
            val map = linkedMapOf<String, MutableList<Pair<List<Phone>, Int>>>()
            tsv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
                val cols = line.split('\t')
                require(cols.size >= 3) { "Bad dictionary line: $line" }
                val phones = Phones.parse(cols[1])
                val stress = cols[2].trim().toIntOrNull() ?: Syllabifier.defaultStress(Syllabifier.split(phones))
                map.getOrPut(normalize(cols[0])) { mutableListOf() } += phones to stress
            }
            return NameDictionary(map)
        }

        fun fromResource(path: String = "/name_dictionary.tsv"): NameDictionary =
            parse(NameDictionary::class.java.getResource(path)?.readText() ?: "")

        val EMPTY = NameDictionary(emptyMap())
    }
}

/**
 * Generates up to N *phonetically distinct* pronunciation candidates for a written name.
 *
 * Pipeline: dictionary -> G2P lattice -> beam search over readings -> optional vowel insertion
 * -> stress variants -> score -> diversity-aware selection (MMR-style with a minimum distance).
 */
class VariantGenerator(
    private val dictionary: NameDictionary = NameDictionary.EMPTY,
    private val g2p: G2PEngine = G2PEngine(),
    private val beamWidth: Int = 64,
    /** Candidates closer than this (see [PhoneticDistance]) to an already chosen one are skipped. */
    private val minDistance: Double = 0.5,
    /** How strongly to reward being different from already-selected candidates. */
    private val diversityWeight: Double = 0.6,
) {
    private data class Path(val phones: List<String>, val logp: Double, val tags: List<String>)

    fun generate(name: String, maxCandidates: Int = 5): List<Pronunciation> {
        require(name.isNotBlank()) { "Name is empty" }
        val pool = linkedMapOf<String, Pronunciation>()

        dictionary.lookup(name).forEachIndexed { i, (phones, stress) ->
            val p = Pronunciation(phones, stress, ln(0.95) - i * 0.05, Source.DICTIONARY, listOf("from name dictionary"))
            pool.putIfAbsent(p.key, p)
        }

        for (path in beamSearch(g2p.lattice(name))) {
            for (expanded in insertVowels(path)) {
                val phones = expanded.phones.map { Phones[it] }
                if (phones.none { it.isVowel }) continue
                for (p in stressVariants(phones, expanded)) pool.putIfAbsent(p.key, p)
            }
        }
        return select(pool.values.sortedByDescending { it.score }, maxCandidates)
    }

    private fun beamSearch(lattice: List<Segment>): List<Path> {
        var beam = listOf(Path(emptyList(), 0.0, emptyList()))
        for (seg in lattice) {
            beam = beam.flatMap { p ->
                seg.readings.map { rd ->
                    Path(p.phones + rd.phones, p.logp + G2PEngine.logw(rd.weight), if (rd.tag != null) p.tags + rd.tag else p.tags)
                }
            }.sortedByDescending { it.logp }.take(beamWidth)
        }
        return beam
    }

    /** Optional vowel insertion for difficult initial clusters (s+C prothesis, C+r/l/y/v anaptyxis). */
    private fun insertVowels(path: Path): List<Path> {
        val ph = path.phones
        val out = mutableListOf(path)
        if (ph.size >= 3 && !Phones[ph[0]].isVowel && !Phones[ph[1]].isVowel) {
            if (ph[0] == "s" || ph[0] == "sh") {
                out += Path(listOf("i") + ph, path.logp + ln(0.12), path.tags + "prothetic i (s-cluster)")
            }
            if (ph[1] in setOf("r", "l", "y", "v", "n", "m")) {
                out += Path(listOf(ph[0], "a") + ph.drop(1), path.logp + ln(0.12), path.tags + "vowel inserted in ${ph[0]}${ph[1]} cluster")
            }
        }
        return out
    }

    private fun stressVariants(phones: List<Phone>, path: Path): List<Pronunciation> {
        val syls = Syllabifier.split(phones)
        val def = Syllabifier.defaultStress(syls)
        val out = mutableListOf(Pronunciation(phones, def, path.logp, Source.G2P, path.tags))
        if (syls.size > 1) {
            val alts = linkedSetOf(0, syls.size - 2).filter { it != def && it >= 0 }
            for (s in alts) {
                out += Pronunciation(phones, s, path.logp + ln(0.25), Source.G2P, path.tags + "stress on syllable ${s + 1}")
            }
        }
        return out
    }

    private fun select(sorted: List<Pronunciation>, n: Int): List<Pronunciation> {
        if (sorted.isEmpty()) return emptyList()
        val chosen = mutableListOf(sorted.first())
        val remaining = sorted.drop(1).toMutableList()
        while (chosen.size < n && remaining.isNotEmpty()) {
            var best: Pronunciation? = null
            var bestVal = Double.NEGATIVE_INFINITY
            for (c in remaining.take(400)) {
                val d = chosen.minOf { PhoneticDistance.between(it, c) }
                if (d < minDistance) continue
                val v = c.score + diversityWeight * ln(1.0 + min(d, 3.0))
                if (v > bestVal) { bestVal = v; best = c }
            }
            if (best == null) break
            chosen += best
            remaining.remove(best)
        }
        return chosen
    }
}

/** Feature-weighted edit distance between pronunciations. 0 = identical, ~1 per clearly different phone. */
object PhoneticDistance {
    fun sub(a: Phone, b: Phone): Double = when {
        a.symbol == b.symbol -> 0.0
        a.isVowel != b.isVowel -> 1.0
        a.family == b.family -> 0.5   // vowel length, aspiration, dental/retroflex, v/w, s/sh
        else -> 1.0
    }

    private fun indel(p: Phone) = if (p.symbol == "a" || p.symbol == "i") 0.6 else 1.0

    fun phones(x: List<Phone>, y: List<Phone>): Double {
        val d = Array(x.size + 1) { DoubleArray(y.size + 1) }
        for (i in 1..x.size) d[i][0] = d[i - 1][0] + indel(x[i - 1])
        for (j in 1..y.size) d[0][j] = d[0][j - 1] + indel(y[j - 1])
        for (i in 1..x.size) for (j in 1..y.size) {
            d[i][j] = minOf(
                d[i - 1][j] + indel(x[i - 1]),
                d[i][j - 1] + indel(y[j - 1]),
                d[i - 1][j - 1] + sub(x[i - 1], y[j - 1]),
            )
        }
        return d[x.size][y.size]
    }

    fun between(a: Pronunciation, b: Pronunciation): Double {
        val base = phones(a.phones, b.phones)
        val stressDiff = if (a.syllables.size == b.syllables.size && a.stressedSyllable != b.stressedSyllable) 0.5 else 0.0
        return base + stressDiff
    }
}
