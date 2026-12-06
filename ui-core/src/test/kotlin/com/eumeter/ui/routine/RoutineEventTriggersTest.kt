package com.eumeter.ui.routine

import com.eumeter.ui.model.PanelInputType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * EUMETER'S OWN EVENTS AS TRIGGERS (docs/ROUTINES.md §11.1, R3): a timer
 * ends, a reminder is marked done, something is recorded. How they are
 * stored, what a build that does not know a kind makes of it, which routines
 * an event starts, and the guard that keeps a routine's own Record step from
 * starting it again.
 */
class RoutineEventTriggersTest {
    private fun routine(uid: String = "r", vararg triggers: RoutineTrigger, enabled: Boolean = true, scope: String = Routines.SCOPE_GENERAL, steps: List<RoutineStep> = emptyList()) =
        Routine(uid = uid, name = uid, enabled = enabled, scope = scope, trigger = RoutineTrigger.Hand(), steps = steps, createdAt = 1L)
            .withTriggers(triggers.toList())

    private fun reread(r: Routine) = Routines.fromJson(Routines.toJson(r))!!

    // ── stored ────────────────────────────────────────────────────────────

    @Test fun `the three kinds are stored as documented and read back`() {
        val r = routine("r", RoutineTrigger.Timer("tea"), RoutineTrigger.Timer(null), RoutineTrigger.Reminder("chores"), RoutineTrigger.Reminder(null), RoutineTrigger.Recorded("water"))
        val json = JSONObject(Routines.toJson(r)).getJSONArray("triggers")
        assertEquals("""{"kind":"timer","timer":"tea","on":"end"}""", sorted(json.getJSONObject(0)))
        assertEquals("*", json.getJSONObject(1).getString("timer"))
        assertEquals("""{"kind":"reminder","reminder":"chores","on":"done"}""", sorted(json.getJSONObject(2)))
        assertEquals("*", json.getJSONObject(3).getString("reminder"))
        assertEquals("""{"kind":"metric","metric":"water","on":"record"}""", sorted(json.getJSONObject(4)))
        assertEquals(
            listOf(RoutineTrigger.Timer("tea"), RoutineTrigger.Timer(null), RoutineTrigger.Reminder("chores"), RoutineTrigger.Reminder(null), RoutineTrigger.Recorded("water")),
            reread(r).triggers.map {
                when (it) {
                    is RoutineTrigger.Timer -> it.copy(raw = null)
                    is RoutineTrigger.Reminder -> it.copy(raw = null)
                    is RoutineTrigger.Recorded -> it.copy(raw = null)
                    else -> it
                }
            },
        )
    }

    /** kind first, then the id, then "on": the order the docs print. */
    private fun sorted(o: JSONObject): String {
        val keys = listOf("kind", "timer", "reminder", "metric", "on").filter { o.has(it) }
        assertEquals(keys.toSet(), o.keySet())
        return keys.joinToString(",", "{", "}") { "\"$it\":\"${o.getString(it)}\"" }
    }

    @Test fun `fields a later build adds to one of them are kept through an edit`() {
        val json = JSONObject(Routines.toJson(routine("r", RoutineTrigger.Recorded("water"))))
        json.getJSONArray("triggers").getJSONObject(0).put("atLeast", 8)
        val again = JSONObject(Routines.toJson(Routines.fromJson(json.toString())!!.copy(name = "edited")))
        assertEquals(8, again.getJSONArray("triggers").getJSONObject(0).getInt("atLeast"))
        assertEquals(8, again.getJSONObject("trigger").getInt("atLeast"))
    }

    // ── a build that does not know the kind ───────────────────────────────

    /**
     * WHAT AN OLDER BUILD DOES WITH THESE. Its reader knows "time", "alarm",
     * "hand" and "family" and sends every other kind down the branch this
     * build sends a kind IT does not know: kept as it came, never fired.
     * Proven here on that branch with kinds and moments no build knows yet.
     */
    @Test fun `a kind or a moment this build does not know is kept, starts nothing, and is written back untouched`() {
        val later = listOf(
            """{"kind":"weather","when":"rain"}""",
            """{"kind":"timer","timer":"tea","on":"start"}""",           // a later moment of a kind we know
            """{"kind":"reminder","reminder":"*","on":"due"}""",
            """{"kind":"metric","metric":"water","on":"cross","level":8}""",
            """{"kind":"metric","on":"record"}""",                        // no metric: nothing to answer to
        )
        for (t in later) {
            val text = """{"uid":"x","name":"n","enabled":true,"scope":"general","createdAt":1,"triggers":[$t],"trigger":$t,"steps":[]}"""
            val r = Routines.fromJson(text)!!
            assertTrue(t, r.trigger is RoutineTrigger.Unknown)
            assertEquals(1, r.triggers.size)
            // nothing starts it
            assertFalse(Routines.startedByTimer(r, "tea"))
            assertFalse(Routines.startedByReminder(r, "chores"))
            assertFalse(Routines.startedByRecord(r, "water"))
            assertFalse(Routines.startedByAlarm(r, "tea"))
            assertNull(Routines.nextFireAt(r, 0L, ZoneId.of("UTC")))
            assertTrue(Routines.timeSlots(r, 0L, 10L * 86_400_000L, ZoneId.of("UTC")).isEmpty())
            assertEquals("A trigger this version can't run", Routines.describe(r.trigger) { null })
            // and it goes back out as it came in, after an edit of something else
            val out = JSONObject(Routines.toJson(r.copy(name = "edited")))
            assertTrue(JSONObject(t).similar(out.getJSONArray("triggers").getJSONObject(0)))
            assertTrue(JSONObject(t).similar(out.getJSONObject("trigger")))
        }
    }

    @Test fun `an unknown trigger beside a known one leaves the known one working`() {
        val text = """{"uid":"x","createdAt":1,"triggers":[{"kind":"weather"},{"kind":"metric","metric":"water","on":"record"}]}"""
        val r = Routines.fromJson(text)!!
        assertTrue(r.triggers[0] is RoutineTrigger.Unknown)
        assertTrue(Routines.startedByRecord(r, "water"))
    }

    // ── which routines an event starts ────────────────────────────────────

    @Test fun `a timer's end starts the routines that name it or any timer`() {
        assertTrue(Routines.startedByTimer(routine("a", RoutineTrigger.Timer("tea")), "tea"))
        assertFalse(Routines.startedByTimer(routine("a", RoutineTrigger.Timer("tea")), "eggs"))
        assertTrue(Routines.startedByTimer(routine("a", RoutineTrigger.Timer(null)), "eggs"))
        assertTrue(Routines.startedByTimer(routine("a", RoutineTrigger.Time(17, 0), RoutineTrigger.Timer("tea")), "tea"))
        assertFalse(Routines.startedByTimer(routine("a", RoutineTrigger.Alarm(null), RoutineTrigger.Reminder(null), RoutineTrigger.Recorded("tea")), "tea"))
    }

    @Test fun `a reminder marked done starts the routines that name its list or any`() {
        assertTrue(Routines.startedByReminder(routine("a", RoutineTrigger.Reminder("chores")), "chores"))
        assertFalse(Routines.startedByReminder(routine("a", RoutineTrigger.Reminder("chores")), "work"))
        assertTrue(Routines.startedByReminder(routine("a", RoutineTrigger.Reminder(null)), "work"))
        assertFalse(Routines.startedByReminder(routine("a", RoutineTrigger.Timer(null), RoutineTrigger.Recorded("chores")), "chores"))
    }

    @Test fun `an entry starts only the routines that name its metric`() {
        assertTrue(Routines.startedByRecord(routine("a", RoutineTrigger.Recorded("water")), "water"))
        assertFalse(Routines.startedByRecord(routine("a", RoutineTrigger.Recorded("water")), "mood"))
        assertFalse(Routines.startedByRecord(routine("a", RoutineTrigger.Timer(null), RoutineTrigger.Reminder(null)), "water"))
    }

    @Test fun `a routine that is off, or kept in a room, is started by none of them`() {
        for (r in listOf(
            routine("a", RoutineTrigger.Timer(null), RoutineTrigger.Reminder(null), RoutineTrigger.Recorded("water"), enabled = false),
            routine("a", RoutineTrigger.Timer(null), RoutineTrigger.Reminder(null), RoutineTrigger.Recorded("water"), scope = "room-uid"),
        )) {
            assertFalse(Routines.startedByTimer(r, "tea"))
            assertFalse(Routines.startedByReminder(r, "chores"))
            assertFalse(Routines.startedByRecord(r, "water"))
        }
    }

    @Test fun `recorded means a value put down, not a ring, a run or a save of a text`() {
        val yes = setOf(PanelInputType.BOOLEAN, PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.STRING,
            PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY, PanelInputType.DURATION)
        for (t in PanelInputType.values()) assertEquals(t.name, t in yes, Routines.recordable(t))
    }

    @Test fun `an entry for the past, or dated long ago or ahead, starts nothing`() {
        val now = 10L * 3_600_000L
        assertTrue(Routines.recordFires(isBackfill = false, entryAt = now, now = now))
        assertTrue(Routines.recordFires(false, now - 29 * 60_000L, now))
        assertFalse(Routines.recordFires(false, now - 31 * 60_000L, now))
        assertFalse(Routines.recordFires(true, now, now))
        assertFalse(Routines.recordFires(false, now + 5 * 60_000L, now))
    }

    // ── the loop guard ────────────────────────────────────────────────────

    @Test fun `what a routine records never starts that routine again`() {
        val self = routine("a", RoutineTrigger.Recorded("water"), steps = listOf(RoutineStep.Record("s", "water")))
        // by hand (no callers): it starts
        assertEquals(listOf("a"), Routines.startedByRecordIn(listOf(self), "water", emptyList()).map { it.uid })
        // its own Record step's entry (callers: itself): it does not
        assertTrue(Routines.startedByRecordIn(listOf(self), "water", listOf("a")).isEmpty())
    }

    @Test fun `a ring of routines recording into each other stops where it would close`() {
        val a = routine("a", RoutineTrigger.Recorded("x"), steps = listOf(RoutineStep.Record("s", "y")))
        val b = routine("b", RoutineTrigger.Recorded("y"), steps = listOf(RoutineStep.Record("s", "z")))
        val c = routine("c", RoutineTrigger.Recorded("z"), steps = listOf(RoutineStep.Record("s", "x")))
        val all = listOf(a, b, c)
        assertEquals(listOf("b"), Routines.startedByRecordIn(all, "y", listOf("a")).map { it.uid })
        assertEquals(listOf("c"), Routines.startedByRecordIn(all, "z", listOf("a", "b")).map { it.uid })
        // c's entry of x would start a: already running in this firing
        assertTrue(Routines.startedByRecordIn(all, "x", listOf("a", "b", "c")).isEmpty())
    }

    @Test fun `a long line of routines goes no deeper than run another routine does`() {
        // r0 records m1, r1 (started by m1) records m2, …: each started by the one before
        val all = (0..9).map { i -> routine("r$i", RoutineTrigger.Recorded("m$i"), steps = listOf(RoutineStep.Record("s", "m${i + 1}"))) }
        var chain = listOf<String>()
        var metric = "m0"
        var depth = 0
        while (true) {
            val next = Routines.startedByRecordIn(all, metric, chain).firstOrNull() ?: break
            chain = chain + next.uid
            metric = "m" + (next.uid.removePrefix("r").toInt() + 1)
            depth++
        }
        assertEquals(Routines.MAX_RUN_DEPTH + 1, depth)
    }

    @Test fun `started by a metric, the routine does not ask for that metric again`() {
        assertTrue(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "mood"), startedByMetric = "mood"))
        assertFalse(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "sleep"), "mood"))
        assertFalse(Routines.askSkipped(RoutineStep.Ask("s", metricUid = "mood"), null))
        assertFalse(Routines.askSkipped(RoutineStep.Ask("s", surveyUid = "sv"), "mood"))
    }

    // ── a block that was not kept: what is true, and what to do ───────────

    @Test fun `a block not kept says which of three things it was`() {
        assertNull(Routines.blockNotKeptNote(reached = true, ready = true, switchedOn = true))
        assertTrue(Routines.blockNotKeptNote(reached = false, ready = false, switchedOn = false)!!.contains("isn't on this phone"))
        val off = Routines.blockNotKeptNote(reached = true, ready = false, switchedOn = false)!!
        assertTrue(off.contains("switched off") && off.contains("Turn it on in euhome"))
        // on, but its service has stalled: never called "switched off", and the remedy is Android's switch, off and on
        val stalled = Routines.blockNotKeptNote(reached = true, ready = false, switchedOn = true)!!
        assertFalse(stalled.contains("switched off"))
        assertTrue(stalled.contains("switched on, but its service isn't answering"))
        assertTrue(stalled.contains("off and on again"))
    }

    // ── slots and words ───────────────────────────────────────────────────

    @Test fun `each event is its own slot`() {
        assertEquals("tm@tea@1000", Routines.timerSlotLabel("tea", 1000L))
        assertEquals("rd@e1", Routines.reminderSlotLabel("e1"))
        assertEquals("m@e2", Routines.recordSlotLabel("e2"))
    }

    @Test fun `the words of each trigger`() {
        val names = mapOf("tea" to "Tea", "chores" to "Chores", "water" to "Water")
        fun line(t: RoutineTrigger) = Routines.describe(t) { names[it] }
        assertEquals("When any timer ends", line(RoutineTrigger.Timer(null)))
        assertEquals("When Tea ends", line(RoutineTrigger.Timer("tea")))
        assertEquals("When a timer ends", line(RoutineTrigger.Timer("gone")))
        assertEquals("When a reminder is marked done", line(RoutineTrigger.Reminder(null)))
        assertEquals("When a reminder in Chores is marked done", line(RoutineTrigger.Reminder("chores")))
        assertEquals("When Water is recorded", line(RoutineTrigger.Recorded("water")))
        assertEquals("When something no longer here is recorded", line(RoutineTrigger.Recorded("gone")))
    }
}
