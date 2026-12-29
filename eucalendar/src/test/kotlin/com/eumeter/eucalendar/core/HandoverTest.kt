package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCapture
import com.eumeter.ui.time.parseReminders
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * AN EVENT WITH A REMINDER REMINDS EVERY TIME IT HAPPENS: what eucalendar hands eumeter is read back by eumeter's
 * own reader ([parseReminders]) and asked for its next times, and those are the event's own times less the reminder.
 */
class HandoverTest {
    private val zone = ZoneId.of("Europe/Paris")
    private lateinit var was: TimeZone
    @Before fun paris() { was = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone(zone)) }
    @After fun back() { TimeZone.setDefault(was) }

    private fun at(day: String, time: String) = LocalDate.parse(day).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
    private val now = at("2027-01-05", "12:00")   // a Tuesday
    private fun ev(uid: String, title: String, day: String, time: String?, min: Int? = 15, rule: Rrule? = null, ex: List<EvTime> = emptyList()) =
        Event(uid, title, start = EvTime(LocalDate.parse(day), time?.let(LocalTime::parse)), rrule = rule, reminderMin = min, exdates = ex)
    private fun items(vararg e: Event) = Handover.items(listOf("own-1" to e.toList()), now, zone)

    /** The next [n] times eumeter would remind for [item], as its own reader and engine see it. */
    private fun eumeterTimes(item: JSONObject, n: Int): List<Long> {
        val r = parseReminders(JSONObject().put("reminders", JSONArray().put(item)).toString()).single()
        val out = ArrayList<Long>(); var t = now
        repeat(n) { val next = r.nextAt(t) ?: return out; out += next; t = next }
        return out
    }

    @Test fun `a single event reminds once, at its time less the reminder, and carries its link`() {
        val i = items(ev("d", "Dentist", "2027-01-15", "09:00")).single()
        assertEquals("Dentist · 09:00", i.getString("text"))
        assertEquals("eucalendar", com.eumeter.common.EuLink.parse(i.getString("link"))!!.app)
        assertEquals(listOf(at("2027-01-15", "08:45")), eumeterTimes(i, 3))
    }

    @Test fun `an event with no reminder, a cancelled one and one already past hand nothing`() {
        assertTrue(items(ev("a", "No reminder", "2027-01-15", "09:00", min = null)).isEmpty())
        assertTrue(items(ev("b", "Past", "2027-01-04", "09:00")).isEmpty())
        assertTrue(items(ev("c", "Off", "2027-01-15", "09:00").copy(status = "CANCELLED")).isEmpty())
    }

    @Test fun `a weekly event on two days is one repeating reminder that rings at every one of its times, for good`() {
        val standup = ev("s", "Standup", "2027-01-07", "09:00", rule = Rrule(Freq.WEEKLY, byDay = listOf(WeekdayNum(0, DayOfWeek.MONDAY), WeekdayNum(0, DayOfWeek.THURSDAY))))
        val i = items(standup).single()
        assertEquals("weeks", i.getString("unit")); assertEquals(1, i.getJSONArray("also").length())
        // the event's own coming times, as eucalendar works them out, across the spring clock change
        val own = Handover.coming(listOf(standup), standup, 15, now, zone)
        assertEquals(Handover.MOST, own.size)
        assertEquals(at("2027-01-07", "08:45"), own.first())
        assertEquals(own, eumeterTimes(i, Handover.MOST))
        // and it goes on after those: nothing runs out
        assertEquals(60, eumeterTimes(i, 60).size)
    }

    @Test fun `every second day, and every third week, count from the event's own first day`() {
        val pills = ev("p", "Pills", "2027-01-10", "08:00", min = 0, rule = Rrule(Freq.DAILY, interval = 2))
        assertEquals(Handover.coming(listOf(pills), pills, 0, now, zone), eumeterTimes(items(pills).single(), Handover.MOST))
        assertEquals(at("2027-01-10", "08:00"), eumeterTimes(items(pills).single(), 1).single())
        val bins = ev("b", "Bins", "2026-12-16", "07:00", min = 60, rule = Rrule(Freq.WEEKLY, interval = 3))
        val own = Handover.coming(listOf(bins), bins, 60, now, zone)   // a year of them: seventeen or so
        assertEquals(own, eumeterTimes(items(bins).single(), own.size))
    }

    @Test fun `a reminder that falls on the day before reminds on the day before`() {
        val night = ev("n", "Night bus", "2027-01-11", "00:10", min = 30, rule = Rrule(Freq.WEEKLY))
        val i = items(night).single()
        assertEquals("23:40", i.getString("time")); assertEquals("2027-01-10", i.getString("from"))
        assertEquals(Handover.coming(listOf(night), night, 30, now, zone), eumeterTimes(i, Handover.MOST))
    }

    @Test fun `a repeat with a day taken out, an end, or a changed day reminds at exactly the times that are left`() {
        val rule = Rrule(Freq.WEEKLY)
        val skipped = ev("k", "Class", "2027-01-07", "18:00", rule = rule, ex = listOf(EvTime(LocalDate.parse("2027-01-14"), LocalTime.parse("18:00"))))
        val t = eumeterTimes(items(skipped).single(), 3)
        assertEquals(listOf(at("2027-01-07", "17:45"), at("2027-01-21", "17:45"), at("2027-01-28", "17:45")), t)
        val ends = ev("e", "Course", "2027-01-07", "18:00", rule = rule.copy(count = 3))
        assertEquals(listOf(at("2027-01-07", "17:45"), at("2027-01-14", "17:45"), at("2027-01-21", "17:45")), eumeterTimes(items(ends).single(), 9))
        val master = ev("m", "Lesson", "2027-01-07", "18:00", rule = rule)
        val moved = master.copy(start = EvTime(LocalDate.parse("2027-01-15"), LocalTime.parse("10:00")), rrule = null,
            recurrenceId = EvTime(LocalDate.parse("2027-01-14"), LocalTime.parse("18:00")))
        assertEquals(listOf(at("2027-01-07", "17:45"), at("2027-01-15", "09:45"), at("2027-01-21", "17:45")), eumeterTimes(items(master, moved).single(), 3))
    }

    @Test fun `a birthday every year reminds on its next day`() {
        val b = ev("y", "Anna's birthday", "2020-03-02", null, min = 0, rule = Rrule(Freq.YEARLY))
        val i = items(b).single()
        assertEquals("Anna's birthday", i.getString("text"))
        assertEquals(listOf(at("2027-03-02", "00:00")), eumeterTimes(i, 5).filter { it < at("2028-01-01", "00:00") })
        assertTrue("a year ahead, not twenty-four", eumeterTimes(i, 5).size <= 2)
    }

    @Test fun `a meeting in another zone says this device's clock`() {
        val e = ev("z", "Call", "2027-01-15", "09:00").let { it.copy(start = it.start.copy(zone = "Asia/Tokyo")) }
        val i = items(e).single()
        assertEquals("Call · 01:00", i.getString("text"))
        assertEquals(listOf(at("2027-01-15", "00:45")), eumeterTimes(i, 3))
    }

    @Test fun `what an item is for changes with the event, not with its times moving on`() {
        val rent = ev("r", "Rent", "2027-01-10", "09:00", rule = Rrule(Freq.MONTHLY))
        fun of(e: Event, t: Long) = Handover.items(listOf("own-1" to listOf(e)), t, zone).single().getString("of")
        val later = at("2027-02-12", "12:00")
        assertNotEquals(Handover.mark(Handover.items(listOf("own-1" to listOf(rent)), now, zone)), Handover.mark(Handover.items(listOf("own-1" to listOf(rent)), later, zone)))
        assertEquals(of(rent, now), of(rent, later))
        assertEquals(of(rent, now), of(rent.copy(description = "a note"), now))
        assertNotEquals(of(rent, now), of(rent.copy(reminderMin = 60), now))
    }

    @Test fun `the set's mark changes when an event moves or goes, and not when nothing did`() {
        val a = ev("d", "Dentist", "2027-01-15", "09:00")
        val s = ev("s", "Standup", "2027-01-07", "09:00", rule = Rrule(Freq.WEEKLY))
        val mark = Handover.mark(items(a, s))
        assertEquals(mark, Handover.mark(items(s, a)))
        assertNotEquals(mark, Handover.mark(items(a.copy(start = a.start.copy(time = LocalTime.parse("10:00"))), s)))
        assertNotEquals(mark, Handover.mark(items(s)))
        assertEquals("", Handover.mark(items()))
        // what eumeter is handed is what its door takes: nothing is dropped on the way
        val handed = FamilyCapture.ReminderSet.parse("eucalendar", FamilyCapture.ReminderSet(items(a, s)).itemsText())!!
        assertEquals(mark, Handover.mark(handed.items))
        assertNull(FamilyCapture.setItem("x", "eu://eucalendar/event/a/b", emptyList()))
    }
}
