package com.eumeter.desktop

import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.ClockDesk
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import com.eumeter.desktop.store.Ops
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * MADE IN EUTIME ⇒ NO HOME TILE UNLESS ASKED (Jim, 2026-11-22: "eutime
 * timers and stopwatches on its own grid shouldn't automatically be forced
 * on home"). A timer made through the clock door, and a quick timer, have no
 * tile in eumeter and carry the mark that keeps every device's "no tile?
 * give it one" repair off them; "Put on home" (the family's pin, said yes to
 * in eumeter) gives a timer its own tile; taking that tile off again leaves
 * the timer where it was.
 */
class ClockDeskHomeTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-clock-home").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun desk(s: DesktopStore) = ClockDesk(s, DesktopTimers({ listOf(s) }, CoroutineScope(Dispatchers.Unconfined),
        loadRuns = { null }, saveRuns = {}, notifier = { _, _, _ -> }))

    /** A record with this computer's own (empty) arrangement, as after its first look at a home. */
    private fun store() = DesktopStore(folder, "desk").also {
        it.load()
        it.adoptLayout(org.json.JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", org.json.JSONArray()).put("panelMetrics", org.json.JSONArray()))
    }

    private fun items(d: ClockDesk) = FamilyClock.Listing.parse(d.answer(FamilyClock.OP_LIST, null))!!.items
    private fun config(s: DesktopStore, uid: String) = s.row(T.METRICS, uid)!!.optString("config")

    @Test fun `a timer made in eutime has no tile, and is marked so no repair gives it one`() {
        val s = store()
        val d = desk(s)
        val uid = FamilyClock.parseOk(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = "Pasta", timerSecs = 600).toJson()))!!.uid!!
        val t = items(d).single { it.uid == uid }
        assertFalse(t.tile)
        assertTrue(FamilyClock.homeUnasked(config(s, uid)))
        // changed from eutime afterwards (its length): still no tile, still marked
        assertTrue(FamilyClock.parseOk(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = uid, kind = FamilyClock.Kind.TIMER, timerSecs = 300).toJson()))!!.ok)
        assertFalse(items(d).single { it.uid == uid }.tile)
        assertTrue(FamilyClock.homeUnasked(config(s, uid)))
    }

    @Test fun `a quick timer has no tile and is marked too`() {
        val s = store()
        val d = desk(s)
        val uid = FamilyClock.parseOk(d.answer(FamilyClock.OP_TIMER, FamilyClock.TimerAct(FamilyClock.Act.QUICK, secs = 60).toJson()))!!.uid!!
        assertFalse(items(d).single { it.uid == uid }.tile)
        assertTrue(FamilyClock.homeUnasked(config(s, uid)))
    }

    @Test fun `put on home gives the timer its own tile, and taking it off leaves the timer`() {
        val s = store()
        val d = desk(s)
        val uid = FamilyClock.parseOk(d.answer(FamilyClock.OP_EDIT, FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = "Pasta", timerSecs = 600).toJson()))!!.uid!!
        val metrics = s.rows(T.METRICS).size
        // the link eutime pins, as it travels (text): eumeter places the metric's own tile, no second metric
        val link = EuLink.parse(FamilyClock.itemLink(uid, "Pasta").format())!!
        assertTrue(ClockDesk.placePinned(s, link, page = 0, drawerUid = null))
        assertEquals(metrics, s.rows(T.METRICS).size)
        assertTrue(items(d).single { it.uid == uid }.tile)
        // the tile comes off again: the timer is still eutime's, live and unarchived
        Ops.removePanelsOf(s, uid)
        val after = items(d).single { it.uid == uid }
        assertFalse(after.tile)
        assertEquals("Pasta", after.name)
        assertNotNull(s.row(T.METRICS, uid))
        assertFalse(s.row(T.METRICS, uid)!!.optBoolean("isArchived"))
    }

    @Test fun `a pin that names nothing of this record is left to be a link tile`() {
        val s = store()
        // a stopwatch (eutime's own, no metric), a timer eumeter doesn't have, another app's link, a non-clock metric
        assertFalse(ClockDesk.placePinned(s, FamilyClock.watchLink("w1", "Reading"), 0, null))
        assertFalse(ClockDesk.placePinned(s, FamilyClock.itemLink("no-such-uid"), 0, null))
        val note = Ops.createMetric(s, "Reading", "DURATION").getString("uid")
        assertFalse(ClockDesk.placePinned(s, FamilyClock.itemLink(note), 0, null))
        assertFalse(ClockDesk.placePinned(s, EuLink("eumessages", "item", note), 0, null))
        assertTrue(s.ownLayoutOrRoom()?.optJSONArray("panelMetrics")?.length() ?: 0 == 0)
    }

    @Test fun `a timer made in eumeter itself is not marked`() {
        val s = store()
        val own = Ops.createMetric(s, "Tea", "TIMER").getString("uid")
        assertFalse(FamilyClock.homeUnasked(s.row(T.METRICS, own)?.optString("config")))
    }
}
