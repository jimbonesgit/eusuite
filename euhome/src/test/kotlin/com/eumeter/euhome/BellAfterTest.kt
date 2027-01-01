package com.eumeter.euhome

import com.eumeter.common.NotifBell
import org.junit.Assert.assertEquals
import org.junit.Test

class BellAfterTest {
    private fun item(id: Long, pkg: String, at: Long) = Bell.Item(id, pkg, "t$id", "", at)

    @Test fun onlyWhatWasNotSeenComesBack() {
        val items = listOf(item(1, "chat", 100), item(2, "chat", 300), item(3, "mail", 200), item(4, "news", 50))
        // chat opened at 250: the 100 one was seen, the 300 one came after; the bell looked over at 60
        val left = BellAfter.unseen(items, seenUpTo = 60, resumed = mapOf("chat" to listOf(250L)))
        assertEquals(listOf(3L, 2L), left.map { it.id })
    }

    @Test fun nothingSeenAllComeBackOldestFirst() {
        val items = listOf(item(2, "a", 20), item(1, "b", 10))
        assertEquals(listOf(1L, 2L), BellAfter.unseen(items, 0, emptyMap()).map { it.id })
    }

    @Test fun aMessageReadInEumessagesIsSeen() {
        val items = listOf(item(1, "chat", 100).copy(message = true), item(2, "news", 100))
        assertEquals(listOf(2L), BellAfter.unseen(items, 0, mapOf("com.eumeter.eumessages" to listOf(150L))).map { it.id })
    }

    @Test fun theBellShowsOnlyWhatCameSinceNotificationsAreSentThere() {
        val off = NotifBell.Settings(); val copy = off.copy(keep = NotifBell.KEEP_ALL)
        assertEquals(500L, BellAfter.shownFrom(off, true, 500, 20))      // a room's session holds them
        assertEquals(500L, BellAfter.shownFrom(copy, true, 500, 20))     // the same with a copy kept of everything
        assertEquals(20L, BellAfter.shownFrom(off.copy(always = true), true, 500, 20)) // held always, and a session within it
        assertEquals(500L, BellAfter.shownFrom(off, false, 500, 20))     // over: what that time held is still there, nothing older
        assertEquals(0L, BellAfter.shownFrom(copy, false, 500, 20))      // the history the person asked for
    }

    @Test fun openedOrWithdrawnIsReadASwipeAndOurOwnTakingDownAreNot() {
        assertEquals(listOf(1, 8, 9), (1..23).filter { BellAfter.read(it) })
    }

    @Test fun whatAnEarlierTimeGaveBackKeepsItsPlace() {
        assertEquals(48, BellAfter.room(0)); assertEquals(8, BellAfter.room(40)); assertEquals(0, BellAfter.room(50))
    }

    @Test fun words() {
        assertEquals("1 notification you haven't seen from while you were in Work", BellAfter.title(1, "Work"))
        assertEquals("3 notifications you haven't seen from while they were held", BellAfter.title(3, ""))
        assertEquals("1 you already saw is in the bell", BellAfter.line(1))
        assertEquals("3 you already saw are in the bell", BellAfter.line(3))
        assertEquals("2 more in the bell · 1 you already saw is in the bell", BellAfter.line(1, 2))
        assertEquals("Each one opens where it came from", BellAfter.line(0))
    }
}
