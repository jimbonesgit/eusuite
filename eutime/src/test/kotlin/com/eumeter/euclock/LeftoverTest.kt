package com.eumeter.euclock

import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import com.eumeter.euclock.core.OwnTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What eumeter didn't take at the hand-over is listed beside eumeter's items, never hidden (2026-11-21). */
class LeftoverTest {
    private val now = 1_700_000_000_000L
    private val eumeters = FamilyClock.Listing(now, listOf(FamilyClock.Item("m1", FamilyClock.Kind.ALARM, "Wake", true, now + 3_600_000L)))

    @Test fun nothingLeftLeavesEumetersListingAlone() {
        assertSame(eumeters, withOwnLeftovers(eumeters, OwnBook(), now))
    }

    @Test fun aPausedOwnCountdownAndARefusedAlarmAreListedAndSaidToBeOwn() {
        val own = OwnBook()
            .put(OwnAlarm("a1", "Gym", """{"alarms":[{"anchor":"07:30"}],"alarmsOn":true}"""))
            .put(OwnTimer("t1", "", FamilyClock.Run(now - 60_000L, 300_000L, pauseStartedAt = now - 10_000L)))
        val l = withOwnLeftovers(eumeters, own, now)!!
        assertEquals(listOf("m1", "a1", "t1"), l.items.map { it.uid })
        // the alarm eumeter didn't take is said to be eutime's own; a countdown is eutime's own by design (§11) and says nothing
        assertTrue(l.items[1].summary.startsWith(OWN_LEFTOVER))
        assertFalse(l.items[2].summary.contains(OWN_LEFTOVER))
        assertTrue(l.items[2].quick)
        assertEquals("Wake", l.items.first().name)
        assertTrue(own.holds("a1")); assertTrue(own.holds("t1"))
        assertFalse(own.holds("m1")); assertFalse(own.holds(null))
    }

    @Test fun noEumeterListingYetStillShowsTheOwnOnes() {
        val own = OwnBook().put(OwnAlarm("a1", "", """{"alarms":[{"anchor":"07:30"}],"alarmsOn":true}"""))
        assertEquals(listOf("a1"), withOwnLeftovers(null, own, now)!!.items.map { it.uid })
    }
}
