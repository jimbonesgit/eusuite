package com.eumeter.app.data.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pending rings as DataStore holds them. The snooze time is part of the
 * stored ring — it is what re-arms a snooze after a reboot — and a value
 * written before it existed must still read.
 */
class PendingFireJsonTest {

    private val minute = 60_000L

    @Test
    fun `a snoozed ring round-trips with its snooze time`() {
        val fire = AlarmEngine.PendingFire(
            metricId     = 7,
            firedAt      = 1_000_000L,
            timeLabel    = "07:30",
            snoozeTimes  = listOf(1_060_000L, 1_700_000L),
            soundUri     = "content://media/alarm/3",
            soundTitle   = "Oxygen",
            snoozedUntil = 2_300_000L,
            ringingSince = 1_700_000L,
        )
        val back = pendingFiresFromJson(pendingFiresToJson(listOf(fire)))
        assertEquals(mapOf(7L to fire), back)
    }

    @Test
    fun `a ring stored before ringingSince existed counts from its ring`() {
        val back = pendingFiresFromJson("""[{"metricId":7,"firedAt":1000000,"timeLabel":"07:30"}]""")
        assertEquals(1_000_000L, back.getValue(7).ringingSince)
    }

    @Test
    fun `a ring that is not snoozed stores no snooze time`() {
        val fire = AlarmEngine.PendingFire(metricId = 7, firedAt = 1_000_000L, timeLabel = "07:30")
        val json = pendingFiresToJson(listOf(fire))
        assertFalse(json.contains("snoozedUntil"))
        assertEquals(mapOf(7L to fire), pendingFiresFromJson(json))
    }

    @Test
    fun `a value stored before snoozes were recorded still reads, as not snoozed`() {
        val old = """[{"metricId":7,"firedAt":1000000,"timeLabel":"07:30","soundTitle":"Oxygen","snoozeTimes":[1060000]},""" +
            """{"metricId":9,"firedAt":2000000,"timeLabel":"08:00"}]"""
        val back = pendingFiresFromJson(old)
        assertEquals(setOf(7L, 9L), back.keys)
        assertNull(back.getValue(7).snoozedUntil)
        assertEquals(listOf(1_060_000L), back.getValue(7).snoozeTimes)
        assertEquals("Oxygen", back.getValue(7).soundTitle)
        assertNull(back.getValue(9).snoozedUntil)
        assertTrue(back.getValue(9).snoozeTimes.isEmpty())
    }

    @Test
    fun `an explicit null snooze time is not snoozed`() {
        val back = pendingFiresFromJson("""[{"metricId":7,"firedAt":1000000,"timeLabel":"07:30","snoozedUntil":null}]""")
        assertNull(back.getValue(7).snoozedUntil)
    }

    @Test
    fun `an unreadable value is no pending rings`() {
        assertTrue(pendingFiresFromJson("not json").isEmpty())
        assertTrue(pendingFiresFromJson("[]").isEmpty())
    }

    @Test
    fun `a snooze still to come waits`() {
        assertEquals(SnoozeStanding.WAITING, snoozeStanding(snoozedUntil = 10 * minute, now = 10 * minute - 1))
    }

    @Test
    fun `a snooze that passed within the hour rings`() {
        assertEquals(SnoozeStanding.DUE, snoozeStanding(snoozedUntil = 10 * minute, now = 10 * minute))
        assertEquals(SnoozeStanding.DUE, snoozeStanding(snoozedUntil = 10 * minute, now = 70 * minute))
    }

    @Test
    fun `a snooze that passed more than an hour ago has lapsed`() {
        assertEquals(SnoozeStanding.LAPSED, snoozeStanding(snoozedUntil = 10 * minute, now = 70 * minute + 1))
    }
}
