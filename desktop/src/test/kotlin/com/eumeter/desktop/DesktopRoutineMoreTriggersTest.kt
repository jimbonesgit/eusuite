package com.eumeter.desktop

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopRoutineEngine
import com.eumeter.desktop.store.DesktopRoutineEvents
import com.eumeter.desktop.store.DesktopRoutines
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineCondition
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.Routines
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * MORE TRIGGERS on the desktop (docs/ROUTINES.md §11.1b, H7): a level
 * crossed, anything recorded, a room entered or left. Through the engine's
 * own firing path, from a record made for the test: the crossing fires
 * once, not on every entry beyond it; "anything" cannot loop or ask for
 * ever; a walk into a room is one firing in the main record.
 */
class DesktopRoutineMoreTriggersTest {
    private lateinit var folder: File
    private lateinit var state: File

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-routine-more").toFile()
        state = Files.createTempDirectory("eumeter-routine-more-state").toFile()
        DesktopRoutineEvents.listener = null
    }
    @After fun tearDown() {
        DesktopRoutineEvents.listener = null
        DesktopRoutines.asks.value.forEach { DesktopRoutines.answered(it.id) }
        folder.deleteRecursively(); state.deleteRecursively()
    }

    private fun store() = DesktopStore(folder, "desk").also { it.load() }
    private fun engine(s: DesktopStore, notes: MutableList<String> = mutableListOf()) =
        DesktopRoutineEngine(s, notify = { t, _ -> notes += t }, stateFile = File(state, "e.json"))
    private fun uid(name: String) = name + "-" + SyncStamp.newUid().take(8)
    private fun JSONObject.uid() = getString("uid")
    private fun entriesOf(s: DesktopStore, metric: JSONObject) =
        s.rows(T.ENTRIES).filter { it.optString("metricUid") == metric.uid() && it.isNull("deletedAt") }
    private fun routine(uid: String, trigger: RoutineTrigger, vararg steps: RoutineStep, onlyIf: RoutineCondition? = null) =
        Routine(uid = uid, name = uid, trigger = trigger, steps = steps.toList(), createdAt = 1L, onlyIf = onlyIf)
    private fun wire(e: DesktopRoutineEngine) { DesktopRoutineEvents.listener = { ev -> if (e.wanted(ev)) e.onEvent(ev) } }
    /** One entry by hand, a moment after the last (entries are told apart by their instant). */
    private fun log(s: DesktopStore, m: JSONObject, v: Long): JSONObject { Thread.sleep(3); return Ops.logEntry(s, m, valueInt = v) }

    @Test
    fun `a level fires on the entry that crosses it, not on every entry beyond`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val high = Ops.createMetric(s, "High", "INTEGER")
        DesktopRoutines.save(s, routine(uid("high"), RoutineTrigger.Crossed(mood.uid(), above = true, level = 7.0), RoutineStep.Record("s1", high.uid(), RecordMode.ADD, number = 1.0)))
        wire(engine(s))
        log(s, mood, 5); assertEquals(0, entriesOf(s, high).size)     // under
        log(s, mood, 7); assertEquals(0, entriesOf(s, high).size)     // exactly at it: not above
        log(s, mood, 8); assertEquals(1, entriesOf(s, high).size)     // crossed
        log(s, mood, 9); assertEquals(1, entriesOf(s, high).size)     // beyond: nothing more
        log(s, mood, 8); assertEquals(1, entriesOf(s, high).size)
        log(s, mood, 4); assertEquals(1, entriesOf(s, high).size)     // back under: nothing for "above"
        log(s, mood, 10); assertEquals(2, entriesOf(s, high).size)    // crossed again
    }

    @Test
    fun `going below, and the first entry ever`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val low = Ops.createMetric(s, "Low", "INTEGER")
        DesktopRoutines.save(s, routine(uid("low"), RoutineTrigger.Crossed(mood.uid(), above = false, level = 3.0), RoutineStep.Record("s1", low.uid(), RecordMode.ADD, number = 1.0)))
        wire(engine(s))
        log(s, mood, 2); assertEquals(1, entriesOf(s, low).size)      // no value before: the first one below crosses
        log(s, mood, 1); assertEquals(1, entriesOf(s, low).size)
        log(s, mood, 6); assertEquals(1, entriesOf(s, low).size)
        log(s, mood, 2); assertEquals(2, entriesOf(s, low).size)
    }

    @Test
    fun `today's total crosses once as the day adds up`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val enough = Ops.createMetric(s, "Enough", "BOOLEAN")
        DesktopRoutines.save(s, routine(
            uid("enough"), RoutineTrigger.Crossed(water.uid(), above = true, level = 1000.0, today = true),
            RoutineStep.Record("s1", enough.uid(), RecordMode.TRUE),
        ))
        // the entries are written now, a few milliseconds apart: "today" is the day they fall in
        wire(engine(s))
        log(s, water, 400); log(s, water, 400)
        assertEquals(0, entriesOf(s, enough).size)                    // 800
        log(s, water, 400)
        assertEquals(1, entriesOf(s, enough).size)                    // 1200: crossed
        log(s, water, 400)
        assertEquals(1, entriesOf(s, enough).size)                    // 1600: beyond
    }

    @Test
    fun `a level and a plain recorded trigger on one routine are one firing per entry`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val seen = Ops.createMetric(s, "Seen", "INTEGER")
        DesktopRoutines.save(s, routine(uid("both"), RoutineTrigger.Recorded(mood.uid()), RoutineStep.Record("s1", seen.uid(), RecordMode.ADD, number = 1.0))
            .let { it.withTriggers(it.triggers + RoutineTrigger.Crossed(mood.uid(), level = 7.0)) })
        wire(engine(s))
        log(s, mood, 9)
        assertEquals(1, entriesOf(s, seen).size)
    }

    @Test
    fun `what a routine records can cross a level, inside the same firing`() {
        val s = store()
        val cups = Ops.createMetric(s, "Cups", "INTEGER")
        val many = Ops.createMetric(s, "Many cups", "BOOLEAN")
        val by = uid("cup")
        // by hand: set Cups to 5; a level of Cups above 3 then records "Many cups"
        DesktopRoutines.save(s, routine(by, RoutineTrigger.Hand(), RoutineStep.Record("s1", cups.uid(), RecordMode.NUMBER, number = 5.0)))
        DesktopRoutines.save(s, routine(uid("many"), RoutineTrigger.Crossed(cups.uid(), level = 3.0), RoutineStep.Record("s1", many.uid(), RecordMode.TRUE)))
        val e = engine(s)
        wire(e)
        e.runNow(DesktopRoutines.get(s, by)!!)
        assertEquals(1, entriesOf(s, cups).size)
        assertEquals(1, entriesOf(s, many).size)
        Thread.sleep(3)
        e.runNow(DesktopRoutines.get(s, by)!!)                        // 5 again: already above
        assertEquals(1, entriesOf(s, many).size)
    }

    @Test
    fun `anything recorded starts on every metric, and its own rows never start it again`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val count = Ops.createMetric(s, "Entries today", "INTEGER")
        val note = Ops.createMetric(s, "Note", "NOTE")
        DesktopRoutines.save(s, routine(uid("count"), RoutineTrigger.AnyRecorded(), RoutineStep.Record("s1", count.uid(), RecordMode.ADD, number = 1.0)))
        val e = engine(s)
        wire(e)
        log(s, water, 1)
        log(s, mood, 5)
        // one row per entry made by hand: the routine's own row (also "anything") did not start it again
        assertEquals(2, entriesOf(s, count).size)
        // an entry added for the past starts nothing
        Ops.logEntry(s, water, valueInt = 1, timestamp = System.currentTimeMillis() - 60_000L, isBackfill = true)
        assertEquals(2, entriesOf(s, count).size)
        // a note's save is not "recorded" (every save of the text is a row)
        val saved = Ops.logEntry(s, note, valueText = "typing")
        assertEquals(0, e.onEvent(DesktopRoutineEvents.Event.Recorded(s, note.uid(), saved.uid(), saved.optLong("timestamp"), false)))
        assertEquals(2, entriesOf(s, count).size)
    }

    @Test
    fun `two routines started by anything stop after one round`() {
        val s = store()
        val x = Ops.createMetric(s, "X", "INTEGER")
        val y = Ops.createMetric(s, "Y", "INTEGER")
        val z = Ops.createMetric(s, "Z", "INTEGER")
        DesktopRoutines.save(s, routine(uid("a"), RoutineTrigger.AnyRecorded(), RoutineStep.Record("s1", y.uid(), RecordMode.ADD, number = 1.0)))
        DesktopRoutines.save(s, routine(uid("b"), RoutineTrigger.AnyRecorded(), RoutineStep.Record("s1", z.uid(), RecordMode.ADD, number = 1.0)))
        wire(engine(s))
        log(s, x, 1)
        // by hand → a records Y (→ b, not a) and b records Z (→ a, not b): each row starts only the other, once
        // (two firings each: the person's entry, and the other routine's row; no third)
        assertEquals(2, entriesOf(s, y).size)
        assertEquals(2, entriesOf(s, z).size)
        assertEquals(1, entriesOf(s, x).size)
    }

    @Test
    fun `started by anything, the routine never asks - an answer would start it again`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val notes = mutableListOf<String>()
        val r = uid("ask")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.AnyRecorded(), RoutineStep.Ask("a1", mood.uid())))
        val e = engine(s, notes)
        wire(e)
        log(s, water, 1)
        assertTrue(notes.isEmpty())
        assertTrue(DesktopRoutines.asks.value.isEmpty())
        // by hand it asks as ever
        e.runNow(DesktopRoutines.get(s, r)!!)
        assertEquals(listOf("$r: Mood"), notes)
    }

    @Test
    fun `walking into and out of a room starts its routines, each walk once, in the main record`() {
        val s = store()
        val visits = Ops.createMetric(s, "Lab visits", "INTEGER")
        val left = Ops.createMetric(s, "Left a room", "INTEGER")
        val inLab = uid("in-lab")
        DesktopRoutines.save(s, routine(inLab, RoutineTrigger.Room("lab", enter = true), RoutineStep.Record("s1", visits.uid(), RecordMode.ADD, number = 1.0)))
        DesktopRoutines.save(s, routine(uid("out-any"), RoutineTrigger.Room(null, enter = false), RoutineStep.Record("s1", left.uid(), RecordMode.ADD, number = 1.0)))
        val e = engine(s)
        // the first telling is where the window already was: nobody walked anywhere
        assertEquals(0, e.onRoom("lab"))
        assertEquals(0, entriesOf(s, visits).size)
        assertEquals(0, e.onRoom("lab"))                               // no change
        assertEquals(1, e.onRoom(null))                                // left the lab
        assertEquals(1, entriesOf(s, left).size)
        Thread.sleep(3)
        assertEquals(1, e.onRoom("lab"))                               // walked in
        assertEquals(1, entriesOf(s, visits).size)
        assertTrue(entriesOf(s, visits)[0].optString("note").startsWith(Routines.NOTE_MARK))
        Thread.sleep(3)
        assertEquals(1, e.onRoom("den"))                               // lab → den: the lab left; nothing names the den's entering
        assertEquals(2, entriesOf(s, left).size)
        Thread.sleep(3)
        assertEquals(2, e.onRoom("lab"))                               // den → lab: den left, lab entered
        assertEquals(2, entriesOf(s, visits).size)
        assertEquals(3, entriesOf(s, left).size)
    }

    @Test
    fun `a room trigger honours only-if, and a routine that is off starts nothing`() {
        val s = store()
        val visits = Ops.createMetric(s, "Visits", "INTEGER")
        DesktopRoutines.save(s, routine(
            uid("first-visit"), RoutineTrigger.Room(null), RoutineStep.Record("s1", visits.uid(), RecordMode.ADD, number = 1.0),
            onlyIf = RoutineCondition.Not(RoutineCondition.Ran(null)),
        ))
        DesktopRoutines.save(s, routine(uid("off"), RoutineTrigger.Room(null), RoutineStep.Record("s1", visits.uid(), RecordMode.ADD, number = 1.0)).copy(enabled = false))
        val e = engine(s)
        e.onRoom(null)
        e.onRoom("lab"); Thread.sleep(3); e.onRoom(null); Thread.sleep(3); e.onRoom("den")
        assertEquals(1, entriesOf(s, visits).size)                    // once today, and the one that is off never
    }
}
