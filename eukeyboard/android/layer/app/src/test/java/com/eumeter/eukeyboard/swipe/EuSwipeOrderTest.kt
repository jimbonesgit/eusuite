// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.swipe

import org.junit.Assert.assertEquals
import org.junit.Test

class EuSwipeOrderTest {
    @Test fun theSentenceBreaksATie() {
        val found = listOf("us" to 0f, "is" to -0.4f, "id" to -1.2f)
        assertEquals(listOf("is", "us", "id"), EuSwipeOrder.order(found, listOf("is", "was", "has")).map { it.first })
    }

    @Test fun theBestIsAlwaysZeroAndTheOthersBelow() {
        val out = EuSwipeOrder.order(listOf("us" to 0f, "is" to -0.4f), listOf("is"))
        assertEquals(0f, out[0].second, 0.0001f)
        assertEquals(true, out[1].second < 0f)
    }

    @Test fun aWordFarFromThePathIsNeverBroughtUp() {
        val found = listOf("hello" to 0f, "help" to -5f)
        assertEquals(listOf("hello", "help"), EuSwipeOrder.order(found, listOf("help")).map { it.first })
    }

    @Test fun aClearWinnerStaysFirst() {
        val found = listOf("there" to 0f, "three" to -2.5f)
        assertEquals(listOf("there", "three"), EuSwipeOrder.order(found, listOf("three")).map { it.first })
    }

    @Test fun nothingExpectedChangesNothing() {
        val found = listOf("a" to 0f, "b" to -1f)
        assertEquals(found, EuSwipeOrder.order(found, emptyList()))
        assertEquals(found, EuSwipeOrder.order(found, listOf("zebra")))
    }

    @Test fun capitalsDoNotHideAWord() {
        val found = listOf("pairs" to 0f, "paris" to -0.3f)
        assertEquals(listOf("paris", "pairs"), EuSwipeOrder.order(found, listOf("Paris")).map { it.first })
    }

    @Test fun wordsTheSentenceSaysNothingOfKeepTheirOrder() {
        val found = listOf("a" to 0f, "b" to -0.5f, "c" to -0.5f, "d" to -0.6f)
        assertEquals(listOf("d", "a", "b", "c"), EuSwipeOrder.order(found, listOf("d")).map { it.first })
    }

    private fun kept(text: String, most: Int) = String(EuSwipeOrder.mostUsed(text.toByteArray(), most))

    @Test fun aShortListIsGivenWhole() {
        val text = "le\t200\nchat\t90\nzorbly\t1\n"
        assertEquals(text, kept(text, 3))
        assertEquals(text, kept(text, 200_000))
    }

    @Test fun aLongListKeepsTheMostUsedInTheDictionarysOrder() {
        val text = "zorbly\t1\nle\t200\nflimwick\t2\nchat\t90\nmaison\t120\n"
        assertEquals("le\t200\nchat\t90\nmaison\t120\n", kept(text, 3))
        assertEquals("le\t200\n", kept(text, 1))
    }

    @Test fun amongWordsOfTheSameFrequencyTheFirstOnesStay() {
        val text = "a\t50\nb\t50\nc\t50\nd\t200\n"
        assertEquals("a\t50\nb\t50\nd\t200\n", kept(text, 3))
    }

    @Test fun aLastLineWithoutItsNewlineAndALineWithoutANumberAreNotLost() {
        assertEquals("le\t200\nchat\t90", kept("odd\nle\t200\nchat\t90", 2))
        assertEquals("odd\nle\t200\nchat\t90", kept("odd\nle\t200\nchat\t90", 3))
    }
}
