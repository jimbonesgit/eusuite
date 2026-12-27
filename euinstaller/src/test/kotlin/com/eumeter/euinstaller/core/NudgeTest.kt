package com.eumeter.euinstaller.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Check, if you have not lately" (core/Nudge.kt; docs/EUINSTALLER.md, "A nudge from the family"): what euinstaller
 * makes of a family app's nudge. The app's side is eu-seam's `EuNudgeTest`.
 */
class NudgeTest {
    private val h = 60 * 60_000L
    private val now = 1_800_000_000_000L
    private fun says(lastGood: Long, lastTaken: Long = 0, family: Boolean = true, auto: Boolean = true) = Nudge.says(now, family, auto, lastGood, lastTaken)

    @Test fun `a daily check that is a day old or never was is run`() {
        assertEquals(Nudge.Says.CHECKS, says(lastGood = 0))
        assertEquals(Nudge.Says.CHECKS, says(lastGood = now - 24 * h))
        assertEquals(Nudge.Says.CHECKS, says(lastGood = now - 9 * 24 * h))
    }

    @Test fun `a fresh one is left alone`() {
        assertEquals(Nudge.Says.FRESH, says(lastGood = now - 1))
        assertEquals(Nudge.Says.FRESH, says(lastGood = now - 24 * h + 1))
        // and however long ago the last nudge was
        assertEquals(Nudge.Says.FRESH, says(lastGood = now - 2 * h, lastTaken = now - 30 * h))
    }

    @Test fun `a check that failed is not a fresh one`() {
        // the nudge of an hour and a half ago was taken and its check read no list: the last good one is still days old
        assertEquals(Nudge.Says.CHECKS, says(lastGood = now - 3 * 24 * h, lastTaken = now - 90 * 60_000L))
        assertEquals(Nudge.Says.CHECKS, says(lastGood = 0, lastTaken = now - h))
    }

    @Test fun `twenty apps starting together are one check`() {
        // the first was taken a moment ago; its check has not come back, or failed
        assertEquals(Nudge.Says.JUST_TRIED, says(lastGood = 0, lastTaken = now - 1))
        assertEquals(Nudge.Says.JUST_TRIED, says(lastGood = now - 3 * 24 * h, lastTaken = now - h + 1))
    }

    @Test fun `a clock set back holds nothing off`() {
        assertEquals(Nudge.Says.CHECKS, says(lastGood = now + 5 * 24 * h))
        assertEquals(Nudge.Says.CHECKS, says(lastGood = 0, lastTaken = now + 5 * 24 * h))
    }

    @Test fun `with Update by itself off no app switches it on`() {
        assertEquals(Nudge.Says.OFF, says(lastGood = 0, auto = false))
        assertEquals(Nudge.Says.OFF, says(lastGood = now - 9 * 24 * h, auto = false))
    }

    @Test fun `a stranger is refused whatever the times`() {
        assertEquals(Nudge.Says.STRANGER, says(lastGood = 0, family = false))
        assertEquals(Nudge.Says.STRANGER, says(lastGood = 0, family = false, auto = false))
    }

    @Test fun `the family is a family package signed as euinstaller is`() {
        val signed = setOf("com.eumeter.app", "com.eumeter.keys", "org.other.app")
        assertTrue(Nudge.family("com.eumeter.app") { it in signed })
        assertTrue(Nudge.family("com.eumeter.keys") { it in signed })
        // the family's name under another key (the package is not on the phone, and someone made one of that name)
        assertFalse(Nudge.family("com.eumeter.eumusic") { it in signed })
        // the family's key, were that possible, under another name
        assertFalse(Nudge.family("org.other.app") { it in signed })
        // Android named nobody
        assertFalse(Nudge.family(null) { true })
    }

    @Test fun `an update left behind is looked at three more times and no more`() {
        assertNull(Nudge.again(0)); assertNull(Nudge.again(-4))
        var left = Nudge.LATER_TIMES; var looks = 0
        while (looks < 100) { left = Nudge.again(left) ?: break; looks++ }
        assertEquals(3, looks)
        // a job handed a number of its own gets no more than the three
        assertEquals(2, Nudge.again(1000))
    }

    @Test fun `the numbers are the ones written down`() {
        assertEquals(24 * h, Nudge.FRESH_MS); assertEquals(h, Nudge.TRY_MS); assertEquals(3 * h, Nudge.LATER_MS)
    }
}
