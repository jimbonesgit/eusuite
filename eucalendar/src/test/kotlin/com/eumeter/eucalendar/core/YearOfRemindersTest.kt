package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCapture
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.configAfterReminderAnswered
import com.eumeter.ui.time.configWithReminderSchedulesDisarmed
import com.eumeter.ui.time.parseReminders
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * YEARS OF REMINDERS ON ONE DEVICE, played through (the hostile read of 2026-12-30 found events that reminded once
 * and never again): eucalendar hands its set, eumeter's own reader says what rings when, each ring stands a single time
 * down as eumeter's engine does, and the person presses Done. What rang must be exactly what the calendar has.
 */
class YearOfRemindersTest {
    private val zone = ZoneId.of("Europe/Paris")
    private lateinit var was: TimeZone
    @Before fun paris() { was = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone(zone)) }
    @After fun back() { TimeZone.setDefault(was) }

    private fun at(day: LocalDate, time: LocalTime) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    private val start = LocalDate.parse("2027-01-04")
    private fun ev(uid: String, title: String, day: String, time: String?, rule: Rrule?, min: Int = 15, ex: List<String> = emptyList()) =
        Event(uid, title, start = EvTime(LocalDate.parse(day), time?.let(LocalTime::parse)), rrule = rule, reminderMin = min,
            exdates = ex.map { EvTime(LocalDate.parse(it), time?.let(LocalTime::parse)) })

    private val birthday = ev("b", "Anna's birthday", "2020-03-02", "09:00", Rrule(Freq.YEARLY))
    private val rent = ev("r", "Rent", "2026-11-05", "09:00", Rrule(Freq.MONTHLY))
    private val rent31 = ev("r31", "Invoice", "2026-12-31", "10:00", Rrule(Freq.MONTHLY))
    private val pills = ev("p", "Pills", "2027-01-01", "08:00", Rrule(Freq.DAILY), min = 0, ex = listOf("2027-01-20"))
    private val course = ev("c", "Course", "2027-01-05", "18:00", Rrule(Freq.DAILY, until = EvTime(LocalDate.parse("2028-06-30"))))
    private val bins = ev("w", "Bins", "2026-12-30", "07:00", Rrule(Freq.WEEKLY, interval = 2), min = 600, ex = listOf("2027-03-10"))
    private val events = listOf(birthday, rent, rent31, pills, course, bins)

    /** One device's eumeter with one tile, and its clock. */
    private inner class Device(val events: List<Event>) {
        var config = "{\"reminders\":[{\"text\":\"mine\",\"anchor\":\"12:00\",\"once\":true,\"date\":\"2040-01-01\",\"armed\":true}]}"
        var handed: String? = null
        val rang = ArrayList<Pair<String, Long>>()

        fun open(now: Long) {
            val set = FamilyCapture.ReminderSet.parse("eucalendar", FamilyCapture.ReminderSet(Handover.items(listOf("own-1" to events), now, zone)).itemsText())!!
            val c = change(set, now)
            c.configs["t"]?.let { config = it }
            if (c.add.isNotEmpty()) config = FamilyCapture.ReminderSet.added(config, c.add)
            handed = c.all
        }
        private fun change(set: FamilyCapture.ReminderSet, now: Long) = FamilyCapture.ReminderSet.change("eucalendar", set, mapOf("t" to config), handed, now, zone)

        /** Everything that rings after [from] and until [to]; [done] = pressed on each notification. */
        fun live(from: Long, to: Long, done: Boolean, follow: Boolean = false) {
            var t = from
            while (true) {
                val items = parseReminders(config)
                val next = items.mapNotNull { it.nextAt(t) }.minOrNull()?.takeIf { it <= to } ?: return
                val due = items.withIndex().flatMap { (i, r) -> r.schedules.withIndex().filter { it.value.armed && it.value.spec.nextAt(next - 1) == next }.map { Triple(i, it.index, r) } }
                configWithReminderSchedulesDisarmed(config, due.filter { (_, k, r) -> r.schedules[k].spec is AlarmSpec.Once }.map { it.first to it.second }.toSet())?.let { config = it }
                for ((_, _, r) in due) {
                    rang += r.text.substringBefore(" · ") to next
                    if (done) configAfterReminderAnswered(config, r.text, next, "u$next", next + 60_000)?.let { config = it }
                }
                t = next
                if (follow) open(next + 90_000)
            }
        }
    }

    /** What the calendar itself has between two moments: every start less its reminder. */
    private fun expected(from: Long, to: Long): List<Pair<String, Long>> = events.flatMap { e ->
        val min = e.reminderMin!! * 60_000L
        Occurrences.between(listOf(e), start.minusDays(2), start.plusDays(1200), zone, 0).map { e.summary to it.startMs - min }.filter { it.second > from && it.second <= to }
    }.sortedWith(compareBy({ it.second }, { it.first }))

    private fun assertRang(d: Device, from: Long, to: Long) {
        val got = d.rang.sortedWith(compareBy({ it.second }, { it.first })); val want = expected(from, to)
        fun say(p: Pair<String, Long>) = p.first + " " + java.time.Instant.ofEpochMilli(p.second).atZone(zone).toLocalDateTime()
        assertEquals("missing: " + (want - got.toSet()).take(5).map(::say) + ", too many: " + (got - want.toSet()).take(5).map(::say), want, got)
        assertTrue("the person's own still stands", "\"mine\"" in d.config)
    }

    @Test fun `opened every day for three years, everything rings, done or not`() {
        for (done in listOf(true, false)) {
            val d = Device(events); val from = at(start, LocalTime.of(12, 0)); var t = from
            repeat(1000) { k -> d.open(t); val next = at(start.plusDays(k + 1L), LocalTime.of(12, 0)); d.live(t, next, done); t = next }
            assertRang(d, from, t)
        }
    }

    @Test fun `opened once and not again for a year, everything rings`() {
        val d = Device(events); val from = at(start, LocalTime.of(12, 0)); val to = at(start.plusDays(364), LocalTime.of(12, 0))
        d.open(from); d.live(from, to, done = true)
        // the yearly one had its one time
        assertRang(d, from, to)
        // opened a second time after that year: it goes on
        val end = at(start.plusDays(728), LocalTime.of(12, 0))
        d.open(to); d.live(to, end, done = true); assertRang(d, from, end)
    }

    @Test fun `on a phone eumeter asks after each ring, so it never runs out though eucalendar is not opened again`() {
        val d = Device(events); val from = at(start, LocalTime.of(12, 0)); val to = at(start.plusDays(1100), LocalTime.of(12, 0))
        d.open(from); d.live(from, to, done = true, follow = true)
        assertRang(d, from, to)
    }

    @Test fun `with nobody asking, what repeats for good goes on for years, and only single times end`() {
        val d = Device(listOf(pills, bins)); val from = at(start, LocalTime.of(12, 0)); val to = at(start.plusDays(1100), LocalTime.of(12, 0))
        d.open(from); d.live(from, to, done = true)
        for (e in listOf("Pills", "Bins")) assertEquals(e, expected(from, to).filter { it.first == e }, d.rang.filter { it.first == e })
    }

    @Test fun `a day of the pills taken out after they were handed does not ring`() {
        val whole = pills.copy(exdates = emptyList()); val d = Device(listOf(whole)); val now = at(start, LocalTime.of(12, 0))
        d.open(now)
        val e = whole.copy(exdates = listOf(EvTime(start.plusDays(1), LocalTime.of(8, 0))))
        val after = Device(listOf(e)).also { it.config = d.config; it.handed = d.handed }
        after.open(now); after.live(now, at(start.plusDays(3), LocalTime.of(12, 0)), done = true)
        assertEquals(listOf(start.plusDays(2), start.plusDays(3)), after.rang.map { java.time.Instant.ofEpochMilli(it.second).atZone(zone).toLocalDate() })
    }

    @Test fun `after a flight a call rings at its own moment, and a repeat follows its own zone`() {
        fun zoned(e: Event) = e.copy(start = e.start.copy(zone = "Europe/Paris"))
        val call = zoned(ev("k", "Call", "2027-01-06", "15:00", null)); val stand = zoned(ev("s", "Standup", "2027-01-04", "10:00", Rrule(Freq.DAILY)))
        val now = at(start, LocalTime.of(12, 0)); val d = Device(listOf(call, stand)); d.open(now)
        val ny = ZoneId.of("America/New_York"); TimeZone.setDefault(TimeZone.getTimeZone(ny))
        // read here as the moments they are, with nobody asked; and eucalendar, reckoning on this clock, changes nothing
        val set = FamilyCapture.ReminderSet(Handover.items(listOf("own-1" to listOf(call, stand)), now, ny))
        val c = FamilyCapture.ReminderSet.change("eucalendar", set, mapOf("t" to d.config), d.handed, now, ny)
        assertTrue("nothing to ask, nothing to change", c.add.isEmpty() && c.configs.isEmpty())
        d.live(now, now + 3 * 86_400_000L, done = false)
        val p = LocalTime.of(14, 45); val q = LocalTime.of(9, 45)
        assertEquals(listOf(at(start.plusDays(1), q), at(start.plusDays(2), q), at(start.plusDays(2), p), at(start.plusDays(3), q)), d.rang.map { it.second })
    }
}
