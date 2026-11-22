package com.eumeter.common

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * THE FAMILY'S DAY (eu-common FamilyDay): it turns at eumeter's day change
 * (04:00 unless set), in the zone asked about, on short and long days too.
 * And a room's house rules calling several routines (HouseRules).
 */
class FamilyDayTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val newYork = ZoneId.of("America/New_York")
    private fun at(text: String, zone: ZoneId = berlin): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L

    @Test fun theDayTurnsAtFourByDefault() {
        assertEquals(240, FamilyDay.DEFAULT_MINUTE)
        assertEquals(LocalDate.of(2026, 11, 20), FamilyDay.dateOf(at("2026-11-21T03:59:59"), berlin))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(at("2026-11-21T04:00:00"), berlin))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(at("2026-11-21T23:59:00"), berlin))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(at("2026-11-22T00:30:00"), berlin))
        val (start, end) = FamilyDay.boundsAt(at("2026-11-22T00:30:00"), berlin)
        assertEquals(at("2026-11-21T04:00:00"), start)
        assertEquals(at("2026-11-22T04:00:00"), end)
        assertEquals(24 * hour, end - start)
        // the end is the next day's first moment, not this day's last
        assertEquals(LocalDate.of(2026, 11, 22), FamilyDay.dateOf(end, berlin))
        assertTrue(FamilyDay.sameDay(at("2026-11-21T23:00:00"), at("2026-11-22T03:00:00"), berlin))
        assertFalse(FamilyDay.sameDay(at("2026-11-22T03:00:00"), at("2026-11-22T05:00:00"), berlin))
    }

    @Test fun theDayChangeIsThePersonsOwn() {
        val t = at("2026-11-21T02:00:00")
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(t, berlin, 0))             // midnight: the calendar day
        assertEquals(LocalDate.of(2026, 11, 20), FamilyDay.dateOf(t, berlin, 6 * 60 + 30))
        assertEquals(at("2026-11-20T06:30:00") to at("2026-11-21T06:30:00"), FamilyDay.boundsAt(t, berlin, 6 * 60 + 30))
        assertEquals(at("2026-11-21T00:00:00") to at("2026-11-22T00:00:00"), FamilyDay.boundsAt(t, berlin, 0))
        assertEquals(4 * 60, FamilyDay.minuteOf("04:00"))
        assertEquals(6 * 60 + 30, FamilyDay.minuteOf(" 6:30 "))
        assertNull(FamilyDay.minuteOf("24:00"))
        assertNull(FamilyDay.minuteOf("four"))
        assertNull(FamilyDay.minuteOf(null))
    }

    @Test fun oneInstantIsADifferentDayInAnotherZone() {
        // 20:00 in Berlin on the 21st is 04:00 on the 22nd in Tokyo (its day has just turned) and 14:00 on the 21st in New York
        val t = at("2026-11-21T20:00:00")
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(t, berlin))
        assertEquals(LocalDate.of(2026, 11, 22), FamilyDay.dateOf(t, tokyo))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(t, newYork))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(t - 1, tokyo))
        assertEquals(at("2026-11-22T04:00:00", tokyo), FamilyDay.startOf(LocalDate.of(2026, 11, 22), tokyo))
    }

    @Test fun theDaysTheClocksMoveAreShorterAndLonger() {
        // Berlin, 29 March 2026: 02:00 becomes 03:00. The day named the 28th runs 04:00 to 04:00 across it: 23 hours.
        val spring = FamilyDay.boundsAt(at("2026-03-28T12:00:00"), berlin)
        assertEquals(23 * hour, spring.second - spring.first)
        assertEquals(LocalDate.of(2026, 3, 28), FamilyDay.dateOf(at("2026-03-29T03:30:00"), berlin))
        assertEquals(LocalDate.of(2026, 3, 29), FamilyDay.dateOf(at("2026-03-29T04:00:00"), berlin))
        // 25 October 2026: 03:00 becomes 02:00. The day named the 24th is 25 hours.
        val autumn = FamilyDay.boundsAt(at("2026-10-24T12:00:00"), berlin)
        assertEquals(25 * hour, autumn.second - autumn.first)
        // every instant of both hours called 02:xx that night is still the 24th's day
        val first0230 = at("2026-10-25T00:30:00") + 2 * hour
        assertEquals(LocalDate.of(2026, 10, 24), FamilyDay.dateOf(first0230, berlin))
        assertEquals(LocalDate.of(2026, 10, 24), FamilyDay.dateOf(first0230 + hour, berlin))
        // a day change set inside the hour that is skipped starts at the first moment after it
        assertEquals(at("2026-03-29T03:30:00"), FamilyDay.startOf(LocalDate.of(2026, 3, 29), berlin, 2 * 60 + 30))
        // days in a row meet: each ends where the next starts
        var d = LocalDate.of(2026, 3, 27)
        repeat(5) {
            assertEquals(FamilyDay.endOf(d, berlin), FamilyDay.startOf(d.plusDays(1), berlin))
            d = d.plusDays(1)
        }
    }

    @Test fun aClockMomentWithoutAZone() {
        assertEquals(LocalDate.of(2026, 11, 20), FamilyDay.dateOf(LocalDateTime.parse("2026-11-21T03:00:00"), 240))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(LocalDateTime.parse("2026-11-21T03:00:00"), 0))
        assertEquals(LocalDate.of(2026, 11, 21), FamilyDay.dateOf(LocalDateTime.parse("2026-11-21T04:00:00"), 240))
    }

    @Test fun eumeterTellsTheFamilyItsDayChange() {
        // the default is not said (a follower that hears nothing uses it anyway)
        assertFalse(FamilyContext().toJson().has("dayChangeMinute"))
        val told = FamilyContext(dayChangeMinute = 6 * 60).toJson().toString()
        try {
            assertEquals(6 * 60, FamilyContext.parse(told).dayChangeMinute)
            assertEquals(6 * 60, FamilyDay.minute)                      // the app that heard it follows from now on
            assertEquals(FamilyDay.DEFAULT_MINUTE, FamilyContext.parse(FamilyContext().toJson().toString()).dayChangeMinute)
            assertEquals(FamilyDay.DEFAULT_MINUTE, FamilyDay.minute)
            // nonsense is not followed
            assertEquals(FamilyDay.DEFAULT_MINUTE, FamilyContext.parse(JSONObject(told).put("dayChangeMinute", 5000).toString()).dayChangeMinute)
        } finally { FamilyDay.follow(FamilyDay.DEFAULT_MINUTE) }
    }

    // ── A room's session calls several routines (docs/ROUTINES.md §11.3) ──

    @Test fun aSessionsStartAndEndMayEachCallSeveralRoutines() {
        val rules = HouseRules().withStart(listOf("r1", "r2", "r1", "")).withEnd(listOf("r3"))
        assertEquals(listOf("r1", "r2"), rules.startRoutines)
        assertEquals(listOf("r3"), rules.endRoutines)
        assertFalse(rules.none)
        val cfg = HouseRules.into("""{"tags":"x","houseRules":{"onlyInBell":true,"someLaterRule":7}}""", rules.copy(onlyInBell = true))
        val o = JSONObject(cfg).getJSONObject(FamilyContext.RULES_KEY)
        // the list, and the first repeated in the field a build before the list reads
        assertEquals("[\"r1\",\"r2\"]", o.getJSONArray("startRoutines").toString())
        assertEquals("r1", o.getString("startRoutine"))
        assertEquals("r3", o.getString("endRoutine"))
        assertEquals(7, o.getInt("someLaterRule"))
        assertEquals("x", JSONObject(cfg).getString("tags"))
        val back = HouseRules.of(cfg)
        assertEquals(listOf("r1", "r2"), back.startRoutines)
        assertEquals(listOf("r3"), back.endRoutines)
        assertEquals(rules.copy(onlyInBell = true), back)
        // one taken off; then all: the keys go, the rest stands
        val one = HouseRules.of(HouseRules.into(cfg, back.withStart(back.startRoutines - "r1")))
        assertEquals(listOf("r2"), one.startRoutines)
        assertEquals("r2", one.startRoutine)
        val none = JSONObject(HouseRules.into(cfg, back.withStart(emptyList()).withEnd(emptyList()))).getJSONObject(FamilyContext.RULES_KEY)
        assertFalse(none.has("startRoutine")); assertFalse(none.has("startRoutines")); assertFalse(none.has("endRoutines"))
        assertTrue(none.getBoolean("onlyInBell"))
        assertEquals(7, none.getInt("someLaterRule"))
    }

    @Test fun aRoomSetBeforeTheListReadsAsAOneItemList() {
        val old = HouseRules.of("""{"houseRules":{"startRoutine":"r1"}}""")
        assertEquals(listOf("r1"), old.startRoutines)
        assertTrue(old.endRoutines.isEmpty())
        // a build before the list changed the single field and left the list behind: the list is what is read,
        // so the routines it did not know are still called (it could not have removed what it never showed)
        val mixed = HouseRules.of("""{"houseRules":{"startRoutine":"r9","startRoutines":["r1","r2"]}}""")
        assertEquals(listOf("r1", "r2"), mixed.startRoutines)
        // never told to the family
        val told = FamilyContext("u", "Work", true, rulesOn = true, since = 1, rules = HouseRules().withStart(listOf("r1", "r2"))).toJson().toString()
        assertFalse(told.contains("r1")); assertFalse(told.contains("r2"))
    }
}
