package com.eumeter.euclock

import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnBook
import com.eumeter.euclock.core.OwnTimer
import com.eumeter.euclock.core.TimerDef
import com.eumeter.euclock.core.TimerShelf
import com.eumeter.ui.filesmanager.FolderLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A TIMER ON THE GRID STAYS UNTIL THE PERSON DELETES IT (Jim, 2026-11-26:
 * "I add a timer to the grid but as soon as I reset it's gone … What good is a
 * grid of timers that resets itself every time a timer ends?"). A length
 * started on the Timers page is kept there; reset, finished or turned off it
 * rests at its length; nothing is made in eumeter for it; the grid keeps the
 * place of a tile missing for a moment.
 */
class KeptOnGridTest {
    private val now = 1_700_000_000_000L
    private val eumeters = FamilyClock.Listing(now, listOf(FamilyClock.Item("m1", FamilyClock.Kind.TIMER, "Pasta", false, null, timerSecs = 600)))

    @Test fun `a length started with one tap is kept, and is never handed to eumeter`() {
        val shelf = TimerShelf.keptHere(emptyList(), 300, null, "k1")
        val d = shelf.single()
        assertTrue(d.here); assertEquals(300L, d.secs); assertNull(d.runId)
        // written and read back with its mark
        assertEquals(shelf, TimerShelf.parse(TimerShelf.write(shelf)))
        // the hand-over takes a timer kept before eumeter came, at rest; never one kept here, never one running
        val old = TimerDef("o1", "Tea", 180)
        val running = TimerDef("o2", "Eggs", 420, runId = "r2")
        val picked = TimerShelf.toHandOver(shelf + old + running) { it == "r2" }
        assertEquals(listOf("o1"), picked.map { it.id })
    }

    @Test fun `reset or finished, a kept timer rests on the grid under its own uid, beside eumeter's`() {
        val def = TimerShelf.keptHere(emptyList(), 300, null, "k1").single()
        // at rest
        var l = withOwnLeftovers(eumeters, OwnBook(), now, listOf(def))!!
        assertEquals(listOf("m1", "k1"), timersOf(l).map { it.uid })
        assertNull(timersOf(l).last().run); assertFalse(timersOf(l).last().quick)
        // started: the same uid, on its run (before 2026-11-26 a running one was listed under its run's id)
        val book = OwnBook().put(OwnTimer("r1", "", FamilyClock.Run(now - 1_000L, 300_000L)))
        l = withOwnLeftovers(eumeters, book, now, listOf(def.copy(runId = "r1")))!!
        assertEquals(listOf("m1", "k1"), timersOf(l).map { it.uid })
        assertEquals(300_000L, timersOf(l).last().run?.targetMs)
        // reset (the run dropped, the timer back at rest) — still there, its length shown
        l = withOwnLeftovers(eumeters, book.dropTimer("r1"), now, listOf(def))!!
        assertEquals(listOf("m1", "k1"), timersOf(l).map { it.uid })
        assertEquals(300L, timersOf(l).last().timerSecs)
        // rung out and turned off from the ring (the engine drops the run; the shelf still names it): at rest too
        l = withOwnLeftovers(eumeters, book.dropTimer("r1"), now, listOf(def.copy(runId = "r1")))!!
        assertEquals(listOf("m1", "k1"), timersOf(l).map { it.uid }); assertNull(timersOf(l).last().run)
        // eumeter absent: the same
        assertEquals(listOf("k1"), timersOf(ownListing(OwnBook(), now, listOf(def))).map { it.uid })
    }

    @Test fun `one tap starts the resting timer of that length before it makes another`() {
        val items = listOf(
            FamilyClock.Item("a", FamilyClock.Kind.TIMER, "", true, null, timerSecs = 300, run = FamilyClock.Run(now, 300_000L)),
            FamilyClock.Item("b", FamilyClock.Kind.TIMER, "Pasta", false, null, timerSecs = 300),
            FamilyClock.Item("c", FamilyClock.Kind.TIMER, "", false, null, timerSecs = 600),
            FamilyClock.Item("d", FamilyClock.Kind.TIMER, "", false, null, timerSecs = 300),
        )
        assertEquals("d", TimerShelf.resting(items, 300, null)?.uid)
        assertEquals("b", TimerShelf.resting(items, 300, " Pasta ")?.uid)
        assertNull(TimerShelf.resting(items, 120, null))
        // a running one is not taken over; a one-off from outside is never the match
        assertNull(TimerShelf.resting(items.take(1) + items[0].copy(uid = "q", run = null, quick = true), 300, null))
    }

    @Test fun `the page's start goes to the resting tile, or keeps a new one and starts it`() = runBlocking {
        val clocks = FakeClocks(FamilyClock.Listing(now, listOf(FamilyClock.Item("d", FamilyClock.Kind.TIMER, "", false, null, timerSecs = 300))))
        assertTrue(clocks.startOnGrid(300, null))
        assertEquals(listOf("start d"), clocks.acts); assertEquals(0, clocks.kept)
        assertTrue(clocks.startOnGrid(120, null))
        assertEquals(listOf("start d", "start new1"), clocks.acts); assertEquals(1, clocks.kept)
        // never QUICK: nothing started is a one-off, from the page or from the system's "set a timer" (which calls this too)
        assertFalse(clocks.acts.any { it.startsWith("quick") })
    }

    @Test fun `the grid keeps the place of a tile missing for a moment, and forgets a removed one`() {
        val c = { col: Int -> FolderLayout.Cell(col, 0, 2, 2, 0) }
        val stored = mapOf("a" to c(0), "away" to c(2), "once" to c(4), "gone" to c(6))
        val out = keptWith(stored, shown = setOf("a"), after = mapOf("a" to c(1)), forget = setOf("once", "gone"))
        assertEquals(mapOf("away" to c(2), "a" to c(1)), out)
    }

    private class FakeClocks(start: FamilyClock.Listing) : Clocks {
        val acts = ArrayList<String>()
        var kept = 0
        override val eumeter: StateFlow<Boolean?> = MutableStateFlow(true)
        override val listing = MutableStateFlow<FamilyClock.Listing?>(start)
        override val records: StateFlow<Boolean> = MutableStateFlow(false)
        override suspend fun refresh(fresh: Boolean) {}
        override suspend fun save(e: FamilyClock.Edit) = false
        override suspend fun arm(uid: String, on: Boolean, index: Int?) = false
        override suspend fun delete(item: FamilyClock.Item) = false
        override suspend fun timer(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean {
            acts += "${act.name.lowercase()} $uid"; return true
        }
        override suspend fun keepOnGrid(secs: Long, name: String?): String { kept++; return "new$kept" }
        override suspend fun metrics(): List<FamilyClock.MetricChoice>? = null
        override suspend fun openNewMetric() = false
    }
}
