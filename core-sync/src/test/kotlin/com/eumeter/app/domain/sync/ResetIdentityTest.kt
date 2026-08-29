package com.eumeter.app.domain.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RESETS MUST CONVERGE BY THEMSELVES — INCLUDING ACROSS TIMEZONES.
 *
 * A period reset is not a user action; it is a DERIVED fact. Every device
 * carrying a metric works out the same boundary from settings they all
 * share, and each writes its own reset row with no coordination. That is
 * only safe if those rows are recognised as THE SAME ROW — otherwise one
 * boundary becomes N rows across N devices, growing every sync and worse
 * in a shared room where several people's devices reset the same metric.
 *
 * The hard part is that the boundary INSTANT differs per zone. "04:00"
 * means 04:00 where you are, so identity cannot come from the instant —
 * see [SyncStamp.periodLabel] for why no rounding of the instant can work.
 * It comes from the local calendar date instead, which every device agrees
 * on because it is what the setting means to the person who chose it.
 */
class ResetIdentityTest {

    private val H = 3_600_000L
    private val DAY = 24 * H

    /** UTC offsets in minutes, from the far west to the far east — the real
     *  inhabited range, half-hour and quarter-hour zones included. */
    private val ALL_ZONES = listOf(
        -720, -660, -600, -570, -540, -480, -420, -360, -300, -240, -210,
        -180, -120, -60, 0, 60, 120, 180, 210, 240, 270, 300, 330, 345,
        360, 390, 420, 480, 525, 540, 570, 600, 630, 660, 720, 765, 780, 840,
    )

    /** The instant a device at [offMin] crosses [anchorHour] on UTC day [day]. */
    private fun boundaryAt(day: Long, anchorHour: Long, offMin: Int): Long =
        day * DAY + anchorHour * H - offMin * 60_000L

    private fun resetRow(metricUid: String, boundaryMs: Long, offMin: Int, localId: Long) =
        JSONObject().apply {
            put("id", localId)
            put("metricId", 7)
            put("timestamp", boundaryMs)
            put("isReset", true)
            put("uid", SyncStamp.resetUid(metricUid, boundaryMs, offMin))
            put("updatedAt", 1000L)
        }

    // ── The identity itself ─────────────────────────────────────────────

    @Test fun `same metric, same day, same identity`() {
        val a = SyncStamp.resetUid("m", boundaryAt(20000, 4, 0), 0)
        val b = SyncStamp.resetUid("m", boundaryAt(20000, 4, 0), 0)
        assertEquals(a, b)
    }

    @Test fun `reset uids are recognisable and ordinary ones are not`() {
        assertTrue(SyncStamp.isResetUid(SyncStamp.resetUid("m", 1L, 0)))
        assertTrue(!SyncStamp.isResetUid(SyncStamp.newUid()))
    }

    @Test fun `two metrics resetting together stay separate`() {
        val t = boundaryAt(20000, 4, 0)
        assertTrue(SyncStamp.resetUid("a", t, 0) != SyncStamp.resetUid("b", t, 0))
    }

    // ── EVERY zone on earth, EVERY anchor hour ──────────────────────────

    @Test
    fun `one logical day is one reset in every zone, for every anchor`() {
        // The property the old UTC-day label silently failed: zones span 26
        // hours while a day is 24, so any labelling of the INSTANT breaks
        // for pairs more than ~12h apart. This must hold everywhere.
        for (anchor in 0L until 24L) {
            val uids = ALL_ZONES.map { off ->
                SyncStamp.resetUid("m", boundaryAt(20000, anchor, off), off)
            }.toSet()
            assertEquals(
                "anchor ${anchor}:00 must be ONE reset across every zone, got ${uids.size}",
                1, uids.size,
            )
        }
    }

    @Test
    fun `consecutive days stay distinct in every zone, for every anchor`() {
        for (anchor in 0L until 24L) {
            for (off in ALL_ZONES) {
                val today = SyncStamp.resetUid("m", boundaryAt(20000, anchor, off), off)
                val tomorrow = SyncStamp.resetUid("m", boundaryAt(20001, anchor, off), off)
                assertTrue(
                    "anchor ${anchor}:00 at offset $off must separate consecutive days",
                    today != tomorrow,
                )
            }
        }
    }

    @Test
    fun `a week of daily boundaries is seven resets, in the hardest zones`() {
        for (off in listOf(-720, 0, 840)) {
            val uids = (0L until 7L).map {
                SyncStamp.resetUid("m", boundaryAt(20000 + it, 4, off), off)
            }.toSet()
            assertEquals("offset $off must give 7 distinct days", 7, uids.size)
        }
    }

    @Test
    fun `the far east and far west agree — the pair the old scheme broke`() {
        // Auckland (+13) and Hawaii (-10): 23 hours apart. Under a UTC-day
        // label these landed on different days and duplicated forever.
        val auckland = 780
        val hawaii = -600
        assertEquals(
            SyncStamp.resetUid("m", boundaryAt(20000, 4, auckland), auckland),
            SyncStamp.resetUid("m", boundaryAt(20000, 4, hawaii), hawaii),
        )
    }

    // ── The scenarios Jim named ───────────────────────────────────────

    @Test
    fun `person flies with their phone while the desktop stays home`() {
        // Phone crosses the boundary in Tokyo; desktop crosses the SAME
        // day's boundary at home in London. One reset, not two.
        val home = 0
        val away = 540 // Tokyo
        val desktop = SyncStamp.resetUid("m", boundaryAt(20000, 4, home), home)
        val phone = SyncStamp.resetUid("m", boundaryAt(20000, 4, away), away)
        assertEquals("travelling must not fork the record", desktop, phone)
    }

    @Test
    fun `two people in a shared room, different countries, one reset`() {
        // Berlin and São Paulo both carry the room's metric. Each device
        // resets on its own local morning; the room must hold one boundary.
        val berlin = 120
        val saoPaulo = -180
        val delhi = 330 // and a third, on a half-hour offset
        val uids = setOf(
            SyncStamp.resetUid("room-metric", boundaryAt(20000, 4, berlin), berlin),
            SyncStamp.resetUid("room-metric", boundaryAt(20000, 4, saoPaulo), saoPaulo),
            SyncStamp.resetUid("room-metric", boundaryAt(20000, 4, delhi), delhi),
        )
        assertEquals("a shared room must not multiply resets per member", 1, uids.size)
    }

    @Test
    fun `a laptop and a phone in different zones agree`() {
        val laptop = -300 // New York
        val phone = 60 // Paris
        assertEquals(
            SyncStamp.resetUid("m", boundaryAt(20000, 4, laptop), laptop),
            SyncStamp.resetUid("m", boundaryAt(20000, 4, phone), phone),
        )
    }

    @Test
    fun `moving zone mid-period does not re-fire the reset already written`() {
        // The device wrote today's reset at home, then flew. Later that
        // same local day it recomputes — from the NEW zone — and must
        // arrive at the identity it already has, or it writes a second one.
        val before = 0
        val after = 540
        val boundaryHome = boundaryAt(20000, 4, before)
        // Same calendar day, now computed in the new zone.
        val boundaryAway = boundaryAt(20000, 4, after)
        assertEquals(
            SyncStamp.resetUid("m", boundaryHome, before),
            SyncStamp.resetUid("m", boundaryAway, after),
        )
    }

    @Test
    fun `crossing the date line does not skip or double a day`() {
        // Auckland (+13) to Honolulu (-10) is a calendar day backwards.
        // Each LOCAL day must still be its own reset — never merged, never
        // duplicated.
        val nz = 780
        val hi = -600
        val dayA = SyncStamp.resetUid("m", boundaryAt(20000, 4, nz), nz)
        val dayB = SyncStamp.resetUid("m", boundaryAt(20001, 4, hi), hi)
        assertTrue("two different local days remain two resets", dayA != dayB)
    }

    @Test
    fun `a DST shift keeps the day's identity`() {
        // Spring forward: the same calendar day, an hour of offset apart.
        val winter = 0
        val summer = 60
        assertEquals(
            SyncStamp.resetUid("m", boundaryAt(20000, 4, winter), winter),
            SyncStamp.resetUid("m", boundaryAt(20000, 4, summer), summer),
        )
    }

    // ── Through the merge engine ────────────────────────────────────────

    @Test
    fun `three devices in three zones collapse to one row`() {
        val zones = listOf(-300, 0, 540)
        val rows = zones.mapIndexed { i, off ->
            resetRow("m", boundaryAt(20000, 4, off), off, localId = i.toLong())
        }
        val plan = IngestPlanner
            .plan(mapOf("metricEntries" to rows), emptyMap())
            .tables.first { it.table == "metricEntries" }
        assertEquals("three zones, one boundary, one row", 1, plan.inserts.size)
    }

    @Test
    fun `a reset already present is never inserted again`() {
        val off = 0
        val boundary = boundaryAt(20000, 4, off)
        val foreign = resetRow("m", boundary, off, localId = 41)
        val local = listOf(
            IngestPlanner.LocalRow(
                id = 9,
                uid = SyncStamp.resetUid("m", boundary, off),
                updatedAt = 900L,
                legacyKey = "x",
            ),
        )
        val plan = IngestPlanner
            .plan(mapOf("metricEntries" to listOf(foreign)), mapOf("metricEntries" to local))
            .tables.first { it.table == "metricEntries" }
        assertTrue("must not duplicate", plan.inserts.isEmpty())
    }

    @Test
    fun `a device that missed boundaries does not fight one that did not`() {
        // Offline three days, so it writes only the newest boundary; the
        // awake device wrote each day's. Shared day collapses, missed days
        // are simply new rows.
        val off = 0
        val shared = boundaryAt(20000, 4, off)
        val earlier = boundaryAt(19999, 4, off)
        val rows = listOf(
            resetRow("m", shared, off, 5),
            resetRow("m", shared, off, 77),
            resetRow("m", earlier, off, 78),
        )
        val plan = IngestPlanner
            .plan(mapOf("metricEntries" to rows), emptyMap())
            .tables.first { it.table == "metricEntries" }
        assertEquals(2, plan.inserts.size)
    }

    @Test
    fun `an automatic boundary is withdrawable but a submit is not`() {
        // Withdrawing boundaries when a metric stops resetting must only
        // touch rows this mechanism wrote. A standing note's "submit" also
        // writes an isReset row, but that is a deliberate user act.
        assertTrue(SyncStamp.isResetUid(SyncStamp.resetUid("m", 1L, 0)))
        assertTrue(!SyncStamp.isResetUid(SyncStamp.newUid()))
    }
}
