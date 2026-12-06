package com.nameengine

import com.nameengine.pronunciation.G2PEngine
import com.nameengine.pronunciation.NameDictionary
import com.nameengine.pronunciation.PhoneticDistance
import com.nameengine.pronunciation.Phones
import com.nameengine.pronunciation.Source
import com.nameengine.pronunciation.Syllabifier
import com.nameengine.pronunciation.VariantGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PronunciationTest {
    private val dict = NameDictionary.fromResource()
    private val gen = VariantGenerator(dict)

    @Test fun `dictionary loads and every entry parses`() {
        assertTrue(dict.size >= 40, "seed dictionary should have ~40 names, has ${dict.size}")
    }

    @Test fun `known name puts dictionary pronunciation first`() {
        val c = gen.generate("Mrinal")
        assertEquals(Source.DICTIONARY, c.first().source)
        assertEquals("[[mrIn.'a:l]]", c.first().espeakPhonemes())
        assertTrue(c.first().ipa().contains("ɳ"), "Mrinal has retroflex ṇ (मृणाल)")
    }

    @Test fun `returns at most five candidates that are all phonetically distinct`() {
        for (name in listOf("Mrinal", "Shweta", "Karthik", "Bhavesh", "Tanishq", "Sruthi", "Hrithik", "Zubair", "Gurpreet", "Aadhya")) {
            val c = gen.generate(name)
            assertTrue(c.size in 2..5, "$name: ${c.size} candidates")
            for (i in c.indices) for (j in i + 1 until c.size) {
                val d = PhoneticDistance.between(c[i], c[j])
                assertTrue(d >= 0.5, "$name: ${c[i].ipa()} vs ${c[j].ipa()} too similar ($d)")
            }
        }
    }

    @Test fun `ambiguous t yields both dental and retroflex readings`() {
        val ipas = gen.generate("Shweta").map { it.ipa() }
        assertTrue(ipas.any { "t̪" in it } && ipas.any { "ʈ" in it }, ipas.toString())
    }

    @Test fun `th covers aspirated and plain South Indian readings`() {
        val es = gen.generate("Preetha", 5).map { it.espeakPhonemes() }
        assertTrue(es.any { "t#" in it } && es.any { Regex("t[^#.]").containsMatchIn(it) || it.endsWith("t]]") }, es.toString())
    }

    @Test fun `vowel length variants are produced`() {
        val ipas = gen.generate("Rohit").map { it.ipa() }
        assertTrue(ipas.any { "ɪ" in it } && ipas.any { "iː" in it }, ipas.toString())
    }

    @Test fun `aspirated digraphs map to aspirated phones`() {
        val lat = G2PEngine().lattice("Bhavesh")
        assertEquals("bh", lat.first().grapheme)
        assertEquals(listOf("bh"), lat.first().readings.single().phones)
    }

    @Test fun `syllabification and default stress`() {
        val syl = Syllabifier.split(Phones.parse("a n a n y aa"))
        assertEquals(3, syl.size)                       // a.nan.yaa
        assertEquals(1, Syllabifier.defaultStress(syl))  // closed 'nan' is the last heavy non-final syllable
    }

    @Test fun `noise characters are ignored and empty names rejected`() {
        assertTrue(gen.generate("  Ri-ya! ").isNotEmpty())
        assertFailsWith<IllegalArgumentException> { gen.generate("   ") }
        assertFailsWith<IllegalArgumentException> { gen.generate("123") }
    }
}
