package com.nameengine.pronunciation

import kotlin.math.ln

/**
 * One alternative reading of a grapheme chunk.
 * [phones] may be empty (silent letter), [weight] is a prior in (0, 1].
 * [tag] explains the variation, and is surfaced to the user as a description.
 */
data class Reading(val phones: List<String>, val weight: Double, val tag: String? = null)

/** A grapheme chunk of the input spelling with all plausible readings. */
data class Segment(val grapheme: String, val readings: List<Reading>)

/**
 * Rule-based grapheme-to-phoneme converter for Indian names written in Latin script.
 *
 * Instead of returning one pronunciation it returns a *lattice*: the name split into
 * grapheme chunks, each with weighted alternative readings. The variant generator walks
 * this lattice to produce genuinely different candidates (vowel length, dental vs retroflex,
 * aspiration, consonant ambiguity), rather than one spelling read by several voices.
 *
 * Tables live in code so they can be unit-tested; they mirror resources/phonetic_rules.md.
 */
class G2PEngine {

    private fun r(vararg phones: String, w: Double, tag: String? = null) =
        Reading(phones.toList(), w, tag)

    /** Longest-match grapheme table. Context-dependent cases are handled in [readingsFor]. */
    private val consonants: Map<String, List<Reading>> = mapOf(
        "chh" to listOf(r("chh", w = 1.0)),
        "ksh" to listOf(r("k", "Sh", w = 0.7), r("k", "sh", w = 0.3, tag = "ksh as k-sh")),
        "kh" to listOf(r("kh", w = 1.0)),
        "gh" to listOf(r("gh", w = 1.0)),
        "ch" to listOf(r("ch", w = 0.85), r("chh", w = 0.15, tag = "aspirated chh")),
        "jh" to listOf(r("jh", w = 1.0)),
        "th" to listOf(
            r("th", w = 0.55, tag = "aspirated dental th"),
            r("t", w = 0.3, tag = "plain dental t (South Indian 'th')"),
            r("Th", w = 0.15, tag = "retroflex ṭh"),
        ),
        "dh" to listOf(r("dh", w = 0.75), r("Dh", w = 0.15, tag = "retroflex ḍh"), r("d", w = 0.1, tag = "unaspirated d")),
        "ph" to listOf(r("ph", w = 0.5, tag = "aspirated ph"), r("f", w = 0.5, tag = "ph as f")),
        "bh" to listOf(r("bh", w = 1.0)),
        "sh" to listOf(r("sh", w = 0.75), r("Sh", w = 0.25, tag = "retroflex ṣ")),
        "ng" to listOf(r("ng", "g", w = 0.5), r("n", "g", w = 0.5)),
        "ck" to listOf(r("k", w = 1.0)),
        "zh" to listOf(r("Sh", w = 0.5, tag = "Tamil/Malayalam zh"), r("z", w = 0.5)),
        "k" to listOf(r("k", w = 1.0)),
        "g" to listOf(r("g", w = 1.0)),
        "j" to listOf(r("j", w = 1.0)),
        "t" to listOf(r("t", w = 0.55, tag = "dental t"), r("T", w = 0.45, tag = "retroflex ṭ")),
        "d" to listOf(r("d", w = 0.55, tag = "dental d"), r("D", w = 0.45, tag = "retroflex ḍ")),
        "p" to listOf(r("p", w = 1.0)),
        "b" to listOf(r("b", w = 1.0)),
        "m" to listOf(r("m", w = 1.0)),
        "n" to listOf(r("n", w = 1.0)),
        "y" to listOf(r("y", w = 1.0)),
        "r" to listOf(r("r", w = 1.0)),
        "l" to listOf(r("l", w = 1.0)),
        "v" to listOf(r("v", w = 0.9), r("w", w = 0.1, tag = "v as w")),
        "w" to listOf(r("v", w = 0.6), r("w", w = 0.4, tag = "English w")),
        "s" to listOf(r("s", w = 1.0)),
        "h" to listOf(r("h", w = 1.0)),
        "f" to listOf(r("f", w = 0.7), r("ph", w = 0.3, tag = "f as aspirated ph")),
        "z" to listOf(r("z", w = 0.6), r("j", w = 0.4, tag = "z as j")),
        "c" to listOf(r("k", w = 0.6), r("s", w = 0.4, tag = "soft c")),
        "q" to listOf(r("k", w = 1.0)),
        "x" to listOf(r("k", "s", w = 0.7), r("k", "sh", w = 0.3)),
    )

    private val vowels: Map<String, List<Reading>> = mapOf(
        "aa" to listOf(r("aa", w = 1.0)),
        "ee" to listOf(r("ii", w = 1.0)),
        "ii" to listOf(r("ii", w = 1.0)),
        "oo" to listOf(r("uu", w = 1.0)),
        "uu" to listOf(r("uu", w = 1.0)),
        "ai" to listOf(r("ai", w = 0.75), r("e", w = 0.25, tag = "ai as long e")),
        "ae" to listOf(r("ai", w = 0.6), r("e", w = 0.4)),
        "au" to listOf(r("au", w = 0.8), r("o", w = 0.2, tag = "au as o")),
        "ou" to listOf(r("au", w = 0.6), r("uu", w = 0.4)),
        "ei" to listOf(r("e", w = 0.7), r("ii", w = 0.3)),
        "ie" to listOf(r("ii", w = 1.0)),
        "a" to emptyList(),  // contextual, see readingsFor
        "i" to emptyList(),
        "u" to emptyList(),
        "e" to listOf(r("e", w = 0.85), r("ai", w = 0.15, tag = "open e")),
        "o" to listOf(r("o", w = 0.85), r("au", w = 0.15, tag = "open o")),
    )

    private val graphemes = (consonants.keys + vowels.keys).sortedByDescending { it.length }

    fun tokenize(name: String): List<String> {
        val s = name.lowercase().filter { it.isLetter() }
        require(s.isNotEmpty()) { "Name must contain letters" }
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val g = graphemes.firstOrNull { s.startsWith(it, i) }
            if (g == null) { i++; continue }  // drop unknown letters (accents etc.) rather than fail
            // collapse doubled vowels written as "aa" etc. is handled by the table; doubled consonants stay (gemination)
            out += g
            i += g.length
        }
        return out
    }

    fun isVowelGrapheme(g: String) = g in vowels

    fun lattice(name: String): List<Segment> {
        val toks = tokenize(name)
        return toks.mapIndexed { idx, g -> Segment(g, readingsFor(toks, idx)) }
    }

    private fun readingsFor(toks: List<String>, idx: Int): List<Reading> {
        val g = toks[idx]
        val isFinal = idx == toks.lastIndex
        val prev = toks.getOrNull(idx - 1)
        val next = toks.getOrNull(idx + 1)
        val prevIsCons = prev != null && !isVowelGrapheme(prev)
        val nextIsCons = next != null && !isVowelGrapheme(next)
        val nextNextIsVowel = toks.getOrNull(idx + 2)?.let { isVowelGrapheme(it) } ?: false

        when (g) {
            "a" -> return when {
                isFinal -> listOf(
                    r("aa", w = 0.6, tag = "long final ā"),
                    r("a", w = 0.3, tag = "short final a"),
                    r(w = 0.1, tag = "silent final a (schwa deletion)"),
                )
                // Hindi schwa deletion: V C [a] C V  -> optional deletion
                idx >= 2 && prevIsCons && isVowelGrapheme(toks[idx - 2]) && nextIsCons && nextNextIsVowel -> listOf(
                    r("a", w = 0.55),
                    r("aa", w = 0.2, tag = "long ā"),
                    r(w = 0.25, tag = "medial schwa deleted"),
                )
                else -> listOf(r("a", w = 0.7), r("aa", w = 0.3, tag = "long ā"))
            }
            "i" -> return if (isFinal) listOf(r("ii", w = 0.65, tag = "long final ī"), r("i", w = 0.35, tag = "short final i"))
            else listOf(r("i", w = 0.65), r("ii", w = 0.35, tag = "long ī"))
            "u" -> return if (isFinal) listOf(r("uu", w = 0.55, tag = "long final ū"), r("u", w = 0.45))
            else listOf(r("u", w = 0.65), r("uu", w = 0.35, tag = "long ū"))
            "e" -> if (isFinal && prevIsCons) return listOf(r("e", w = 0.8), r("ii", w = 0.2, tag = "final e as ee"))
            "n" -> {
                // retroflex ṇ is common after r / ri / ṣ (Mrinal, Varun, Krishna, Prerna)
                val window = toks.subList(maxOf(0, idx - 3), idx)
                if (window.any { it == "r" || it == "sh" || it == "ksh" } || next == "t" || next == "d")
                    return listOf(r("n", w = 0.6, tag = "dental n"), r("N", w = 0.4, tag = "retroflex ṇ"))
                if (next == "k" || next == "g" || next == "kh" || next == "gh")
                    return listOf(r("n", w = 0.5), r("ng", w = 0.5, tag = "velar ṅ"))
            }
            "s" -> if (next == "h") return listOf(r("s", w = 1.0))
        }
        return consonants[g] ?: vowels[g] ?: listOf(r(w = 1.0))
    }

    companion object {
        fun logw(w: Double) = ln(w.coerceAtLeast(1e-9))
    }
}
