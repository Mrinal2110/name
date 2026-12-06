package com.nameengine.pronunciation

enum class Source { DICTIONARY, G2P, USER }

/**
 * A concrete pronunciation: a phone sequence plus which syllable carries primary stress.
 */
data class Pronunciation(
    val phones: List<Phone>,
    val stressedSyllable: Int,
    val score: Double,
    val source: Source,
    val tags: List<String> = emptyList(),
) {
    val syllables: List<List<Phone>> by lazy { Syllabifier.split(phones) }

    /** Stable key used for de-duplication. */
    val key: String get() = phones.joinToString(" ") { it.symbol } + "|" + stressedSyllable

    fun ipa(): String = syllables.mapIndexed { i, syl ->
        (if (i == stressedSyllable && syllables.size > 1) "ˈ" else "") + syl.joinToString("") { it.ipa }
    }.joinToString(if (syllables.size > 1) "." else "").replace(".ˈ", "ˈ")

    /** eSpeak NG phoneme input for the Hindi voice: `espeak-ng -v hi "[[...]]"`. */
    fun espeakPhonemes(): String {
        val sb = StringBuilder("[[")
        syllables.forEachIndexed { i, syl ->
            for (p in syl) {
                if (p.isVowel && i == stressedSyllable) sb.append('\'')
                sb.append(p.espeak)
            }
        }
        return sb.append("]]").toString()
    }

    /** English-like respelling, stressed syllable upper-cased: "mri-NAAL". For TTS engines without phoneme input. */
    fun respelling(): String = syllables.mapIndexed { i, syl ->
        val s = syl.joinToString("") { it.respell }
        if (i == stressedSyllable && syllables.size > 1) s.uppercase() else s
    }.joinToString("-")

    fun describe(): String =
        if (tags.isEmpty()) (if (source == Source.DICTIONARY) "Known pronunciation" else "Most likely reading")
        else tags.distinct().joinToString(", ").replaceFirstChar { it.uppercase() }

    /** Serialized form used in profiles and the dictionary: "m r i 'N aa l" style is avoided; stress stored separately. */
    fun phoneString(): String = phones.joinToString(" ") { it.symbol }
}

object Syllabifier {
    /** Onset-maximising split tuned for Hindi: VCV -> V.CV, VCCV -> VC.CV. */
    fun split(phones: List<Phone>): List<List<Phone>> {
        val vowelIdx = phones.indices.filter { phones[it].isVowel }
        if (vowelIdx.size <= 1) return listOf(phones)
        val bounds = mutableListOf(0)
        for (k in 0 until vowelIdx.size - 1) {
            val a = vowelIdx[k]; val b = vowelIdx[k + 1]
            val consCount = b - a - 1
            bounds += when (consCount) {
                0 -> b
                1 -> a + 1
                else -> a + 2  // first consonant closes the syllable, rest start the next
            }
        }
        bounds += phones.size
        return bounds.zipWithNext().map { (s, e) -> phones.subList(s, e) }
    }

    fun isHeavy(syl: List<Phone>): Boolean {
        val vi = syl.indexOfFirst { it.isVowel }
        if (vi < 0) return false
        return syl[vi].isLong || vi < syl.lastIndex
    }

    /** Hindi-style default: last heavy non-final syllable, else first. */
    fun defaultStress(syls: List<List<Phone>>): Int {
        if (syls.size <= 1) return 0
        val nonFinalHeavy = (0 until syls.size - 1).lastOrNull { isHeavy(syls[it]) }
        if (nonFinalHeavy != null) return nonFinalHeavy
        if (isHeavy(syls.last())) return syls.lastIndex
        return 0
    }
}
