package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-tap timer lengths and typed lengths of any size (Jim, 2026-11-23: "no 30m quick timer option? Or multi hours?"). */
class TimerPresetsTest {
    @Test fun `30 min, 1 h and 2 h are offered from the start`() {
        assertTrue(TimerPresets.DEFAULT.containsAll(listOf(1800L, 3600L, 7200L)))
        assertEquals(TimerPresets.DEFAULT.sorted(), TimerPresets.DEFAULT)
    }

    @Test fun `a list changed by hand gets the new lengths at their places, once`() {
        assertEquals(listOf(60L, 420L, 1800L, 3600L, 7200L), TimerPresets.topUp(listOf(60, 420, 3600)))
        // 20 min the same way (2026-12-22), and it is there from the start between 15 and 25
        assertEquals(listOf(900L, 1200L, 1500L), TimerPresets.topUp(listOf(900, 1500), TimerPresets.ADDED_20))
        assertEquals(listOf(15L, 20, 25), TimerPresets.DEFAULT.map { it / 60 }.filter { it in 15..25 })
        val full = listOf(7200L, 1800L, 60L)
        assertEquals(full, TimerPresets.topUp(full))            // nothing to add: the person's order is left alone
    }

    @Test fun `a length is typed with its units, hours too`() {
        assertEquals(7200L, TimeText.parseLength("2h"))
        assertEquals(5400L, TimeText.parseLength("1h 30m"))
        assertEquals(5400L, TimeText.parseLength("1 h 30 min"))
        assertEquals(5400L, TimeText.parseLength("1h30"))
        assertEquals(5400L, TimeText.parseLength("1.5 hours"))
        assertEquals(5400L, TimeText.parseLength("90 min"))
        assertEquals(45L, TimeText.parseLength("45s"))
        assertEquals(3723L, TimeText.parseLength("1h 2m 3s"))
        assertEquals(36_000L, TimeText.parseLength("10 H"))
        assertNull(TimeText.parseLength("30m 1h"))              // units out of order: not guessed at
        assertNull(TimeText.parseLength("h"))
        assertNull(TimeText.parseLength("2 hrs soon"))
        // as before: a bare number is minutes, and the colon forms
        assertEquals(600L, TimeText.parseLength("10"))
        assertEquals(10_800L, TimeText.parseLength("3:00:00"))
    }
}
