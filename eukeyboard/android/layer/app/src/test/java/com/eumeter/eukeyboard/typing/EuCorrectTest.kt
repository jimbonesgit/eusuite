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

    private val common = mapOf("this" to 200, "is" to 210, "i" to 196, "was" to 205, "hello" to 120, "world" to 160, "good" to 180, "morning" to 150,
        "house" to 160, "then" to 190, "a" to 208, "lava" to 109, "lander" to 83, "eau" to 63, "b" to 90, "words" to 150, "us" to 150, "thus" to 120)
    private fun guess(typed: String, vararg offered: String, read: Double? = -3.5, sure: Float = 0.1f, own: Boolean = false): String? =
        offered.getOrNull(EuCorrect.guess(typed, offered.toList(), near, 0.188f, read, own, { common[it.lowercase()] ?: -1 }, { sure }))

    @Test fun aLetterBesideTheSpaceBarIsReadAsTheSpace() {
        assertEquals("this is", guess("thisbis", "this his", "this is", "this bus"))
        assertEquals("hello world", guess("hellonworld", "hello world", "hell on world"))
        assertEquals("I was", guess("Ivwas", "I was", "I've as", read = null))
        assertEquals("Good morning", guess("goodnmorning", "Good morning", read = null))
    }

    @Test fun andSoItIsWithOneSlipInOneOfTheWords() {
        assertEquals("this house", guess("thisbhouze", "this house"))
        assertEquals("good morning", guess("gpodnmorning", "good morning"))
        assertEquals("a word alone with no slip goes first", "this is", guess("thisbis", "thus is", "this is"))
        assertNull("two slips", guess("thizbhouze", "this house"))
        assertNull("a slip in a short word is any word", guess("thisbir", "this is", sure = 0f))
        assertNull("a name keeps its letters", guess("Thisbhouze", "this house", read = null))
    }

    @Test fun onlyALetterBesideTheSpaceBarAndOnlyCommonWords() {
        assertNull("a letter far from the bar", guess("thisqis", "this is"))
        assertNull("a space put in, no letter read as one", guess("thenhouse", "then house", read = null))
        assertNull("three words", guess("hellonworld", "hell on world"))
        assertNull("no candidate", guess("thisbis"))
        assertNull("the space at an end", guess("nthis", " this"))
        assertNull("words hardly anybody writes", guess("landerneau", "lander eau"))
        assertNull("a letter that is no word", guess("lavanb", "lava b"))
        assertNull("no word at all: an address, a code", guess("this.bis@x", "this is"))
    }

    // ── T71 ──
    @Test fun theLessItReadsLikeAWordTheLessSureTheGuessMustBe() {
        assertEquals("words", guess("wjrds", "words", read = -3.9, sure = 0.11f))
        assertNull("it reads like a name", guess("zorbeth", "words", read = -2.6, sure = 0.11f))
        assertEquals("and is corrected when the keyboard is sure, as before", "words", guess("zorbeth", "words", read = -2.6, sure = 0.3f, own = true))
        assertNull("but to a rare word only when surer", guess("zander", "lander", read = -2.4, sure = 0.2f, own = true))
        assertEquals("lander", guess("zander", "lander", read = -2.4, sure = 0.4f, own = true))
        assertEquals("words", guess("wjrds", "words", sure = 0.2f, own = true))
        assertEquals("a capital of its own: HeliBoard's rule alone", "Words", guess("Wjrds", "Words", read = null, sure = 0.2f, own = true))
        assertNull("a guess is a common word", guess("wjndr", "lander", read = -3.9, sure = 0.15f))
        assertNull("too far from anything", guess("wjrds", "words", read = -6.0, sure = 0.04f))
        assertNull("a capital of its own", guess("Wjrds", "Words", read = null))
        assertNull("three letters are anything", guess("wjr", "was", read = -6.0))
    }

    @Test fun slipsAreCounted() {
        assertEquals(0, EuCorrect.slips("house", "house")); assertEquals(1, EuCorrect.slips("houze", "house"))
        assertEquals(1, EuCorrect.slips("huose", "house")); assertEquals(1, EuCorrect.slips("hose", "house"))
        assertEquals(1, EuCorrect.slips("housse", "house")); assertEquals(2, EuCorrect.slips("hpuze", "house"))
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
