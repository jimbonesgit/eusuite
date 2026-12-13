package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopNotifs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A reminder with several times: its second firing's note replaces the
 * first's, as on the phone (one notification a metric), and no note is ever
 * left that can no longer be withdrawn (Jim, 2026-12-13).
 */
class ReminderNoteReplacedTest {
    private val down = mutableListOf<String>()

    @After fun tidy() {
        DesktopNotifs.answered(41L); DesktopNotifs.answered(42L)
        DesktopNotifs.takeDownForTest = null
    }

    @Test fun `the earlier firing's note is taken down when the next one notifies`() {
        DesktopNotifs.takeDownForTest = { down += it.fireUid }
        DesktopNotifs.fired(41L, "fire-morning")
        assertEquals(emptyList<String>(), down)
        DesktopNotifs.fired(41L, "fire-noon")
        assertEquals(listOf("fire-morning"), down)
        assertEquals("fire-noon", DesktopNotifs.shown[41L]?.fireUid)
        // answered: the one that is up goes, and nothing is left behind
        DesktopNotifs.answered(41L)
        assertEquals(listOf("fire-morning", "fire-noon"), down)
        assertEquals(null, DesktopNotifs.shown[41L])
    }

    @Test fun `the same firing told twice, and another metric's note, are left alone`() {
        DesktopNotifs.takeDownForTest = { down += it.fireUid }
        DesktopNotifs.fired(41L, "fire-a")
        DesktopNotifs.fired(41L, "fire-a")
        DesktopNotifs.fired(42L, "fire-b")
        assertEquals(emptyList<String>(), down)
    }
}
