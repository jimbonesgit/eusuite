package com.eumeter.desktop

import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.ClockDesk
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import com.eumeter.desktop.store.Ops
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE SECOND ROUND OF 2026-11-22 (docs/EUTIME.md §11), answered by eumeter
 * desktop: a linked metric's entries are READ as the run history
 * (`clock-entries`); the person changes or deletes ONE ROW of that list
 * (`clock-row`) — which may be an entry eutime did not write, but only an
 * entry of the metric named, and only a duration or number metric; and a
 * timer's link is eumeter's own `timerLink`, set, changed and removed
 * through `clock-edit`, logging a run where it says.
 */
class ClockDeskRowsTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-clock-rows").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private var now = 1_800_000_000_000L
    private lateinit var timers: DesktopTimers
    private fun desk(s: DesktopStore): ClockDesk {
        timers = DesktopTimers({ listOf(s) }, CoroutineScope(Dispatchers.Unconfined), nowMs = { now }, loadRuns = { null }, saveRuns = {}, notifier = { _, _, _ -> })
        return ClockDesk(s, timers, nowMs = { now })
    }
    private fun store() = DesktopStore(folder, "desk").also { it.load() }
    private fun ok(json: String?) = FamilyClock.parseOk(json)!!
    private fun page(d: ClockDesk, metric: String, before: Long? = null, limit: Int = 30) =
        FamilyClock.EntryPage.parse(d.answer(FamilyClock.OP_ENTRIES, FamilyClock.EntriesAsk(metric, before, limit).toJson()))

    @Test fun `a linked metric's entries are read newest first, in pages, whoever wrote them`() {
        val s = store(); val d = desk(s)
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        val uid = reading.getString("uid")
        // typed in eumeter, and one run recorded by eutime with its tags
        Ops.logEntry(s, reading, valueInt = 600, timestamp = 1_000L)
        Ops.logEntry(s, reading, valueInt = 900, note = "by hand", timestamp = 3_000L)
        val mine = FamilyCapture.entryUid("eutime", "run1", uid)
        assertTrue(ok(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(
            FamilyCapture.Entry(secs = 754, at = 2_000L, metricUid = uid, name = "Reading", note = "Reading · run", tags = listOf("aloud"), entry = mine)))).ok)
        val p = page(d, uid)!!
        assertEquals("Reading", p.name); assertEquals(FamilyClock.TYPE_DURATION, p.type); assertFalse(p.more)
        assertEquals(listOf(3_000L, 2_000L, 1_000L), p.rows.map { it.at })
        assertEquals(listOf(900L, 754L, 600L), p.rows.map { it.whole })
        assertEquals("by hand", p.rows[0].note)
        assertEquals(mine, p.rows[1].uid); assertTrue(p.rows[1].own); assertEquals(listOf("aloud"), p.rows[1].tags)
        assertFalse(p.rows[0].own)
        // in pages: the newest two, then what is older than the last one shown
        val first = page(d, uid, limit = 2)!!
        assertEquals(listOf(3_000L, 2_000L), first.rows.map { it.at }); assertTrue(first.more)
        val rest = page(d, uid, before = first.rows.last().at, limit = 2)!!
        assertEquals(listOf(1_000L), rest.rows.map { it.at }); assertFalse(rest.more)
    }

    @Test fun `only a duration or number metric can be read, and a gone one answers gone`() {
        val s = store(); val d = desk(s)
        val note = Ops.createMetric(s, "Diary", "TEXT")
        Ops.logEntry(s, note, valueText = "private words", timestamp = 1_000L)
        assertNull(page(d, note.getString("uid")))
        assertEquals("gone", ok(d.answer(FamilyClock.OP_ENTRIES, FamilyClock.EntriesAsk(note.getString("uid")).toJson())).why)
        assertNull(page(d, "no-such-metric"))
        val gone = Ops.createMetric(s, "Old", "DURATION")
        Ops.setMetricArchived(s, gone, true)
        assertNull(page(d, gone.getString("uid")))
    }

    @Test fun `the person changes and deletes one shown row, eutime's own or not`() {
        val s = store(); val d = desk(s)
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        val uid = reading.getString("uid")
        val typed = Ops.logEntry(s, reading, valueInt = 600, timestamp = 1_000L).getString("uid")
        // changed: its length, when, its tags, its note — the same entry, never a second
        val edit = FamilyClock.RowAct(uid, typed, FamilyClock.EntryRow(typed, 5_000L, whole = 1200, tags = listOf("evening"), note = "longer than I said"))
        assertTrue(ok(d.answer(FamilyClock.OP_ROW, edit.toJson())).ok)
        val row = page(d, uid)!!.rows.single()
        assertEquals(typed, row.uid); assertEquals(1200L, row.whole); assertEquals(5_000L, row.at)
        assertEquals(listOf("evening"), row.tags); assertEquals("longer than I said", row.note)
        // deleted: tombstoned as the log's own delete does, gone from the list
        assertTrue(ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(uid, typed).toJson())).ok)
        assertTrue(page(d, uid)!!.rows.isEmpty())
        assertFalse(s.row(T.ENTRIES, typed)!!.isLive)
        assertEquals("entry", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(uid, typed).toJson())).why)
    }

    @Test fun `the guard - nothing but an entry of the named run metric can be touched`() {
        val s = store(); val d = desk(s)
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        val other = Ops.createMetric(s, "Running", "DURATION")
        val diary = Ops.createMetric(s, "Diary", "TEXT")
        val inOther = Ops.logEntry(s, other, valueInt = 300, timestamp = 1_000L).getString("uid")
        val words = Ops.logEntry(s, diary, valueText = "private words", timestamp = 1_000L).getString("uid")
        val row = FamilyClock.EntryRow("x", 2_000L, whole = 1)
        // an entry of ANOTHER metric named under the linked one: refused, both ways, and left as it was
        assertEquals("entry", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(reading.getString("uid"), inOther, row).toJson())).why)
        assertEquals("entry", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(reading.getString("uid"), inOther).toJson())).why)
        assertEquals(300L, s.row(T.ENTRIES, inOther)!!.optLong("valueInt")); assertTrue(s.row(T.ENTRIES, inOther)!!.isLive)
        // a metric that is not a duration or number metric cannot be named at all
        assertEquals("gone", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(diary.getString("uid"), words).toJson())).why)
        assertEquals("gone", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(diary.getString("uid"), words, row).toJson())).why)
        assertEquals("private words", s.row(T.ENTRIES, words)!!.optString("valueText")); assertTrue(s.row(T.ENTRIES, words)!!.isLive)
        // a locked entry stays locked
        val locked = Ops.logEntry(s, reading, valueInt = 60, timestamp = 3_000L).getString("uid")
        s.editRow(T.ENTRIES, locked) { put("editLockedAt", 4_000L) }
        assertEquals("locked", ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(reading.getString("uid"), locked).toJson())).why)
        assertTrue(s.row(T.ENTRIES, locked)!!.isLive)
        // and the older ops keep their own guard: clock-entry-delete takes eutime's own entries only
        assertNull(d.answer(FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson(inOther)))
        assertTrue(s.row(T.ENTRIES, inOther)!!.isLive)
    }

    @Test fun `a number metric's row keeps its kind of number`() {
        val s = store(); val d = desk(s)
        val mins = Ops.createMetric(s, "Minutes read", "NUMERIC")
        val whole = Ops.createMetric(s, "Pages", "INTEGER")
        val a = Ops.logEntry(s, mins, valueNumeric = 12.5, timestamp = 1_000L).getString("uid")
        val b = Ops.logEntry(s, whole, valueInt = 7, timestamp = 1_000L).getString("uid")
        assertTrue(ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(mins.getString("uid"), a, FamilyClock.EntryRow(a, 1_000L, number = 13.25)).toJson())).ok)
        assertTrue(ok(d.answer(FamilyClock.OP_ROW, FamilyClock.RowAct(whole.getString("uid"), b, FamilyClock.EntryRow(b, 1_000L, number = 8.6)).toJson())).ok)
        assertEquals(13.25, page(d, mins.getString("uid"))!!.rows.single().number!!, 1e-9)
        assertEquals(9L, page(d, whole.getString("uid"))!!.rows.single().whole)
        assertEquals(FamilyClock.TYPE_INTEGER, page(d, whole.getString("uid"))!!.type)
    }

    @Test fun `a timer is linked, changed and unlinked through the door, and a stopped run is logged where it says`() {
        val s = store(); val d = desk(s)
        val cooking = Ops.createMetric(s, "Cooking", "DURATION").getString("uid")
        val minutes = Ops.createMetric(s, "Minutes cooked", "NUMERIC").getString("uid")
        val diary = Ops.createMetric(s, "Diary", "TEXT").getString("uid")
        val timer = ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = "Pasta", timerSecs = 3600).toJson())).uid!!
        fun item() = FamilyClock.Listing.parse(d.answer(FamilyClock.OP_LIST, null))!!.items.single { it.uid == timer }
        assertEquals("", item().link)
        // linked to a duration metric: named in the listing; a run stopped is one entry there, of its seconds
        assertTrue(ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = cooking).toJson())).ok)
        assertEquals(cooking, item().link); assertEquals("Cooking", item().linkName); assertEquals("", item().linkUnit)
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.START, timer).toJson())).ok)
        now += 754_000L
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.STOP, timer).toJson())).ok)
        assertEquals(listOf(754L), s.entriesOf(cooking).map { it.optLong("valueInt") })
        // CHANGED to a number metric, in minutes: the next run goes there as a number, none to the old one
        assertTrue(ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = minutes, linkUnit = "min").toJson())).ok)
        assertEquals("Minutes cooked", item().linkName); assertEquals("min", item().linkUnit)
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.START, timer).toJson())).ok)
        now += 754_000L
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.STOP, timer).toJson())).ok)
        assertEquals(1, s.entriesOf(cooking).size)
        assertEquals(12.57, s.entriesOf(minutes).single().optDouble("valueNumeric"), 1e-9)
        // a run let go (Reset = discard) records nowhere, linked or not
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.START, timer).toJson())).ok)
        now += 60_000L
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.DISCARD, timer).toJson())).ok)
        assertEquals(1, s.entriesOf(minutes).size); assertEquals(2, s.entriesOf(timer).size)
        // REMOVED: nothing in the record changes but the timer's own config; the next run stays the timer's own row
        assertTrue(ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = "").toJson())).ok)
        assertEquals("", item().link)
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.START, timer).toJson())).ok)
        now += 60_000L
        assertTrue(ok(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.STOP, timer).toJson())).ok)
        assertEquals(1, s.entriesOf(minutes).size); assertEquals(1, s.entriesOf(cooking).size); assertEquals(3, s.entriesOf(timer).size)
        // a link can only name a duration or number metric of the person's: anything else is refused and nothing changes
        assertEquals("link", ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = diary).toJson())).why)
        assertEquals("link", ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = "no-such").toJson())).why)
        assertEquals("", item().link)
        // a linked metric archived since: the timer reads as unlinked, and nothing is made in its place
        assertTrue(ok(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = timer, kind = FamilyClock.Kind.TIMER, link = cooking).toJson())).ok)
        val metrics = s.rows(T.METRICS).size
        Ops.setMetricArchived(s, s.row(T.METRICS, cooking)!!, true)
        assertEquals("", item().link)
        assertEquals(metrics, s.rows(T.METRICS).size)
    }
}
