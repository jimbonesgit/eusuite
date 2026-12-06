package com.eumeter.euhome

import com.eumeter.common.AppBlocks
import com.eumeter.euhome.BlockWords.Service
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The test of blocking, the battery row and "Turn everything off": their rules and words. */
class CareTest {
    // ── the test block ────────────────────────────────────────────────────

    @Test fun `the test is a real, short, gentle block on one app that the book takes`() {
        val b = BlockTrial.block("org.example.calc", 1_000L)
        assertTrue(BlockTrial.isTrial(b))
        assertFalse(b.firm)
        assertEquals(BlockTrial.SECONDS * 1000L, b.endAt - b.startAt)
        val book = AppBlocks.Book()
        assertTrue(book.start(b, 1_000L, apps = 1).ok)
        // the real path's question: this app is kept closed, another isn't, and nothing after the end
        assertEquals(b.id, book.blockerOf("org.example.calc", 5_000L)?.id)
        assertNull(book.blockerOf("org.example.other", 5_000L))
        assertNull(book.blockerOf("org.example.calc", b.endAt))
        // it ends by itself, at its own time
        assertEquals(listOf(b.id), book.reconcile(b.endAt + 1).map { it.id })
    }

    @Test fun `a test never becomes a row in eumeter's record, a routine's block does`() {
        val book = AppBlocks.Book()
        val t = BlockTrial.block("org.example.calc", 1_000L)
        val real = AppBlocks.Block(id = "r1", routineUid = "abc", routineName = "Work", what = AppBlocks.What.ESSENTIALS, startAt = 1_000L, endAt = 9_000L)
        book.start(t, 1_000L); book.start(real, 1_000L)
        book.reconcile(100_000L)
        val rows = book.rows(0L, 200_000L)
        assertEquals(2, rows.size)
        assertEquals(1, rows.filterNot(BlockTrial::isTrialRow).size)
        assertFalse(BlockTrial.isTrial(real))
    }

    @Test fun `the sample is a harmless app that can be blocked`() {
        val launch = listOf("com.eumeter.app", "com.android.dialer", "org.example.bank", "org.example.calc")
        val ess = setOf("com.android.dialer")
        assertEquals("org.example.calc", BlockTrial.sample(launch, preferred = listOf("org.example.calc"), essentials = ess))
        // no calculator: the first that isn't the family's or an essential
        assertEquals("org.example.bank", BlockTrial.sample(launch, preferred = emptyList(), essentials = ess))
        // a preferred app that always opens can't be the test's
        assertEquals("org.example.bank", BlockTrial.sample(launch, preferred = listOf("com.android.dialer"), essentials = ess))
        assertNull(BlockTrial.sample(listOf("com.eumeter.app", "com.android.dialer"), emptyList(), ess))
    }

    @Test fun `the result says what happened`() {
        assertEquals(BlockTrial.Outcome.WAITING, BlockTrial.outcome(0, endAt = 20_000L, now = 5_000L))
        assertEquals(BlockTrial.Outcome.WORKED, BlockTrial.outcome(1, endAt = 20_000L, now = 5_000L))
        assertEquals(BlockTrial.Outcome.WORKED, BlockTrial.outcome(2, endAt = 20_000L, now = 50_000L))
        assertEquals(BlockTrial.Outcome.FAILED, BlockTrial.outcome(0, endAt = 20_000L, now = 20_000L))
        assertTrue(BlockTrial.line("Calc", 1, 20_000L, 5_000L, Service.RUNNING).startsWith("Blocking works"))
        assertTrue("15 s" in BlockTrial.line("Calc", 0, 20_000L, 5_000L, Service.RUNNING))
        val stalled = BlockTrial.line("Calc", 0, 20_000L, 30_000L, Service.STALLED)
        assertTrue(stalled.startsWith("Blocking didn't work")); assertTrue("isn't running" in stalled)
        assertTrue("is off" in BlockTrial.line("Calc", 0, 20_000L, 30_000L, Service.OFF))
    }

    // ── battery ───────────────────────────────────────────────────────────

    @Test fun `the battery row says which way Android has it`() {
        assertTrue("isn't restricting" in BatteryWords.line(true))
        assertTrue("applies to euhome" in BatteryWords.line(false))
    }

    // ── turn everything off ───────────────────────────────────────────────

    @Test fun `nothing on, nothing to switch off`() {
        assertTrue(OffPlan.of(Service.OFF, Service.OFF, Service.OFF, false, false, false, false, false).nothingOn)
    }

    @Test fun `a connected service is euhome's to switch off, the rest are Android's`() {
        val p = OffPlan.of(block = Service.RUNNING, clock = Service.STALLED, lock = Service.OFF, notifs = true, usage = false, screening = true, contacts = false, dnd = true)
        assertEquals(listOf(OffPlan.Part.BLOCK), p.own)
        assertEquals(listOf(OffPlan.Part.CLOCK, OffPlan.Part.NOTIFS, OffPlan.Part.SCREENING, OffPlan.Part.DND), p.android)
        assertFalse(p.nothingOn)
    }

    @Test fun `the ask names every part, and never claims what only Android can do`() {
        val p = OffPlan.of(Service.RUNNING, Service.RUNNING, Service.RUNNING, true, true, true, true, true)
        val ask = OffPlan.ask(p)
        for (part in OffPlan.Part.entries) assertTrue(part.label, part.label in ask)
        val (mine, androids) = ask.split("Only Android's settings")
        for (part in p.own) { assertTrue(part.label in mine); assertFalse(part.label in androids) }
        for (part in p.android) { assertFalse(part.label in mine); assertTrue(part.label in androids) }
        assertTrue("switched on again" in ask)
    }

    @Test fun `afterwards it says what went and what is left`() {
        val s = OffPlan.said(off = listOf(OffPlan.Part.BLOCK), failed = emptyList(), android = listOf(OffPlan.Part.USAGE, OffPlan.Part.NOTIFS))
        assertTrue("Switched off: App blocking." in s); assertTrue("2 more are still on" in s)
        assertTrue("Android refused" in OffPlan.said(emptyList(), listOf(OffPlan.Part.LOCK), emptyList()))
        assertEquals("Nothing was on.", OffPlan.said(emptyList(), emptyList(), emptyList()))
    }
}
