package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bell's history (shared shape) and a desktop notification read through the phone's rules. */
class BellBookTest {
    @Test fun keepsOnceNewestFirstAndForgetsAfterTwoWeeks() {
        val b = BellBook(keepMs = 1000L, max = 3)
        b.add("p", "Ada", "hi", at = 10, now = 10)
        b.add("p", "Ada", "hi", at = 20, now = 20)        // the same again: one row
        b.add("q", "Bo", "", at = 30, now = 30, app = "Signal", ref = "conv:4")
        assertNull(b.add("q", "", "", at = 31, now = 31))   // says nothing
        assertEquals(listOf("Bo", "Ada"), b.items().map { it.title })
        val back = BellBook().apply { load(b.toJson()) }
        assertEquals("conv:4", back.items().first().ref)
        assertEquals("Signal", back.items().first().app)
        b.prune(1025)
        assertEquals(listOf("Bo"), b.items().map { it.title })
        repeat(5) { b.add("r", "n$it", "x", at = 1025L + it, now = 1025L + it) }
        assertEquals(3, b.items().size)
        assertEquals(1, b.items(from = 1029).size)
    }

    @Test fun desktopFactsReadLikeThePhones() {
        val s = NotifBell.Settings(keep = NotifBell.KEEP_MESSAGES)
        val im = DeskBell.facts("org.thoughtcrime.securesms", "im.received", urgency = 1, resident = false, message = true)
        assertTrue(NotifBell.keeps(s, false, im))
        assertTrue(NotifBell.takeable(im))
        val mail = DeskBell.facts("desktop:thunderbird", null, 1, false, message = true, email = true)
        assertFalse(NotifBell.keeps(s, false, mail))               // emails don't count unless asked
        assertTrue(NotifBell.keeps(s.copy(emails = true), false, mail))
        val call = DeskBell.facts("desktop:phone", "call.incoming", 1, false, message = false)
        assertFalse(NotifBell.takeable(call))
        val critical = DeskBell.facts("desktop:x", null, urgency = 2, resident = false, message = false)
        assertFalse(NotifBell.takeable(critical))
        val resident = DeskBell.facts("desktop:x", null, 1, resident = true, message = false)
        assertFalse(NotifBell.takeable(resident))
        assertEquals("missed_call", DeskBell.category("call.unanswered"))
        assertEquals("7 notifications came while you were in Work", BellBook.afterwardTitle(7, "Work"))
    }
}
