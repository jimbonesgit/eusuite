// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import org.junit.Assert.assertEquals
import org.junit.Test

/** Undo of a Forget on the strip puts the typing engine back as it was (docs/TESTING_2026-12-28.md T10). Made-up engine. */
class ForgetBackTest {
    private val dictionary = setOf("respect", "Paris")
    private val blocked = HashSet<String>()
    private val history = HashSet<String>()
    /** HeliBoard's own forgetting, as DictionaryGroup.removeWord does it. */
    private fun heliboardForgets(word: String) {
        history.remove(word)
        if (word in dictionary) blocked.add(word) else if (word.lowercase() in dictionary) blocked.add(word.lowercase())
    }
    private fun press(word: String): ForgetBack =
        ForgetBack(word, { it in blocked }, { blocked.remove(it) }, { w -> if (w in history) ({ history.add(w); Unit }) else null }).also { heliboardForgets(word) }

    @Test fun aWordShownWithTheSentencesCapitalComesBack() {
        val b = press("Respect")
        assertEquals("HeliBoard blocks the dictionary's own spelling", setOf("respect"), blocked)
        b.undo()
        assertEquals(emptySet<String>(), blocked)
    }

    @Test fun aWordAsTheDictionaryHasItComesBack() {
        for (w in listOf("respect", "Paris")) { val b = press(w); assertEquals(setOf(w), blocked); b.undo(); assertEquals(emptySet<String>(), blocked) }
    }

    @Test fun whatWasBlockedBeforeThePressStaysBlocked() {
        blocked.add("respect")
        press("Respect").undo()
        assertEquals(setOf("respect"), blocked)
    }

    @Test fun aWordOfTheTypingHistoryIsGivenBackToIt() {
        history.add("zorbleth")
        val b = press("zorbleth")
        assertEquals(emptySet<String>(), history)
        b.undo()
        assertEquals(setOf("zorbleth"), history)
    }

    @Test fun aWordNobodyKnewChangesNothingEitherWay() {
        press("quimbasse").undo()
        assertEquals(emptySet<String>(), blocked); assertEquals(emptySet<String>(), history)
    }
}
