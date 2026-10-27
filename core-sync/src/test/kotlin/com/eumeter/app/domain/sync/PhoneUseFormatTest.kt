package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneUseFormatTest {
    @Test fun `metric config names the events it stands for`() {
        assertEquals(PhoneUseFormat.Key("screen", ""), PhoneUseFormat.keyOf("""{"phoneUse":"screen"}"""))
        assertEquals(PhoneUseFormat.Key("unlock", ""), PhoneUseFormat.keyOf("""{"phoneUse":"unlocks"}"""))
        assertEquals(PhoneUseFormat.Key("app", "com.whatsapp"), PhoneUseFormat.keyOf("""{"phoneUse":"app:com.whatsapp"}"""))
        assertNull(PhoneUseFormat.keyOf("""{"accumulate":true}"""))
        assertEquals("app:com.whatsapp", PhoneUseFormat.configValue("app", "com.whatsapp"))
        assertEquals("unlocks", PhoneUseFormat.configValue("unlock", ""))
    }

    @Test fun `a day file round-trips and every event keeps one identity`() {
        val events = listOf(
            PhoneUseFormat.Event("screen", "", 1_000L, 61_000L, -240, "America/Toronto"),
            PhoneUseFormat.Event("unlock", "", 2_000L, 2_000L, 60, "Europe/Paris"),
            PhoneUseFormat.Event("app", "com.whatsapp", 3_000L, 123_000L),
        )
        val text = PhoneUseFormat.HEADER + "\n" + events.joinToString("\n") { PhoneUseFormat.line(it) } + "\n"
        val back = PhoneUseFormat.parse(text)
        assertEquals(events, back)
        assertEquals(listOf(60L, 1L, 120L), back.map { it.value })
        assertEquals(events.map { it.uid }, back.map { it.uid })
        assertEquals(3, back.map { it.uid }.toSet().size)
        assertEquals("2026-10-22", PhoneUseFormat.dateOfFile("2026-10-22.csv"))
        assertNull(PhoneUseFormat.dateOfFile("notes.csv"))
    }

    /** THE CLOCK IT WAS LIVED ON decides the day: 02:00 UTC on the 22nd is
     *  still the evening of the 21st in Toronto, and already the 22nd in
     *  Paris — the same instant, filed by where it happened. */
    @Test fun `an event's day is its own local date, not UTC's`() {
        val t = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear(); set(2026, 9, 22, 2, 0)
        }.timeInMillis
        assertEquals("2026-10-21", PhoneUseFormat.Event("screen", "", t, t + 60_000, -240, "America/Toronto").localDate)
        assertEquals("2026-10-22", PhoneUseFormat.Event("screen", "", t, t + 60_000, 120, "Europe/Paris").localDate)
        assertEquals("2026-10-22", PhoneUseFormat.Event("screen", "", t, t + 60_000).localDate)
    }

    /** An older file without zone columns still reads; the event simply has none. */
    @Test fun `a line without zone columns still parses`() {
        val e = PhoneUseFormat.parse("screen,,1000,61000\n").single()
        assertEquals(null, e.tzOffsetMin)
        assertEquals(60L, e.value)
    }
}
