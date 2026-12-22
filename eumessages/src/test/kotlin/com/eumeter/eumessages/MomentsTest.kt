package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** The rules the phone and the computer share for what waits: later moments, a typed time, rounds, their words (shared/Moments.kt). */
class MomentsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val h = 3_600_000L
    /** Monday 2026-12-21 00:00 UTC. */
    private val mon = 1_797_811_200_000L

    @Test fun theUsualMomentsAreOnlyThoseStillAhead() {
        val morning = Moments.later(mon + 9 * h, utc)
        assertEquals(listOf("In an hour", "This evening", "Tomorrow morning", "At the weekend"), morning.map { it.first })
        assertEquals(listOf(mon + 10 * h, mon + 19 * h, mon + 32 * h, mon + 5 * 24 * h + 10 * h), morning.map { it.second })
        // at half past six "this evening" is less than an hour off: left out
        assertEquals(listOf("In an hour", "Tomorrow morning", "At the weekend"), Moments.later(mon + 18 * h + h / 2, utc).map { it.first })
        // on a Saturday afternoon the weekend meant is the next one
        val sat = mon + 5 * 24 * h + 15 * h
        assertEquals(sat + 7 * 24 * h - 5 * h, Moments.later(sat, utc).last().second)
    }

    @Test fun aClockTimeIsTheNextTimeItComesRound() {
        assertEquals(mon + 19 * h, Moments.next(19, 0, mon + 9 * h, utc))
        assertEquals(mon + 24 * h + 8 * h + h / 2, Moments.next(8, 30, mon + 9 * h, utc))
        assertEquals("the same minute is tomorrow's", mon + 24 * h + 9 * h, Moments.next(9, 0, mon + 9 * h, utc))
    }

    @Test fun aTimeAsItIsTyped() {
        assertEquals(8 to 30, Moments.clock("8:30")); assertEquals(8 to 30, Moments.clock(" 08.30 ")); assertEquals(8 to 30, Moments.clock("830"))
        assertEquals(19 to 0, Moments.clock("19")); assertEquals(19 to 0, Moments.clock("7pm")); assertEquals(19 to 15, Moments.clock("7:15 pm"))
        assertEquals(0 to 5, Moments.clock("12:05am")); assertEquals(12 to 0, Moments.clock("12pm")); assertEquals(23 to 59, Moments.clock("2359"))
        for (no in listOf("", "soon", "25:00", "8:75", "13pm", "0am", "8:3", "12345")) assertNull(no, Moments.clock(no))
    }

    @Test fun rounds() {
        assertEquals(listOf(8 to 30, 13 to 0), Rounds.times("13:00, 08:30, 25:00, x"))
        assertEquals("08:30,13:00", Rounds.write(listOf(13 to 0, 8 to 30, 13 to 0)))
        assertEquals(mon + 13 * h, Rounds.next("08:30,13:00", mon + 9 * h, utc))
        assertEquals(mon + 24 * h + 8 * h + h / 2, Rounds.next("08:30,13:00", mon + 14 * h, utc))
        assertNull(Rounds.next("", mon, utc))
        assertTrue(Rounds.due("08:30,13:00", mon + 13 * h + 10 * 60_000, utc))
        assertFalse(Rounds.due("08:30,13:00", mon + 13 * h + 16 * 60_000, utc))
        assertFalse(Rounds.due("08:30,13:00", mon + 13 * h - 60_000, utc))
        assertEquals("1 message" to "from one conversation, held for this round", Rounds.brought(1, 1))
        assertEquals("4 messages" to "from 3 conversations, held for this round", Rounds.brought(4, 3))
    }

    @Test fun theWordsOfWhatWaits() {
        assertEquals("Goes in 7 s", LaterWords.goes(false, 7, "19:00"))
        assertEquals("Goes tomorrow 08:00", LaterWords.goes(false, 50_000, "tomorrow 08:00"))
        assertEquals(LaterWords.WAITED, LaterWords.goes(true, 0, ""))
        assertEquals("19:00 · about Sunday", LaterWords.toAnswer("19:00", "about Sunday"))
        assertEquals("19:00", LaterWords.toAnswer("19:00", ""))
        assertEquals("You meant to answer this.", LaterWords.meantTo(" "))
        assertEquals(listOf(0, 2, 1), LaterWords.NOTIFY.map { it.first })
        // no em dash in what is shown
        for (w in LaterWords.NOTIFY.flatMap { listOf(it.second, it.third) } + LaterWords.SENDING_ABOUT + LaterWords.mute(false, "WhatsApp", false, true)) assertFalse(w, '—' in w)
    }

    @Test fun aSearchListsThePeopleFirstEachPartInItsOrder() {
        val hits = listOf("m1" to false, "n1" to true, "m2" to false, "n2" to true)
        assertEquals(listOf("n1", "n2", "m1", "m2"), Search.peopleFirst(hits) { it.second }.map { it.first })
    }

    @Test fun theMirrorCountsByItsOneRuleAndNamesTheDevice() {
        val rows = listOf(Arrival(mon + 9 * h, "sig", 1, "Ana"), Arrival(mon + 9 * h + 60_000, "wa", 2, "Tom"), Arrival(mon + 26 * h, "wa", 2, "Tom"))
        val r = Reflection.of(rows, utc)
        assertEquals(3, r.total); assertEquals(2, r.conversations); assertEquals(1, r.night)
        assertEquals(2, r.byHour[0][9]); assertEquals(1, r.byHour[1][2])
        assertEquals(listOf("wa" to 2, "sig" to 1), r.byApp)
        assertTrue("this computer's clock" in MirrorRows.hour(rows, 0, 9, utc, device = "computer").how)
        assertTrue("on this phone" in MirrorRows.all(rows, 8).how)
    }
}
