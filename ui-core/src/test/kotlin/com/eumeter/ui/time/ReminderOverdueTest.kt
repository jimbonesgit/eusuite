package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar

/**
 * A PASSED ONE-OFF IS OVERDUE, NEVER NEXT YEAR (Jim, 2026-11-30: "a
 * reminder passed, i didnt get the reminder to mark it closed, and now
 * says its in 364 days as one year. thats obviously weird").
 */
class ReminderOverdueTest {
    private val zone = ZoneId.systemDefault()
    private fun at(d: String, h: Int, m: Int) =
        ZonedDateTime.of(LocalDate.parse(d), LocalTime.of(h, m), zone).toInstant().toEpochMilli()
    private fun cal(d: String, h: Int = 12) = Calendar.getInstance().apply { timeInMillis = at(d, h, 0) }

    // ── THE CAUSE: the day field read back its own yearless display ─────

    @Test
    fun `a day the field showed reads back as that day once it has passed`() {
        val shown = isoDateLabel("2026-11-29")          // "Sun 29 Nov" while 2026 is this year
        // read back on the 30th: 29 Nov 2026 was a Sunday — the same day, not 29 Nov 2027
        assertEquals("2026-11-29", parseTypedDate("Sun 29 Nov", today = cal("2026-11-30")))
        // a typed day WITHOUT a weekday is still the next such day, as before
        assertEquals("2027-11-29", parseTypedDate("29 nov", today = cal("2026-11-30")))
        // the weekday picks the year either way round
        assertEquals("2027-11-29", parseTypedDate("Mon 29 Nov", today = cal("2026-11-30")))
        assertEquals("2026-12-24", parseTypedDate("thu 24 dec", today = cal("2026-11-30")))
        assertTrue(shown.isNotBlank())
    }

    @Test
    fun `leaving a field untouched never re-reads what it shows`() {
        val display = { iso: String -> isoDateLabel(iso) }
        val parse = { t: String -> parseTypedDate(t, today = cal("2026-11-30")) }
        // tapped into the day of a passed reminder, and away again: nothing sent
        assertNull(typedFieldCommitOnLeave(display("2026-11-29"), "2026-11-29", display, parse))
        // typed: read
        assertEquals("2026-12-03", typedFieldCommitOnLeave("3 dec", "2026-11-29", display, parse))
        // typed to the same day: nothing to send
        assertNull(typedFieldCommitOnLeave("2026-11-29", "2026-11-29", display, parse))
        // unreadable: nothing (the field marks it red)
        assertNull(typedFieldCommitOnLeave("blorp", "2026-11-29", display, parse))
    }

    @Test
    fun `another year says its year`() {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val next = "%04d-11-29".format(year + 1)
        assertTrue(isoDateLabel(next).endsWith((year + 1).toString()))
        assertTrue(!isoDateLabel("%04d-11-29".format(year)).contains(year.toString()))
    }

    @Test
    fun `the day prompt opens on the assumed day`() {
        assertEquals("2026-11-30", assumedDayIso("17:00", cal("2026-11-30", 12)))
        assertEquals("2026-12-01", assumedDayIso("09:00", cal("2026-11-30", 12)))
    }

    // ── OVERDUE ─────────────────────────────────────────────────────────

    private val dated = """{"reminders":[{"text":"Bins","anchor":"17:00","once":true,"date":"2026-11-29","armed":true}]}"""

    @Test
    fun `a passed dated one-off is overdue, not next anything`() {
        val item = parseReminders(dated).single()
        val now = at("2026-11-30", 9, 0)
        assertNull(item.nextAt(now))
        assertEquals(at("2026-11-29", 17, 0), item.overdueSince(now))
        // still overdue once it fired and stood itself down
        val fired = parseReminders(configWithReminderScheduleDisarmed(dated, 0, 0)).single()
        assertEquals(at("2026-11-29", 17, 0), fired.overdueSince(now))
        // not before its moment
        assertNull(item.overdueSince(at("2026-11-29", 16, 59)))
    }

    @Test
    fun `repeats and plain-time one-offs are never overdue`() {
        val daily = parseReminders("""{"reminders":[{"text":"Pills","anchor":"08:00","armed":true}]}""").single()
        assertNull(daily.overdueSince(at("2026-11-30", 9, 0)))
        val plain = parseReminders("""{"reminders":[{"text":"Tea","anchor":"08:00","once":true,"armed":false}]}""").single()
        assertNull(plain.overdueSince(at("2026-11-30", 9, 0)))
    }

    // ── MISSED, NOT DROPPED ─────────────────────────────────────────────

    @Test
    fun `an armed dated one-off that passed unfired is caught up within a day`() {
        val items = parseReminders(dated)
        assertEquals(listOf(Triple(0, 0, at("2026-11-29", 17, 0))), missedReminderFirings(items, at("2026-11-29", 19, 0)))
        // a day on, it is overdue but no longer nudged
        assertTrue(missedReminderFirings(items, at("2026-11-30", 18, 0)).isEmpty())
        // fired here (stood down): nothing missed
        assertTrue(missedReminderFirings(parseReminders(configWithReminderScheduleDisarmed(dated, 0, 0)), at("2026-11-29", 19, 0)).isEmpty())
        // still ahead: nothing missed
        assertTrue(missedReminderFirings(items, at("2026-11-29", 16, 0)).isEmpty())
    }

    // ── DONE FROM THE NOTIFICATION ──────────────────────────────────────

    @Test
    fun `the notification's Done moves the one-off to done under the firing`() {
        val firedCfg = configWithReminderScheduleDisarmed(dated, 0, 0)
        val next = configAfterReminderAnswered(firedCfg, "Bins", at("2026-11-29", 17, 0), "m0fire", at("2026-11-29", 17, 5))
        assertNotNull(next)
        assertTrue(parseReminders(next).isEmpty())
        assertEquals(setOf("m0fire"), doneReminderEntryUids(next))
        // a repeat stays
        val daily = """{"reminders":[{"text":"Pills","anchor":"08:00","armed":true}]}"""
        assertNull(configAfterReminderAnswered(daily, "Pills", at("2026-11-29", 8, 0), "m0x", at("2026-11-29", 8, 5)))
    }
}
