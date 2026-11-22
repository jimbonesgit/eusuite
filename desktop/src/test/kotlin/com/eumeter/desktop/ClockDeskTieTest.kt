package com.eumeter.desktop

import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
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
 * EUTIME'S STOPWATCH TIE, ANSWERED BY EUMETER DESKTOP (docs/EUTIME.md §8):
 * `clock-metrics` lists the duration and number metrics (and never makes
 * one), `clock-entry` puts a tied run in with its name in the note — never a
 * new metric, never into a metric that is gone — and changes it again by its
 * own uid; `clock-entry-delete` removes one eutime wrote.
 */
class ClockDeskTieTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-clock-tie").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun desk(s: DesktopStore) = ClockDesk(s, DesktopTimers({ listOf(s) }, CoroutineScope(Dispatchers.Unconfined),
        loadRuns = { null }, saveRuns = {}, notifier = { _, _, _ -> }))

    @Test fun `the picker lists the duration and number metrics and never makes one`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        val minutes = Ops.createMetric(s, "Minutes read", "NUMERIC")
        Ops.createMetric(s, "Did it", "BOOLEAN")
        val d = desk(s)
        val list = FamilyClock.MetricChoice.parseList(d.answer(FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))!!
        assertEquals(setOf(reading.getString("uid"), minutes.getString("uid")), list.map { it.uid }.toSet())
        assertEquals(FamilyClock.TYPE_NUMERIC, list.first { it.uid == minutes.getString("uid") }.type)
        // the old ask that made a metric named after the stopwatch: no answer, nothing made (twice: no "Stopwatch (2)" either)
        val before = s.rows(com.eumeter.desktop.model.T.METRICS).size
        assertEquals(null, d.answer(FamilyClock.OP_METRICS, "{\"do\":\"new\",\"name\":\"Stopwatch\"}"))
        assertEquals(null, d.answer(FamilyClock.OP_METRICS, "{\"do\":\"new\"}"))
        assertEquals(before, s.rows(com.eumeter.desktop.model.T.METRICS).size)
        assertFalse(s.rows(com.eumeter.desktop.model.T.METRICS).any { it.optString("name").startsWith("Stopwatch") })
    }

    @Test fun `a run goes into a number metric as minutes, with its tags, and can be changed and deleted`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val minutes = Ops.createMetric(s, "Minutes read", "NUMERIC")
        val uid = minutes.getString("uid")
        val d = desk(s)
        val own = FamilyCapture.entryUid("eutime", "run-1", uid)
        val e = FamilyCapture.Entry(secs = 754, at = 2_000_000L, metricUid = uid, name = "Reading", tags = listOf("evening"), unit = FamilyCapture.UNIT_MINUTES, entry = own)
        assertTrue(FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(e)))!!.ok)
        // sent twice (a reply lost): still one entry
        assertTrue(FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(e)))!!.ok)
        val row = s.entriesOf(uid).single()
        assertEquals(12.57, row.optDouble("valueNumeric"), 0.0001)
        assertEquals("evening", row.optString("tags"))
        // the run edited in eutime: the same entry, changed
        assertTrue(FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(e.copy(secs = 600, at = 3_000_000L, tags = listOf("night")))))!!.ok)
        val changed = s.entriesOf(uid).single()
        assertEquals(10.0, changed.optDouble("valueNumeric"), 0.0001)
        assertEquals(3_000_000L, changed.optLong("timestamp"))
        assertEquals("night", changed.optString("tags"))
        // deleted in eutime: gone from the metric; only an entry eutime wrote can be named
        assertEquals(null, d.answer(FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson("0123456789abcdef0123456789abcdef")))
        assertTrue(FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson(own)))!!.ok)
        assertTrue(s.entriesOf(uid).isEmpty())
        assertEquals("gone", FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson(own)))!!.why)
    }

    @Test fun `a tied run goes in with its name, never anywhere else`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        val uid = reading.getString("uid")
        val d = desk(s)
        val e = FamilyCapture.Entry(secs = 754, at = 2_000_000L, start = 1_200_000L, metricUid = uid, name = "Reading", note = "Reading · 18:02–18:15")
        val ok = FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(e)))
        assertNotNull(ok); assertTrue(ok!!.ok)
        val entry = s.entriesOf(uid).single()
        assertEquals(754L, entry.optLong("valueInt"))
        assertEquals("Reading · 18:02–18:15", entry.optString("note"))
        // a metric that isn't there: "gone", nothing made
        val gone = FamilyClock.parseOk(d.answer(FamilyClock.OP_ENTRY, FamilyClock.entryJson(e.copy(metricUid = "nope"))))!!
        assertFalse(gone.ok)
        assertEquals("gone", gone.why)
        assertEquals(1, s.rows(com.eumeter.desktop.model.T.METRICS).count { it.optString("inputType") == "DURATION" })
    }
}
