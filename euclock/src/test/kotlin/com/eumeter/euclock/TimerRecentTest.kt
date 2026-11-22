package com.eumeter.euclock

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Timers page's one-tap row (usability U56): the lengths last started once, then the presets. */
class TimerRecentTest {
    @Test fun `a length just used comes first, once, and only a few are kept`() {
        assertEquals(listOf(420L), TimerRecent.used(emptyList(), 420))
        assertEquals(listOf(90L, 420L), TimerRecent.used(listOf(420), 90))
        assertEquals(listOf(420L, 90L), TimerRecent.used(listOf(90, 420), 420))
        assertEquals(listOf(5L, 4L, 3L), TimerRecent.used(listOf(4, 3, 2, 1), 5))
        assertEquals(listOf(4L, 3L), TimerRecent.used(listOf(4, 3), 0))
    }

    @Test fun `the row offers the recent lengths first and each length once`() {
        assertEquals(listOf(420L, 300L, 60L), TimerRecent.offered(listOf(420, 300), listOf(60, 300)))
        assertEquals(listOf(60L, 300L), TimerRecent.offered(emptyList(), listOf(60, 300)))
    }
}
