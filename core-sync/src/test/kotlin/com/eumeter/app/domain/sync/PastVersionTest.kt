package com.eumeter.app.domain.sync

import com.eumeter.app.domain.sync.PastVersion.Mark
import com.eumeter.app.domain.sync.PastVersion.OnTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PastVersionTest {
    private fun v(uid: String, at: Long, s: String? = "s1", text: Boolean = true) = Mark(uid, at, s, false, text)
    private fun reset(at: Long) = Mark("r$at", at, null, true, false)

    @Test fun `an older edit is changed on top of the last one the session has`() {
        val m = listOf(v("a", 10_000), v("b", 20_000), v("c", 30_000), reset(60_000), v("d", 90_000, "s2"))
        assertEquals(OnTop("c", 30_001), PastVersion.place(m, "a", 60_000))
        assertNull("the one the page shows is changed where it stands", PastVersion.place(m, "c", 60_000))
        assertNull(PastVersion.place(m, "d", null))
    }

    @Test fun `a submit ends a piece, the clearing at the end does not`() {
        val m = listOf(v("a", 10_000), v("b", 20_000), reset(20_001), v("c", 30_000), v("d", 40_000), reset(60_000), v("e", 70_000))
        assertNull("no moment is free between the last and the submit", PastVersion.place(m, "a", 60_000))
        assertEquals(OnTop("e", 70_001), PastVersion.place(m, "c", 60_000))
    }

    @Test fun `a version of no session, and one emptied at the end`() {
        assertNull(PastVersion.place(listOf(v("a", 1, null), v("b", 5_000, null)), "a", null))
        val m = listOf(v("a", 10_000), v("b", 20_000), v("gone", 30_000, text = false))
        assertEquals(OnTop("b", 20_001), PastVersion.place(m, "a", 60_000))
    }

    @Test fun `what was written after the opened one is kept`() {
        assertEquals("one\nnew\ntwo\nthree", PastVersion.text("one\ntwo", "one\nnew\ntwo", "one\ntwo\nthree"))
        assertEquals("the same line two ways: what was typed stands", "one mine", PastVersion.text("one", "one mine", "one theirs"))
    }
}
