package com.eumeter.desktop

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.HouseRules
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopRoutineEngine
import com.eumeter.desktop.store.DesktopRoutines
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.routine.MetricOf
import com.eumeter.ui.routine.MetricTest
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineCondition
import com.eumeter.ui.routine.RoutineRuns
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.Routines
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * CONDITIONS, SEVERAL TRIGGERS AND "RUN ANOTHER ROUTINE" ON THE DESKTOP
 * (docs/ROUTINES.md §11): the desktop engine judges and runs a routine as
 * the phone's does (the judging, the matching and the guards are ui-core's,
 * shared as source; this is the engine around them), and what it keeps in
 * the store survives a save with what this build does not know.
 */
class DesktopRoutineConditionsTest {
    private lateinit var folder: File
    private lateinit var state: File
    private val zone = ZoneId.of("Europe/Berlin")
    private var n = 0

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-routine-cond").toFile()
        state = Files.createTempDirectory("eumeter-routine-cond-state").toFile()
    }
    @After fun tearDown() { folder.deleteRecursively(); state.deleteRecursively() }

    private fun store() = DesktopStore(folder, "desk").also { it.load() }
    private fun at(h: Int, m: Int, day: Int = 20) = ZonedDateTime.of(LocalDate.of(2026, 11, day), LocalTime.of(h, m), zone).toInstant().toEpochMilli()

    /** RoutineRuns is one list for the whole test JVM: every routine here has a uid of its own. */
    private fun uid(name: String) = "cond-$name-${System.nanoTime()}-${n++}"

    private fun engine(s: DesktopStore, running: Set<String>? = emptySet(), clock: () -> Long) =
        DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "e${n++}.json"), now = clock, zone = { zone }, runningRooms = { running }, dayChangeMinute = { 4 * 60 })

    private fun entriesOf(s: DesktopStore, metric: JSONObject) =
        s.rows(T.ENTRIES).filter { it.optString("metricUid") == metric.getString("uid") && it.isNull("deletedAt") }

    /** Saved, with its "edited at" set before the test's own day (an edit means "from now on"). */
    private fun save(s: DesktopStore, r: Routine) {
        DesktopRoutines.save(s, r)
        s.editRow("settings", Routines.keyOf(r.uid)) { put("value", Routines.toJson(r.copy(updatedAt = at(1, 0)))) }
    }

    @Test
    fun `a condition that is not met, or cannot be told, runs nothing and records nothing`() {
        val s = store()
        val awake = Ops.createMetric(s, "Awake", "BOOLEAN")
        val done = Ops.createMetric(s, "Evening done", "BOOLEAN")
        val id = uid("guarded")
        val r = Routine(
            uid = id, name = "Evening", trigger = RoutineTrigger.Time(17, 0),
            steps = listOf(RoutineStep.Record("s1", done.getString("uid"), RecordMode.TRUE)),
            createdAt = at(1, 0), updatedAt = at(1, 0),
            onlyIf = RoutineCondition.All(listOf(RoutineCondition.Metric(awake.getString("uid"), MetricOf.LATEST, MetricTest.IsTrue))),
        )
        save(s, r)
        var clock = at(16, 59)
        val e = engine(s) { clock }
        e.tick()                                    // first look: nothing owed

        // "Awake" has never had an entry: unknown, so the 17:00 slot runs nothing
        clock = at(17, 0) + 20_000
        e.tick()
        assertTrue(entriesOf(s, done).isEmpty())
        assertNull(RoutineRuns.lastRun(id))         // not even "it ran"
        assertEquals(false, e.conditionHolds(r))
        assertEquals(Routines.NOT_RUN_NOTE, e.notRunNote(r))

        // Run now is the person's own word: it runs regardless
        e.runNow(DesktopRoutines.get(s, id)!!)
        assertEquals(1, entriesOf(s, done).size)
        assertNotNull(RoutineRuns.lastRun(id))
        assertNull(e.notRunNote(r))                 // it has run today: nothing to say

        // the next day "Awake" is no: the slot still runs nothing; then yes: it runs, with the slot's own uid
        Ops.logEntry(s, awake, valueBool = false, timestamp = at(8, 0, day = 21))
        clock = at(17, 0, day = 21) + 20_000
        e.tick()
        assertEquals(1, entriesOf(s, done).size)
        Ops.logEntry(s, awake, valueBool = true, timestamp = at(9, 0, day = 22))
        clock = at(17, 0, day = 22) + 20_000
        e.tick()
        assertEquals(2, entriesOf(s, done).size)
        assertNotNull(s.row(T.ENTRIES, SyncStamp.routineFireUid(id, "s1", Routines.timeSlotLabel(LocalDate.of(2026, 11, 22), RoutineTrigger.Time(17, 0)))))
        assertEquals(true, e.conditionHolds(r))
    }

    @Test
    fun `today's total, a session running, and once a day`() {
        val s = store()
        val water = Ops.createMetric(s, "Water", "INTEGER")
        val nudge = Ops.createMetric(s, "Nudged", "BOOLEAN")
        val id = uid("nudge")
        // every hour on the hour would be many triggers; two are enough to show "once a day"
        val r = Routine(
            uid = id, name = "Drink", trigger = RoutineTrigger.Time(15, 0),
            more = listOf(RoutineTrigger.Time(16, 0)),
            steps = listOf(RoutineStep.Record("s1", nudge.getString("uid"), RecordMode.TRUE)),
            createdAt = at(1, 0), updatedAt = at(1, 0),
            onlyIf = RoutineCondition.All(listOf(
                RoutineCondition.Metric(water.getString("uid"), MetricOf.TODAY, MetricTest.Number(NumericValueFilter.Under(3.0))),
                RoutineCondition.Not(RoutineCondition.Session(null)),
                RoutineCondition.Not(RoutineCondition.Ran(null)),
            )),
        )
        save(s, r)
        Ops.logEntry(s, water, valueInt = 5, timestamp = at(20, 0, day = 19))    // yesterday's does not count
        Ops.logEntry(s, water, valueInt = 2, timestamp = at(9, 0))

        // a session is running at 15:00: held back
        var clock = at(14, 59)
        val busy = engine(s, running = setOf("room-work")) { clock }
        busy.tick()
        clock = at(15, 0) + 5_000
        busy.tick()
        assertTrue(entriesOf(s, nudge).isEmpty())
        // which rooms have a session cannot be read: unknown, held back all the same
        assertEquals(false, engine(s, running = null) { clock }.conditionHolds(r))

        // 16:00 on a computer with no session running: the second trigger fires it
        clock = at(15, 59)
        val free = engine(s) { clock }
        free.tick()
        clock = at(16, 0) + 5_000
        free.tick()
        assertEquals(1, entriesOf(s, nudge).size)
        // it has run today, so its own "not run today" line now holds it back
        assertEquals(false, free.conditionHolds(r))

        // the total reaching 3 would also have held it back
        Ops.logEntry(s, water, valueInt = 1, timestamp = at(16, 30))
        val other = r.copy(uid = uid("nudge2"), onlyIf = RoutineCondition.Metric(water.getString("uid"), MetricOf.TODAY, MetricTest.Number(NumericValueFilter.Under(3.0))))
        clock = at(16, 40)
        assertEquals(false, free.conditionHolds(other))
    }

    @Test
    fun `a routine runs another under the same firing, and a loop that arrived by sync ends`() {
        val s = store()
        val a = Ops.createMetric(s, "A ran", "INTEGER")
        val b = Ops.createMetric(s, "B ran", "INTEGER")
        val c = Ops.createMetric(s, "C ran", "INTEGER")
        val ida = uid("a"); val idb = uid("b"); val idc = uid("c")
        fun add(step: String, m: JSONObject) = RoutineStep.Record(step, m.getString("uid"), RecordMode.ADD, number = 1.0)
        // A: record, run B, run C.  B: record, run A (a loop no editor allows: two devices edited at once).  C: off.
        save(s, Routine(uid = ida, name = "A", trigger = RoutineTrigger.Time(17, 0), createdAt = at(1, 0),
            steps = listOf(add("s1", a), RoutineStep.Run("s2", idb), RoutineStep.Run("s3", idc))))
        save(s, Routine(uid = idb, name = "B", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(add("s1", b), RoutineStep.Run("s2", ida))))
        save(s, Routine(uid = idc, name = "C", enabled = false, trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(add("s1", c))))
        var clock = at(16, 59)
        val e = engine(s) { clock }
        e.tick()
        clock = at(17, 0) + 5_000
        e.tick()
        // each ran once: the loop back into A was refused, and a routine that is off is not run by another
        assertEquals(1, entriesOf(s, a).size)
        assertEquals(1, entriesOf(s, b).size)
        assertTrue(entriesOf(s, c).isEmpty())
        // B's row is B's own, under the slot of the firing that reached it: another device firing the same slot writes the same row
        val slot = Routines.timeSlotLabel(LocalDate.of(2026, 11, 20), RoutineTrigger.Time(17, 0))
        assertNotNull(s.row(T.ENTRIES, SyncStamp.routineFireUid(idb, "s1", slot)))
        assertNotNull(RoutineRuns.lastRun(idb))
        val again = DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "again.json"), now = { at(16, 58) }, zone = { zone }, runningRooms = { emptySet() })
        again.tick()
        DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "again.json"), now = { clock }, zone = { zone }, runningRooms = { emptySet() }).tick()
        assertEquals(1, entriesOf(s, a).size)
        assertEquals(1, entriesOf(s, b).size)

        // the routine that is run has its own condition, judged like any firing
        val idd = uid("d")
        save(s, Routine(uid = idd, name = "D", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(RoutineStep.Run("s1", idb))))
        save(s, DesktopRoutines.get(s, idb)!!.copy(onlyIf = RoutineCondition.Days(emptySet())))    // never
        e.runNow(DesktopRoutines.get(s, idd)!!)
        assertEquals(1, entriesOf(s, b).size)
    }

    @Test
    fun `a chain runs four deep below the routine that was started, and no deeper`() {
        val s = store()
        val ids = (0..6).map { uid("chain$it") }
        val marks = ids.map { Ops.createMetric(s, "ran $it", "INTEGER") }
        ids.forEachIndexed { i, id ->
            save(s, Routine(uid = id, name = "R$i", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
                steps = listOf(RoutineStep.Record("s1", marks[i].getString("uid"), RecordMode.ADD, number = 1.0)) +
                    listOfNotNull(ids.getOrNull(i + 1)?.let { RoutineStep.Run("s2", it) })))
        }
        engine(s) { at(12, 0) }.runNow(DesktopRoutines.get(s, ids[0])!!)
        assertEquals(listOf(1, 1, 1, 1, 1, 0, 0), marks.map { entriesOf(s, it).size })
        assertEquals(4, Routines.MAX_RUN_DEPTH)
    }

    @Test
    fun `a room's call set from the routine's side is the room's own house rule`() {
        val s = store()
        val focus = Ops.createMetric(s, "Focus", "BOOLEAN")
        val id = uid("room")
        save(s, Routine(uid = id, name = "Deep work", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(RoutineStep.Record("s1", focus.getString("uid"), RecordMode.TRUE))))
        // a room with sessions, a rule of its own, and a rule from a later build
        val room = s.newRow(T.ROOMS) {
            put("name", "Lab"); put("isArchived", false)
            put("config", """{"requireSession":true,"colour":"#123456","houseRules":{"onlyInBell":true,"laterRule":"kept"}}""")
        }
        val roomUid = room.getString("uid")
        assertTrue(DesktopRoutines.rooms(s).single().startRoutines.isEmpty())

        DesktopRoutines.setRoomCall(s, roomUid, start = true, routineUid = id, on = true)
        val config = s.row(T.ROOMS, roomUid)!!.getString("config")
        // exactly what the room's settings read and write
        val rules = HouseRules.of(config)
        assertEquals(id, rules.startRoutine)
        assertNull(rules.endRoutine)
        assertTrue(rules.onlyInBell)
        assertEquals("kept", JSONObject(config).getJSONObject("houseRules").getString("laterRule"))
        assertEquals("#123456", JSONObject(config).getString("colour"))
        // and what the routine's editor reads back
        val seen = DesktopRoutines.rooms(s).single()
        assertEquals("Lab", seen.name)
        assertTrue(seen.usesSessions)
        assertEquals(listOf(id), seen.startRoutines)

        // a SECOND routine on the same room's start (a session is one more trigger, for any number of routines)
        val logged = Ops.createMetric(s, "Sessions", "INTEGER")
        val id2 = uid("room2")
        save(s, Routine(uid = id2, name = "Count sessions", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(RoutineStep.Record("s1", logged.getString("uid"), RecordMode.ADD, number = 1.0))))
        DesktopRoutines.setRoomCall(s, roomUid, start = true, routineUid = id2, on = true)
        assertEquals(listOf(id, id2), DesktopRoutines.rooms(s).single().startRoutines)
        val both = JSONObject(s.row(T.ROOMS, roomUid)!!.getString("config")).getJSONObject("houseRules")
        assertEquals(id, both.getString("startRoutine"))                 // the first, for a build that only knows one
        assertEquals(2, both.getJSONArray("startRoutines").length())

        // the session starts: each routine fires once, however many of the person's computers follow it
        val rulesOf = { uid: String -> HouseRules.of(s.row(T.ROOMS, uid)?.optString("config")) }
        val live = listOf(com.eumeter.ui.routine.RoomCalls.Live("sess-${System.nanoTime()}", roomUid, at(10, 0)))
        engine(s) { at(10, 0) + 1_000 }.onSessions(live, rulesOf)
        engine(s) { at(10, 0) + 9_000 }.onSessions(live, rulesOf)
        assertEquals(1, entriesOf(s, focus).size)
        assertEquals(1, entriesOf(s, logged).size)

        // taken away from the routine's side: the room no longer calls it, the other routine and the other rules stand
        DesktopRoutines.setRoomCall(s, roomUid, start = true, routineUid = id2, on = false)
        assertEquals(listOf(id), HouseRules.of(s.row(T.ROOMS, roomUid)!!.getString("config")).startRoutines)
        DesktopRoutines.setRoomCall(s, roomUid, start = true, routineUid = id, on = false)
        val after = s.row(T.ROOMS, roomUid)!!.getString("config")
        assertNull(HouseRules.of(after).startRoutine)
        assertTrue(HouseRules.of(after).onlyInBell)
        assertEquals("kept", JSONObject(after).getJSONObject("houseRules").getString("laterRule"))
        assertFalse(JSONObject(after).getJSONObject("houseRules").has("startRoutine"))
    }

    @Test
    fun `has run today is known from the record's rows, and today is the person's day`() {
        val s = store()
        val done = Ops.createMetric(s, "Evening done", "BOOLEAN")
        val mark = Ops.createMetric(s, "Follow-up", "BOOLEAN")
        val evening = uid("evening"); val follow = uid("follow")
        save(s, Routine(uid = evening, name = "Evening", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(RoutineStep.Record("s1", done.getString("uid"), RecordMode.TRUE))))
        // "Follow-up" runs only if Evening has run today
        val r = Routine(uid = follow, name = "Follow-up", trigger = RoutineTrigger.Hand(), createdAt = at(1, 0),
            steps = listOf(RoutineStep.Record("s1", mark.getString("uid"), RecordMode.TRUE)),
            onlyIf = RoutineCondition.Ran(evening))
        save(s, r)
        var clock = at(23, 30)
        val e = engine(s) { clock }
        assertEquals(false, e.conditionHolds(r))          // this computer never ran Evening, and the record has no row of it

        // ANOTHER DEVICE ran Evening at 23:00 by hand: its row arrives by sync (the phone's uid and note), nothing else does
        val phoneRow = SyncStamp.routineFireUid(evening, "s1", Routines.handSlotLabel(at(23, 0)))
        Ops.logEntry(s, done, valueBool = true, note = Routines.NOTE_MARK + "Evening", timestamp = at(23, 0), uid = phoneRow)
        assertNull(RoutineRuns.lastRun(evening))
        assertEquals(true, e.conditionHolds(r))
        // 02:00 the same night: still today (the day turns at 04:00)
        clock = at(2, 0, day = 21)
        assertEquals(true, e.conditionHolds(r))
        // 04:00: a new day, in which Evening has not run
        clock = at(4, 0, day = 21)
        assertEquals(false, e.conditionHolds(r))
        // someone whose day turns at midnight: at 02:00 last night's run is already yesterday's
        val midnight = DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "midnight.json"), now = { at(2, 0, day = 21) }, zone = { zone }, runningRooms = { emptySet() }, dayChangeMinute = { 0 })
        assertEquals(false, midnight.conditionHolds(r))
        // undone on the other device (the row is deleted): it no longer counts
        DesktopRoutines.undo(s, phoneRow)
        clock = at(23, 45)
        assertEquals(false, e.conditionHolds(r))
    }

    @Test
    fun `the store keeps what this build does not know of a routine's triggers and condition`() {
        val s = store()
        val id = uid("kept")
        val value = JSONObject()
            .put("uid", id).put("name", "Walk").put("enabled", true).put("scope", "general")
            .put("trigger", JSONObject().put("kind", "time").put("at", "08:00"))
            .put("triggers", org.json.JSONArray()
                .put(JSONObject().put("kind", "time").put("at", "08:00").put("jitter", 5))
                .put(JSONObject().put("kind", "sunrise").put("place", "home")))
            .put("onlyIf", JSONObject("""{"all":[{"kind":"family","app":"euweather","say":"dry","fresh":30},{"kind":"days","days":[6,7]}],"note":"kept"}"""))
            .put("steps", org.json.JSONArray().put(JSONObject().put("id", "s1").put("kind", "run").put("routine", "other").put("after", 10)))
            .put("needs", 3)
            .put("createdAt", 10L).put("updatedAt", 20L)
        s.newRow("settings") { put("uid", Routines.keyOf(id)); put("key", Routines.keyOf(id)); put("value", value.toString()) }

        val read = DesktopRoutines.get(s, id)!!
        assertEquals(2, read.triggers.size)
        assertTrue(read.triggers[1] is RoutineTrigger.Unknown)
        // a condition with a part this build cannot judge never lets the routine run by itself
        assertEquals(false, engine(s) { at(12, 0, day = 21) }.conditionHolds(read))

        DesktopRoutines.save(s, read.copy(name = "Walk the dog"))
        val saved = JSONObject(s.row("settings", Routines.keyOf(id))!!.getString("value"))
        assertEquals("Walk the dog", saved.getString("name"))
        assertEquals(3, saved.getInt("needs"))
        assertEquals(5, saved.getJSONArray("triggers").getJSONObject(0).getInt("jitter"))
        assertEquals("sunrise", saved.getJSONArray("triggers").getJSONObject(1).getString("kind"))
        assertEquals("home", saved.getJSONArray("triggers").getJSONObject(1).getString("place"))
        assertEquals("kept", saved.getJSONObject("onlyIf").getString("note"))
        assertEquals("dry", saved.getJSONObject("onlyIf").getJSONArray("all").getJSONObject(0).getString("say"))
        assertEquals(10, saved.getJSONArray("steps").getJSONObject(0).getInt("after"))
        // and it reads back the same after the save
        val again = DesktopRoutines.get(s, id)!!
        assertEquals(read.triggers.size, again.triggers.size)
        assertTrue(com.eumeter.ui.routine.Conditions.toJson(read.onlyIf!!).similar(com.eumeter.ui.routine.Conditions.toJson(again.onlyIf!!)))
    }
}
