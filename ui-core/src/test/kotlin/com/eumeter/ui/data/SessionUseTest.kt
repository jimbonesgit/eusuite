package com.eumeter.ui.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionUseTest {
    private val m = 60_000L

    @Test fun clipsStretchesToTheSpan() {
        val ev = listOf(
            SessionUse.Event("screen", "", 0, 30 * m),            // half inside
            SessionUse.Event("app", "a", 10 * m, 25 * m),         // 10 min inside
            SessionUse.Event("app", "b", 20 * m, 21 * m),         // all inside
            SessionUse.Event("app", "b", 90 * m, 95 * m),         // outside
            SessionUse.Event("unlock", "", 16 * m, 16 * m),
            SessionUse.Event("unlock", "", 60 * m, 60 * m),       // outside (end is exclusive)
        )
        val s = SessionUse.summarise(ev, 15 * m, 60 * m, messages = null)
        assertEquals(15 * m, s.screenMs)
        assertEquals(1, s.unlocks)
        assertEquals(listOf("a" to 10 * m, "b" to 1 * m), s.apps)
        assertNull(s.messages)
    }

    @Test fun countsMessagesByApp() {
        val msgs = listOf(SessionUse.Event("arrival", "wa", 5 * m, 5 * m), SessionUse.Event("arrival", "wa", 6 * m, 6 * m),
            SessionUse.Event("arrival", "sig", 7 * m, 7 * m), SessionUse.Event("arrival", "wa", 99 * m, 99 * m))
        val s = SessionUse.summarise(emptyList(), 0, 60 * m, msgs)
        assertEquals(mapOf("wa" to 2, "sig" to 1), s.messages)
        assertEquals(3, s.messageCount)
        assertTrue(!s.isEmpty)
        assertTrue(SessionUse.summarise(emptyList(), 0, 60 * m, emptyList()).isEmpty)
    }
}
