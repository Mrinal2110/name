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
data class Phone(
    val symbol: String,
    val ipa: String,
    val espeak: String,
    val respell: String,
    val isVowel: Boolean,
    val isLong: Boolean = false,
    /** Phones in the same family differ by one feature (length, aspiration, dental/retroflex, v/w, s/sh). */
    val family: String = symbol,
)

object Phones {
    private fun v(s: String, ipa: String, es: String, rs: String, long: Boolean, fam: String) =
        Phone(s, ipa, es, rs, isVowel = true, isLong = long, family = fam)

    private fun c(s: String, ipa: String, es: String, rs: String, fam: String = s) =
        Phone(s, ipa, es, rs, isVowel = false, family = fam)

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
        c("k", "k", "k", "k", fam = "K"), c("kh", "kʰ", "k#", "kh", "K"),
        c("g", "ɡ", "g", "g", fam = "G"), c("gh", "ɡʱ", "g#", "gh", "G"),
        c("ch", "tʃ", "c", "ch", fam = "CH"), c("chh", "tʃʰ", "c#", "chh", "CH"),
        c("j", "dʒ", "J", "j", fam = "J"), c("jh", "dʒʱ", "J#", "jh", "J"),
        c("T", "ʈ", "t.", "t", fam = "T"), c("Th", "ʈʰ", "t.#", "th", "T"),
        c("D", "ɖ", "d.", "d", fam = "D"), c("Dh", "ɖʱ", "d.#", "dh", "D"),
        c("t", "t̪", "t", "t", fam = "T"), c("th", "t̪ʰ", "t#", "th", "T"),
        c("d", "d̪", "d", "d", fam = "D"), c("dh", "d̪ʱ", "d#", "dh", "D"),
        c("p", "p", "p", "p", fam = "P"), c("ph", "pʰ", "p#", "ph", "P"),
        c("b", "b", "b", "b", fam = "B"), c("bh", "bʱ", "b#", "bh", "B"),
        // nasals
        c("m", "m", "m", "m"), c("n", "n", "n", "n", fam = "N"),
        c("N", "ɳ", "n.", "n", fam = "N"), c("ng", "ŋ", "N", "ng", fam = "N"),
        // approximants, fricatives
        c("y", "j", "j", "y"), c("r", "ɾ", "r", "r"), c("l", "l", "l", "l"),
        c("v", "ʋ", "v", "v", fam = "V"), c("w", "w", "w", "w", fam = "V"),
        c("s", "s", "s", "s", fam = "S"), c("sh", "ʃ", "S", "sh", fam = "S"),
        c("Sh", "ʂ", "s.", "sh", fam = "S"), c("h", "ɦ", "h", "h"),
        c("f", "f", "f", "f", fam = "P"), c("z", "z", "z", "z", fam = "J"),
    )

    private val bySymbol = all.associateBy { it.symbol }

    operator fun get(symbol: String): Phone =
        bySymbol[symbol] ?: throw IllegalArgumentException("Unknown phone '$symbol'")

    fun parse(sequence: String): List<Phone> =
        sequence.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { get(it) }
}
