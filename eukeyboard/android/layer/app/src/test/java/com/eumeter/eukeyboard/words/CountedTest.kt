// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CountedTest {
    private val day = "2027/01/01"
    private fun Counted.typed(s: String, n: Int = 1) = repeat(n) { (listOf("", "") + s.split(' ')).windowed(3).forEach { add(it, day) } }

    @Test fun whatFollowedTwiceIsOfferedAndWhatFollowedOnceIsNot() {
        val c = Counted(3, 100); c.typed("see you tomorrow")
        assertEquals(emptyList<String>(), c.next("see", "you", 3))
        c.typed("see you tomorrow")
        assertEquals(listOf("tomorrow"), c.next("see", "you", 3))
        assertEquals("the start of a sentence too", listOf("see"), c.next("", "", 3))
    }

    @Test fun bothWordsBeforeSayMoreThanOne() {
        val c = Counted(3, 100); c.typed("see you tomorrow", 3); c.typed("thank you so", 5)
        assertEquals(listOf("tomorrow", "so"), c.next("see", "you", 3))
        assertEquals(listOf("so", "tomorrow"), c.next("thank", "you", 3))
        assertEquals("after another word, the more frequent", listOf("so"), c.next("call", "you", 1))
    }

    @Test fun thePageListsWhatIsOfferedWhateverStoodBefore() {
        val c = Counted(3, 100); c.typed("see you tomorrow"); c.typed("call you tomorrow")
        val p = c.pairs().single { it.word == "tomorrow" }
        assertEquals("you", p.before); assertEquals(2, p.times)
        c.forget { it in p.lines }
        assertEquals(emptyList<String>(), c.next("see", "you", 3))
    }

    @Test fun aTypingTakenBackAndAWordForgottenLeaveNothing() {
        val c = Counted(3, 100); c.typed("see you tomorrow", 2)
        c.less(listOf("see", "you", "tomorrow"))
        assertEquals(emptyList<String>(), c.next("see", "you", 3))
        val were = c.forget { "you" in it.words }
        assertTrue(c.all().none { "you" in it.words })
        c.back(were)
        assertEquals(2, c.all().first { it.words == listOf("", "see", "you") }.times)
    }

    @Test fun theFileIsPlainAndReadBackAsItWas() {
        val c = Counted(3, 100); c.typed("see you tomorrow", 2)
        assertTrue("see,you,tomorrow,2,$day\n" in c.text())
        assertEquals(c.text(), Counted.read(c.text(), 3, 100).text())
        assertEquals("what is no line is skipped", 1, Counted.read("x\na,b,c,2,$day\na,b,c,many,$day\na,b,,2,$day\n", 3, 100).all().size)
        val a = Counted(1, 10); a.add(listOf("ann@example.com"), day)
        assertEquals("ann@example.com,1,$day\n", a.text())
    }

    @Test fun whenFullTheRareAndOldMakeRoom() {
        val c = Counted(1, 10); c.add(listOf("often"), "2020/01/01"); c.add(listOf("often"), "2020/01/01")
        for (i in 1..30) c.add(listOf("w$i"), "2026/01/%02d".format(i))
        assertTrue(c.all().size <= 10); assertEquals("often", c.all().first().words[0]); assertTrue(c.all().any { it.words[0] == "w30" })
    }
}
