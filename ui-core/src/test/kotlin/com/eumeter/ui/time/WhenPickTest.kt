package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Test

class WhenPickTest {
    private val closed = WhenPick()

    @Test fun changedTimeOpensTheDay() {
        val next = closed.openTime().confirmed(changed = true)
        assertEquals(WhenPicker.DATE, next.open)
        assertEquals(true, next.followUp)
    }

    @Test fun changedDayOpensTheTime() {
        assertEquals(WhenPicker.TIME, closed.openDate().confirmed(changed = true).open)
    }

    @Test fun unchangedConfirmOpensNothing() {
        assertEquals(closed, closed.openTime().confirmed(changed = false))
        assertEquals(closed, closed.openDate().confirmed(changed = false))
    }

    @Test fun theFollowUpNeverChainsOn() {
        val day = closed.openTime().confirmed(changed = true)
        assertEquals(closed, day.confirmed(changed = true))   // time → day → done, never time again
        assertEquals(closed, day.confirmed(changed = false))  // OK unchanged: one tap, done
        val time = closed.openDate().confirmed(changed = true)
        assertEquals(closed, time.confirmed(changed = true))
    }

    @Test fun closingTheFollowUpIsOneTap() {
        assertEquals(closed, closed.openTime().confirmed(changed = true).dismissed())
        assertEquals(closed, closed.openTime().dismissed())
    }

    @Test fun aButtonPressStartsAFreshFlow() {
        val day = closed.openTime().confirmed(changed = true)
        assertEquals(WhenPick(WhenPicker.TIME), day.openTime())
        assertEquals(closed, closed.confirmed(changed = true))
    }

    @Test fun localDayRoundTrips() {
        val noon = localNoonOf("2026-03-29")!!
        assertEquals("2026-03-29", localIsoDate(noon))
        assertEquals(12, java.util.Calendar.getInstance().apply { timeInMillis = noon }.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(null, localNoonOf("not a day"))
    }
}
