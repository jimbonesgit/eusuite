package com.eumeter.desktop

import com.eumeter.desktop.ui.PressVote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** One sideways push = one page, whatever its length; two pages = two pushes. */
class PressVoteTest {

    private var now = 1_000L
    private val vote = PressVote { now }

    /** A push of [count] presses over [spanMs], [opposite] of them the other way, interleaved. */
    private fun push(count: Int, spanMs: Long, bias: Int, opposite: Int = 0): List<Int> {
        val steps = mutableListOf<Int>()
        repeat(count) { i ->
            now += spanMs / count
            val dir = if (i % 2 == 1 && i / 2 < opposite) -bias else bias
            vote.press(dir).takeIf { it != 0 }?.let { steps += it }
        }
        return steps
    }

    @Test
    fun `a short push turns one page`() {
        assertEquals(listOf(1), push(count = 20, spanMs = 100, bias = 1))
    }

    @Test
    fun `a long human push still turns only one page`() {
        // Hundreds of presses over a second and a half: the first attempt's
        // cooldown turned this into a page every 350 ms — the end, always.
        assertEquals(listOf(1), push(count = 400, spanMs = 1_500, bias = 1))
    }

    @Test
    fun `a push whose presses point both ways goes with the majority`() {
        assertEquals(listOf(1), push(count = 200, spanMs = 400, bias = 1, opposite = 90))
    }

    @Test
    fun `a flick shorter than the window is decided when it closes`() {
        vote.press(-1); now += 10; vote.press(-1)
        assertEquals(0, vote.press(-1))
        now += 60
        assertEquals(-1, vote.decide())
        assertFalse(vote.open)
    }

    @Test
    fun `two pushes with a pause between turn two pages`() {
        push(count = 100, spanMs = 300, bias = 1)
        now += 300
        assertEquals(listOf(1), push(count = 100, spanMs = 300, bias = 1))
    }

    @Test
    fun `a tie inside the window goes the way the push began`() {
        vote.press(-1); now += 10; vote.press(1)
        now += 60
        assertEquals(-1, vote.decide())
    }
}
