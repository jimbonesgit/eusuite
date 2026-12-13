package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.ReminderTicker
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.util.AlarmEditItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/** An alarm turned off on the phone takes its note down on the desktop once that has synced in
 *  (Jim, 2026-12-09: "an alarm that i cleared on mobile still up on desktop"). */
class AlarmNoteClearedTest {
    private fun hhmm(ms: Long) = java.text.SimpleDateFormat("HH:mm").format(java.util.Date(ms))

    private class Case(val store: DesktopStore, val metric: org.json.JSONObject, val at: Long, val shown: MutableMap<Long, Long>, val ticker: ReminderTicker)

    private fun case(): Case {
        val s = DesktopStore(Files.createTempDirectory("alarm").toFile(), "w").also { it.load() }
        val at = (System.currentTimeMillis() / 60_000L + 2) * 60_000L
        val m = Ops.saveMetricForm(s, MetricForm(inputType = PanelInputType.ALARM, alarmItems = listOf(AlarmEditItem(type = "daily", time = hhmm(at)))))
        val shown = mutableMapOf<Long, Long>()
        return Case(s, m, at, shown, ReminderTicker(s, notifier = { _, _, _ -> }, onShown = { _, _ -> }, onAlarmShown = { id, ring -> shown[id] = ring }))
    }

    /** The phone's one entry for a ring: stamped when it fired, written when it was turned off. */
    private fun phoneAnswers(c: Case, firedAt: Long) = c.store.newRow(T.ENTRIES) {
        put("uid", "phone-ring-$firedAt")
        put("timestamp", firedAt)
        put("metricId", c.metric.optLong("id"))
        put("metricUid", c.metric.optString("uid"))
        put("valueInt", 12L)
        put("valueText", "off")
        put("isSummary", false); put("isReset", false); put("isBackfill", false); put("inRoomOnly", false)
    }

    @Test fun `the note stays until the phone's answer is here, then goes`() {
        val c = case()
        assertEquals(1, c.ticker.tickAlarms(c.at - 30_000L, c.at + 30_000L))
        assertEquals(mapOf(c.metric.optLong("id") to c.at), c.shown)
        assertEquals(emptyList<Long>(), c.ticker.alarmsAnsweredElsewhere(c.shown))
        phoneAnswers(c, c.at + 2_000L)
        assertEquals(listOf(c.metric.optLong("id")), c.ticker.alarmsAnsweredElsewhere(c.shown))
    }

    @Test fun `yesterday's entry does not take today's note down`() {
        val c = case()
        phoneAnswers(c, c.at - 24 * 3_600_000L)
        assertEquals(1, c.ticker.tickAlarms(c.at - 30_000L, c.at + 30_000L))
        assertEquals(emptyList<Long>(), c.ticker.alarmsAnsweredElsewhere(c.shown))
    }

    @Test fun `already turned off on the phone - no note at all`() {
        val c = case()
        phoneAnswers(c, c.at - 1_000L)       // the phone fired a second early, was turned off and synced before this tick
        assertEquals(0, c.ticker.tickAlarms(c.at - 30_000L, c.at + 30_000L))
        assertEquals(emptyMap<Long, Long>(), c.shown)
    }

    @Test fun `an alarm archived meanwhile takes its note with it`() {
        val c = case()
        c.ticker.tickAlarms(c.at - 30_000L, c.at + 30_000L)
        Ops.setMetricArchived(c.store, c.metric, true)
        assertEquals(listOf(c.metric.optLong("id")), c.ticker.alarmsAnsweredElsewhere(c.shown))
    }
}
