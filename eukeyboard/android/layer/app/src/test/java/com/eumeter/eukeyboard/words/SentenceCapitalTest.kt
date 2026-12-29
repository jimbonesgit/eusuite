// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import org.junit.Assert.assertEquals
import org.junit.Test

/** A word saved where a sentence begins is saved without the sentence's capital (docs/TESTING_2026-12-28.md T14). */
class SentenceCapitalTest {
    @Test fun theSentencesCapitalIsNotTheWords() {
        assertEquals("respect", WordStore.sentence("Respect"))
        assertEquals("zorbleth", WordStore.sentence("zorbleth"))
        assertEquals("école", WordStore.sentence("École"))
    }

    @Test fun aCapitalFurtherInIsTheWordsOwn() {
        for (w in listOf("McZorb", "ZORB", "iZorb", "")) assertEquals(w, WordStore.sentence(w))
    }
}
