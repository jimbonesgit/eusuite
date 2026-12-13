package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A day's rows, the shelf on disk, reminders planned, what eumeter's glance is lent. Made-up events only, in a temporary folder. */
class AgendaTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun at(date: String, time: String, zone: String? = "Europe/Paris") = EvTime(d(date), LocalTime.parse(time), zone, zone?.takeIf { it != "UTC" })
    private fun utc(s: String) = Instant.parse(s).toEpochMilli()

    private val mine = Shelf.Cal("own-1", "Mine", Shelf.Kind.OWN, 0)
    private val work = Shelf.Cal("file-2", "Work", Shelf.Kind.FILE, 4)

    private fun rows(from: String, to: String): List<Shown> {
        val own = listOf(
            Event("zebra", "Zebra crossing duty", start = at("2026-12-08", "09:00"), end = at("2026-12-08", "10:00")),
            Event("away", "Away", start = EvTime(d("2026-12-07")), end = EvTime(d("2026-12-10"))),
            Event("night", "Night shift", start = at("2026-12-08", "22:00"), end = at("2026-12-09", "06:00")),
        )
        val file = listOf(
            Event("apple", "Apple picking", start = at("2026-12-08", "09:00"), end = at("2026-12-08", "09:30")),
            Event("tokyo", "Call with Tokyo", start = at("2026-12-08", "17:00", "Asia/Tokyo"), end = at("2026-12-08", "18:00", "Asia/Tokyo")),
        )
        return Agenda.of(mine, 0, Occurrences.between(own, d(from), d(to), paris), paris) + Agenda.of(work, 1, Occurrences.between(file, d(from), d(to), paris), paris)
    }

    @Test fun aDayIsAllDayFirstThenByTimeThenByTheCalendarsOrderNeverByName() {
        val day = Agenda.day(rows("2026-12-01", "2026-12-31"), d("2026-12-08"))
        // "Zebra" (the first calendar) stands before "Apple" (the second) at the same 09:00
        assertEquals(listOf("Away", "Zebra crossing duty", "Apple picking", "Call with Tokyo", "Night shift"), day.map { it.title })
        assertEquals(listOf("Away", "Night shift"), Agenda.day(rows("2026-12-01", "2026-12-31"), d("2026-12-09")).map { it.title })
    }

    @Test fun whenARowIsSaidForTheDayLookedAt() {
        val all = rows("2026-12-01", "2026-12-31")
        fun span(title: String, day: String) = Agenda.span(all.first { it.title == title }, d(day), paris)
        assertEquals("All day", span("Away", "2026-12-08"))
        assertEquals("09:00 – 10:00", span("Zebra crossing duty", "2026-12-08"))
        assertEquals("from 22:00", span("Night shift", "2026-12-08"))
        assertEquals("until 06:00", span("Night shift", "2026-12-09"))
        // 17:00 in Tokyo is 09:00 in Paris in December: shown on the device's clock, its own noted
        assertEquals("09:00 – 10:00", span("Call with Tokyo", "2026-12-08"))
        assertEquals("17:00 in Asia/Tokyo", all.first { it.title == "Call with Tokyo" }.zoneNote)
        assertEquals("", all.first { it.title == "Zebra crossing duty" }.zoneNote)
    }

    @Test fun aZoneWithTheSameClockIsNotNoted() {
        val berlin = Event("b", "Berlin", start = at("2026-12-08", "09:00", "Europe/Berlin"))
        assertEquals("", Agenda.of(work, 0, Occurrences.between(listOf(berlin), d("2026-12-08"), d("2026-12-08"), paris), paris).single().zoneNote)
        val utcEvent = Event("u", "Utc", start = at("2026-12-08", "09:00", "UTC"))
        assertEquals("09:00 in UTC", Agenda.of(work, 0, Occurrences.between(listOf(utcEvent), d("2026-12-08"), d("2026-12-08"), paris), paris).single().zoneNote)
    }

    @Test fun eumetersAlarmsAndRemindersAreRowsOnTheirDaysAndTimersAreNot() {
        val listing = FamilyClock.Listing(0L, listOf(
            FamilyClock.Item("a1", FamilyClock.Kind.ALARM, "Wake", true, null, rings = listOf(utc("2026-12-08T06:00:00Z"), utc("2026-12-09T06:00:00Z"))),
            FamilyClock.Item("r1", FamilyClock.Kind.REMINDER, "", true, null, rings = listOf(utc("2026-12-08T23:30:00Z"))),
            FamilyClock.Item("t1", FamilyClock.Kind.TIMER, "Tea", true, null, rings = listOf(utc("2026-12-08T10:00:00Z"))),
        ))
        val rows = Agenda.eumeter(listing, paris, 9)
        assertEquals(3, rows.size)
        assertTrue(rows.all { it.layer == Layer.EUMETER })
        assertEquals(listOf("Wake"), Agenda.day(rows, d("2026-12-08")).map { it.title })
        // 23:30 UTC is already the 9th in Paris; a reminder with no name is called what it is
        assertEquals(listOf("Reminder", "Wake"), Agenda.day(rows, d("2026-12-09")).map { it.title })
        assertEquals("07:00", Agenda.span(rows.first(), d("2026-12-08"), paris))
    }

    @Test fun eumetersGlanceIsLentTheDaysWithoutEumetersOwnLayer() {
        val listing = FamilyClock.Listing(0L, listOf(FamilyClock.Item("a1", FamilyClock.Kind.ALARM, "Wake", true, null, rings = listOf(utc("2026-12-08T06:00:00Z")))))
        val all = rows("2026-12-01", "2026-12-31") + Agenda.eumeter(listing, paris, 9)
        val days = Agenda.glance(all, d("2026-12-07"), d("2026-12-09"), paris)
        assertEquals(listOf(d("2026-12-07"), d("2026-12-08"), d("2026-12-09")), days.map { it.date })
        val eighth = days[1]
        assertFalse(eighth.rows.any { it.title == "Wake" })
        assertEquals(FamilyCalendar.Row("Away", true, calendar = "Mine", color = "#FBB82E"), eighth.rows[0])
        assertEquals(FamilyCalendar.Row("Zebra crossing duty", false, "09:00", "10:00", "Mine", "#FBB82E"), eighth.rows[1])
        // an event that runs into the next day has no end on its first day, and is "all day" where it only continues
        assertEquals(FamilyCalendar.Row("Night shift", false, "22:00", "", "Mine", "#FBB82E"), eighth.rows[4])
        assertEquals(FamilyCalendar.Row("Night shift", true, calendar = "Mine", color = "#FBB82E"), days[2].rows[1])
        // and it goes over the seam and back
        assertEquals(eighth.rows, FamilyCalendar.parse(FamilyCalendar.toJson(days))!![d("2026-12-08")]!!.rows)
    }

    // ── the shelf ──

    private fun tempDir(): File = Files.createTempDirectory("eucalendar-test").toFile().also { it.deleteOnExit() }

    @Test fun anEmptyShelfStartsWithOneOwnCalendarAndTheFamilysDefaults() {
        val s = Shelf(tempDir()).load()
        assertEquals(listOf(Shelf.Cal(Shelf.FIRST_ID, Shelf.FIRST_NAME, Shelf.Kind.OWN, 0)), s.calendars)
        assertEquals(Shelf.Settings(), s.settings)
        assertFalse(s.settings.device)
        assertTrue(s.settings.eumeterLayer)
    }

    @Test fun theShelfKeepsCalendarsInThePersonsOrderWithTheirEventsAndSettings() {
        val dir = tempDir()
        val shelf = Shelf(dir)
        val cals = listOf(work.copy(source = "work.ics", importedAt = 5L), mine, Shelf.Cal("own-3", "Garden", Shelf.Kind.OWN, 3, on = false))
        val settings = Shelf.Settings(weekStart = "SUN", eumeterLayer = false, lendToEumeter = false, device = true, deviceOff = setOf("7", "3"), defaultReminder = 10)
        shelf.save(Shelf.State(cals, settings))
        val events = listOf(Event("e1", "Sow beans", start = EvTime(d("2027-04-01")), reminderMin = 0), Event("e2", "Water", start = at("2027-04-02", "07:00"), rrule = Rrule.parse("FREQ=DAILY;COUNT=5"), rruleRaw = "FREQ=DAILY;COUNT=5"))
        shelf.write(cals[2], events)
        val again = Shelf(dir)
        assertEquals(Shelf.State(cals, settings), again.load())
        assertEquals(events, again.read("own-3").events)
        assertEquals("Garden", again.read("own-3").name)
        assertEquals(emptyList<Event>(), again.read("own-1").events)
        assertEquals("own-4", again.newId(Shelf.Kind.OWN, cals))
        assertEquals("file-4", again.newId(Shelf.Kind.FILE, cals))
    }

    @Test fun aLostOrBrokenIndexNeverOrphansACalendarFile() {
        val dir = tempDir()
        val shelf = Shelf(dir)
        shelf.write(Shelf.Cal("file-2", "Work", Shelf.Kind.FILE), listOf(Event("e", "Kept", start = EvTime(d("2027-01-01")))))
        File(dir, "calendars.json").writeText("{ this is not json")
        val s = shelf.load()
        assertEquals(listOf("own-1", "file-2"), s.calendars.map { it.id })
        assertEquals(Shelf.Kind.FILE, s.calendars[1].kind)
        assertEquals("Kept", shelf.read("file-2").events.single().summary)
    }

    // ── reminders ──

    @Test fun remindersArePlannedFromOccurrencesEachOnce() {
        val events = listOf(
            Event("r1", "Stand-up", start = at("2026-12-08", "09:30"), rrule = Rrule.parse("FREQ=DAILY;COUNT=3"), reminderMin = 10, location = "Room 4"),
            Event("r1", "Stand-up, later", start = at("2026-12-09", "11:00"), recurrenceId = at("2026-12-09", "09:30"), reminderMin = 10),
            Event("r2", "Birthday", start = EvTime(d("2026-12-10")), reminderMin = 0),
            Event("r3", "No reminder", start = at("2026-12-08", "12:00")),
            Event("r4", "Cancelled", start = at("2026-12-08", "13:00"), reminderMin = 5, status = "CANCELLED"),
        )
        val due = ReminderPlan.between("own-1", events, utc("2026-12-08T00:00:00Z"), utc("2026-12-12T00:00:00Z"), paris)
        assertEquals(listOf("Stand-up", "Stand-up, later", "Birthday", "Stand-up"), due.map { it.title })
        assertEquals(
            listOf(utc("2026-12-08T08:20:00Z"), utc("2026-12-09T09:50:00Z"), utc("2026-12-09T23:00:00Z"), utc("2026-12-10T08:20:00Z")),
            due.map { it.at },
        )
        // strictly after, up to and including: the one at the edge is not given twice by two asks in a row
        val first = ReminderPlan.between("own-1", events, utc("2026-12-08T00:00:00Z"), utc("2026-12-08T08:20:00Z"), paris)
        val second = ReminderPlan.between("own-1", events, utc("2026-12-08T08:20:00Z"), utc("2026-12-12T00:00:00Z"), paris)
        assertEquals(1, first.size); assertEquals(3, second.size)
        assertEquals("in 10 minutes · 09:30 · Room 4", ReminderPlan.words(first.single(), utc("2026-12-08T08:20:00Z"), paris))
        assertEquals("in 10 minutes · Room 4", ReminderPlan.words(first.single(), utc("2026-12-08T08:20:00Z"), paris, clock = false))
        assertEquals("now · all day", ReminderPlan.words(due[2], due[2].startMs, paris))
    }

    @Test fun reminderChoicesInWords() {
        assertEquals(
            listOf("No reminder", "When it starts", "5 minutes before", "10 minutes before", "30 minutes before", "1 hour before", "2 hours before", "1 day before"),
            ReminderPlan.CHOICES.map(ReminderPlan::choiceWords),
        )
        assertEquals("90 minutes before", ReminderPlan.choiceWords(90))
    }
}
