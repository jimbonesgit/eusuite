package com.eumeter.ui.routine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RoutineTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = berlin): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private fun evening(created: Long = at(2026, 11, 2, 9, 0)) = Routine(
        uid = "r1", name = "Evening",
        trigger = RoutineTrigger.Time(17, 0),
        steps = listOf(
            RoutineStep.Record("s1", "m-period", RecordMode.TEXT, textMode = TextMode.CYCLE, list = listOf("morning", "afternoon", "evening")),
            RoutineStep.Ask("s2", surveyUid = "survey-1"),
        ),
        createdAt = created,
    )

    // ── JSON ──────────────────────────────────────────────────────────────

    @Test
    fun `json round trip keeps every field`() {
        val r = evening().copy(trigger = RoutineTrigger.Time(7, 30, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)))
        val back = Routines.fromJson(Routines.toJson(r))!!
        assertEquals(r.copy(raw = null), back.copy(raw = null, trigger = (back.trigger as RoutineTrigger.Time).copy(raw = null),
            steps = back.steps.map { when (it) { is RoutineStep.Record -> it.copy(raw = null); is RoutineStep.Ask -> it.copy(raw = null); else -> it } }))
    }

    @Test
    fun `unknown fields at every level survive a read and a save`() {
        val json = JSONObject(Routines.toJson(evening()))
        json.put("guards", JSONObject().put("notYetToday", true))
        // "triggers" is the list a routine is read from since 2026-11-22; "trigger" repeats its first
        json.getJSONArray("triggers").getJSONObject(0).put("window", "17:00-19:00")
        json.getJSONArray("steps").getJSONObject(0).put("futureFlag", 3)
        json.getJSONArray("steps").put(JSONObject().put("id", "s9").put("kind", "present").put("page", "p1"))
        val read = Routines.fromJson(json.toString())!!
        assertTrue(read.steps.last() is RoutineStep.Unknown)
        val saved = JSONObject(Routines.toJson(read.copy(name = "Evening 2")))
        assertEquals("Evening 2", saved.getString("name"))
        assertTrue(saved.getJSONObject("guards").getBoolean("notYetToday"))
        assertEquals("17:00-19:00", saved.getJSONObject("trigger").getString("window"))
        assertEquals(3, saved.getJSONArray("steps").getJSONObject(0).getInt("futureFlag"))
        assertEquals("present", saved.getJSONArray("steps").getJSONObject(2).getString("kind"))
        assertEquals("p1", saved.getJSONArray("steps").getJSONObject(2).getString("page"))
    }

    @Test
    fun `an unknown trigger kind is kept, not turned into a time`() {
        val json = JSONObject(Routines.toJson(evening())).put("triggers", org.json.JSONArray().put(JSONObject().put("kind", "unlock").put("first", true)))
        val read = Routines.fromJson(json.toString())!!
        assertTrue(read.trigger is RoutineTrigger.Unknown)
        assertEquals("unlock", JSONObject(Routines.toJson(read)).getJSONObject("trigger").getString("kind"))
    }

    @Test
    fun `alarm trigger any and specific`() {
        val any = Routines.fromJson(Routines.toJson(evening().copy(trigger = RoutineTrigger.Alarm(null))))!!
        assertNull((any.trigger as RoutineTrigger.Alarm).alarmUid)
        val one = Routines.fromJson(Routines.toJson(evening().copy(trigger = RoutineTrigger.Alarm("a1"))))!!
        assertEquals("a1", (one.trigger as RoutineTrigger.Alarm).alarmUid)
    }

    @Test
    fun `settings row carries the routine and a tombstone carries none`() {
        val row = Routines.rowOf(evening(), 100L, "w")
        assertEquals("routine:r1", row.getString("uid"))
        assertEquals("routine:r1", row.getString("key"))
        assertEquals("Evening", Routines.routineOfRow(row)!!.name)
        val dead = Routines.tombstoneOf(row, 5L, 200L, "w2")
        assertNull(Routines.routineOfRow(dead))
        assertTrue(Routines.isDeletedRow(dead))
        assertEquals(200L, dead.getLong("updatedAt"))
        // Another setting is never a routine.
        assertNull(Routines.routineOfRow(JSONObject().put("uid", "weekStartDay").put("key", "weekStartDay").put("value", "MON")))
    }

    // ── Next fire ─────────────────────────────────────────────────────────

    @Test
    fun `next fire today or tomorrow`() {
        val t = RoutineTrigger.Time(17, 0)
        assertEquals(at(2026, 11, 18, 17, 0), Routines.nextFireAt(t, at(2026, 11, 18, 9, 0), berlin))
        assertEquals(at(2026, 11, 19, 17, 0), Routines.nextFireAt(t, at(2026, 11, 18, 17, 0), berlin))
    }

    @Test
    fun `next fire skips days not chosen`() {
        // 2026-11-20 is a Friday.
        val weekdays = RoutineTrigger.Time(7, 30, setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY))
        assertEquals(at(2026, 11, 23, 7, 30), Routines.nextFireAt(weekdays, at(2026, 11, 20, 8, 0), berlin))
        assertNull(Routines.nextFireAt(RoutineTrigger.Time(7, 30, emptySet()), at(2026, 11, 20, 8, 0), berlin))
    }

    @Test
    fun `next fire across daylight saving keeps the wall clock`() {
        val t = RoutineTrigger.Time(17, 0)
        // Berlin leaves summer time on 2026-10-25: 17:00 is UTC+1 after, UTC+2 before.
        val before = Routines.nextFireAt(t, at(2026, 10, 24, 18, 0), berlin)!!
        assertEquals(at(2026, 10, 25, 17, 0), before)
        assertEquals(25L * 3_600_000L, before - at(2026, 10, 24, 17, 0))
        // A time inside the spring gap (02:30 on 2026-03-29) moves forward, never vanishes.
        val gap = Routines.nextFireAt(RoutineTrigger.Time(2, 30), at(2026, 3, 29, 0, 0), berlin)!!
        assertEquals(at(2026, 3, 29, 3, 30), gap)
    }

    @Test
    fun `slots between two looks`() {
        val t = RoutineTrigger.Time(17, 0)
        val slots = Routines.slotsBetween(t, at(2026, 11, 16, 18, 0), at(2026, 11, 18, 17, 0), berlin)
        assertEquals(listOf(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 18)), slots.map { it.date })
        assertEquals("t@2026-11-18@17:00", slots.last().label)
        assertTrue(Routines.slotsBetween(t, at(2026, 11, 18, 17, 0), at(2026, 11, 18, 18, 0), berlin).isEmpty())
    }

    // ── Cycle ─────────────────────────────────────────────────────────────

    @Test
    fun `cycle index counts firing days from creation, the same on every device`() {
        val r = evening()  // created Mon 2026-11-02
        val step = r.steps[0] as RoutineStep.Record
        fun textOn(d: LocalDate) = Routines.recordText(step, r, at(d.year, d.monthValue, d.dayOfMonth, 17, 0), d, berlin)
        assertEquals("morning", textOn(LocalDate.of(2026, 11, 2)))
        assertEquals("afternoon", textOn(LocalDate.of(2026, 11, 3)))
        assertEquals("evening", textOn(LocalDate.of(2026, 11, 4)))
        assertEquals("morning", textOn(LocalDate.of(2026, 11, 5)))
        // A second "device" computing the same day lands on the same value.
        assertEquals(textOn(LocalDate.of(2026, 11, 17)), Routines.recordText(step, r.copy(), at(2026, 11, 17, 17, 0), LocalDate.of(2026, 11, 17), berlin))
    }

    @Test
    fun `cycle index of a weekday trigger counts only its days`() {
        val weekdays = RoutineTrigger.Time(17, 0, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))
        val created = at(2026, 11, 2, 9, 0) // Monday
        assertEquals(0L, Routines.cycleIndex(weekdays, created, LocalDate.of(2026, 11, 2), berlin))
        assertEquals(1L, Routines.cycleIndex(weekdays, created, LocalDate.of(2026, 11, 4), berlin))
        assertEquals(2L, Routines.cycleIndex(weekdays, created, LocalDate.of(2026, 11, 6), berlin))
        assertEquals(3L, Routines.cycleIndex(weekdays, created, LocalDate.of(2026, 11, 9), berlin))
        // Three weeks on: 9 firing days.
        assertEquals(9L, Routines.cycleIndex(weekdays, created, LocalDate.of(2026, 11, 23), berlin))
    }

    // ── Text ──────────────────────────────────────────────────────────────

    @Test
    fun `tokens expand to the firing's time, date and routine`() {
        val text = Routines.expandTokens("{routine} at {time} on {date}", at(2026, 11, 18, 17, 5), berlin, "Evening")
        assertEquals("Evening at 17:05 on 2026-11-18", text)
        assertEquals("plain", Routines.expandTokens("plain", 0L, berlin, "x"))
    }

    @Test
    fun `by time of day picks the latest passed value, wrapping before the first`() {
        val r = evening()
        val step = RoutineStep.Record("s1", "m", RecordMode.TEXT, textMode = TextMode.BY_TIME,
            list = listOf("12:00=afternoon", "06:00=morning", "17:00=evening", "junk"))
        val d = LocalDate.of(2026, 11, 18)
        assertEquals("morning", Routines.recordText(step, r, at(2026, 11, 18, 6, 0), d, berlin))
        assertEquals("afternoon", Routines.recordText(step, r, at(2026, 11, 18, 16, 59), d, berlin))
        assertEquals("evening", Routines.recordText(step, r, at(2026, 11, 18, 23, 0), d, berlin))
        assertEquals("evening", Routines.recordText(step, r, at(2026, 11, 18, 3, 0), d, berlin))
    }

    @Test
    fun `empty texts write nothing`() {
        val r = evening()
        val d = LocalDate.of(2026, 11, 18)
        assertNull(Routines.recordText(RoutineStep.Record("s", "m", RecordMode.TEXT, text = "  "), r, 0L, d, berlin))
        assertNull(Routines.recordText(RoutineStep.Record("s", "m", RecordMode.TEXT, textMode = TextMode.CYCLE, list = listOf("", " ")), r, 0L, d, berlin))
        assertNotNull(Routines.recordText(RoutineStep.Record("s", "m", RecordMode.TEXT, text = "{routine}"), r, 0L, d, berlin))
    }

    @Test
    fun `alarm slot label is the alarm, the local date and the ring time`() {
        assertEquals("a@al1@2026-11-18@07:00", Routines.alarmSlotLabel("al1", at(2026, 11, 18, 7, 0, berlin) + 20_000L, berlin))
        assertFalse(Routines.isRoutineKey("routine:"))
        assertTrue(Routines.isRoutineKey("routine:abc"))
    }

    @Test
    fun `a run by hand is its own slot, never a scheduled one`() {
        val t = 1_800_000_000_000L
        assertEquals("h@$t", Routines.handSlotLabel(t))
        assertTrue(Routines.handSlotLabel(t) != Routines.handSlotLabel(t + 1))
        val day = LocalDate.of(2027, 1, 15)
        assertFalse(Routines.handSlotLabel(t) == Routines.timeSlotLabel(day, RoutineTrigger.Time(17, 0)))
    }

    // ── Hide the clock, and a room calling a routine (docs/ROUTINES.md §11) ──

    @Test fun hideClockStepRoundTripsAndKeepsWhatItDoesNotKnow() {
        val raw = """{"uid":"r1","name":"Deep work","createdAt":5,"trigger":{"kind":"time","at":"09:00"},
            "steps":[{"id":"s1","kind":"hideClock","length":"for","minutes":90,"later":"kept"}]}"""
        val r = Routines.fromJson(raw)!!
        val step = r.steps.single() as RoutineStep.HideClock
        assertEquals(90, step.minutes)
        assertEquals("hide the clock for 1 h 30 min", Routines.hideClockLine(step))
        val back = org.json.JSONObject(Routines.toJson(r.copy(steps = listOf(step.copy(minutes = 30))))).getJSONArray("steps").getJSONObject(0)
        assertEquals("hideClock", back.getString("kind"))
        assertEquals(30, back.getInt("minutes"))
        assertEquals("kept", back.getString("later"))
    }

    @Test fun hideClockInOtherAppsIsKeptWithTheStepAndSaid() {
        val raw = """{"uid":"r1","name":"Deep work","createdAt":5,"trigger":{"kind":"time","at":"09:00"},
            "steps":[{"id":"s1","kind":"hideClock","length":"for","minutes":60,"outside":true}]}"""
        val r = Routines.fromJson(raw)!!
        val step = r.steps.single() as RoutineStep.HideClock
        assertTrue(step.outside)
        assertEquals("hide the clock for 1 h, in other apps too", Routines.hideClockLine(step))
        // switched off again: the word goes from the row
        val off = org.json.JSONObject(Routines.toJson(r.copy(steps = listOf(step.copy(outside = false))))).getJSONArray("steps").getJSONObject(0)
        assertFalse(off.has("outside"))
    }

    @Test fun hideClockEndsAfterItsMinutesOrAtTheNextTime() {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val at = java.time.LocalDateTime.parse("2026-11-22T17:00:00").atZone(zone).toInstant().toEpochMilli()
        assertEquals(at + 90 * 60_000L, Routines.hideClockEnd(RoutineStep.HideClock("s", minutes = 90), at, zone))
        val until = RoutineStep.HideClock("s", length = com.eumeter.common.AppBlocks.Length.UNTIL, until = "18:30")
        assertEquals(at + 90 * 60_000L, Routines.hideClockEnd(until, at, zone))
        assertEquals("hide the clock until 18:30", Routines.hideClockLine(until))
        assertEquals(null, Routines.hideClockEnd(RoutineStep.HideClock("s", minutes = 0), at, zone))
    }

    @Test fun aRoomCallsItsStartRoutineOnceAndItsEndRoutineWhenTheSessionGoes() {
        val rules = mapOf(
            "roomA" to com.eumeter.common.HouseRules(startRoutine = "rStart", endRoutine = "rEnd"),
            "roomB" to com.eumeter.common.HouseRules.NONE,
        )
        val rulesOf = { uid: String -> rules[uid] ?: com.eumeter.common.HouseRules.NONE }
        val late = 30 * 60_000L
        val t0 = 10_000_000L
        val a = RoomCalls.Live("sess1", "roomA", t0)
        val b = RoomCalls.Live("sess2", "roomB", t0)

        // it starts: one call, under the session's own slot
        val started = RoomCalls.calls(emptyMap(), firstLook = false, now = listOf(a, b), rulesOf = rulesOf, at = t0 + 1_000, lateMs = late)
        assertEquals(1, started.size)
        assertEquals("rStart", started[0].routineUid)
        assertTrue(started[0].start)
        assertEquals("r@roomA@sess1@start", started[0].slot)

        // looked at again (a pause, another row changing): nothing more
        val look = RoomCalls.remember(listOf(a, b))
        assertTrue(RoomCalls.calls(look, false, listOf(a, b), rulesOf, t0 + 60_000, late).isEmpty())

        // the app restarted within the half hour: the start is not called twice
        assertTrue(RoomCalls.calls(RoomCalls.decode(RoomCalls.encode(look)), true, listOf(a, b), rulesOf, t0 + 120_000, late).isEmpty())

        // it ends: the end routine, at the moment it was noticed
        val ended = RoomCalls.calls(look, false, listOf(b), rulesOf, t0 + 3_600_000, late)
        assertEquals(1, ended.size)
        assertEquals("rEnd", ended[0].routineUid)
        assertFalse(ended[0].start)
        assertEquals("r@roomA@sess1@end", ended[0].slot)
        assertEquals(t0 + 3_600_000, ended[0].at)
    }

    @Test fun aSessionJoinedLongAfterItsStartOrEndedUnseenCallsNothing() {
        val rulesOf = { _: String -> com.eumeter.common.HouseRules(startRoutine = "rStart", endRoutine = "rEnd") }
        val late = 30 * 60_000L
        val old = RoomCalls.Live("sess1", "roomA", 1_000L)
        // joined two hours in
        assertTrue(RoomCalls.calls(emptyMap(), false, listOf(old), rulesOf, 1_000L + 2 * 3_600_000L, late).isEmpty())
        // ended while the app was not looking: nobody knows when, so nothing is run after the fact
        assertTrue(RoomCalls.calls(RoomCalls.remember(listOf(old)), true, emptyList(), rulesOf, 9_000_000L, late).isEmpty())
    }

    // ── the one signal: a slot due and not yet fired keeps it (2026-12-13) ──

    @Test fun `a look between a slot's time and its late signal keeps that slot owed`() {
        val r = evening()                                           // 17:00 every day
        val limit = 30 * 60_000L
        val handled = at(2026, 11, 20, 9, 0)                        // everything up to the morning has fired
        // before the slot: the signal is for 17:00
        assertEquals(at(2026, 11, 20, 17, 0), Routines.signalAt(listOf(r), handled, at(2026, 11, 20, 16, 0), limit, berlin))
        // 17:02, its signal not here yet, and something re-arms: it was set for TOMORROW 17:00 and today's slot never fired
        assertEquals(at(2026, 11, 21, 17, 0), Routines.nextFireAt(r, at(2026, 11, 20, 17, 2), berlin))
        assertEquals(at(2026, 11, 20, 17, 2), Routines.signalAt(listOf(r), handled, at(2026, 11, 20, 17, 2), limit, berlin))
        // once it has fired (handled moves on), the next one
        assertEquals(at(2026, 11, 21, 17, 0), Routines.signalAt(listOf(r), at(2026, 11, 20, 17, 2), at(2026, 11, 20, 17, 3), limit, berlin))
        // long past (the phone was off): not owed, as the engine never fires it late
        assertEquals(at(2026, 11, 21, 17, 0), Routines.signalAt(listOf(r), handled, at(2026, 11, 20, 18, 0), limit, berlin))
        // edited after the slot: "from now on"
        val edited = r.copy(updatedAt = at(2026, 11, 20, 17, 1))
        assertEquals(at(2026, 11, 21, 17, 0), Routines.signalAt(listOf(edited), handled, at(2026, 11, 20, 17, 2), limit, berlin))
        assertNull(Routines.signalAt(emptyList(), handled, at(2026, 11, 20, 17, 2), limit, berlin))
    }
}
