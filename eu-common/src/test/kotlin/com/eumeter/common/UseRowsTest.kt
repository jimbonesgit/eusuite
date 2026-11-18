package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Test

class UseRowsTest {

    /** The rule phone-use and browser-use used until 2026-11-18, kept here to prove the shared one agrees. */
    private fun oldLocalDate(start: Long, tz: Int?): String {
        val local = start + (tz ?: 0) * 60_000L
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = local }
        return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    @Test fun localDateMatchesTheOldRuleEverywhere() {
        val r = java.util.Random(7)
        repeat(20_000) {
            val t = 1_500_000_000_000L + (r.nextDouble() * 400_000_000_000L).toLong()
            val tz = listOf(null, 0, 60, -300, 330, 840, -720)[r.nextInt(7)]
            assertEquals(oldLocalDate(t, tz), UseRows.localDate(t, tz))
        }
        // the edges of a day
        assertEquals("2026-11-18", UseRows.localDate(java.time.Instant.parse("2026-11-18T23:59:59Z").toEpochMilli(), 0))
        assertEquals("2026-11-19", UseRows.localDate(java.time.Instant.parse("2026-11-18T23:30:00Z").toEpochMilli(), 60))
        assertEquals("2026-11-17", UseRows.localDate(java.time.Instant.parse("2026-11-18T03:00:00Z").toEpochMilli(), -300))
    }

    @Test fun rowsRoundTripWithQuotedSubjects() {
        val rows = listOf(
            UseRows.Row("arrival", "com.whatsapp", 1_763_000_000_000, 1_763_000_000_000, 60, "Europe/Berlin"),
            UseRows.Row("hour", "rain, light", 1_763_000_100_000, 1_763_003_700_000, null, null, 42),
        )
        assertEquals(rows, UseRows.parse(UseRows.file(rows)))
        assertEquals(UseRows.HEADER, UseRows.file(rows).lineSequence().first())
    }

    @Test fun onlyFinishedUnsealedDaysAreSealed() {
        fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()
        val rows = listOf("2026-11-15T10:00:00Z", "2026-11-16T10:00:00Z", "2026-11-17T10:00:00Z", "2026-11-18T10:00:00Z")
            .map { UseRows.Row("arrival", "x", at(it), at(it), 0, null) }
        assertEquals(listOf("2026-11-16", "2026-11-17"), UseRows.daysToSeal(rows, today = "2026-11-18", sealedThrough = "2026-11-15").keys.toList())
        assertEquals(listOf("2026-11-15", "2026-11-16", "2026-11-17"), UseRows.daysToSeal(rows, "2026-11-18", "").keys.toList())
    }
}
