package com.eumeter.euclock

import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.OwnBook
import com.eumeter.euclock.core.OwnTimer
import com.eumeter.euclock.core.Outgoing
import com.eumeter.euclock.core.RunEntry
import com.eumeter.euclock.core.Tie
import com.eumeter.euclock.core.TimerDef
import com.eumeter.euclock.core.TimerShelf
import com.eumeter.euclock.core.WatchKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE SECOND ROUND OF 2026-11-22 (docs/EUTIME.md §11): a quick timer is
 * eutime's own and writes nothing to eumeter; a timer is linked to a metric
 * as a stopwatch is — set, changed, removed — and its run goes there on
 * Record or when it finishes, never on Reset; the linked metric's rows read
 * and typed back.
 */
class TimerLinkTest {
    private val now = 1_700_000_000_000L

    @Test fun `a quick timer is never asked of eumeter, whoever else rings`() {
        // eumeter there, eumeter absent, the id unknown or eumeter's: Start once is always the own engine's
        for (eumeter in listOf(true, false)) for (own in listOf(true, false))
            assertTrue(ownTimerAct(FamilyClock.Act.QUICK, eumeter, own))
        // a kept timer of eumeter's is eumeter's to run; one of eutime's own, and everything without eumeter, is not
        assertFalse(ownTimerAct(FamilyClock.Act.START, eumeter = true, own = false))
        assertTrue(ownTimerAct(FamilyClock.Act.START, eumeter = true, own = true))
        assertTrue(ownTimerAct(FamilyClock.Act.STOP, eumeter = false, own = false))
    }

    @Test fun `a quick timer beside eumeter's listing is listed once, as a one-off, and is the own book's to change`() {
        val eumeters = FamilyClock.Listing(now, listOf(FamilyClock.Item("m1", FamilyClock.Kind.TIMER, "Pasta", false, null, timerSecs = 600)))
        val own = OwnBook().put(OwnTimer("q1", "", FamilyClock.Run(now - 5_000L, 300_000L)))
        val l = withOwnLeftovers(eumeters, own, now)!!
        assertEquals(listOf("m1", "q1"), l.items.map { it.uid })
        val q = l.items.last()
        assertTrue(q.quick); assertEquals(300L, q.timerSecs); assertEquals(now - 5_000L + 300_000L, q.next)
        assertTrue(own.holds("q1"))
        // it is signalled from the own book, eumeter or not: the due moment of every running countdown
        assertEquals(listOf(OwnBook.Signal("q1", now - 5_000L + 300_000L, OwnBook.Signal.TIMER)), own.signals(now))
        // on the grid while it runs, with its acts; gone from it when it is done
        assertEquals(listOf("m1", "q1"), timersOf(l).map { it.uid })
        assertEquals(listOf("m1"), timersOf(withOwnLeftovers(eumeters, own.dropTimer("q1"), now)).map { it.uid })
    }

    @Test fun `an own countdown's link is kept with it, shown, changed and removed`() {
        val tie = Tie("m-min", "Minutes cooked", "min")
        val t = OwnTimer("q1", "Tea", FamilyClock.Run(now, 180_000L), tie = tie)
        val back = OwnBook.parse(OwnBook().put(t).toJson()).timer("q1")!!
        assertEquals(tie, back.tie)
        val item = TimerShelf.listing(emptyList(), OwnBook().put(t), now).single()
        assertEquals("m-min", item.link); assertEquals("Minutes cooked", item.linkName); assertEquals("min", item.linkUnit)
        assertEquals(tie, item.tie())
        // a kept timer's running countdown carries it too
        val kept = TimerShelf.listing(listOf(TimerDef("d1", "Tea", 180, runId = "q1")), OwnBook().put(t), now).single()
        assertEquals("d1", kept.uid); assertEquals("m-min", kept.link)
        // removed: nothing about a link is left, and a book written before links reads as unlinked
        assertNull(OwnBook.parse(OwnBook().put(t.copy(tie = null)).toJson()).timer("q1")!!.tie)
        assertEquals("", TimerShelf.listing(emptyList(), OwnBook().put(t.copy(tie = null)), now).single().link)
        assertNull(item.copy(link = "").tie())
    }

    @Test fun `a countdown's run is what ran - stopped early, with a pause, or finished`() {
        val early = OwnTimer("q1", "Tea", FamilyClock.Run(now, 180_000L)).runRow(now + 61_000L, 60)!!
        assertEquals("q1", early.id); assertEquals(61_000L, early.elapsedMs); assertEquals(now, early.started); assertEquals(now + 61_000L, early.ended)
        assertEquals("Tea", early.name); assertEquals(60, early.zoneMin)
        val paused = OwnTimer("q2", "", FamilyClock.Run(now, 180_000L, pausedAccum = 20_000L)).runRow(now + 100_000L, 0)!!
        assertEquals(80_000L, paused.elapsedMs); assertEquals(20_000L, paused.pausedMs); assertEquals("Timer", paused.name)
        // finished: its whole length, ended when it was due — however long the ring went unanswered
        val done = OwnTimer("q3", "Tea", FamilyClock.Run(now, 180_000L, finishedAt = now + 180_000L)).runRow(now + 900_000L, 0)!!
        assertEquals(180_000L, done.elapsedMs); assertEquals(now + 180_000L, done.ended)
        // a doubled tap is no run
        assertNull(OwnTimer("q4", "", FamilyClock.Run(now, 180_000L)).runRow(now + 400L, 0))
    }

    @Test fun `a linked countdown's run goes to eumeter by the stopwatches' outbox, as eutime's own entry`() {
        val files = HashMap<String, String>()
        val keeper = WatchKeeper(read = { files[it] }, write = { n, t -> files[n] = t }, clock = { Mark(now, 0L, 1) }, zoneMinAt = { 0 }, keepRuns = { false })
        assertFalse(keeper.waiting)
        val tie = Tie("m-min", "Minutes cooked", "min")
        val run = OwnTimer("q1", "Tea", FamilyClock.Run(now, 180_000L, finishedAt = now + 180_000L), tie = tie).runRow(now + 200_000L, 0)!!
        keeper.send(run, tie)
        assertTrue(keeper.waiting)
        val sent = ArrayList<Outgoing>()
        // eumeter not there: it waits, kept on disk; then it goes, once
        keeper.flush { WatchKeeper.Sent.Later }
        assertTrue(keeper.waiting)
        assertTrue(files[WatchKeeper.WATCHES]!!.contains("q1"))
        keeper.flush { o -> sent += o; WatchKeeper.Sent.Taken("Minutes cooked") }
        assertFalse(keeper.waiting)
        val e = RunEntry.of(sent.single())
        assertEquals(180L, e.secs); assertEquals("m-min", e.metricUid); assertEquals("min", e.unit); assertEquals(now + 180_000L, e.at)
        assertTrue(FamilyCapture.wroteEntry("eutime", e.entry)); assertTrue(e.note!!.startsWith("Tea"))
        // the same run sent twice is one entry
        keeper.send(run, tie); keeper.send(run, tie)
        assertEquals(1, keeper.book.value.outbox.size)
    }

    @Test fun `a timer's acts - Record when linked, Record into when not, Reset always`() {
        val running = FamilyClock.Run(now, 600_000L)
        fun words(run: FamilyClock.Run?, eumeter: Boolean, linked: Boolean, records: Boolean) = TimerActs.of(run, eumeter, linked, records).map { it.word }
        // one of eumeter's timers
        assertEquals(listOf("Pause", "+1 min", "Stop", "Record into…", "Reset"), words(running, eumeter = true, linked = false, records = true))
        assertEquals(listOf("Pause", "+1 min", "Record", "Reset"), words(running, eumeter = true, linked = true, records = true))
        // a countdown of eutime's own (a quick timer beside eumeter): no Stop of its own, but Record once it is linked
        assertEquals(listOf("Pause", "+1 min", "Record into…", "Reset"), words(running, eumeter = false, linked = false, records = true))
        assertEquals(listOf("Pause", "+1 min", "Record", "Reset"), words(running, eumeter = false, linked = true, records = true))
        // eutime alone: no word about recording at all
        assertEquals(listOf("Pause", "+1 min", "Reset"), words(running, eumeter = false, linked = false, records = false))
        // at rest: Start, and the link one tap away while there is none
        assertEquals(listOf("Start", "Record into…"), words(null, eumeter = true, linked = false, records = true))
        assertEquals(listOf("Start"), words(null, eumeter = true, linked = true, records = true))
        // when the icons don't all fit, Reset and Record outlast +1 min and the link
        val keep = TimerActs.of(running, true, linked = true, records = true).sortedBy { it.keep }.map { it.word }
        assertEquals(listOf("Pause", "Reset", "Record", "+1 min"), keep)
        assertEquals(listOf("Off"), words(running.copy(finishedAt = now + 600_000L), eumeter = true, linked = true, records = true))
    }

    @Test fun `a linked metric's rows read and are typed back in the metric's own terms`() {
        val d = FamilyClock.EntryRow("e1", now, whole = 754)
        assertEquals("12:34", LinkedRows.value(d, FamilyClock.TYPE_DURATION, ""))
        assertEquals(900L, LinkedRows.parsed(d, FamilyClock.TYPE_DURATION, "15:00")!!.whole)
        assertNull(LinkedRows.parsed(d, FamilyClock.TYPE_DURATION, "soon"))
        val n = FamilyClock.EntryRow("e2", now, number = 12.57)
        assertEquals("12.57 minutes", LinkedRows.value(n, FamilyClock.TYPE_NUMERIC, "min"))
        assertEquals("12.57", LinkedRows.field(n, FamilyClock.TYPE_NUMERIC))
        assertEquals(13.5, LinkedRows.parsed(n, FamilyClock.TYPE_NUMERIC, "13,5")!!.number!!, 1e-9)
        assertEquals("13", LinkedRows.value(FamilyClock.EntryRow("e3", now, number = 13.0), FamilyClock.TYPE_NUMERIC, ""))
        val w = FamilyClock.EntryRow("e4", now, whole = 7)
        assertEquals("7 hours", LinkedRows.value(w, FamilyClock.TYPE_INTEGER, "h"))
        assertEquals(8L, LinkedRows.parsed(w, FamilyClock.TYPE_INTEGER, " 8 ")!!.whole)
        assertNull(LinkedRows.parsed(w, FamilyClock.TYPE_INTEGER, "8.5"))
        // the row the page already shows as "Last run" is not listed twice
        assertEquals(listOf("e2"), LinkedRows.shown(listOf(d, n), exclude = "e1").map { it.uid })
        assertEquals(2, LinkedRows.shown(listOf(d, n), exclude = "").size)
    }
}
