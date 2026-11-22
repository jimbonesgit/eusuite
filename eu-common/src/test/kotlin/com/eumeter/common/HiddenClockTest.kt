package com.eumeter.common

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The family's one rule for showing a time of day (docs/FAMILY_UI.md §15). */
class HiddenClockTest {
    @After fun back() { HiddenClock.now = { System.currentTimeMillis() }; HiddenClock.set(false) }

    @Test fun shownAsWrittenUntilTheClockIsHidden() {
        HiddenClock.set(false)
        assertEquals("14:05", HiddenClock.time("14:05"))
        assertEquals(" at 14:05", HiddenClock.phrase(" at 14:05"))
        assertEquals("3 Mar, 14:05", HiddenClock.dateTime("3 Mar", "14:05"))
        assertEquals("5 min ago", HiddenClock.ago("5 min ago"))
        assertEquals("EEE d MMM, HH:mm", HiddenClock.pattern("EEE d MMM, HH:mm", "EEE d MMM"))
    }

    @Test fun hiddenATimeInItsOwnSlotIsADashAndInASentenceIsGone() {
        HiddenClock.set(true)
        assertEquals("–:–", HiddenClock.time("14:05"))
        assertEquals("Today", HiddenClock.time("14:05", "Today"))
        assertEquals("", HiddenClock.phrase(" at 14:05"))
        // the date stays, the time goes
        assertEquals("3 Mar", HiddenClock.dateTime("3 Mar", "14:05"))
        assertEquals("today", HiddenClock.dateTime("today", "14:05", " "))
        assertEquals("EEE d MMM", HiddenClock.pattern("EEE d MMM, HH:mm", "EEE d MMM"))
        // an age under a day gives the hour away; days do not
        assertEquals("", HiddenClock.ago("5 min ago"))
        assertEquals("today", HiddenClock.ago("2 h ago", instead = "today"))
        assertEquals("3 days ago", HiddenClock.ago("3 days ago", coarse = true))
    }

    @Test fun aPatternLosesItsTimeFieldsAndNothingElse() {
        assertEquals("EEE d MMM", HiddenClock.dateOnly("EEE d MMM, HH:mm"))
        assertEquals("yyyy-MM-dd", HiddenClock.dateOnly("yyyy-MM-dd HH:mm"))
        assertEquals("MMM d yyyy", HiddenClock.dateOnly("MMM d yyyy, HH:mm:ss"))
        assertEquals("EEE, MMM d yyyy", HiddenClock.dateOnly("EEE, MMM d yyyy · HH:mm"))
        assertEquals("EEE d MMM", HiddenClock.dateOnly("EEE d MMM  h:mm a"))
        assertEquals("MMM d, yyyy", HiddenClock.dateOnly("MMM d, yyyy"))
        // a time and nothing else: nothing is left (the caller shows the dash)
        assertEquals("", HiddenClock.dateOnly("HH:mm"))
        assertEquals("", HiddenClock.dateOnly("HH:mm:ss"))
    }

    @Test fun aSetEndIsKeptWithoutAnyoneSayingSo() {
        var t = 1_000L
        HiddenClock.now = { t }
        HiddenClock.set(true, until = 5_000L)
        assertTrue(HiddenClock.hidden)
        assertEquals(5_000L, HiddenClock.endsAt)
        t = 5_000L
        assertFalse(HiddenClock.hidden)
        assertEquals("14:05", HiddenClock.time("14:05"))
        // a room's session has no set end: hidden until eumeter says otherwise
        HiddenClock.set(true)
        t = Long.MAX_VALUE / 2
        assertTrue(HiddenClock.hidden)
    }

    @Test fun itFollowsEumetersWordAndIsHeardOnAChangeOnly() {
        var heard = 0
        val l = { heard++; Unit }
        HiddenClock.listeners += l
        try {
            HiddenClock.follow(FamilyContext(hideClock = true))
            assertTrue(HiddenClock.hidden)
            HiddenClock.follow(FamilyContext(hideClock = true))
            assertEquals(1, heard)
            // a room's rule in force counts the same
            HiddenClock.follow(FamilyContext("u", "Work", true, rulesOn = true, rules = HouseRules(hideClock = true)))
            assertTrue(HiddenClock.hidden)
            HiddenClock.follow(FamilyContext.NONE)
            assertFalse(HiddenClock.hidden)
            assertEquals(2, heard)
        } finally { HiddenClock.listeners -= l }
    }

    @Test fun theWordSurvivesBeingKept() {
        HiddenClock.now = { 1_000L }
        HiddenClock.set(true, until = 9_000L)
        val kept = HiddenClock.encode()
        HiddenClock.set(false)
        HiddenClock.decode(kept)
        assertTrue(HiddenClock.hidden)
        assertEquals(9_000L, HiddenClock.endsAt)
        HiddenClock.decode("0")
        assertFalse(HiddenClock.hidden)
        // a described set of times in a list: the days, not the time
        HiddenClock.set(true)
        assertEquals("Weekdays", FamilyClock.describe(FamilyClock.Time(7, 30, days = setOf(1, 2, 3, 4, 5))))
        HiddenClock.set(false)
        assertEquals("Weekdays 07:30", FamilyClock.describe(FamilyClock.Time(7, 30, days = setOf(1, 2, 3, 4, 5))))
    }
}
