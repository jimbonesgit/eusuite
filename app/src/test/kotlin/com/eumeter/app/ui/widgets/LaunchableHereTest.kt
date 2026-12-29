package com.eumeter.app.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An app put on since the list of apps was read is here all the same (Jim, 2026-12-28: its tile stood dead for a minute). */
class LaunchableHereTest {
    @Test fun anAppTheListHasNotHeardOfIsAskedFor() {
        val asked = HashMap<String, Boolean>(); var questions = 0
        val phone = setOf("org.madeup.fresh")
        fun here(pkg: String, listed: Set<String>?) = launchableHere(pkg, listed, asked) { questions++; it in phone }
        // last time's list does not have it; the phone does
        assertTrue(here("org.madeup.fresh", setOf("org.madeup.old")))
        assertFalse(here("org.madeup.gone", setOf("org.madeup.old")))
        assertTrue(here("org.madeup.old", setOf("org.madeup.old")))
        // no list at all yet
        assertTrue(here("org.madeup.fresh", null))
        // each asked once, however often a tile is drawn; an app in the list is never asked for
        repeat(50) { here("org.madeup.fresh", setOf("org.madeup.old")); here("org.madeup.gone", emptySet()); here("org.madeup.old", setOf("org.madeup.old")) }
        assertEquals(2, questions)
    }

    @Test fun whatCameOrWentBetweenTwoLists() {
        assertEquals(emptySet<String>(), appsChanged(null, setOf("a", "b")))
        assertEquals(emptySet<String>(), appsChanged(setOf("a", "b"), setOf("b", "a")))
        assertEquals(setOf("c"), appsChanged(setOf("a", "b"), setOf("a", "b", "c")))
        assertEquals(setOf("a", "c"), appsChanged(setOf("a", "b"), setOf("b", "c")))
    }
}
