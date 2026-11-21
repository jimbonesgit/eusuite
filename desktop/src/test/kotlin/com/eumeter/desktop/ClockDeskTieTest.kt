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
 * EUCLOCK'S STOPWATCH TIE, ANSWERED BY EUMETER DESKTOP (docs/EUCLOCK.md §8):
 * `clock-metrics` lists the duration metrics (and makes one), `clock-entry`
 * puts a tied run in with its name in the note — never a new metric, never
 * into a metric that is gone.
 */
class ClockDeskTieTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-clock-tie").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun desk(s: DesktopStore) = ClockDesk(s, DesktopTimers({ listOf(s) }, CoroutineScope(Dispatchers.Unconfined),
        loadRuns = { null }, saveRuns = {}, notifier = { _, _, _ -> }))

    @Test fun `the picker lists duration metrics only and can make one`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val reading = Ops.createMetric(s, "Reading", "DURATION")
        Ops.createMetric(s, "Mood", "NUMERIC")
        val d = desk(s)
        val list = FamilyClock.MetricChoice.parseList(d.answer(FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))!!
        assertEquals(listOf(reading.getString("uid")), list.map { it.uid })
        val made = FamilyClock.MetricChoice.parseList(d.answer(FamilyClock.OP_METRICS, FamilyClock.MetricsAsk("Piano").toJson()))!!.single()
        assertEquals("Piano", made.name)
        assertEquals(2, FamilyClock.MetricChoice.parseList(d.answer(FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))!!.size)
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
