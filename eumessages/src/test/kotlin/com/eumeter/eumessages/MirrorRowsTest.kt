package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

/** The rows behind each of the mirror's figures add up to the figure. */
class MirrorRowsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val h = 3_600_000L
    // 2026-11-30 is a Monday
    private val mon = java.time.LocalDate.parse("2026-11-30").atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    private val rows = listOf(
        Arrival(mon + 9 * h, "sig", 1, "Anna"), Arrival(mon + 9 * h + 60_000, "sig", 1, "Anna"),
        Arrival(mon + 2 * h, "wa", 2, "Family"), Arrival(mon + 24 * h + 23 * h, "wa", 2, "Family (new name)"),
        Arrival(mon + 6 * 24 * h + 5 * h, "sms", 3, ""),
    )

    @Test fun `every arrival falls in exactly one square, and the squares add up`() {
        assertEquals(rows.size, (0..6).sumOf { d -> (0..23).sumOf { hr -> MirrorRows.hour(rows, d, hr, utc).count } })
        assertEquals(2, MirrorRows.hour(rows, 0, 9, utc).count)
        assertEquals("Tuesdays, 23:00 to 0:00", MirrorRows.hour(rows, 1, 23, utc).title)
        assertEquals(listOf(mon + 9 * h + 60_000, mon + 9 * h), MirrorRows.hour(rows, 0, 9, utc).arrivals.map { it.time })   // newest first
    }

    @Test fun `night is midnight up to six`() {
        assertEquals(setOf(2L, 3L), MirrorRows.night(rows, utc).arrivals.map { it.conv }.toSet())
    }

    @Test fun `through an app, and all`() {
        assertEquals(2, MirrorRows.through(rows, "wa", "WhatsApp").count)
        assertEquals("Through WhatsApp", MirrorRows.through(rows, "wa", "WhatsApp").title)
        assertEquals(rows.size, MirrorRows.all(rows, 8).count)
        assertEquals(rows.size, listOf("sig", "wa", "sms").sumOf { MirrorRows.through(rows, it, it).count })
    }

    @Test fun `conversations, most first, under their latest name`() {
        val c = MirrorRows.conversations(rows, 8)
        assertEquals(3, c.count)
        assertEquals(listOf(2L, 1L, 3L), c.conversations.map { it.conv })     // 2 and 1 both have two; 2's latest is later
        assertEquals("Family (new name)", c.conversations[0].title)
        assertEquals(rows.size, c.conversations.sumOf { it.count })
    }
}
