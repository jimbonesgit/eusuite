package com.eumeter.eusync.nearby

import com.eumeter.eusync.nearby.NearbyNews.Say
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the phone says of the link, and when: the changes, never the state (Jim, 2026-12-25). */
class NearbyNewsTest {
    private val sec = 1_000L
    private val min = 60 * sec

    /** A phone with its clock, looking at the link every 20 seconds as the service does. */
    private class Phone {
        var now = 1_800_000_000_000L
        var up = false
        var could = true
        var news = NearbyNews()
        val said = ArrayList<Say>()
        fun look() { val s = news.look(now, up, could); news = s.next; s.say?.let { said += it } }
        fun go(ms: Long) { val end = now + ms; look(); while (now < end) { now = minOf(now + 20_000L, end); look() } }
        /** The process ends and another reads what was kept. */
        fun restart() { news = NearbyNews.parse(news.text()) }
    }

    private fun linked() = Phone().apply { up = true; go(10 * 60_000L) }

    @Test fun aFirstLinkIsNoNews() = assertEquals(emptyList<Say>(), linked().said)

    @Test fun neverLinkedIsNeverGone() = assertEquals(emptyList<Say>(), Phone().apply { go(60 * 60_000L) }.said)

    @Test fun goneIsSaidOnceAndNothingMore() {
        val p = linked()
        p.up = false; p.go(40 * sec)
        assertEquals("inside the grace", emptyList<Say>(), p.said)
        assertTrue(p.news.waiting)
        p.go(24 * 60 * min)
        assertEquals(listOf(Say.GONE), p.said)
        assertFalse("nothing is held open any more", p.news.waiting)
    }

    @Test fun backIsSaidOnceAfterGone() {
        val p = linked()
        p.up = false; p.go(3 * 60 * min)
        p.up = true; p.go(3 * 60 * min)
        assertEquals(listOf(Say.GONE, Say.BACK), p.said)
    }

    @Test fun aFlapInsideTheGraceIsSilentBothWays() {
        val p = linked()
        repeat(50) { p.up = false; p.go(40 * sec); p.up = true; p.go(20 * sec) }
        assertEquals(emptyList<Say>(), p.said)
    }

    @Test fun atTheEdgeOfTheRoomTheLongerGraceHoldsTheStreamBack() {
        val p = linked()
        // two minutes away, two minutes there, for two hours
        repeat(30) { p.up = false; p.go(2 * min); p.up = true; p.go(2 * min) }
        // each GONE opens half an hour in which two minutes away is not long enough
        assertTrue("said ${p.said.size}", p.said.size <= 8)
        assertEquals("every word is followed by its opposite", p.said.indices.map { if (it % 2 == 0) Say.GONE else Say.BACK }, p.said)
    }

    @Test fun reallyGoneAfterAFlapIsStillSaid() {
        val p = linked()
        p.up = false; p.go(2 * min); p.up = true; p.go(2 * min)
        p.up = false; p.go(4 * min)
        assertEquals(listOf(Say.GONE, Say.BACK), p.said)
        p.go(2 * min)
        assertEquals(listOf(Say.GONE, Say.BACK, Say.GONE), p.said)
    }

    @Test fun bluetoothOffByHandSaysNothingAndNothingWhenItIsOnAgain() {
        val p = linked()
        p.up = false; p.could = false; p.go(60 * min)
        assertFalse(p.news.waiting)
        p.could = true; p.go(10 * min)
        p.up = true; p.go(10 * min)
        assertEquals(emptyList<Say>(), p.said)
    }

    @Test fun bluetoothSwitchedOffDuringTheGraceEndsItUnsaid() {
        val p = linked()
        p.up = false; p.go(20 * sec)
        p.could = false; p.go(20 * sec)
        p.could = true; p.go(60 * min)
        assertEquals(emptyList<Say>(), p.said)
    }

    @Test fun nearbySwitchedOffStartsOver() {
        val p = linked()
        p.up = false; p.go(2 * min)
        p.news = NearbyNews()                                   // NearbyLink.startOver
        p.go(10 * min); p.up = true; p.go(10 * min)
        assertEquals("no BACK for a GONE from before", listOf(Say.GONE), p.said)
    }

    @Test fun thePhoneRestartedWhileOutOfRangeSaysNothingNewAndStillSaysBack() {
        val p = linked()
        p.up = false; p.go(60 * min)
        p.restart(); p.go(60 * min)
        assertEquals(listOf(Say.GONE), p.said)
        p.restart(); p.up = true; p.go(min)
        assertEquals(listOf(Say.GONE, Say.BACK), p.said)
    }

    @Test fun restartedOrUpdatedWhileLinkedIsSilentWhenTheLinkComesStraightBack() {
        val p = linked()
        p.up = false; p.restart(); p.go(40 * sec)
        p.up = true; p.go(10 * min)
        assertEquals(emptyList<Say>(), p.said)
    }

    @Test fun restartedOrUpdatedWhileLinkedAndNoLongerInRangeSaysItOnceAtTheNextTry() {
        val p = linked()
        p.up = false; p.restart()
        p.look()                                                // the try at the start; then nothing runs
        p.now += 15 * min; p.look()                             // NearbyRetry
        p.now += 15 * min; p.look()
        assertEquals(listOf(Say.GONE), p.said)
    }

    @Test fun aClockSetBackNeitherSaysItEarlyNorNever() {
        val p = linked()
        p.up = false; p.go(20 * sec)
        p.now -= 5 * 60 * min
        p.go(40 * sec); assertEquals(emptyList<Say>(), p.said)
        p.go(min); assertEquals(listOf(Say.GONE), p.said)
    }

    @Test fun whatIsKeptIsReadBackAndAnythingElseIsAFreshStart() {
        val n = NearbyNews(linked = false, lostAt = 5, goneSaid = true, goneAt = 7)
        assertEquals(n, NearbyNews.parse(n.text()))
        for (s in listOf(null, "", "x", "a b c d")) assertEquals(NearbyNews(), NearbyNews.parse(s))
    }
}
