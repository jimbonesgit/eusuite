package com.eumeter.ui.reminder

import org.junit.Assert.assertEquals
import org.junit.Test

/** Done on a reminder's own page: a ring that waits is answered as that ring, whatever follows it. */
class TappedDoneTest {
    private val now = 1_000_000L

    @Test fun `January's ring of twelve single months is answered alone`() =
        assertEquals(TappedDone.RING, tappedDone(once = true, next = now + 5_000, waits = true, shown = now - 100, now = now))

    @Test fun `answered already, with more to come, Done is not offered again on that ring`() =
        assertEquals(TappedDone.NONE, tappedDone(once = true, next = now + 5_000, waits = false, shown = now - 100, now = now))

    @Test fun `ahead of its time, or with nothing left to come, it is taken off as done`() {
        assertEquals(TappedDone.REMINDER, tappedDone(once = true, next = now + 5_000, waits = false, shown = now + 5_000, now = now))
        assertEquals(TappedDone.REMINDER, tappedDone(once = true, next = null, waits = false, shown = now - 100, now = now))
        assertEquals(TappedDone.RING, tappedDone(once = true, next = null, waits = true, shown = now - 100, now = now))
    }

    @Test fun `one that repeats is never finished`() {
        assertEquals(TappedDone.NONE, tappedDone(once = false, next = now + 5_000, waits = false, shown = now + 5_000, now = now))
        assertEquals(TappedDone.RING, tappedDone(once = false, next = now + 5_000, waits = true, shown = now - 100, now = now))
    }
}
