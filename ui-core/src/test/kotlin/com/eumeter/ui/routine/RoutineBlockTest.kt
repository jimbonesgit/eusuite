package com.eumeter.ui.routine

import com.eumeter.common.AppBlocks
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The Block apps step (docs/ROUTINES.md §8) and the routine tile. */
class RoutineBlockTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(berlin).toInstant().toEpochMilli()

    private val step = RoutineStep.BlockApps(
        id = "b1", what = AppBlocks.What.ALLOW,
        packages = listOf("org.maps", "org.music"), labels = mapOf("org.maps" to "Maps", "org.music" to "Music"),
        length = AppBlocks.Length.UNTIL, minutes = 45, until = "18:30", firm = false,
    )
    private val routine = Routine(uid = "r1", name = "Evening", trigger = RoutineTrigger.Time(17, 0), steps = listOf(step), createdAt = 1L)

    @Test fun theStepRoundTripsThroughTheRoutinesJson() {
        val back = Routines.fromJson(Routines.toJson(routine))!!.steps.single() as RoutineStep.BlockApps
        assertEquals(step, back.copy(raw = null))
        // a step the editor doesn't know stays as it was, and a known one keeps fields it doesn't know
        val o = JSONObject(Routines.toJson(routine))
        o.getJSONArray("steps").getJSONObject(0).put("later", "kept")
        val again = Routines.fromJson(o.toString())!!
        assertTrue(Routines.toJson(again).contains("\"later\":\"kept\""))
    }

    @Test fun olderCopiesReadTheStepAsUnknownAndKeepIt() {
        // what a build before §8 makes of it: an Unknown step with the same JSON — tested by kind
        val o = JSONObject(Routines.toJson(routine)).getJSONArray("steps").getJSONObject(0)
        assertEquals("block", o.getString("kind"))
        assertEquals("allow", o.getString("what"))
    }

    @Test fun theEmergencyWaitIsTheStepsChoiceDefaultingToAMinute() {
        val t = at("2026-11-21T17:00:00")
        val firm = step.copy(firm = true)
        assertEquals(1, firm.emergencyMinutes)
        assertEquals(60, Routines.blockOf(routine, firm, t, "s", berlin)!!.emergencyWaitS)
        // the default says nothing in the line; another choice does
        assertTrue(!Routines.blockLine(firm).contains("emergency"))
        val five = firm.copy(emergencyMinutes = 5)
        assertTrue(Routines.blockLine(five).endsWith(", firm, emergency end after 5 min"))
        assertEquals(300, Routines.blockOf(routine, five, t, "s", berlin)!!.emergencyWaitS)
        // round-trips; an older step without the field reads as a minute
        val back = Routines.fromJson(Routines.toJson(routine.copy(steps = listOf(firm.copy(emergencyMinutes = 15)))))!!.steps.single() as RoutineStep.BlockApps
        assertEquals(15, back.emergencyMinutes)
        val old = JSONObject(Routines.toJson(routine)); old.getJSONArray("steps").getJSONObject(0).remove("emergencyMin")
        assertEquals(1, (Routines.fromJson(old.toString())!!.steps.single() as RoutineStep.BlockApps).emergencyMinutes)
        // a gentle block never mentions it
        assertTrue(!Routines.blockLine(five.copy(firm = false)).contains("emergency"))
    }

    @Test fun letThroughIsOffByDefaultAndCarriedWhenOn() {
        val t = at("2026-11-21T17:00:00")
        // off: the block names nobody and quiets nothing (null, not empty)
        assertNull(Routines.blockOf(routine, step, t, "s", berlin)!!.through)
        assertTrue(!Routines.blockLine(step).contains("through"))
        val on = step.copy(through = true, let = listOf("g:Family", "p:mum"), letNames = mapOf("g:Family" to "Family", "p:mum" to "Mum", "p:gone" to "x"))
        val back = Routines.fromJson(Routines.toJson(routine.copy(steps = listOf(on))))!!.steps.single() as RoutineStep.BlockApps
        assertEquals(on.copy(letNames = mapOf("g:Family" to "Family", "p:mum" to "Mum")), back.copy(raw = null))
        assertEquals(setOf("g:Family", "p:mum"), Routines.blockOf(routine, on, t, "s", berlin)!!.through)
        assertTrue(Routines.blockLine(on).endsWith(", lets Family and Mum through"))
        // on with nobody chosen: everyone waits
        assertEquals(emptySet<String>(), Routines.blockOf(routine, on.copy(let = emptyList()), t, "s", berlin)!!.through)
        assertTrue(Routines.blockLine(on.copy(let = emptyList())).endsWith(", lets nobody through"))
    }

    @Test fun theBlockItAsksForIsDerivedFromTheFiring() {
        val t = at("2026-11-21T17:00:00")
        val b = Routines.blockOf(routine, step, t, "t@2026-11-21@17:00", berlin)!!
        assertEquals(at("2026-11-21T18:30:00"), b.endAt)
        assertEquals(t, b.startAt)
        assertEquals(setOf("org.maps", "org.music"), b.packages)
        assertEquals(false, b.firm)
        assertEquals(60, b.tzOffsetMin)
        // the same firing again is the same block; another slot is another
        assertEquals(b.id, Routines.blockOf(routine, step, t, "t@2026-11-21@17:00", berlin)!!.id)
        assertNotEquals(b.id, Routines.blockOf(routine, step, t, "h@$t", berlin)!!.id)
        // everything-but-essentials names no apps; an empty block list is no block
        assertTrue(Routines.blockOf(routine, step.copy(what = AppBlocks.What.ESSENTIALS), t, "s", berlin)!!.packages.isEmpty())
        assertNull(Routines.blockOf(routine, step.copy(what = AppBlocks.What.BLOCK, packages = emptyList()), t, "s", berlin))
        assertEquals(t + 45 * 60_000L, Routines.blockOf(routine, step.copy(length = AppBlocks.Length.FOR), t, "s", berlin)!!.endAt)
    }

    @Test fun aStepsLine() {
        assertEquals("allow only 2 apps until 18:30, gentle", Routines.blockLine(step))
        assertEquals("block everything but the essentials for 1 h 30 min, firm",
            Routines.blockLine(step.copy(what = AppBlocks.What.ESSENTIALS, length = AppBlocks.Length.FOR, minutes = 90, firm = true)))
    }

    // ── The routine tile ───────────────────────────────────────────────────

    @Test fun aRoutineTileKeepsItsRoutine() {
        val spec = WidgetSpec(WidgetKind.ROUTINE, routineUid = "r1")
        val back = WidgetSpec.parse(spec.toConfig())!!
        assertEquals(WidgetKind.ROUTINE, back.kind)
        assertEquals("r1", back.routineUid)
    }

    @Test fun lastRunMarksOnlyMoveForward() {
        RoutineRuns.clear()
        var saved: String? = null
        RoutineRuns.save = { saved = it }
        RoutineRuns.mark("r1", 2_000L)
        RoutineRuns.mark("r1", 1_000L)        // a late-delivered firing
        assertEquals(2_000L, RoutineRuns.lastRun("r1"))
        RoutineRuns.clear()
        RoutineRuns.load(saved)
        assertEquals(2_000L, RoutineRuns.lastRun("r1"))
        RoutineRuns.save = null
        RoutineRuns.clear()
    }

    @Test fun theTilesLine() {
        val now = at("2026-11-21T19:00:00")
        assertEquals("Not run here yet", RoutineRuns.label(null, now, berlin))
        assertEquals("Ran 17:02", RoutineRuns.label(at("2026-11-21T17:02:00"), now, berlin))
        assertEquals("Ran yesterday 07:30", RoutineRuns.label(at("2026-11-20T07:30:00"), now, berlin))
        assertEquals("Ran Tue 07:30", RoutineRuns.label(at("2026-11-17T07:30:00"), now, berlin))
        assertEquals("Ran 2026/11/03", RoutineRuns.label(at("2026-11-03T07:30:00"), now, berlin))
        assertEquals("Ran 2025/11/03", RoutineRuns.label(at("2025-11-03T07:30:00"), now, berlin))
    }
}
