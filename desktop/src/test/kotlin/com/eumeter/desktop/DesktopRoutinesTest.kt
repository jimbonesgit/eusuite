package com.eumeter.desktop

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.FamilyTriggers
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopRoutineEngine
import com.eumeter.desktop.store.DesktopRoutines
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.Routines
import org.junit.After
import org.junit.Assert.assertEquals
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
 * ROUTINES ON THE DESKTOP (DESKTOP_PARITY #1): the desktop keeps routines as
 * the phone does (settings rows), fires time slots with the phone's derived
 * entry uids (so a slot fired here and on the phone is ONE row), never
 * fires a slot twice, and runs a family app's firing once.
 */
class DesktopRoutinesTest {
    private lateinit var folder: File
    private lateinit var state: File
    private val zone = ZoneId.of("Europe/Berlin")

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-routines").toFile()
        state = Files.createTempDirectory("eumeter-routine-state").toFile()
    }
    @After fun tearDown() { folder.deleteRecursively(); state.deleteRecursively() }

    private fun store(writer: String = "desk") = DesktopStore(folder, writer).also { it.load() }

    private fun at(h: Int, m: Int) = ZonedDateTime.of(LocalDate.of(2026, 11, 20), LocalTime.of(h, m), zone).toInstant().toEpochMilli()

    @Test
    fun `a time slot records once, with the phone's uid`() {
        val s = store()
        val awake = Ops.createMetric(s, "Awake", "BOOLEAN")
        val r = Routine(
            uid = "r1", name = "Evening", trigger = RoutineTrigger.Time(17, 0),
            steps = listOf(RoutineStep.Record("s1", awake.getString("uid"), RecordMode.TRUE)),
            createdAt = at(9, 0), updatedAt = at(9, 0),
        )
        DesktopRoutines.save(s, r)
        // saved as the phone's settings row
        val row = s.rows("settings").first { it.optString("uid") == "routine:r1" }
        assertEquals("r1", Routines.routineOfRow(row)!!.uid)

        var clock = at(16, 59)
        val notes = mutableListOf<String>()
        val e = DesktopRoutineEngine(s, notify = { t, _ -> notes += t }, stateFile = File(state, "e.json"), now = { clock }, zone = { zone })
        e.tick()                      // first look: nothing owed
        clock = at(17, 0) + 20_000
        // the save stamped updatedAt with the real clock; an edit means "from now on",
        // so pin it before the slot for the slot to be owed
        s.editRow("settings", "routine:r1") { put("value", Routines.toJson(r.copy(updatedAt = at(9, 0)))) }
        e.tick()
        val uid = SyncStamp.routineFireUid("r1", "s1", Routines.timeSlotLabel(LocalDate.of(2026, 11, 20), RoutineTrigger.Time(17, 0)))
        val entry = s.row(T.ENTRIES, uid)
        assertNotNull(entry)
        assertEquals(true, entry!!.optBoolean("valueBool"))
        assertTrue(entry.optString("note").startsWith(Routines.NOTE_MARK))

        // a second engine on another computer, same slot: still one row
        clock = at(17, 1)
        val e2 = DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "e2.json"), now = { at(16, 58) }, zone = { zone })
        e2.tick()
        val e3 = DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "e2.json"), now = { clock }, zone = { zone })
        e3.tick()
        assertEquals(1, s.rows(T.ENTRIES).count { it.optString("metricUid") == awake.getString("uid") })

        // undone: never written again
        DesktopRoutines.undo(s, uid)
        val e4 = DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "e2.json"), now = { at(16, 58) }, zone = { zone })
        e4.tick()
        DesktopRoutineEngine(s, notify = { _, _ -> }, stateFile = File(state, "e2.json"), now = { clock }, zone = { zone }).tick()
        assertEquals(0, s.rows(T.ENTRIES).count { it.optString("metricUid") == awake.getString("uid") && it.isNull("deletedAt") })
    }

    @Test
    fun `a family firing runs the routine once and asks`() {
        val s = store()
        val mood = Ops.createMetric(s, "Mood", "INTEGER")
        val r = Routine(
            uid = "r2", name = "After a run", trigger = RoutineTrigger.Family("euclock", "stop"),
            steps = listOf(RoutineStep.Record("s1", mood.getString("uid"), RecordMode.ADD, number = 2.0), RoutineStep.Ask("s2", mood.getString("uid"))),
            createdAt = 1L,
        )
        DesktopRoutines.save(s, r)
        val notes = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val e = DesktopRoutineEngine(s, notify = { t, _ -> notes += t }, stateFile = File(state, "f.json"), now = { now })
        assertEquals(listOf(FamilyTriggers.Want("stop")), e.wantedBy("euclock"))
        val fire = FamilyTriggers.Fire("euclock", "stop", emptyMap(), now, "stop:run1", "Stopwatch stopped")
        assertEquals(1, e.onFamilyFire(fire))
        assertEquals(0, e.onFamilyFire(fire))   // the same firing again: the ledger
        val entries = s.rows(T.ENTRIES).filter { it.optString("metricUid") == mood.getString("uid") }
        assertEquals(1, entries.size)
        assertEquals(2L, entries[0].optLong("valueInt"))
        assertEquals(listOf("After a run: Mood"), notes)
        assertTrue(DesktopRoutines.asks.value.any { it.metricUid == mood.getString("uid") })
        DesktopRoutines.asks.value.forEach { DesktopRoutines.answered(it.id) }
        // deleted: wants nothing
        DesktopRoutines.delete(s, "r2")
        assertTrue(e.wantedBy("euclock").isEmpty())
        assertNull(DesktopRoutines.get(s, "r2"))
    }
}
