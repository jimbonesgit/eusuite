package com.eumeter.ui.routine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MORE TRIGGERS (docs/ROUTINES.md §11.1b, H7, 2026-12-07): a level crossed,
 * anything recorded, a room entered or left. How they are stored and read,
 * what a build that cannot read one whole makes of it, the crossing itself
 * (the crossing, never the state), and the guards: the loop guard covers
 * the new kinds, and "anything recorded" never asks.
 */
class RoutineMoreTriggersTest {
    private fun routine(uid: String = "r", vararg triggers: RoutineTrigger, enabled: Boolean = true, scope: String = Routines.SCOPE_GENERAL, steps: List<RoutineStep> = emptyList()) =
        Routine(uid = uid, name = uid, enabled = enabled, scope = scope, trigger = RoutineTrigger.Hand(), steps = steps, createdAt = 1L)
            .withTriggers(triggers.toList())

    private fun reread(r: Routine) = Routines.fromJson(Routines.toJson(r))!!
    private fun bare(t: RoutineTrigger): RoutineTrigger = when (t) {
        is RoutineTrigger.AnyRecorded -> t.copy(raw = null)
        is RoutineTrigger.Crossed -> t.copy(raw = null)
        is RoutineTrigger.Room -> t.copy(raw = null)
        is RoutineTrigger.Recorded -> t.copy(raw = null)
        else -> t
    }

    // ── stored ────────────────────────────────────────────────────────────

    @Test fun `the new kinds are stored as documented and read back`() {
        val all = listOf(
            RoutineTrigger.AnyRecorded(),
            RoutineTrigger.Crossed("mood", above = true, level = 7.0, today = false),
            RoutineTrigger.Crossed("water", above = false, level = 2.5, today = true),
            RoutineTrigger.Room("lab", enter = true),
            RoutineTrigger.Room(null, enter = false),
        )
        val json = JSONObject(Routines.toJson(routine("r", *all.toTypedArray()))).getJSONArray("triggers")
        assertTrue(JSONObject("""{"kind":"metric","metric":"*","on":"record"}""").similar(json.getJSONObject(0)))
        assertTrue(JSONObject("""{"kind":"metric","metric":"mood","on":"cross","dir":"above","level":7.0,"of":"latest"}""").similar(json.getJSONObject(1)))
        assertTrue(JSONObject("""{"kind":"metric","metric":"water","on":"cross","dir":"below","level":2.5,"of":"today"}""").similar(json.getJSONObject(2)))
        assertTrue(JSONObject("""{"kind":"room","room":"lab","on":"enter"}""").similar(json.getJSONObject(3)))
        assertTrue(JSONObject("""{"kind":"room","room":"*","on":"leave"}""").similar(json.getJSONObject(4)))
        assertEquals(all, reread(routine("r", *all.toTypedArray())).triggers.map(::bare))
    }

    @Test fun `a level without its basis reads as the latest value`() {
        val r = Routines.fromJson("""{"uid":"x","createdAt":1,"triggers":[{"kind":"metric","metric":"mood","on":"cross","dir":"below","level":3}]}""")!!
        assertEquals(RoutineTrigger.Crossed("mood", above = false, level = 3.0, today = false), bare(r.trigger))
    }

    @Test fun `one this build cannot read whole is kept, starts nothing, and goes back untouched`() {
        val later = listOf(
            """{"kind":"metric","metric":"mood","on":"cross","level":7}""",                              // no direction
            """{"kind":"metric","metric":"mood","on":"cross","dir":"sideways","level":7}""",             // a later direction
            """{"kind":"metric","metric":"mood","on":"cross","dir":"above"}""",                          // no number
            """{"kind":"metric","metric":"mood","on":"cross","dir":"above","level":7,"of":"week"}""",    // a later basis
            """{"kind":"metric","metric":"*","on":"cross","dir":"above","level":7}""",                   // a level of everything
            """{"kind":"metric","metric":"*","on":"goal"}""",
            """{"kind":"room","room":"lab","on":"session"}""",                                           // a later moment
            """{"kind":"room","on":"enter"}""",                                                          // no room named
        )
        for (t in later) {
            val text = """{"uid":"x","name":"n","enabled":true,"scope":"general","createdAt":1,"triggers":[$t],"trigger":$t,"steps":[]}"""
            val r = Routines.fromJson(text)!!
            assertTrue(t, r.trigger is RoutineTrigger.Unknown)
            assertFalse(t, Routines.startedByRecord(r, "mood") { true })
            assertFalse(t, Routines.wantsRecord(r, "mood"))
            assertFalse(t, Routines.startedByRoom(r, "lab", true))
            assertFalse(t, Routines.startedByRoom(r, "lab", false))
            val out = JSONObject(Routines.toJson(r.copy(name = "edited")))
            assertTrue(t, JSONObject(t).similar(out.getJSONArray("triggers").getJSONObject(0)))
            assertTrue(t, JSONObject(t).similar(out.getJSONObject("trigger")))
        }
    }

    @Test fun `fields a later build adds are kept through an edit`() {
        val json = JSONObject(Routines.toJson(routine("r", RoutineTrigger.Crossed("mood", level = 7.0), RoutineTrigger.Room("lab"))))
        json.getJSONArray("triggers").getJSONObject(0).put("holdMin", 10)
        json.getJSONArray("triggers").getJSONObject(1).put("after", "5m")
        val again = JSONObject(Routines.toJson(Routines.fromJson(json.toString())!!.copy(name = "edited"))).getJSONArray("triggers")
        assertEquals(10, again.getJSONObject(0).getInt("holdMin"))
        assertEquals("5m", again.getJSONObject(1).getString("after"))
    }

    // ── the crossing ──────────────────────────────────────────────────────

    private val day = 0L to 86_400_000L
    private fun e(at: Long, n: Double, reset: Boolean = false) = MetricFact.Entry(at, n, null, null, reset, false)
    private fun fact(vararg rows: MetricFact.Entry) = MetricFact.of(rows.toList(), day.first, day.second)
    /** Did the last of [rows] cross [t]? Before = the rows without it. */
    private fun crossedBy(t: RoutineTrigger.Crossed, vararg rows: MetricFact.Entry) =
        Routines.crossed(t, fact(*rows.dropLast(1).toTypedArray()), fact(*rows))

    @Test fun `going above fires on the entry that crosses, not on those beyond it`() {
        val above7 = RoutineTrigger.Crossed("mood", above = true, level = 7.0)
        assertTrue(crossedBy(above7, e(1, 5.0), e(2, 8.0)))          // was under, now over
        assertFalse(crossedBy(above7, e(1, 5.0), e(2, 8.0), e(3, 9.0)))   // already over: nothing
        assertFalse(crossedBy(above7, e(1, 5.0), e(2, 6.0)))         // still under
        assertFalse(crossedBy(above7, e(1, 5.0), e(2, 7.0)))         // exactly at the level is not past it
        assertTrue(crossedBy(above7, e(1, 7.0), e(2, 7.5)))          // from exactly at it, over
        // back under, then over again: it crosses again
        assertFalse(crossedBy(above7, e(1, 8.0), e(2, 6.0)))
        assertTrue(crossedBy(above7, e(1, 8.0), e(2, 6.0), e(3, 9.0)))
    }

    @Test fun `going below is the same the other way`() {
        val below3 = RoutineTrigger.Crossed("mood", above = false, level = 3.0)
        assertTrue(crossedBy(below3, e(1, 5.0), e(2, 2.0)))
        assertFalse(crossedBy(below3, e(1, 2.0), e(2, 1.0)))
        assertFalse(crossedBy(below3, e(1, 5.0), e(2, 3.0)))
        assertFalse(crossedBy(below3, e(1, 2.0), e(2, 5.0)))
    }

    @Test fun `with no value before, the first entry past the level is a crossing`() {
        val above7 = RoutineTrigger.Crossed("mood", above = true, level = 7.0)
        assertTrue(crossedBy(above7, e(1, 8.0)))                     // the first entry ever
        assertFalse(crossedBy(above7, e(1, 6.0)))
        // after its period's reset the metric holds no value: the next entry over crosses again
        assertTrue(crossedBy(above7, e(1, 9.0), e(2, 0.0, reset = true), e(3, 8.0)))
        // a reset itself is no value, so it crosses nothing
        assertFalse(crossedBy(RoutineTrigger.Crossed("mood", above = false, level = 3.0), e(1, 9.0), e(2, 0.0, reset = true)))
    }

    @Test fun `today's total crosses once as the day's entries add up`() {
        val over2000 = RoutineTrigger.Crossed("water", above = true, level = 2000.0, today = true)
        assertFalse(crossedBy(over2000, e(10, 500.0), e(20, 500.0)))                      // 1000
        assertTrue(crossedBy(over2000, e(10, 900.0), e(20, 900.0), e(30, 300.0)))         // 1800 → 2100
        assertFalse(crossedBy(over2000, e(10, 900.0), e(20, 900.0), e(30, 300.0), e(40, 300.0)))   // already over
        // yesterday's entries are not today's: the total starts again at 0
        assertFalse(crossedBy(over2000, e(-10, 5000.0), e(20, 500.0)))
        assertTrue(crossedBy(over2000, e(-10, 5000.0), e(20, 2500.0)))
        // "below" with nothing recorded today was already so (0): no crossing
        assertFalse(crossedBy(RoutineTrigger.Crossed("water", above = false, level = 5.0, today = true), e(20, 1.0)))
    }

    // ── which routines an event starts ────────────────────────────────────

    @Test fun `anything recorded starts on any metric, a level only on its own and only when crossed`() {
        val any = routine("any", RoutineTrigger.AnyRecorded())
        val level = routine("level", RoutineTrigger.Crossed("mood", level = 7.0))
        assertTrue(Routines.startedByRecord(any, "mood"))
        assertTrue(Routines.startedByRecord(any, "water"))
        assertFalse(Routines.startedByRecord(level, "mood"))                 // not judged crossed
        assertTrue(Routines.startedByRecord(level, "mood") { true })
        assertFalse(Routines.startedByRecord(level, "water") { true })       // another metric's entry
        assertTrue(Routines.wantsRecord(level, "mood"))
        assertFalse(Routines.wantsRecord(level, "water"))
        assertTrue(Routines.asksLevel(listOf(any, level), "mood"))
        assertFalse(Routines.asksLevel(listOf(any, level), "water"))
        // off, or kept in a room: nothing
        assertFalse(Routines.startedByRecord(routine("off", RoutineTrigger.AnyRecorded(), enabled = false), "mood"))
        assertFalse(Routines.startedByRecord(routine("room", RoutineTrigger.AnyRecorded(), scope = "room-1"), "mood"))
        assertFalse(Routines.asksLevel(listOf(routine("off", RoutineTrigger.Crossed("mood"), enabled = false)), "mood"))
    }

    @Test fun `the loop guard covers the new kinds`() {
        val any = routine("any", RoutineTrigger.AnyRecorded())
        val level = routine("level", RoutineTrigger.Crossed("mood", level = 7.0))
        val all = listOf(any, level)
        // a person's entry: both may start
        assertEquals(listOf("any", "level"), Routines.startedByRecordIn(all, "mood", emptyList()) { true }.map { it.uid })
        // the row "any" itself wrote never starts "any" again
        assertEquals(listOf("level"), Routines.startedByRecordIn(all, "mood", listOf("any")) { true }.map { it.uid })
        // round a ring, both are already running in this firing
        assertTrue(Routines.startedByRecordIn(all, "mood", listOf("any", "level")) { true }.isEmpty())
        // and never deeper than "run another routine" goes
        val deep = (1..Routines.MAX_RUN_DEPTH + 1).map { "r$it" }
        assertTrue(Routines.startedByRecordIn(all, "mood", deep) { true }.isEmpty())
        assertEquals(2, Routines.startedByRecordIn(all, "mood", deep.dropLast(1)) { true }.size)
    }

    @Test fun `started only because anything is recorded, every Ask is skipped`() {
        val any = routine("any", RoutineTrigger.AnyRecorded())
        val both = routine("both", RoutineTrigger.AnyRecorded(), RoutineTrigger.Recorded("mood"))
        val lvl = routine("lvl", RoutineTrigger.AnyRecorded(), RoutineTrigger.Crossed("mood"))
        assertTrue(Routines.startedOnlyByAny(any, "mood"))
        assertFalse(Routines.startedOnlyByAny(both, "mood"))    // its own trigger names the metric
        assertTrue(Routines.startedOnlyByAny(both, "water"))
        assertFalse(Routines.startedOnlyByAny(lvl, "mood"))
        assertFalse(Routines.startedOnlyByAny(routine("one", RoutineTrigger.Recorded("mood")), "mood"))
        // by any: an Ask for another metric, and a survey, are skipped too
        assertTrue(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "sleep"), "mood", byAny = true))
        assertTrue(Routines.askSkipped(RoutineStep.Ask("s", surveyUid = "sv"), "mood", byAny = true))
        // not started by an entry at all (by hand, a time): asked as ever
        assertFalse(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "sleep"), null, byAny = true))
        // and the rule from before stands
        assertFalse(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "sleep"), "mood"))
        assertTrue(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "mood"), "mood"))
    }

    // ── rooms ─────────────────────────────────────────────────────────────

    @Test fun `a walk starts the routines that name the room or any room, for that direction`() {
        val inLab = routine("in", RoutineTrigger.Room("lab", enter = true))
        val outAny = routine("out", RoutineTrigger.Room(null, enter = false))
        assertTrue(Routines.startedByRoom(inLab, "lab", true))
        assertFalse(Routines.startedByRoom(inLab, "lab", false))
        assertFalse(Routines.startedByRoom(inLab, "den", true))
        assertTrue(Routines.startedByRoom(outAny, "den", false))
        assertFalse(Routines.startedByRoom(outAny, "den", true))
        assertFalse(Routines.startedByRoom(routine("off", RoutineTrigger.Room(null), enabled = false), "lab", true))
        assertFalse(Routines.startedByRoom(routine("room", RoutineTrigger.Room(null), scope = "room-1"), "lab", true))
        assertTrue(Routines.asksRooms(listOf(inLab)))
        assertFalse(Routines.asksRooms(listOf(routine("t", RoutineTrigger.Time(7, 0)))))
    }

    @Test fun `a change of room is the old one left, then the new one entered`() {
        assertTrue(Routines.roomWalks(null, null).isEmpty())
        assertTrue(Routines.roomWalks("lab", "lab").isEmpty())
        assertEquals(listOf(Routines.RoomWalk("lab", true)), Routines.roomWalks(null, "lab"))
        assertEquals(listOf(Routines.RoomWalk("lab", false)), Routines.roomWalks("lab", null))
        assertEquals(listOf(Routines.RoomWalk("lab", false), Routines.RoomWalk("den", true)), Routines.roomWalks("lab", "den"))
        // each walk is its own slot
        assertEquals("rw@lab@1000@enter", Routines.roomWalkSlotLabel("lab", 1000L, true))
        assertEquals("rw@lab@2000@leave", Routines.roomWalkSlotLabel("lab", 2000L, false))
    }

    // ── words ─────────────────────────────────────────────────────────────

    @Test fun `each reads as a sentence`() {
        val names = mapOf("mood" to "Mood", "water" to "Water")
        val rooms = mapOf("lab" to "Lab")
        fun line(t: RoutineTrigger) = Routines.describe(t, { rooms[it] }) { names[it] }
        assertEquals("When anything is recorded", line(RoutineTrigger.AnyRecorded()))
        assertEquals("When Mood goes above 7", line(RoutineTrigger.Crossed("mood", above = true, level = 7.0)))
        assertEquals("When Mood goes below 2.5", line(RoutineTrigger.Crossed("mood", above = false, level = 2.5)))
        assertEquals("When today's total of Water goes above 2000", line(RoutineTrigger.Crossed("water", level = 2000.0, today = true)))
        assertEquals("When something no longer here goes above 1", line(RoutineTrigger.Crossed("gone", level = 1.0)))
        assertEquals("When Lab is entered", line(RoutineTrigger.Room("lab", enter = true)))
        assertEquals("When Lab is left", line(RoutineTrigger.Room("lab", enter = false)))
        assertEquals("When any room is entered", line(RoutineTrigger.Room(null)))
        // a room the caller cannot name (it has no rooms to hand, or the room is gone): the line still reads
        assertEquals("When a room is left", line(RoutineTrigger.Room("gone", enter = false)))
        assertEquals("When a room is entered", Routines.describe(RoutineTrigger.Room("lab")) { null })
        assertEquals("-3", Routines.levelText(-3.0))
    }
}
