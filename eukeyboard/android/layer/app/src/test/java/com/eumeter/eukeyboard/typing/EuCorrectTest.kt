// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain rules of correcting (docs/TESTING_2026-12-28.md T5, T8, T13, T16). */
class EuCorrectTest {
    // ── T5 ──
    @Test fun aWordWithItsApostrophePutInIsAContraction() {
        for ((typed, word) in listOf("dont" to "don't", "isnt" to "isn't", "im" to "I'm", "Im" to "I'm", "ive" to "I've", "youre" to "you're",
            "Dont" to "Don't", "jai" to "j'ai", "cest" to "c'est", "quil" to "qu'il", "aujourdhui" to "aujourd'hui", "oclock" to "o’clock"))
            assertTrue("$typed → $word", EuCorrect.contraction(typed, word))
    }

    @Test fun anythingElseChangedIsNotAContraction() {
        for ((typed, word) in listOf("dont" to "font", "dont" to "dont", "dont" to "don't know", "lecole" to "l'école", "don't" to "don't",
            "don" to "don't", "" to "'", "dnot" to "don't", "its" to "it is"))
            assertFalse("$typed → $word", EuCorrect.contraction(typed, word))
    }

    private val english = setOf("don't", "font", "I'm", "I've", "you're", "can't", "cant", "its", "it's", "we're", "were")
    private fun put(typed: String, offered: List<String> = emptyList()) = EuCorrect.apostrophe(typed, offered) { it in english }

    @Test fun aWordThatIsNoneWithoutItsApostropheIsAlwaysGivenIt() {
        assertEquals("offered", "don't", put("dont", listOf("font", "don't")))
        assertEquals("only another word is offered (the third time in a row)", "don't", put("dont", listOf("font", "it")))
        assertEquals("Don't", put("Dont"))
        assertEquals("I'm", put("im"))
        assertEquals("I've", put("ive", listOf("give")))
        assertEquals("j'ai", EuCorrect.apostrophe("jai", emptyList()) { it == "j'ai" })
        assertEquals("L'eau", EuCorrect.apostrophe("Leau", emptyList()) { it == "l'eau" })
    }

    @Test fun aWordThatIsOneStands() {
        for (w in listOf("its", "were", "cant", "font", "don't", "d0nt", "zorbleth", "a")) assertNull(w, put(w, listOf("it's", "we're", "can't", "don't")))
    }

    // ── T13 ──
    private val near = setOf('c', 'v', 'b', 'n', 'm')

    @Test fun aLetterBesideTheSpaceBarIsReadAsTheSpace() {
        assertEquals("this is", EuCorrect.spaceSlip("thisbis", listOf("this his", "this is", "this bus"), near))
        assertEquals("hello world", EuCorrect.spaceSlip("hellonworld", listOf("hello world", "hell on world"), near))
        assertEquals("I was", EuCorrect.spaceSlip("Ivwas", listOf("I was", "I've as"), near))
        assertEquals("Good morning", EuCorrect.spaceSlip("goodnmorning", listOf("Good morning"), near))
    }

    @Test fun onlyALetterBesideTheSpaceBarAndOnlyOne() {
        assertNull("a letter far from the bar", EuCorrect.spaceSlip("thisqis", listOf("this is"), near))
        assertNull("a space put in, no letter read as one", EuCorrect.spaceSlip("thenhouse", listOf("then house"), near))
        assertNull("other letters changed too", EuCorrect.spaceSlip("thisbis", listOf("thus is", "this us"), near))
        assertNull("three words", EuCorrect.spaceSlip("hellonworld", listOf("hell on world"), near))
        assertNull("no candidate", EuCorrect.spaceSlip("thisbis", emptyList(), near))
        assertNull("the space at an end", EuCorrect.spaceSlip("nthis", listOf(" this"), near))
    }

    // ── T8 ──
    @Test fun everySignEndsAWordAsASpaceDoes() {
        for (c in "%#$^~`\\€£°”»—–•§") assertTrue("$c", EuCorrect.endsWord(c.code, separator = false, inWord = false))
    }

    @Test fun lettersDigitsAndWhatBelongsInAWordGoOnWithIt() {
        assertFalse("a letter", EuCorrect.endsWord('e'.code, false, true))
        assertFalse("an apostrophe", EuCorrect.endsWord('\''.code, false, true))
        assertFalse("a hyphen", EuCorrect.endsWord('-'.code, false, true))
        assertFalse("a digit", EuCorrect.endsWord('4'.code, false, false))
        assertFalse("an address", EuCorrect.endsWord('@'.code, false, false))
        assertFalse("an accent put on a letter", EuCorrect.endsWord(0x0301, false, false))
        assertFalse("what HeliBoard already takes for a separator stays HeliBoard's", EuCorrect.endsWord('.'.code, true, false))
    }

    // ── T16 ──
    @Test fun whatWasReallyTypedIsRememberedForTheWordTheKeyboardWrote() {
        val b = EuCorrect.Back()
        b.corrected("wrod", "word")
        assertEquals("wrod", b.typed("word"))
        assertNull(b.typed("wrod")); assertNull(b.typed("world")); assertNull(b.typed(null))
    }

    @Test fun aWordLeftAsTypedIsNotRemembered() {
        val b = EuCorrect.Back()
        b.corrected("word", "word"); b.corrected("", "word")
        assertNull(b.typed("word"))
    }

    @Test fun takenBackOrChosenItIsForgotten() {
        val b = EuCorrect.Back()
        b.corrected("wrod", "word"); b.settled("word")
        assertNull(b.typed("word"))
    }

    @Test fun onlyTheLastFewAndTheNewestForAWord() {
        val b = EuCorrect.Back(3)
        b.corrected("aa", "a1"); b.corrected("bb", "b1"); b.corrected("cc", "c1"); b.corrected("dd", "d1")
        assertNull(b.typed("a1")); assertEquals("bb", b.typed("b1")); assertEquals("dd", b.typed("d1"))
        b.corrected("xx", "b1")
        assertEquals("xx", b.typed("b1")); assertEquals("cc", b.typed("c1"))
        b.clear()
        assertNull(b.typed("b1"))
    }

    // ── T11: a word with hyphens is checked as a whole, then part by part ──
    private val words = setOf("word", "other", "well", "known", "blue")
    private val fixes = mapOf("wrod" to "word", "konwn" to "known", "bleu" to "blue")

    @Test fun eachPartThatIsNoWordIsPutRight() {
        assertEquals("word-other", EuCorrect.hyphenated("wrod-other", { it in words }, { fixes[it] }))
        assertEquals("well-known", EuCorrect.hyphenated("well-konwn", { it in words }, { fixes[it] }))
        assertEquals("word-known-blue", EuCorrect.hyphenated("wrod-konwn-bleu", { it in words }, { fixes[it] }))
    }

    @Test fun partsThatAreWordsOrHaveNoCorrectionStand() {
        assertNull(EuCorrect.hyphenated("well-known", { it in words }, { fixes[it] }))
        assertNull(EuCorrect.hyphenated("zorb-leth", { it in words }, { fixes[it] }))
        assertNull(EuCorrect.hyphenated("word", { it in words }, { fixes[it] }))
        assertNull(EuCorrect.hyphenated("wrod-", { it in words }, { fixes[it] }))
        assertNull(EuCorrect.hyphenated("x-wrod2", { it in words }, { fixes[it] }))
    }
}
