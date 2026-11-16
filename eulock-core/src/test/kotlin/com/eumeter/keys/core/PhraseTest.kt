package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class PhraseTest {

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    // Published BIP39 vectors (Trezor's), cross-checked with an independent
    // Python implementation over the official list.
    private val vectors = listOf(
        "00".repeat(32) to "abandon ".repeat(23) + "art",
        "7f".repeat(32) to "legal winner thank year wave sausage worth useful ".repeat(3).trim().replaceAfterLast(' ', "title"),
        "80".repeat(32) to "letter advice cage absurd amount doctor acoustic avoid ".repeat(3).trim().replaceAfterLast(' ', "bless"),
        "ff".repeat(32) to "zoo ".repeat(23) + "vote",
        "68a79eaca2324873eacc50cb9c6eca8cc68ea5d936f98787c60c7ebc74e6ce7c" to
            "hamster diagram private dutch cause delay private meat slide toddler razor book happy fancy gospel tennis maple dilemma loan word shrug inflict delay length",
        "9f6a2878b2520799a44ef18bc7df394e7061a224d2c33cd015b157d746869863" to
            "panda eyebrow bullet gorilla call smoke muffin taste mesh discover soft ostrich alcohol speed nation flash devote level hobby quick inner drive ghost inside",
    )

    @Test fun wordlistIsTheOfficialOne() {
        assertEquals(2048, Bip39.words.size)
        assertEquals("abandon", Bip39.words.first())
        assertEquals("zoo", Bip39.words.last())
        assertEquals(2048, Bip39.words.map { it.take(4) }.toSet().size)
    }

    @Test fun encodesPublishedVectors() {
        for ((e, words) in vectors) assertEquals(words, PhraseCodec.toWords(hex(e)).joinToString(" "))
    }

    @Test fun decodesPublishedVectors() {
        for ((e, words) in vectors) {
            val r = PhraseReader.read(words)
            assertNull(r.problem)
            assertEquals(e, r.phrase!!.entropy().toHex())
        }
    }

    @Test fun roundTripsRandomPhrases() {
        val rnd = SecureRandom()
        repeat(500) {
            val p = Phrase.generate(rnd)
            assertEquals(p, PhraseReader.read(p.words().joinToString(" ")).phrase)
        }
    }

    @Test fun readsTheWayPeopleWriteThingsDown() {
        val words = vectors[4].second.split(' ')
        val numbered = words.mapIndexed { i, w -> "${i + 1}. ${w.uppercase()}" }.joinToString(",\n  ")
        assertEquals(vectors[4].first, PhraseReader.read(numbered).phrase!!.entropy().toHex())
        // Four-letter (or longer) unique prefixes are enough.
        val short = words.joinToString(" ") { if (it.length > 4) it.take(4) else it }
        assertEquals(vectors[4].first, PhraseReader.read(short).phrase!!.entropy().toHex())
    }

    @Test fun reportsUnknownWordsWithSuggestionsAndNeverGuesses() {
        val words = vectors[4].second.split(' ').toMutableList()
        words[2] = "privte"
        val r = PhraseReader.read(words.joinToString(" "))
        assertNull(r.phrase)
        assertTrue(r.problem!!, r.problem!!.contains("word 3"))
        assertTrue(r.slots[2].suggestions.contains("private"))
    }

    @Test fun catchesAWrongButRealWordByChecksumMostly() {
        // A valid word in the wrong place fails the 8-bit checksum 255 times in 256.
        val base = vectors[5].second.split(' ')
        var caught = 0
        for (w in listOf("apple", "zone", "cable", "mirror", "rabbit")) {
            val c = base.toMutableList(); c[7] = w
            if (PhraseReader.read(c.joinToString(" ")).phrase == null) caught++
        }
        assertTrue(caught >= 4)
    }

    @Test fun countsWords() {
        val r = PhraseReader.read("abandon ability able")
        assertNull(r.phrase)
        assertEquals("3 of 24 words", r.problem)
    }

    @Test fun neverPrintsItself() {
        val p = Phrase.generate()
        assertFalse(p.toString().contains(p.words()[0]))
    }

    @Test fun prefixesShorterThanFourAreNotResolved() {
        assertNull(PhraseReader.resolve("aba"))
        assertNotNull(PhraseReader.resolve("act"))   // a real three-letter word
        assertEquals(Bip39.indexOf("abandon"), PhraseReader.resolve("aban"))
    }
}
