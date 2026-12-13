package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** eucalendar's days as eumeter's glance reads them (FamilyCalendar). Made-up events only. */
class FamilyCalendarTest {
    private val d8 = LocalDate.of(2026, 12, 8)

    @Test fun aWindowIsTwoDaysInOrderAndNoWiderThanTheLimit() {
        assertEquals(d8 to d8.plusDays(41), FamilyCalendar.parseWindow(FamilyCalendar.window(d8, d8.plusDays(41))))
        assertEquals(d8 to d8, FamilyCalendar.parseWindow("2026-12-08..2026-12-08"))
        assertNull(FamilyCalendar.parseWindow("2026-12-09..2026-12-08"))
        assertNull(FamilyCalendar.parseWindow(FamilyCalendar.window(d8, d8.plusDays(FamilyCalendar.MAX_DAYS + 1L))))
        assertNull(FamilyCalendar.parseWindow("yesterday..today"))
        assertNull(FamilyCalendar.parseWindow(null))
    }

    @Test fun daysGoOutAndComeBack() {
        val rows = listOf(
            FamilyCalendar.Row("Dentist", false, "09:30", "10:15", "Mine", "#FBB82E"),
            FamilyCalendar.Row("Anna's birthday", true, calendar = "Family"),
        )
        val back = FamilyCalendar.parse(FamilyCalendar.toJson(listOf(FamilyCalendar.dayOf(d8, rows))))!!
        assertEquals(setOf(d8), back.keys)
        assertEquals(rows, back[d8]!!.rows)
        assertEquals(0, back[d8]!!.more)
    }

    @Test fun aFullDayIsCutAndTheRestCounted() {
        val rows = (1..8).map { FamilyCalendar.Row("Thing $it", false, "0$it:00".takeLast(5)) }
        val day = FamilyCalendar.dayOf(d8, rows)
        assertEquals(FamilyCalendar.MAX_PER_DAY, day.rows.size)
        assertEquals(3, day.more)
        assertEquals(8, day.count)
        val back = FamilyCalendar.parse(FamilyCalendar.toJson(listOf(day)))!![d8]!!
        assertEquals(8, back.count)
        assertEquals("Thing 1", back.rows.first().title)
    }

    @Test fun aLongTitleIsCutAndAnEmptyDayIsLeftOut() {
        val long = "x".repeat(300)
        val json = FamilyCalendar.toJson(listOf(FamilyCalendar.dayOf(d8, listOf(FamilyCalendar.Row(long, true))), FamilyCalendar.Day(d8.plusDays(1), emptyList())))
        val back = FamilyCalendar.parse(json)!!
        assertEquals(1, back.size)
        assertEquals(FamilyCalendar.TITLE_MAX, back[d8]!!.rows.single().title.length)
    }

    @Test fun whatIsNotAnAnswerIsAbsentAndABadDayIsSkipped() {
        assertNull(FamilyCalendar.parse(null))
        assertNull(FamilyCalendar.parse("not json"))
        assertNull(FamilyCalendar.parse("{}"))
        val back = FamilyCalendar.parse("""{"days":[{"date":"never","rows":[]},{"date":"2026-12-08","rows":[{"title":"A","start":"25 o'clock","color":"red"}]}]}""")!!
        assertEquals(1, back.size)
        assertEquals(FamilyCalendar.Row("A", false), back[d8]!!.rows.single())
    }

    @Test fun linksNameADayOrAnEvent() {
        val day = FamilyCalendar.dayLink(d8)
        assertEquals("eu://eucalendar/day/2026-12-08", day.format())
        assertEquals(d8, FamilyCalendar.dayOf(EuLink.parse(day.format())))
        assertNull(FamilyCalendar.dayOf(EuLink.parse("eu://eutime/day/2026-12-08")))
        assertNull(FamilyCalendar.dayOf(EuLink.parse("eu://eucalendar/day/soon")))
        val ev = FamilyCalendar.eventLink("own", "abc/def@example", "Dentist")
        assertEquals("own" to "abc/def@example", FamilyCalendar.eventOf(EuLink.parse(ev.format())))
        assertNull(FamilyCalendar.eventOf(day))
    }

    @Test fun onlyEumeterMayAsk() {
        assertTrue(FamilyCalendar.mayAsk("com.eumeter.app"))
        assertFalse(FamilyCalendar.mayAsk("com.eumeter.euclock"))
        assertFalse(FamilyCalendar.mayAsk(null))
    }

    @Test fun aRowSaysItsTimeAndItsDot() {
        assertEquals("", FamilyCalendar.Row("Holiday", true).span)
        assertEquals("09:30", FamilyCalendar.Row("Call", false, "09:30").span)
        assertEquals("09:30–10:15", FamilyCalendar.Row("Call", false, "09:30", "10:15").span)
        assertEquals(0xFBB82E, FamilyCalendar.Row("Call", false, color = "#FBB82E").rgb)
        assertNull(FamilyCalendar.Row("Call", false).rgb)
        assertNull(FamilyCalendar.Row("Call", false, color = "amber").rgb)
    }
}
