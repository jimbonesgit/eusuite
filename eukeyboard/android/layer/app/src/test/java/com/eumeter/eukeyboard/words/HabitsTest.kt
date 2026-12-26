// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.eukeyboard.words.Habits.Kind
import com.eumeter.eukeyboard.words.Habits.Slip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** A hand's own key mistakes: the words are made up or plain, the hand is nobody's. What it is worth: tests/habits_bench.sh. */
class HabitsTest {
    private val mForN = Slip(Kind.HIT, 'n', 'm')
    private val once = Slip(Kind.ONCE, Habits.ANY, Habits.ANY)
    private fun between(typed: String, meant: String) = Habits.between(Habits.plain(typed), Habits.plain(meant))
    /** Words typed right, and every [every]th one with m for n. */
    private fun hand(words: Int, every: Int, h: Habits = Habits()) = h.apply {
        repeat(words) { i -> if (i % every == 0) learn("zomer", "zoner") else learn("zoner", "zoner"); learn("quimbasse", "quimbasse") }
    }

    @Test fun eachKindOfSlipIsNamed() {
        assertEquals(listOf(mForN), between("zomer", "zoner"))
        assertEquals(listOf(Slip(Kind.LEFT, 'n', 'n')), between("zoer", "zoner"))
        assertEquals(listOf(Slip(Kind.TWICE, 'n', 'n')), between("zonner", "zoner"))
        assertEquals(listOf(once), between("quimbase", "quimbasse"))
        assertEquals(listOf(Slip(Kind.SWAP, 'o', 'n')), between("znoer", "zoner"))
        assertEquals(2, between("zomre", "zoner")!!.size)
        assertEquals(emptyList<Slip>(), between("Zöner", "zoner"))         // an accent or a capital is no slip of the finger
        assertNull(between("zoxner", "zoner"))                            // a stray letter says nothing
        assertNull(between("quimb", "quimbasse")); assertNull(between("abcd", "zoner"))
    }

    @Test fun aHabitIsFoundAndExplainsAWordNeverMistypedBefore() {
        val h = hand(100, 5)
        assertEquals(setOf(mForN), h.active().keys)
        assertEquals(0.2, h.said().single().share, 0.05)
        val on = h.active()
        assertTrue(Habits.points(on, "lumdi", "lundi") > 20_000)
        assertEquals(0, Habits.points(on, "lumdi", "lumbi"))              // not a slip of this hand
        assertEquals(0, Habits.points(on, "lundi", "lundi"))
        assertEquals(0, Habits.points(on, "lumdi", "lun di"))
    }

    @Test fun littleSaysNothing() {
        assertTrue(Habits().active().isEmpty())
        val h = Habits(); repeat(3) { h.learn("zomer", "zoner") }
        assertTrue(h.active().isEmpty())
        // often enough, but no more often than any hand does it
        val rare = Habits(); repeat(3000) { i -> rare.learn(if (i % 250 == 0) "zomer" else "zoner", "zoner") }
        assertTrue(rare.active().isEmpty())
    }

    @Test fun aHandThatSlipsEverywhereAlikeHasNoHabit() {
        val r = Random(7); val h = Habits(); val keys = "abcdefghijklmnopqrstuvwxyz"
        val near = keys.associateWith { c -> List(4) { keys[(c - 'a' + 1 + 5 * it) % 26] } }
        repeat(4000) {
            val w = CharArray(6) { keys[r.nextInt(26)] }; val t = w.clone()
            for (i in t.indices) if (r.nextInt(25) == 0) t[i] = near.getValue(t[i])[r.nextInt(4)]
            h.learn(String(t), String(w))
        }
        assertTrue("found ${h.said()}", h.active().size <= 2)
    }

    @Test fun aHabitGivenUpFades() {
        val h = hand(100, 5)
        repeat(1500) { h.learn("zoner", "zoner") }
        assertTrue(h.active().isEmpty())
    }

    @Test fun aWordTakenBackInTheMiddleIsHeldAgainstItsBeginning() {
        val h = Habits()
        assertTrue(h.learn("zom", "zoner", partial = true))
        assertEquals(1, h.text().lines().count { it.startsWith("hit,n,m,1.000") })
        assertFalse(h.text().contains("letter,r"))                        // what was not typed is not counted
        assertTrue(h.learn("zone", "zoner", partial = true))              // only unfinished: no slip
        assertFalse(h.text().contains("left,"))
        assertFalse(Habits().learn("zom", "zoner"))                       // as a whole word it is too far off
    }

    @Test fun whatTheKeyboardPutRightCountsHalf() {
        val h = Habits(); repeat(10) { h.learn("zomer", "zoner", Habits.HALF) }
        assertTrue(h.text().lines().any { it.startsWith("hit,n,m,") && it.split(',')[3].toDouble() in 4.8..5.0 })
    }

    @Test fun switchedOffAndForgotten() {
        val h = hand(100, 5)
        h.switch(mForN, false)
        assertTrue(h.active().isEmpty()); assertTrue(h.said().single().off)
        h.switch(mForN, true); assertEquals(1, h.active().size)
        h.forget(mForN); assertTrue(h.said().isEmpty())
        hand(10, 1, h); assertEquals(setOf(mForN), h.active().keys)       // made again, it is a habit again
    }

    @Test fun theFileSaysTheSameAndHoldsNoWord() {
        val h = hand(100, 5); repeat(9) { h.learn("quimbase", "quimbasse"); h.learn("znoer", "zoner") }
        h.switch(once, false)
        val r = Random(3); repeat(500) { h.lean.touched(0.2 + r.nextGaussian() * 0.1, -0.02) }
        val text = h.text(); val again = Habits.read(text)
        assertEquals(text, again.text())
        assertEquals(h.active().mapValues { "%.2f".format(it.value) }, again.active().mapValues { "%.2f".format(it.value) })
        assertEquals(h.lean.off.first, again.lean.off.first, 0.001)
        for (w in listOf("zoner", "zomer", "quimbasse")) assertFalse(text.contains(w))
        for (l in text.lines().drop(1).filter { it.isNotEmpty() }) l.split(',').let { assertEquals(l, 5, it.size); assertEquals(l, 1, it[1].length) }
    }

    @Test fun aBrokenFileIsLessAndNeverACrash() {
        val h = Habits.read("nonsense\nletter,n,,9999999,\nletter,nn,,5,\nletter,1,,5,\nhit,n,m,NaN,\nhit,n,m,1e99,\nhit,q,w,5,\nacross,n,7,5,\nacross,*,x,5,\nonce,*,*,5,\nswap,a,b,5,\n,,,,\nletter,n")
        assertEquals(600.0, h.meant(), 0.0)
        assertTrue(h.said().all { it.share <= 1.0 })
        assertEquals(0.0, h.lean.away, 0.0)
        assertNotNull(Habits.read("").text())
    }

    @Test fun aLeanIsLearntOnlyWhenItIsSure() {
        val r = Random(1); val low = Lean(); val middle = Lean()
        repeat(100) { low.touched(0.0, 0.2 + r.nextGaussian() * 0.15) }
        assertEquals(0.0, low.away, 0.0)                                  // not enough yet
        repeat(900) { low.touched(r.nextGaussian() * 0.2, 0.2 + r.nextGaussian() * 0.15); middle.touched(r.nextGaussian() * 0.2, r.nextGaussian() * 0.2) }
        assertEquals(0.0, low.off.first, 0.0); assertTrue(low.off.second in 0.1..0.2)
        assertEquals(0.0, middle.away, 0.0)
    }
}
