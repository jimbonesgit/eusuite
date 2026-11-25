package com.eumeter.common

import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Test
import org.junit.Assert.assertEquals

class EuDateTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val at = 1_795_421_100_000L // 2026-11-23 08:05 UTC

    @After fun show() = HiddenClock.set(false)

    @Test fun `a full date is year, month, day with leading zeros`() {
        assertEquals("2026/03/04", EuDate.date(2026, 3, 4))
        assertEquals("2026/11/23", EuDate.date(LocalDate.of(2026, 11, 23)))
        assertEquals("2026/11/23", EuDate.date(at, utc))
    }

    @Test fun `the date is the zone's, not UTC's`() {
        assertEquals("2026/11/22", EuDate.date(at, TimeZone.getTimeZone("GMT-10:00")))
    }

    @Test fun `the patterns write the same date in both formatters`() {
        val old = SimpleDateFormat(EuDate.PATTERN, Locale.ROOT).apply { timeZone = utc }.format(Date(at))
        val new = DateTimeFormatter.ofPattern(EuDate.PATTERN).format(LocalDate.of(2026, 11, 23))
        assertEquals("2026/11/23", old)
        assertEquals(old, new)
        assertEquals("Mon 2026/11/23", SimpleDateFormat(EuDate.WITH_DAY, Locale.ENGLISH).apply { timeZone = utc }.format(Date(at)))
        assertEquals("2026/11/23 08:05", SimpleDateFormat(EuDate.withTime(), Locale.ROOT).apply { timeZone = utc }.format(Date(at)))
    }

    @Test fun `it sorts as text in the order of time`() {
        val days = listOf(LocalDate.of(2026, 11, 3), LocalDate.of(2025, 12, 31), LocalDate.of(2026, 2, 28))
        assertEquals(days.sorted().map(EuDate::date), days.map(EuDate::date).sorted())
    }

    @Test fun `a time goes with the hidden clock, the date stays`() {
        assertEquals("2026/11/23 08:05", EuDate.dateTime(at, "08:05", utc))
        HiddenClock.set(true)
        assertEquals("2026/11/23", EuDate.dateTime(at, "08:05", utc))
    }
}
