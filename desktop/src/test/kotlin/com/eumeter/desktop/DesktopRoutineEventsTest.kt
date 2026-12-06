package com.eumeter.desktop

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopRoutineEngine
import com.eumeter.desktop.store.DesktopRoutineEvents
import com.eumeter.desktop.store.DesktopRoutineEvents.Event
import com.eumeter.desktop.store.DesktopRoutines
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.routine.MetricOf
import com.eumeter.ui.routine.MetricTest
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineCondition
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.Routines
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * EUMETER'S OWN EVENTS START ROUTINES on the desktop (docs/ROUTINES.md
 * §11.1, R3): a timer ends, a reminder is marked done, something is
 * recorded. Through the engine's own firing path: "Only if" is honoured,
 * one event is one row however often it is told, and a routine's own
 * Record step never starts it again.
 */
class DesktopRoutineEventsTest {
    private lateinit var folder: File
    private lateinit var state: File

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-routine-events").toFile()
        state = Files.createTempDirectory("eumeter-routine-events-state").toFile()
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

    /** Unique per test run: RoutineRuns (last run, "has run today") is one object for the process. */
    private fun uid(name: String) = name + "-" + SyncStamp.newUid().take(8)
    private fun JSONObject.uid() = getString("uid")
    private fun entriesOf(s: DesktopStore, metric: JSONObject) =
        s.rows(T.ENTRIES).filter { it.optString("metricUid") == metric.uid() && it.isNull("deletedAt") }
    private fun routine(uid: String, trigger: RoutineTrigger, vararg steps: RoutineStep, onlyIf: RoutineCondition? = null) =
        Routine(uid = uid, name = uid, trigger = trigger, steps = steps.toList(), createdAt = 1L, onlyIf = onlyIf)

    /** The app's wiring (App.kt), without the thread: what [Ops.logEntry] tells reaches the engine. */
    private fun wire(e: DesktopRoutineEngine) { DesktopRoutineEvents.listener = { ev -> if (e.wanted(ev)) e.onEvent(ev) } }

    @Test
    fun `recording a metric by hand runs the routine once, and telling it twice is still one row`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val log = Ops.createMetric(s, "Drank", "BOOLEAN")
        val r = uid("drank")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.Recorded(water.uid()), RoutineStep.Record("s1", log.uid(), RecordMode.TRUE)))
        val e = engine(s)
        val entry = Ops.logEntry(s, water, valueInt = 1)
        val ev = Event.Recorded(s, water.uid(), entry.uid(), entry.optLong("timestamp"), false)
        assertEquals(1, e.onEvent(ev))
        val rows = entriesOf(s, log)
        assertEquals(1, rows.size)
        assertEquals(SyncStamp.routineFireUid(r, "s1", Routines.recordSlotLabel(entry.uid())), rows[0].uid())
        assertTrue(rows[0].optString("note").startsWith(Routines.NOTE_MARK))
        // the same entry told again (a second window, a replay): the derived uid is there already
        e.onEvent(ev)
        assertEquals(1, entriesOf(s, log).size)
        // another metric's entry starts nothing
        val other = Ops.logEntry(s, log, valueBool = true)
        assertEquals(0, e.onEvent(Event.Recorded(s, log.uid(), other.uid(), other.optLong("timestamp"), false)))
    }

    @Test
    fun `wired as the app wires it, every capture through logEntry is seen`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val log = Ops.createMetric(s, "Drank", "BOOLEAN")
        DesktopRoutines.save(s, routine(uid("drank"), RoutineTrigger.Recorded(water.uid()), RoutineStep.Record("s1", log.uid(), RecordMode.TRUE)))
        wire(engine(s))
        Ops.logEntry(s, water, valueInt = 1)
        Ops.logEntry(s, water, valueInt = 1)
        assertEquals(2, entriesOf(s, log).size)   // each entry is its own firing
        // an entry added for the past starts nothing
        Ops.logEntry(s, water, valueInt = 1, timestamp = System.currentTimeMillis() - 60_000L, isBackfill = true)
        assertEquals(2, entriesOf(s, log).size)
    }

    @Test
    fun `a routine that records the metric that starts it runs once, not for ever`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val r = uid("more-water")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.Recorded(water.uid()), RoutineStep.Record("s1", water.uid(), RecordMode.ADD, number = 1.0)))
        wire(engine(s))
        Ops.logEntry(s, water, valueInt = 1)
        // the person's entry, and the routine's one: its own row did not start it again
        val rows = entriesOf(s, water)
        assertEquals(2, rows.size)
        assertEquals(1, rows.count { SyncStamp.isRoutineUid(it.uid()) })
    }

    @Test
    fun `two routines recording into each other stop after one round`() {
        val s = store()
        val x = Ops.createMetric(s, "X", "INTEGER")
        val y = Ops.createMetric(s, "Y", "INTEGER")
        DesktopRoutines.save(s, routine(uid("x-to-y"), RoutineTrigger.Recorded(x.uid()), RoutineStep.Record("s1", y.uid(), RecordMode.ADD, number = 1.0)))
        DesktopRoutines.save(s, routine(uid("y-to-x"), RoutineTrigger.Recorded(y.uid()), RoutineStep.Record("s1", x.uid(), RecordMode.ADD, number = 1.0)))
        wire(engine(s))
        Ops.logEntry(s, x, valueInt = 1)
        // by hand → x-to-y records Y → y-to-x records X → x-to-y is already running in this firing: stop
        assertEquals(2, entriesOf(s, x).size)
        assertEquals(1, entriesOf(s, y).size)
    }

    @Test
    fun `what a routine records starts another routine, as part of the same firing`() {
        val s = store()
        val awake = Ops.createMetric(s, "Awake", "BOOLEAN")
        val coffee = Ops.createMetric(s, "Coffee", "INTEGER")
        val by = uid("morning")
        DesktopRoutines.save(s, routine(by, RoutineTrigger.Hand(), RoutineStep.Record("s1", awake.uid(), RecordMode.TRUE)))
        DesktopRoutines.save(s, routine(uid("then-coffee"), RoutineTrigger.Recorded(awake.uid()), RoutineStep.Record("s1", coffee.uid(), RecordMode.ADD, number = 1.0)))
        val e = engine(s)
        wire(e)
        e.runNow(DesktopRoutines.get(s, by)!!)
        assertEquals(1, entriesOf(s, awake).size)
        assertEquals(1, entriesOf(s, coffee).size)
    }

    @Test
    fun `only if is honoured - a level is the routine's condition on the metric's latest value`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val good = Ops.createMetric(s, "Good day", "BOOLEAN")
        DesktopRoutines.save(s, routine(
            uid("good-day"), RoutineTrigger.Recorded(mood.uid()), RoutineStep.Record("s1", good.uid(), RecordMode.TRUE),
            onlyIf = RoutineCondition.Metric(mood.uid(), MetricOf.LATEST, MetricTest.Number(NumericValueFilter.Over(7.0))),
        ))
        wire(engine(s))
        Ops.logEntry(s, mood, valueInt = 5)
        assertEquals(0, entriesOf(s, good).size)     // judged after the entry is in: 5 is not over 7
        Thread.sleep(5)
        Ops.logEntry(s, mood, valueInt = 9)
        assertEquals(1, entriesOf(s, good).size)
    }

    @Test
    fun `once a day at most - the has-run-today condition holds for these triggers too`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val first = Ops.createMetric(s, "First glass", "BOOLEAN")
        DesktopRoutines.save(s, routine(
            uid("first-glass"), RoutineTrigger.Recorded(water.uid()), RoutineStep.Record("s1", first.uid(), RecordMode.TRUE),
            onlyIf = RoutineCondition.Not(RoutineCondition.Ran(null)),
        ))
        wire(engine(s))
        Ops.logEntry(s, water, valueInt = 1)
        Ops.logEntry(s, water, valueInt = 1)
        Ops.logEntry(s, water, valueInt = 1)
        assertEquals(1, entriesOf(s, first).size)
    }

    @Test
    fun `started by a metric, the routine does not ask for it again but asks for the rest`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val sleep = Ops.createMetric(s, "Sleep", "INTEGER")
        val notes = mutableListOf<String>()
        val r = uid("after-mood")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.Recorded(mood.uid()), RoutineStep.Ask("a1", mood.uid()), RoutineStep.Ask("a2", sleep.uid())))
        wire(engine(s, notes))
        Ops.logEntry(s, mood, valueInt = 5)
        assertEquals(listOf("$r: Sleep"), notes)
        assertEquals(listOf(sleep.uid()), DesktopRoutines.asks.value.map { it.metricUid })
    }

    @Test
    fun `a timer's end starts its routine, once, and not long after the fact`() {
        val s = store()
        val tea = Ops.createMetric(s, "Tea", "TIMER")
        val eggs = Ops.createMetric(s, "Eggs", "TIMER")
        val cups = Ops.createMetric(s, "Cups", "INTEGER")
        val r = uid("tea-done")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.Timer(tea.uid()), RoutineStep.Record("s1", cups.uid(), RecordMode.ADD, number = 1.0)))
        val e = engine(s)
        val now = System.currentTimeMillis()
        assertEquals(0, e.onEvent(Event.TimerEnded(s, eggs.uid(), now)))            // another timer
        assertEquals(0, e.onEvent(Event.TimerEnded(s, tea.uid(), now - 3_600_000L))) // ended an hour ago (the app was closed)
        assertEquals(0, e.onEvent(Event.TimerEnded(s, cups.uid(), now)))             // not a timer at all
        assertEquals(0, entriesOf(s, cups).size)
        assertEquals(1, e.onEvent(Event.TimerEnded(s, tea.uid(), now)))
        e.onEvent(Event.TimerEnded(s, tea.uid(), now))                               // the same end told twice
        val rows = entriesOf(s, cups)
        assertEquals(1, rows.size)
        assertEquals(SyncStamp.routineFireUid(r, "s1", Routines.timerSlotLabel(tea.uid(), now)), rows[0].uid())
        // "any timer"
        DesktopRoutines.save(s, routine(uid("any-timer"), RoutineTrigger.Timer(null), RoutineStep.Record("s1", cups.uid(), RecordMode.ADD, number = 1.0)))
        assertEquals(1, e.onEvent(Event.TimerEnded(s, eggs.uid(), now)))
        assertEquals(2, entriesOf(s, cups).size)
    }

    @Test
    fun `a reminder marked done starts its routine, one firing per marking`() {
        val s = store()
        val chores = Ops.createMetric(s, "Chores", "REMINDER")
        val done = Ops.createMetric(s, "Chores done", "INTEGER")
        DesktopRoutines.save(s, routine(uid("chore-done"), RoutineTrigger.Reminder(chores.uid()), RoutineStep.Record("s1", done.uid(), RecordMode.ADD, number = 1.0)))
        val e = engine(s)
        val now = System.currentTimeMillis()
        assertEquals(1, e.onEvent(Event.ReminderDone(s, chores.uid(), "done-1", now)))
        e.onEvent(Event.ReminderDone(s, chores.uid(), "done-1", now))      // told twice: one row
        assertEquals(1, entriesOf(s, done).size)
        assertEquals(1, e.onEvent(Event.ReminderDone(s, chores.uid(), "done-2", now)))
        assertEquals(2, entriesOf(s, done).size)
        assertEquals(0, e.onEvent(Event.ReminderDone(s, done.uid(), "done-3", now)))   // not a reminder list
    }

    @Test
    fun `a routine that is off, another store's event, and a routine with an unknown trigger start nothing`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val log = Ops.createMetric(s, "Drank", "BOOLEAN")
        val r = uid("drank")
        DesktopRoutines.save(s, routine(r, RoutineTrigger.Recorded(water.uid()), RoutineStep.Record("s1", log.uid(), RecordMode.TRUE)).copy(enabled = false))
        // a trigger from a later build, as it would arrive by sync: kept, never fired
        val later = uid("later")
        s.newRow("settings") {
            put("uid", Routines.keyOf(later)); put("key", Routines.keyOf(later))
            put("value", """{"uid":"$later","name":"later","enabled":true,"scope":"general","createdAt":1,""" +
                """"triggers":[{"kind":"metric","metric":"${water.uid()}","on":"cross","level":3}],""" +
                """"steps":[{"id":"s1","kind":"record","metric":"${log.uid()}","mode":"true"}]}""")
        }
        assertTrue(DesktopRoutines.get(s, later)!!.trigger is RoutineTrigger.Unknown)
        val e = engine(s)
        val entry = Ops.logEntry(s, water, valueInt = 4)
        val ev = Event.Recorded(s, water.uid(), entry.uid(), entry.optLong("timestamp"), false)
        assertFalse(e.wanted(ev))
        assertEquals(0, e.onEvent(ev))
        // an event of another store (a room's window) is not this engine's
        val otherFolder = Files.createTempDirectory("eumeter-routine-events-other").toFile()
        try {
            val other = DesktopStore(otherFolder, "desk").also { it.load() }
            DesktopRoutines.save(s, DesktopRoutines.get(s, r)!!.copy(enabled = true))
            assertFalse(e.wanted(Event.Recorded(other, water.uid(), "e", System.currentTimeMillis(), false)))
            assertTrue(e.wanted(ev))
        } finally { otherFolder.deleteRecursively() }
        assertEquals(0, entriesOf(s, log).size)
    }
}
