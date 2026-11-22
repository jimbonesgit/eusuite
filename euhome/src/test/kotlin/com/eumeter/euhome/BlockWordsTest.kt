package com.eumeter.euhome

import com.eumeter.common.AppBlocks
import com.eumeter.euhome.BlockWords.Mark
import com.eumeter.euhome.BlockWords.Service
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "On" must mean "working" (U44): the one mapping the page, the notification and eumeter's answer read. */
class BlockWordsTest {
    @Test fun `off in settings is off, whatever else`() {
        assertEquals(Service.OFF, BlockWords.service(inSettings = false, connected = false))
        // being switched off: the settings are the truth, the connection goes a moment later
        assertEquals(Service.OFF, BlockWords.service(inSettings = false, connected = true))
    }

    @Test fun `on and connected is running`() {
        assertEquals(Service.RUNNING, BlockWords.service(inSettings = true, connected = true))
        assertEquals(Service.RUNNING, BlockWords.service(inSettings = true, connected = true, processAgeMs = 10))
    }

    @Test fun `on but not connected is stalled, except just after a start`() {
        assertEquals(Service.STALLED, BlockWords.service(inSettings = true, connected = false))
        assertEquals(Service.STALLED, BlockWords.service(inSettings = true, connected = false, processAgeMs = BlockWords.SETTLE_MS))
        assertEquals(Service.STARTING, BlockWords.service(inSettings = true, connected = false, processAgeMs = BlockWords.SETTLE_MS - 1))
    }

    @Test fun `only a stalled service needs attention`() {
        assertEquals(Mark.ON, BlockWords.mark(Service.RUNNING))
        assertEquals(Mark.ON, BlockWords.mark(Service.STARTING))
        assertEquals(Mark.ATTENTION, BlockWords.mark(Service.STALLED))
        assertEquals(Mark.OFF, BlockWords.mark(Service.OFF))
        assertTrue(BlockWords.working(Service.RUNNING)); assertTrue(BlockWords.working(Service.STARTING))
        assertFalse(BlockWords.working(Service.STALLED)); assertFalse(BlockWords.working(Service.OFF))
    }

    @Test fun `the words say which of the three it is, and name Android's entry`() {
        assertEquals("On and running.", BlockWords.stateLine(Service.RUNNING, "euhome · App blocking"))
        val stalled = BlockWords.stateLine(Service.STALLED, "euhome · App blocking")
        assertTrue(stalled.startsWith("On in Android's settings, but the service isn't running"))
        assertTrue("off and on" in stalled && "“euhome · App blocking”" in stalled)
        val off = BlockWords.stateLine(Service.OFF, "euhome")
        assertTrue(off.startsWith("Off.") && "“euhome”" in off)
        assertFalse("running" in off)
    }

    @Test fun `a block nothing enforces is said plainly, a working one is not`() {
        assertNull(BlockWords.unenforced(Service.RUNNING, "Evening", "18:30"))
        assertNull(BlockWords.unenforced(Service.STARTING, "Evening", "18:30"))
        val off = BlockWords.unenforced(Service.OFF, "Evening", "18:30")
        assertNotNull(off); assertEquals("Not blocking: App blocking is off", off!!.first)
        assertTrue("“Evening”" in off.second && "18:30" in off.second && "switch App blocking on" in off.second)
        val stalled = BlockWords.unenforced(Service.STALLED, "Evening", "18:30")!!
        assertEquals("Not blocking: App blocking isn't running", stalled.first)
        assertTrue("off and on" in stalled.second)
    }

    @Test fun `time left reads as a person says it`() {
        assertEquals("under a minute left", BlockWords.left(59_000))
        assertEquals("1 min left", BlockWords.left(60_000))
        assertEquals("59 min left", BlockWords.left(59 * 60_000L + 30_000))
        assertEquals("1 h left", BlockWords.left(60 * 60_000L))
        assertEquals("1 h 12 min left", BlockWords.left(72 * 60_000L))
    }

    @Test fun `the gentle pause counts down on the wall clock and never grows`() {
        val w = AppBlocks.GENTLE_WAIT_S
        assertEquals(w, BlockWords.pauseLeft(from = 1_000, now = 1_000))
        assertEquals(w - 1, BlockWords.pauseLeft(from = 1_000, now = 2_000))
        assertEquals(1, BlockWords.pauseLeft(from = 0, now = w * 1000L - 1))
        assertEquals(0, BlockWords.pauseLeft(from = 0, now = w * 1000L))
        // the clock set back an hour: the pause starts over, it is not an hour long
        assertEquals(w, BlockWords.pauseLeft(from = 3_600_000, now = 0))
    }

    @Test fun `let through names what is still to allow`() {
        assertTrue(BlockWords.throughMissing(true, true, true, true).isEmpty())
        assertNull(BlockWords.throughLine(emptyList()))
        val missing = BlockWords.throughMissing(contacts = false, screening = true, dnd = false, notifs = true)
        assertEquals(listOf("Contacts", "Do not disturb access"), missing)
        assertTrue(BlockWords.throughLine(missing)!!.endsWith("Still to allow: Contacts, Do not disturb access."))
    }

    @Test fun `what a block has done so far`() {
        val b = AppBlocks.Block(id = "a", routineUid = "r", routineName = "Evening", what = AppBlocks.What.ESSENTIALS, startAt = 0, endAt = 10)
        assertNull(BlockWords.doneSoFar(b))
        assertEquals("Stopped 1 open", BlockWords.doneSoFar(b.copy(attempts = 1)))
        assertEquals("Stopped 4 opens · 2 calls or messages held", BlockWords.doneSoFar(b.copy(attempts = 4, held = 2)))
    }
}
