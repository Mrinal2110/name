package com.nameengine.pronunciation

/**
 * Internal phone inventory tuned for Indian names written in Latin script.
 *
 * Each phone knows how to render itself as:
 *  - IPA (for display / storage),
 *  - an eSpeak NG Hindi-voice phoneme mnemonic (for exact, phoneme-level TTS previews
 *    via eSpeak's `[[...]]` input syntax),
 *  - a rough English respelling (fallback for engines without phoneme input, e.g. stock Android TTS).
 */
enum class Place { LABIAL, DENTAL, ALVEOLAR, RETROFLEX, PALATAL, VELAR, GLOTTAL, NONE }

data class Phone(
    val symbol: String,
    val ipa: String,
    val espeak: String,
    val respell: String,
    val isVowel: Boolean,
    val isLong: Boolean = false,
    val aspirated: Boolean = false,
    val place: Place = Place.NONE,
    /** Phones in the same family differ by one feature (length, aspiration, dental/retroflex, v/w, s/sh). */
    val family: String = symbol,
)

object Phones {
    private fun v(s: String, ipa: String, es: String, rs: String, long: Boolean, fam: String) =
        Phone(s, ipa, es, rs, isVowel = true, isLong = long, family = fam)

    private fun c(s: String, ipa: String, es: String, rs: String, place: Place, asp: Boolean = false, fam: String = s) =
        Phone(s, ipa, es, rs, isVowel = false, aspirated = asp, place = place, family = fam)

    val all: List<Phone> = listOf(
        // vowels: families group short/long pairs
        v("a", "ə", "V", "u", false, "A"),
        v("aa", "aː", "a:", "aa", true, "A"),
        v("i", "ɪ", "I", "i", false, "I"),
        v("ii", "iː", "i:", "ee", true, "I"),
        v("u", "ʊ", "U", "u", false, "U"),
        v("uu", "uː", "u:", "oo", true, "U"),
        v("e", "eː", "e:", "ay", true, "E"),
        v("ai", "ɛː", "E:", "ae", true, "E"),
        v("o", "oː", "o:", "o", true, "O"),
        v("au", "ɔː", "O:", "aw", true, "O"),
        // stops: families group plain/aspirated and dental/retroflex pairs
        c("k", "k", "k", "k", Place.VELAR, fam = "K"), c("kh", "kʰ", "k#", "kh", Place.VELAR, true, "K"),
        c("g", "ɡ", "g", "g", Place.VELAR, fam = "G"), c("gh", "ɡʱ", "g#", "gh", Place.VELAR, true, "G"),
        c("ch", "tʃ", "c", "ch", Place.PALATAL, fam = "CH"), c("chh", "tʃʰ", "c#", "chh", Place.PALATAL, true, "CH"),
        c("j", "dʒ", "J", "j", Place.PALATAL, fam = "J"), c("jh", "dʒʱ", "J#", "jh", Place.PALATAL, true, "J"),
        c("T", "ʈ", "t.", "t", Place.RETROFLEX, fam = "T"), c("Th", "ʈʰ", "t.#", "th", Place.RETROFLEX, true, "T"),
        c("D", "ɖ", "d.", "d", Place.RETROFLEX, fam = "D"), c("Dh", "ɖʱ", "d.#", "dh", Place.RETROFLEX, true, "D"),
        c("t", "t̪", "t", "t", Place.DENTAL, fam = "T"), c("th", "t̪ʰ", "t#", "th", Place.DENTAL, true, "T"),
        c("d", "d̪", "d", "d", Place.DENTAL, fam = "D"), c("dh", "d̪ʱ", "d#", "dh", Place.DENTAL, true, "D"),
        c("p", "p", "p", "p", Place.LABIAL, fam = "P"), c("ph", "pʰ", "p#", "ph", Place.LABIAL, true, "P"),
        c("b", "b", "b", "b", Place.LABIAL, fam = "B"), c("bh", "bʱ", "b#", "bh", Place.LABIAL, true, "B"),
        // nasals
        c("m", "m", "m", "m", Place.LABIAL), c("n", "n", "n", "n", Place.DENTAL, fam = "N"),
        c("N", "ɳ", "n.", "n", Place.RETROFLEX, fam = "N"), c("ng", "ŋ", "N", "ng", Place.VELAR, fam = "N"),
        // approximants, fricatives
        c("y", "j", "j", "y", Place.PALATAL), c("r", "ɾ", "r", "r", Place.ALVEOLAR), c("l", "l", "l", "l", Place.ALVEOLAR),
        c("v", "ʋ", "v", "v", Place.LABIAL, fam = "V"), c("w", "w", "w", "w", Place.LABIAL, fam = "V"),
        c("s", "s", "s", "s", Place.ALVEOLAR, fam = "S"), c("sh", "ʃ", "S", "sh", Place.PALATAL, fam = "S"),
        c("Sh", "ʂ", "s.", "sh", Place.RETROFLEX, fam = "S"), c("h", "ɦ", "h", "h", Place.GLOTTAL),
        c("f", "f", "f", "f", Place.LABIAL, fam = "P"), c("z", "z", "z", "z", Place.ALVEOLAR, fam = "J"),
    )

    private val bySymbol = all.associateBy { it.symbol }

    operator fun get(symbol: String): Phone =
        bySymbol[symbol] ?: throw IllegalArgumentException("Unknown phone '$symbol'")

    fun parse(sequence: String): List<Phone> =
        sequence.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { get(it) }
}
