package com.eumeter.ui.time

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmsToJson
import com.eumeter.ui.util.parseAlarmEditItems
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone

/**
 * "EVERY N DAYS" COUNTS FROM A CHOSEN DAY (2026-12-14). Until then the count
 * began on 1970-01-01, whatever day the alarm was made. Now the start is
 * stored (`from`): it rings on that day and every N after it, never before;
 * one stored without a start keeps the 1970 count and rings as it did.
 */
class IntervalDaysFromTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String, zone: ZoneId = berlin) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()
    private fun wall(ms: Long, zone: ZoneId = berlin) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().toString()
    private fun day(s: String) = LocalDate.parse(s)

    /** Every ring from [from] until [until], asking again at each ring as the engines do. */
    private fun walk(days: Int, h: Int, m: Int, start: LocalDate?, from: Long, until: Long, zone: ZoneId = berlin): List<Long> {
        val out = ArrayList<Long>(); var now = from
        while (true) { val n = nextIntervalDaysAt(days, h, m, start, now, zone) ?: break; if (n > until) break; out += n; now = n }
        return out
    }

    /** The rule as it was written before there was a start day (AlarmSpecs.kt until 2026-12-14), kept here to compare with. */
    private fun before(days: Int, hour: Int, minute: Int, now: Long, zone: TimeZone): Long? {
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var result: Long? = null
        repeat(days + 1) {
            val dayNumber = ((cal.timeInMillis + cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)) / 86_400_000L)
            if (result == null && dayNumber % days == 0L && cal.timeInMillis > now) result = cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    // ── the phase is the start day's ──

    @Test fun `it rings on the start day and every N days after it`() {
        val rings = walk(3, 8, 0, day("2026-12-14"), at("2026-12-14", "00:00"), at("2026-12-24", "00:00"))
        assertEquals(listOf("2026-12-14T08:00", "2026-12-17T08:00", "2026-12-20T08:00", "2026-12-23T08:00"), rings.map { wall(it) })
        // a day later the start, a day later every ring: the phase is the chosen day's, not 1970's
        val later = walk(3, 8, 0, day("2026-12-15"), at("2026-12-14", "00:00"), at("2026-12-24", "00:00"))
        assertEquals(listOf("2026-12-15T08:00", "2026-12-18T08:00", "2026-12-21T08:00"), later.map { wall(it) })
    }

    @Test fun `the answer does not depend on when it is asked`() {
        val start = day("2026-12-14")
        val rings = walk(3, 8, 0, start, at("2026-12-14", "00:00"), at("2027-01-20", "00:00"))
        var t = at("2026-12-14", "00:00")
        while (t < rings.last()) {
            assertEquals(rings.first { it > t }, nextIntervalDaysAt(3, 8, 0, start, t, berlin))
            t += 7 * 3_600_000L + 13 * 60_000L
        }
    }

    @Test fun `made today after its time - the first ring is N days on`() {
        // a start of today whose time has passed is not rung late, and not tomorrow: the count is from today
        assertEquals("2026-12-17T08:00", wall(nextIntervalDaysAt(3, 8, 0, day("2026-12-14"), at("2026-12-14", "09:00"), berlin)!!))
        assertEquals("2026-12-14T08:00", wall(nextIntervalDaysAt(3, 8, 0, day("2026-12-14"), at("2026-12-14", "07:59"), berlin)!!))
    }

    @Test fun `a start long past is counted from that day`() {
        // 2026-01-01 + 348 days = 2026-12-15 (348 = 116 x 3)
        assertEquals("2026-12-15T08:00", wall(nextIntervalDaysAt(3, 8, 0, day("2026-01-01"), at("2026-12-14", "12:00"), berlin)!!))
    }

    // ── a start in the future ──

    @Test fun `a start still ahead - nothing rings before that day`() {
        val start = day("2026-12-20")
        var t = at("2026-12-01", "00:00")
        while (t < at("2026-12-20", "08:00")) {
            assertEquals("2026-12-20T08:00", wall(nextIntervalDaysAt(3, 8, 0, start, t, berlin)!!))
            t += 5 * 3_600_000L
        }
        assertEquals(
            listOf("2026-12-20T08:00", "2026-12-23T08:00", "2026-12-26T08:00"),
            walk(3, 8, 0, start, at("2026-12-01", "00:00"), at("2026-12-27", "00:00")).map { wall(it) },
        )
        // a start years ahead is still found, and nothing sooner
        assertEquals("2031-03-01T08:00", wall(nextIntervalDaysAt(3, 8, 0, day("2031-03-01"), at("2026-12-14", "12:00"), berlin)!!))
    }

    // ── stored without a start: exactly as before ──

    @Test fun `stored without a start - the same moments as the rule before`() {
        val zones = listOf("Europe/Berlin", "America/New_York", "Asia/Kolkata", "Pacific/Auckland", "UTC")
        for (z in zones) for (n in listOf(1, 2, 3, 5, 7, 14, 21)) for ((h, m) in listOf(8 to 0, 0 to 0, 23 to 45, 12 to 30, 2 to 30)) {
            val skippedHour = h == 2
            val zone = ZoneId.of(z)
            // asked every 17 h 7 min for fourteen months: both clock changes of every zone are crossed
            var t = at("2026-01-01", "00:00", zone)
            val end = at("2027-03-01", "00:00", zone)
            while (t < end) {
                val was = before(n, h, m, t, TimeZone.getTimeZone(z)); val now = nextIntervalDaysAt(n, h, m, null, t, zone)
                // A time inside the hour a clock change skips: the rule before rang it an hour EARLY when it was
                // asked the day before and an hour late when asked on the day; now it is the hour late, whenever
                // asked. The DAY is the one it was. Every other time: the very same moment.
                if (skippedHour) assertEquals("$z every $n at $h:$m asked ${wall(t, zone)}", wall(was!!, zone).take(10), wall(now!!, zone).take(10))
                else assertEquals("$z every $n at $h:$m asked ${wall(t, zone)}", was, now)
                t += 17 * 3_600_000L + 7 * 60_000L
            }
        }
    }

    @Test fun `stored without a start - the parsed alarm has none and rings on the 1970 count`() {
        val spec = parseAlarmSpecs("""{"alarms":[{"every":3,"unit":"days","time":"08:00"}]}""").single() as AlarmSpec.IntervalDays
        assertNull(spec.from)
        val was = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            val now = at("2026-12-14", "12:00")
            assertEquals(before(3, 8, 0, now, TimeZone.getTimeZone("Europe/Berlin")), spec.nextAt(now))
            // 2026-12-14 is local day 20801 since 1970 = 3 x 6933 + 2, so the 1970 count is on the 15th
            assertEquals("2026-12-15T08:00", wall(spec.nextAt(now)!!))
        } finally { TimeZone.setDefault(was) }
        // a `from` that is not a day is read as none, by the engine and the editor alike
        assertNull((parseAlarmSpecs("""{"alarms":[{"every":3,"unit":"days","time":"08:00","from":"soon"}]}""").single() as AlarmSpec.IntervalDays).from)
    }

    @Test fun `the editor shows a startless alarm the day it is counted from, and saving that day moves no ring`() {
        val today = day("2026-12-14")
        val stored = """{"alarms":[{"every":3,"unit":"days","time":"08:00"}]}"""
        val item = parseAlarmEditItems(stored, today).single()
        // the most recent day of the 1970 count: the 12th (the count is next on the 15th)
        assertEquals("2026-12-12", item.from)
        assertEquals(day("2026-12-12"), intervalDaysCountedFrom(3, null, today))
        val saved = alarmsToJson(listOf(item), today).getJSONObject(0)
        assertEquals("2026-12-12", saved.getString("from"))
        assertEquals(3, saved.getInt("every")); assertEquals("days", saved.getString("unit")); assertEquals("08:00", saved.getString("time"))
        // every ring of the next year is the one it was
        val from = at("2026-12-14", "00:00"); val until = at("2027-12-14", "00:00")
        assertEquals(walk(3, 8, 0, null, from, until), walk(3, 8, 0, day(saved.getString("from")), from, until))
        // on a day of the count, that day itself is shown
        assertEquals("2026-12-15", parseAlarmEditItems(stored, day("2026-12-15")).single().from)
    }

    // ── what the editor writes ──

    @Test fun `a new one counts from the day it is made, a chosen day is kept`() {
        val today = day("2026-12-14")
        val fresh = AlarmEditItem(type = "interval", everyValue = "3", everyUnit = "days", time = "08:00")
        assertEquals("2026-12-14", alarmsToJson(listOf(fresh), today).getJSONObject(0).getString("from"))
        val chosen = fresh.copy(from = "2027-02-01")
        val cfg = JSONObject().put("alarms", alarmsToJson(listOf(chosen), today)).toString()
        assertEquals("2027-02-01", JSONObject(cfg).getJSONArray("alarms").getJSONObject(0).getString("from"))
        // read back the same on any later day, by the editor and by the engine
        assertEquals(listOf(chosen), parseAlarmEditItems(cfg, day("2027-06-30")))
        assertEquals(AlarmSpec.IntervalDays(3, 8, 0, "2027-02-01"), parseAlarmSpecs(cfg).single())
        // hours and minutes have no start day
        assertFalse(alarmsToJson(listOf(AlarmEditItem(type = "interval", everyValue = "2", everyUnit = "hours", from = "2027-02-01")), today).getJSONObject(0).has("from"))
    }

    @Test fun `a reminder's every N days carries its start the same way`() {
        val today = day("2026-12-14")
        val cfg = """{"reminders":[{"text":"water","every":2,"unit":"days","time":"09:00","from":"2026-12-20","armed":true,
            "also":[{"every":1,"unit":"weeks","time":"18:00","from":"2026-12-25","armed":true}]}]}"""
        val r = parseReminders(cfg).single()
        assertEquals(AlarmSpec.IntervalDays(2, 9, 0, "2026-12-20"), r.schedules[0].spec)
        assertEquals(AlarmSpec.IntervalDays(7, 18, 0, "2026-12-25"), r.schedules[1].spec)
        val items = parseReminderEditItems(cfg)
        assertEquals("2026-12-20", items.single().schedule.from)
        assertEquals("2026-12-25", items.single().also.single().schedule.from)
        val back = remindersToJson(items).getJSONObject(0)
        assertEquals("2026-12-20", back.getString("from"))
        assertEquals("2026-12-25", back.getJSONArray("also").getJSONObject(0).getString("from"))
        assertTrue(today < day(back.getString("from")))
    }

    // ── weeks ──

    @Test fun `weeks are N times seven days from the start`() {
        val spec = parseAlarmSpecs("""{"alarms":[{"every":2,"unit":"weeks","time":"09:00","from":"2026-12-14"}]}""").single() as AlarmSpec.IntervalDays
        assertEquals(AlarmSpec.IntervalDays(14, 9, 0, "2026-12-14"), spec)
        val rings = walk(spec.days, spec.hour, spec.minute, isoDayOrNull(spec.from), at("2026-12-14", "00:00"), at("2027-01-30", "00:00"))
        assertEquals(listOf("2026-12-14T09:00", "2026-12-28T09:00", "2027-01-11T09:00", "2027-01-25T09:00"), rings.map { wall(it) })
        // a startless "every 2 weeks" is shown the day its 1970 count is on, and the unit stays weeks
        val item = parseAlarmEditItems("""{"alarms":[{"every":2,"unit":"weeks","time":"09:00"}]}""", day("2026-12-14")).single()
        assertEquals("weeks", item.everyUnit)
        assertEquals(intervalDaysCountedFrom(14, null, day("2026-12-14")).toString(), item.from)
        assertEquals(0L, day(item.from).toEpochDay() % 14)
    }

    // ── clock changes, and zones ──

    @Test fun `a clock change between two rings does not move the day or the time`() {
        // Berlin: clocks forward 2027-03-28 02:00 -> 03:00, back 2026-10-25 03:00 -> 02:00
        val spring = walk(2, 8, 0, day("2027-03-25"), at("2027-03-25", "00:00"), at("2027-04-01", "00:00"))
        assertEquals(listOf("2027-03-25T08:00", "2027-03-27T08:00", "2027-03-29T08:00", "2027-03-31T08:00"), spring.map { wall(it) })
        assertEquals(47 * 3_600_000L, spring[2] - spring[1])     // the two days between held 47 hours
        val autumn = walk(2, 8, 0, day("2026-10-22"), at("2026-10-22", "00:00"), at("2026-10-29", "00:00"))
        assertEquals(listOf("2026-10-22T08:00", "2026-10-24T08:00", "2026-10-26T08:00", "2026-10-28T08:00"), autumn.map { wall(it) })
        assertEquals(49 * 3_600_000L, autumn[2] - autumn[1])
    }

    @Test fun `a time in the skipped hour rings that much later the same day, and no day is dropped`() {
        val rings = walk(1, 2, 30, day("2027-03-27"), at("2027-03-27", "00:00"), at("2027-03-30", "00:00"))
        assertEquals(listOf("2027-03-27T02:30", "2027-03-28T03:30", "2027-03-29T02:30"), rings.map { wall(it) })
    }

    @Test fun `the same config gives the same calendar days in every zone`() {
        val start = day("2026-12-20")
        val days = listOf("Asia/Tokyo", "America/Los_Angeles", "Europe/Berlin", "Pacific/Kiritimati", "Pacific/Pago_Pago").map { z ->
            val zone = ZoneId.of(z)
            walk(5, 7, 15, start, at("2026-12-01", "00:00", zone), at("2027-02-01", "00:00", zone), zone).map { wall(it, zone) }
        }
        assertEquals(1, days.toSet().size)
        assertEquals("2026-12-20T07:15", days[0].first())
        assertEquals("2026-12-25T07:15", days[0][1])
    }

    // ── in words ──

    @Test fun `a start still ahead is said, one already running is not`() {
        val item = AlarmEditItem(type = "interval", everyValue = "3", everyUnit = "days", time = "08:00", from = "2026-12-20")
        assertEquals("Every 3 days at 08:00 from ${isoDateLabel("2026-12-20")}", scheduleSummary(item, today = "2026-12-14"))
        assertEquals("Every 3 days at 08:00", scheduleSummary(item, today = "2026-12-20"))
        assertEquals("Every 3 days at 08:00", scheduleSummary(item, today = "2027-01-02"))
        assertEquals("Every 3 days at 08:00", scheduleSummary(item.copy(from = ""), today = "2026-12-14"))
        // hours never say a start
        assertEquals("Every 2 hours", scheduleSummary(AlarmEditItem(type = "interval", everyValue = "2", everyUnit = "hours", from = "2026-12-20"), today = "2026-12-14"))
        assertEquals("Rings on that day and every 3 days after it, at the set time. Nothing before it.", intervalDaysHint(item, "rings", today = "2026-12-14"))
        assertEquals("Reminds on that day and every 1 week after it, at the set time.", intervalDaysHint(item.copy(everyValue = "1", everyUnit = "weeks"), "reminds", today = "2026-12-21"))
    }

    @Test fun `eutime changing a single reminder's time leaves no start day behind`() {
        val cfg = """{"reminders":[{"text":"water","every":2,"unit":"days","time":"09:00","from":"2026-12-20","armed":true}],"reminderMode":"single"}"""
        val out = JSONObject(ClockConfig.withSingleReminder(cfg, com.eumeter.common.FamilyClock.Edit(uid = "u", kind = com.eumeter.common.FamilyClock.Kind.REMINDER, times = listOf(com.eumeter.common.FamilyClock.Time(7, 30)))))
        val o = out.getJSONArray("reminders").getJSONObject(0)
        assertEquals("07:30", o.getString("anchor"))
        assertFalse(o.has("from")); assertFalse(o.has("every"))
    }
}
