package com.eumeter.ui.time

import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.metricFormOf
import com.eumeter.ui.model.toConfigJson
import com.eumeter.ui.model.unknownConfigKeysOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.json.JSONObject

/** A timer through the metric editor's form: what the form owns is
 *  written, what the panel's sheet owns rides through untouched. */
class TimerFormTest {

    @Test fun `the form writes the mode, the length and the ring sound`() {
        val cfg = MetricForm(
            name = "Tea", inputType = PanelInputType.TIMER,
            timerMode = TIMER_MODE_COUNTDOWN, timerLength = "3:30", alarmSound = "system",
        ).toConfigJson()
        assertEquals(TIMER_MODE_COUNTDOWN, timerMode(cfg))
        assertEquals(210L, timerSecs(cfg))
        assertEquals("system", JSONObject(cfg).optString("alarmSound"))
    }

    @Test fun `a cleared ring sound is not written`() {
        val cfg = MetricForm(name = "Tea", inputType = PanelInputType.TIMER).toConfigJson()
        assertFalse(JSONObject(cfg).has("alarmSound"))
    }

    @Test fun `kept lengths and the link ride through an editor save`() {
        val stored = configWithTimerLink(
            configWithTimerPresets(configWithTimer(null, TIMER_MODE_COUNTDOWN, 600L), listOf(300L, 900L)),
            "uid-of-a-duration-metric",
        )
        val saved = MetricForm(
            name = "Tea", inputType = PanelInputType.TIMER,
            timerMode = TIMER_MODE_STOPWATCH, timerLength = "10:00",
            unknownConfigKeys = unknownConfigKeysOf(stored),
        ).toConfigJson()
        assertEquals(TIMER_MODE_STOPWATCH, timerMode(saved))
        assertEquals(600L, timerSecs(saved))
        assertEquals(listOf(300L, 900L), timerPresets(saved))
        assertEquals("uid-of-a-duration-metric", timerLink(saved))
    }

    @Test fun `only a countdown needs a length`() {
        assertNotNull(timerFormProblem(TIMER_MODE_COUNTDOWN, "soon"))
        assertNull(timerFormProblem(TIMER_MODE_COUNTDOWN, "25"))
        assertNull(timerFormProblem(TIMER_MODE_STOPWATCH, ""))
    }
}
