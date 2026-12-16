package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.common.FamilyClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only what eutime made unasked is cleared away, never a metric of the person's own. */
class ClearForcedClockMetricsTest {
    private val then = 1_795_300_000_000L // 2026-11-21
    private fun watch(name: String, config: String? = null, at: Long = then) =
        Metric(name = name, inputType = Metric.InputType.DURATION, config = config, createdAt = at)

    private fun forced(m: Metric) = ClearForcedClockMetricsUseCase.isForced(m)

    @Test fun `the stopwatch metrics eutime made`() {
        listOf("Stopwatch", "Stopwatch (2)", "Stopwatch ·2", "Stopwatch ·13").forEach { assertTrue(it, forced(watch(it))) }
        assertTrue(forced(watch("Stopwatch", "{}")))
    }

    @Test fun `the person's own are left`() {
        assertFalse(forced(watch("Stopwatch laps")))
        assertFalse(forced(watch("Running")))
        assertFalse(forced(watch("Stopwatch", """{"drawerUid":"d1"}""")))
        assertFalse(forced(watch("Stopwatch", at = 1_700_000_000_000L)))
        assertFalse(forced(watch("Stopwatch").copy(completeColorHex = "#FF0000")))
        assertFalse(forced(watch("Stopwatch").copy(inputType = Metric.InputType.NUMERIC)))
    }

    @Test fun `a quick timer by its mark and its name`() {
        val quick = """{"timerMode":"countdown","timerSecs":60,"${FamilyClock.QUICK_KEY}":true}"""
        assertTrue(forced(Metric(name = "Quick timer", inputType = Metric.InputType.TIMER, config = quick)))
        assertTrue(forced(Metric(name = "Quick timer (2)", inputType = Metric.InputType.TIMER, config = quick)))
        assertFalse(forced(Metric(name = "Eggs", inputType = Metric.InputType.TIMER, config = quick)))
        assertFalse(forced(Metric(name = "Quick timer", inputType = Metric.InputType.TIMER, config = """{"timerSecs":60}""")))
    }
}
