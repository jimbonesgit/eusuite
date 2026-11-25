package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** MailTime: a date a mail merely claims never puts it first, and never shows. All messages here are made up. */
class MailTimeTest {
    private val day = MailTime.DAY
    private val now = 1_795_000_000_000L                 // late 2026
    private val y1996 = 830_000_000_000L
    private val y2096 = 3_980_000_000_000L

    private fun thread(id: String, time: Long, received: Long? = null) =
        """{"id":"$id","subject":"s","from":"f","address":"f@x","time":$time""" + (received?.let { ""","received":$it""" } ?: "") + "}"
    private fun threads(vararg t: String) = MailView.threads("[" + t.joinToString(",") + "]", now)

    @Test fun aBelievableSentDateStands() {
        assertEquals(now - 3 * day, MailTime.shown(now - 3 * day, now - 3 * day + 60_000, now))
        assertEquals(now - 3 * day, MailTime.shown(now - 3 * day, 0, now))
    }

    @Test fun anImpossibleSentDateGivesWayToWhenItArrived() {
        val got = now - 2 * day
        for (sent in listOf(0L, -5L, 1L, y1996, y2096, now + 3 * day, Long.MAX_VALUE)) assertEquals("sent=$sent", got, MailTime.shown(sent, got, now))
    }

    @Test fun withNothingBelievableItIsUndated() {
        for (sent in listOf(0L, -86_400_000L, 12_345L, 600_000_000_000L, y2096)) assertEquals("sent=$sent", 0L, MailTime.shown(sent, 0, now))
        // the nineties with no arrival time known: it could be true, so it stands (and newest first lists it last)
        assertEquals(y1996, MailTime.shown(y1996, 0, now))
    }

    @Test fun secondsAndMicrosecondsAreReadAsWhatTheyAre() {
        val t = now - day
        assertEquals(t / 1000 * 1000, MailTime.shown(t / 1000, 0, now))
        assertEquals(t, MailTime.shown(t * 1000, 0, now))
    }

    @Test fun spamWithCrazyDatesNeverStandsFirst() {
        val got = threads(
            thread("real-old", now - 5 * day), thread("future", y2096), thread("real-new", now - day),
            thread("zero", 0), thread("nineties", y1996, received = now - 2 * day), thread("negative", -1000),
        )
        assertEquals(listOf("real-new", "nineties", "real-old"), got.take(3).map { it.id })
        assertEquals(setOf("future", "zero", "negative"), got.drop(3).map { it.id }.toSet())
        assertTrue(got.drop(3).all { it.time == 0L })
        // the mail from "1996" that came two days ago is listed and dated by when it came
        assertEquals(now - 2 * day, got.first { it.id == "nineties" }.time)
    }

    @Test fun oldestFirstDoesNotLiftThemEither() {
        val ts = threads(thread("a", now - 5 * day), thread("zero", 0), thread("b", now - day), thread("future", y2096))
        val up = sortThreads(ts, com.eumeter.look.EuSort(MailSort.TIME, ascending = true)).map { it.id }
        assertEquals(listOf("a", "b"), up.take(2))
        val down = sortThreads(ts, com.eumeter.look.EuSort(MailSort.TIME, ascending = false)).map { it.id }
        assertEquals(listOf("b", "a"), down.take(2))
    }

    @Test fun onePlaceKeepsAnImpossibleTimeOffTheTop() {
        data class C(val id: String, val time: Long)
        val rows = MailView.mix(
            listOf(C("chat", now - 60_000), C("stuck-in-2096", y2096)), threads(thread("future-mail", y2096), thread("mail", now - 30_000)),
            time = { it.time }, pinned = { false }, now = now,
        ).map { r -> if (r is MailView.Row.Conv) r.item.id else (r as MailView.Row.Mail).thread.id }
        assertEquals(listOf("mail", "chat"), rows.take(2))
    }

    @Test fun aNotificationsTimeIsHeldAgainstWhenItWasPosted() {
        val posted = now - 5_000
        assertEquals(posted - 60_000, MailTime.shown(posted - 60_000, posted, now))   // the app's own clock, a minute earlier
        assertEquals(posted, MailTime.shown(0, posted, now))
        assertEquals(posted, MailTime.shown(y1996, posted, now))
        assertEquals(posted, MailTime.shown(y2096, posted, now))
    }

    @Test fun plausibleIsBetweenTheFloorAndNow() {
        assertTrue(MailTime.plausible(now, now)); assertTrue(MailTime.plausible(now + 3_600_000, now))
        assertFalse(MailTime.plausible(0, now)); assertFalse(MailTime.plausible(now + 2 * day, now)); assertFalse(MailTime.plausible(MailTime.FLOOR - 1, now))
    }
}
