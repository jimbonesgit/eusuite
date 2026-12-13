package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AppBlocksTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(s: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), zone).toInstant().toEpochMilli()
    private val t0 = at("2026-11-21T17:00:00")

    private fun block(
        what: AppBlocks.What = AppBlocks.What.BLOCK,
        pkgs: Set<String> = setOf("com.instagram.android", "com.zhiliaoapp.musically"),
        firm: Boolean = true,
        id: String = "b1",
        start: Long = t0,
        end: Long = t0 + 90 * 60_000L,
    ) = AppBlocks.Block(id, "r1", "Evening", what, pkgs, firm, start, end)

    // ── The essentials rule ────────────────────────────────────────────────

    @Test fun essentialsAreNeverBlockedInAnyMode() {
        val essentials = listOf(
            "com.eumeter.app", "com.eumeter.euclock", "com.eumeter.eulock",
            "com.android.phone", "com.google.android.dialer", "com.android.emergency",
            "com.google.android.deskclock", "com.android.systemui",
        )
        for (what in AppBlocks.What.entries) {
            // even when the person ticked them on a block list
            val b = block(what = what, pkgs = essentials.toSet())
            for (p in essentials) assertFalse("$what blocked $p", b.blocks(p, t0 + 1))
        }
    }

    @Test fun theDevicesOwnEssentialsAreNeverBlocked() {
        val b = block(what = AppBlocks.What.ESSENTIALS)
        // a launcher and a keyboard this list could never name
        val device = setOf("com.example.launcher", "com.example.keyboard")
        assertFalse(b.blocks("com.example.launcher", t0 + 1, device))
        assertFalse(b.blocks("com.example.keyboard", t0 + 1, device))
        assertTrue(b.blocks("com.example.game", t0 + 1, device))
    }

    @Test fun eachModeBlocksWhatItSays() {
        val now = t0 + 1
        val list = setOf("com.instagram.android")
        assertTrue(block(AppBlocks.What.BLOCK, list).blocks("com.instagram.android", now))
        assertFalse(block(AppBlocks.What.BLOCK, list).blocks("com.example.maps", now))
        assertFalse(block(AppBlocks.What.ALLOW, list).blocks("com.instagram.android", now))
        assertTrue(block(AppBlocks.What.ALLOW, list).blocks("com.example.maps", now))
        assertTrue(block(AppBlocks.What.ESSENTIALS, emptySet()).blocks("com.example.maps", now))
    }

    @Test fun onlyWhileItRuns() {
        val b = block()
        assertFalse(b.blocks("com.instagram.android", t0 - 1))
        assertTrue(b.blocks("com.instagram.android", t0))
        assertFalse(b.blocks("com.instagram.android", b.endAt))
    }

    // ── When it ends ───────────────────────────────────────────────────────

    @Test fun endForMinutesAndUntilATime() {
        assertEquals(t0 + 45 * 60_000L, AppBlocks.endAt(t0, AppBlocks.Length.FOR, 45, "", zone))
        assertEquals(at("2026-11-21T18:30:00"), AppBlocks.endAt(t0, AppBlocks.Length.UNTIL, 0, "18:30", zone))
        // a time already passed today is tomorrow's
        assertEquals(at("2026-11-22T07:00:00"), AppBlocks.endAt(t0, AppBlocks.Length.UNTIL, 0, "07:00", zone))
        // never longer than a day; nothing for nothing
        assertEquals(t0 + AppBlocks.MAX_MS, AppBlocks.endAt(t0, AppBlocks.Length.FOR, 60 * 48, "", zone))
        assertNull(AppBlocks.endAt(t0, AppBlocks.Length.FOR, 0, "", zone))
        assertNull(AppBlocks.endAt(t0, AppBlocks.Length.UNTIL, 0, "25:00", zone))
    }

    // ── The seam's words ───────────────────────────────────────────────────

    @Test fun aBlockRoundTripsThroughItsJson() {
        val b = block(firm = false).copy(apps = 12, attempts = 3, openedAnyway = 1, endedAt = t0 + 5, endedHow = AppBlocks.END_STOPPED, tzOffsetMin = 60, tzId = "Europe/Berlin")
        assertEquals(b, AppBlocks.parse(AppBlocks.toJson(b).toString()))
        assertEquals(listOf(b, block(id = "b2")), AppBlocks.parseList(AppBlocks.listJson(listOf(b, block(id = "b2")))))
        assertNull(AppBlocks.parse("{}"))
        assertNull(AppBlocks.parse("not json"))
    }

    // ── The book: persistence and reconcile ────────────────────────────────

    @Test fun theSameBlockTwiceIsOne() {
        val book = AppBlocks.Book()
        assertTrue(book.start(block(), t0, apps = 2).ok)
        book.attempt("b1")
        val again = book.start(block(), t0 + 1000)
        assertTrue(again.ok); assertEquals("already", again.why)
        assertEquals(1, book.all().size)
        assertEquals(1, book.get("b1")!!.attempts)   // the re-delivery did not reset it
    }

    @Test fun refusesWhatIsNoBlock() {
        val book = AppBlocks.Book()
        assertFalse(book.start(block(end = t0 - 1, start = t0 - 10), t0).ok)
        assertFalse(book.start(block(end = t0 + AppBlocks.MAX_MS + 1), t0).ok)
        assertFalse(book.start(block(start = t0 + AppBlocks.AHEAD_MS + 60_000, end = t0 + 2 * 3_600_000L), t0).ok)
        assertFalse(book.start(block(pkgs = emptySet()), t0).ok)
        assertTrue(book.start(block(what = AppBlocks.What.ESSENTIALS, pkgs = emptySet()), t0).ok)
    }

    @Test fun aFirmBlockEndsEarlyOnlyAsAnEmergency() {
        val book = AppBlocks.Book()
        book.start(block(firm = true), t0)
        val refused = book.stop("b1", t0 + 60_000)
        assertFalse(refused.ok); assertEquals("firm", refused.why)
        assertNotNull(book.blockerOf("com.instagram.android", t0 + 60_000))
        // the emergency end waits: asked at +60 s, refused until its 60 s have run
        val early = book.stop("b1", t0 + 119_999, emergencyAskedAt = t0 + 60_000)
        assertFalse(early.ok); assertEquals("wait", early.why)
        assertNotNull(book.blockerOf("com.instagram.android", t0 + 119_999))
        val emergency = book.stop("b1", t0 + 120_000, emergencyAskedAt = t0 + 60_000)
        assertTrue(emergency.ok)
        assertEquals(AppBlocks.END_EMERGENCY, book.get("b1")!!.endedHow)
        assertEquals(t0 + 120_000, book.get("b1")!!.endedAt)
        assertNull(book.blockerOf("com.instagram.android", t0 + 130_000))
    }

    @Test fun theEmergencyCountdownCountsWholeSecondsAndEnds() {
        val w = AppBlocks.EmergencyWait(startedAt = t0)
        assertEquals(AppBlocks.EMERGENCY_WAIT_S, w.remaining(t0))
        assertEquals(60, w.remaining(t0 + 1))          // rounded up: never "0 s" while still waiting
        assertEquals(1, w.remaining(t0 + 59_001))
        assertFalse(w.done(t0 + 59_999))
        assertEquals(0, w.remaining(t0 + 60_000))
        assertTrue(w.done(t0 + 60_000))
        assertTrue(AppBlocks.EmergencyWait(t0, 0).done(t0))
    }

    @Test fun aLongerChosenWaitIsCarriedAndHeld() {
        val b = block(firm = true).copy(emergencyWaitS = 15 * 60)
        assertEquals(15 * 60, AppBlocks.parse(AppBlocks.toJson(b).toString())!!.emergencyWaitS)
        val book = AppBlocks.Book()
        book.start(b, t0)
        // a minute is not enough for a 15-minute wait
        assertEquals("wait", book.stop("b1", t0 + 61_000, emergencyAskedAt = t0).why)
        assertTrue(book.stop("b1", t0 + 15 * 60_000L, emergencyAskedAt = t0).ok)
        assertEquals(AppBlocks.END_EMERGENCY, book.get("b1")!!.endedHow)
    }

    @Test fun aGentleBlockNeedsNoWait() {
        val book = AppBlocks.Book()
        book.start(block(firm = false), t0)
        assertTrue(book.stop("b1", t0 + 1000).ok)
        assertEquals(AppBlocks.END_STOPPED, book.get("b1")!!.endedHow)
    }

    @Test fun settingsAreAlwaysOpen() {
        for (what in AppBlocks.What.entries) {
            val b = block(what = what, pkgs = setOf("com.android.settings"))
            assertFalse(b.blocks("com.android.settings", t0 + 1))
        }
    }

    @Test fun letThroughRoundTripsAndCountsHeld() {
        val b = block().copy(through = setOf("g:Family", LetThrough.STARRED))
        val back = AppBlocks.parse(AppBlocks.toJson(b).toString())!!
        assertEquals(setOf("g:Family", LetThrough.STARRED), back.through)
        // off stays off (null), on with nobody stays on (empty)
        assertNull(AppBlocks.parse(AppBlocks.toJson(block()).toString())!!.through)
        assertEquals(emptySet<String>(), AppBlocks.parse(AppBlocks.toJson(block().copy(through = emptySet())).toString())!!.through)

        val book = AppBlocks.Book()
        book.start(b, t0); book.start(block(id = "b2"), t0)
        assertEquals(listOf("b1"), book.quieting(t0 + 1).map { it.id })
        book.heldOne("b1"); book.heldOne("b1")
        book.reconcile(b.endAt)
        assertTrue(book.quieting(b.endAt).isEmpty())
        assertEquals(2, book.get("b1")!!.held)
        assertEquals("2", AppBlocks.subjectFields(AppBlocks.rowOf(book.get("b1")!!).subject)["held"])
        assertNull(AppBlocks.subjectFields(AppBlocks.rowOf(book.get("b2")!!).subject)["held"])
        assertEquals(b.endAt, AppBlocks.Book().also { it.start(b, t0) }.nextEnd(t0))
    }

    @Test fun aGentleBlockEndsWhenAskedAndGivesPasses() {
        val book = AppBlocks.Book()
        book.start(block(firm = false), t0)
        assertTrue(book.openAnyway("b1", "com.instagram.android", t0 + 1000))
        assertNull(book.blockerOf("com.instagram.android", t0 + 2000))
        // the pass runs out
        assertNotNull(book.blockerOf("com.instagram.android", t0 + 1000 + AppBlocks.GENTLE_PASS_MIN * 60_000L))
        assertEquals(1, book.get("b1")!!.openedAnyway)
        assertTrue(book.stop("b1", t0 + 10 * 60_000L).ok)
        assertEquals(AppBlocks.END_STOPPED, book.get("b1")!!.endedHow)
    }

    @Test fun aPassNeverOpensAFirmBlock() {
        val book = AppBlocks.Book()
        book.start(block(firm = true), t0)
        assertFalse(book.openAnyway("b1", "com.instagram.android", t0 + 1000))
        book.start(block(firm = false, id = "g"), t0)
        assertTrue(book.openAnyway("g", "com.instagram.android", t0 + 1000))
        assertEquals("b1", book.blockerOf("com.instagram.android", t0 + 2000)!!.id)
    }

    @Test fun reconcileFinishesAtTheBlocksOwnEndAndSurvivesAReload() {
        val book = AppBlocks.Book()
        book.start(block(), t0)
        book.attempt("b1"); book.attempt("b1")
        // the process dies; a reboot hours later reads the book back
        val back = AppBlocks.Book().apply { load(book.toJson()) }
        assertEquals(book.all(), back.all())
        val ended = back.reconcile(t0 + 5 * 3_600_000L)
        assertEquals(listOf("b1"), ended.map { it.id })
        val b = back.get("b1")!!
        assertEquals(b.endAt, b.endedAt)            // its own end, not the reboot's moment
        assertEquals(AppBlocks.END_TIME, b.endedHow)
        assertEquals(2, b.attempts)
        // a running block is left running
        val running = AppBlocks.Book().apply { start(block(id = "r"), t0) }
        assertTrue(running.reconcile(t0 + 60_000).isEmpty())
        assertEquals(1, running.active(t0 + 60_000).size)
    }

    @Test fun finishedBlocksAreKeptAMonthThenGo() {
        val book = AppBlocks.Book()
        book.start(block(), t0)
        book.reconcile(t0 + 3 * 3_600_000L)
        assertEquals(1, book.all().size)
        book.reconcile(t0 + AppBlocks.KEEP_MS + 4 * 3_600_000L)
        assertTrue(book.all().isEmpty())
    }

    @Test fun overlappingBlocksTheOneEndingLastHolds() {
        val book = AppBlocks.Book()
        book.start(block(id = "short", end = t0 + 30 * 60_000L), t0)
        book.start(block(id = "long", what = AppBlocks.What.ESSENTIALS, pkgs = emptySet(), end = t0 + 120 * 60_000L), t0)
        assertEquals("long", book.blockerOf("com.instagram.android", t0 + 1)!!.id)
        assertEquals("long", book.blockerOf("com.example.maps", t0 + 1)!!.id)
        assertNull(book.blockerOf("com.google.android.dialer", t0 + 1))
    }

    // ── The rows eumeter records ───────────────────────────────────────────

    @Test fun finishedBlocksBecomeOneRawRowEach() {
        val book = AppBlocks.Book()
        book.start(block(firm = false).copy(tzOffsetMin = 60, tzId = "Europe/Berlin"), t0, apps = 2)
        book.attempt("b1")
        assertTrue(book.rows(t0 - 1, t0 + 1).isEmpty())   // still running: no row yet
        book.stop("b1", t0 + 20 * 60_000L)
        val rows = book.rows(t0 - 1, t0 + 1)
        assertEquals(1, rows.size)
        val r = rows.single()
        assertEquals("gentle", r.kind)
        assertEquals(t0, r.start); assertEquals(t0 + 20 * 60_000L, r.end)
        assertEquals(1L, r.value)
        val f = AppBlocks.subjectFields(r.subject)
        assertEquals("r1", f["routine"]); assertEquals("block", f["what"]); assertEquals("2", f["apps"]); assertEquals("stopped", f["ended"])
        // through the shared CSV and back
        assertEquals(rows, UseRows.parse(UseRows.file(rows)))
        // the apps it named never leave euhome
        assertFalse(r.subject.contains("instagram"))
    }

    @Test fun theLineSaysWhatAndUntilWhen() {
        assertEquals("Blocking 12 apps until 18:30", AppBlocks.line(block().copy(apps = 12), "18:30"))
        assertEquals("Allowing only 1 app until 18:30", AppBlocks.line(block(AppBlocks.What.ALLOW, setOf("a")), "18:30"))
        assertEquals("Blocking everything but the essentials until 07:00", AppBlocks.line(block(AppBlocks.What.ESSENTIALS, emptySet()), "07:00"))
    }

    /** H4 (2026-12-07): nothing sent over the seam ends a running block; a gentle one is ended on euhome's own ask. */
    @Test fun `eumeter's block-stop ends no running block - gentle answers ask, firm answers firm as before`() {
        val gentle = block(firm = false)
        val firm = block(firm = true)
        val mid = t0 + 10 * 60_000L
        assertEquals(AppBlocks.WHY_ASK, AppBlocks.seamStopRefusal(gentle, mid))
        assertEquals("firm", AppBlocks.seamStopRefusal(firm, mid))
        // a block the book doesn't know, or one already over, is left to the book's own answer ("unknown", "over")
        assertEquals(null, AppBlocks.seamStopRefusal(null, mid))
        assertEquals(null, AppBlocks.seamStopRefusal(gentle, gentle.endAt))
        assertEquals(null, AppBlocks.seamStopRefusal(gentle.copy(endedAt = mid, endedHow = AppBlocks.END_STOPPED), mid + 1))
        // and the book's own rule is untouched: asked on euhome's page, a gentle block still ends; a firm one still refuses
        val book = AppBlocks.Book()
        book.start(gentle.copy(id = "g"), t0)
        book.start(firm.copy(id = "f"), t0)
        assertTrue(book.stop("g", mid).ok)
        assertEquals("firm", book.stop("f", mid).why)
    }
}
