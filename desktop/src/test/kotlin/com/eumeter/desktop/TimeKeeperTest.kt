package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimeKeeper
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Timers and stopwatches on the desktop.
 *
 * The arithmetic is pinned in :ui-core (TimeRunTest); what these cover is the
 * machinery around it — that a run survives the app closing, that stopping
 * writes the right entry, and above all that a countdown which finished while
 * the app was shut is recorded at the moment it ACTUALLY finished.
 *
 * The clock is injected, so none of this waits on real time.
 */
class TimeKeeperTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore
    private var now = 1_700_000_000_000L
    private var persisted: String? = null
    private val min = 60_000L

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-timekeeper").toFile()
        store = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        store.load()
        persisted = null
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    /** A keeper on a fake clock and a fake preferences slot. */
    private fun keeper() = DesktopTimeKeeper(
        store = store,
        scope = CoroutineScope(Dispatchers.Unconfined),
        nowMs = { now },
        loadRuns = { persisted },
        saveRuns = { persisted = it },
    )

    private fun durationMetric(name: String = "Focus"): JSONObject =
        Ops.saveMetricForm(store, MetricForm(name = name, inputType = PanelInputType.DURATION))

    private fun entries() = store.rows("metricEntries").filter { !it.has("deletedAt") }

    // ── Stopwatch ───────────────────────────────────────────────────────────

    @Test fun `stopping a stopwatch records what it ran for`() {
        val metric = durationMetric()
        val k = keeper()
        k.start(metric.optLong("id"), targetMs = null)
        now += 7 * min
        k.stopAndLog(metric.optLong("id"))

        val entry = entries().single()
        assertEquals(7 * 60L, entry.optLong("valueInt"))
        assertEquals(metric.optString("uid"), entry.optString("metricUid"))
    }

    @Test fun `a pause is not run time`() {
        val metric = durationMetric()
        val k = keeper()
        val id = metric.optLong("id")
        k.start(id, null)
        now += 2 * min
        k.pause(id)
        now += 30 * min          // away from the desk
        k.resume(id)
        now += 3 * min
        k.stopAndLog(id)

        assertEquals("five minutes of work, not thirty-five", 5 * 60L,
            entries().single().optLong("valueInt"))
    }

    @Test fun `discarding records nothing`() {
        val metric = durationMetric()
        val k = keeper()
        k.start(metric.optLong("id"), null)
        now += 10 * min
        k.discard(metric.optLong("id"))

        assertTrue(entries().isEmpty())
        assertTrue(k.runs.value.isEmpty())
    }

    @Test fun `stopping a run that is not running does nothing`() {
        assertNull(keeper().stopAndLog(999L))
        assertTrue(entries().isEmpty())
    }

    @Test fun `a numeric metric timed with a stopwatch records a number`() {
        val metric = Ops.saveMetricForm(
            store,
            MetricForm(name = "Practice", inputType = PanelInputType.NUMERIC, allowDecimals = true),
        )
        val k = keeper()
        k.start(metric.optLong("id"), null)
        now += 2 * min
        k.stopAndLog(metric.optLong("id"))

        assertEquals(120.0, entries().single().optDouble("valueNumeric"), 0.001)
    }

    // ── Countdown ───────────────────────────────────────────────────────────

    @Test fun `a countdown settles once it is due`() {
        val metric = durationMetric()
        val k = keeper()
        k.start(metric.optLong("id"), targetMs = 25 * min)

        now += 24 * min
        assertTrue("not yet", k.settleDue().isEmpty())

        now += 1 * min
        assertEquals(listOf(metric.optLong("id")), k.settleDue())
        assertEquals(25 * 60L, entries().single().optLong("valueInt"))
    }

    @Test fun `a countdown records its FULL length, not the moment noticed`() {
        val metric = durationMetric()
        val k = keeper()
        k.start(metric.optLong("id"), targetMs = 5 * min)
        now += 90 * min   // nobody looked for an hour and a half
        k.settleDue()

        assertEquals("a 5-minute timer records 5 minutes", 5 * 60L,
            entries().single().optLong("valueInt"))
    }

    @Test fun `a countdown that finished while the app was shut is stamped when it finished`() {
        val metric = durationMetric()
        val startedAt = now
        keeper().start(metric.optLong("id"), targetMs = 10 * min)

        // The app closes. Two hours later it opens again.
        now += 120 * min
        val reopened = keeper()
        reopened.restore()

        val entry = entries().single()
        assertEquals(
            "the record says when it happened, not when we noticed",
            startedAt + 10 * min, entry.optLong("timestamp"),
        )
    }

    @Test fun `a finished countdown is announced once and can be cleared`() {
        val metric = durationMetric()
        val k = keeper()
        k.start(metric.optLong("id"), targetMs = min)
        now += 2 * min
        k.settleDue()

        assertEquals(listOf(metric.optLong("id")), k.finished.value)
        k.clearFinished(metric.optLong("id"))
        assertTrue(k.finished.value.isEmpty())
    }

    @Test fun `pausing a countdown delays when it comes due`() {
        val metric = durationMetric()
        val k = keeper()
        val id = metric.optLong("id")
        k.start(id, targetMs = 10 * min)
        now += 2 * min
        k.pause(id)
        now += 60 * min
        k.resume(id)

        now += 7 * min
        assertTrue("eight of ten minutes run", k.settleDue().isEmpty())
        now += 1 * min
        assertEquals(listOf(id), k.settleDue())
    }

    // ── Surviving a restart ─────────────────────────────────────────────────

    @Test fun `a stopwatch keeps counting across a restart`() {
        val metric = durationMetric()
        val id = metric.optLong("id")
        keeper().start(id, null)

        now += 45 * min
        val reopened = keeper()
        reopened.restore()

        assertEquals("the run is still there", 1, reopened.runs.value.size)
        reopened.stopAndLog(id)
        assertEquals(45 * 60L, entries().single().optLong("valueInt"))
    }

    @Test fun `a paused run comes back paused`() {
        val metric = durationMetric()
        val id = metric.optLong("id")
        val k = keeper()
        k.start(id, null)
        now += 5 * min
        k.pause(id)

        now += 60 * min
        val reopened = keeper()
        reopened.restore()

        assertTrue(reopened.runs.value.getValue(id).pauseStartedAt != null)
        reopened.stopAndLog(id)
        assertEquals("still five minutes, an hour later", 5 * 60L,
            entries().single().optLong("valueInt"))
    }

    @Test fun `restoring with nothing stored is fine`() {
        val k = keeper()
        k.restore()
        assertTrue(k.runs.value.isEmpty())
        assertTrue(entries().isEmpty())
    }

    @Test fun `a run against a metric that no longer exists records nothing`() {
        val metric = durationMetric()
        val id = metric.optLong("id")
        val k = keeper()
        k.start(id, null)
        store.tombstone("metrics", metric.optString("uid"))
        now += 5 * min

        assertNull("nothing to record against", k.stopAndLog(id))
        assertTrue(entries().isEmpty())
    }
}
