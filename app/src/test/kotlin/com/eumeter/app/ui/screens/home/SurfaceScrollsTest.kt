package com.eumeter.app.ui.screens.home

import androidx.compose.runtime.saveable.SaverScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SurfaceScrollsTest {
    private val home: Pair<Long?, String?> = null to null
    private val room: Pair<Long?, String?> = 7L to null

    @Test fun theHomeIsWhereItWasLeftAndARoomStartsAtItsTop() {
        val s = SurfaceScrolls(); set(s.of(home), 500)
        assertEquals(0, s.of(room).value)
        assertEquals(500, s.of(home).value)
    }

    @Test fun whatGoesAwayIsHeldWhereItStood() {
        val s = SurfaceScrolls()
        s.placed(home, 200f); set(s.of(home), 500)       // tiles begin at 200 on the page; scrolled 500, they stand at -300
        s.placed(room, 260f)                              // under the room's taller banner
        // leaving the room: the page now stands as the home has it, its tiles' top at -300; the room stood at 260
        assertEquals(-300f, s.topOnScreen(home, 0f))
        assertEquals(560f, s.holdShift(room, home))
        // and entering it: the home stood at -300, the room's top is at 260
        assertEquals(-560f, s.holdShift(home, room))
    }

    @Test fun thePlacesOutliveTheScreen() {
        val s = SurfaceScrolls(); set(s.of(home), 500); set(s.of(room), 40); set(s.of(7L to "cab"), 3)
        val kept = with(SurfaceScrolls.Saver) { SaverScope { true }.save(s) }!!
        val back = SurfaceScrolls.Saver.restore(kept)!!
        assertEquals(listOf(500, 40, 3), listOf(home, room, 7L to "cab").map { back.of(it).value })
    }

    private companion object {
        fun set(st: androidx.compose.foundation.ScrollState, v: Int) = runBlocking { st.scrollTo(v) }.let { }
    }
}
