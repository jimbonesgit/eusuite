package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.ReminderTicker
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/** A single reminder made the way the editor makes it must fire (Jim,
 *  2026-10-02: "neither phone nor desktop gave a notification"). */
class SingleReminderFiresTest {
    private fun hhmm(ms: Long) = java.text.SimpleDateFormat("HH:mm").format(java.util.Date(ms))

    private fun fireCount(text: String) : Int {
        val s = DesktopStore(Files.createTempDirectory("fire").toFile(), "w").also { it.load() }
        // Two minutes ahead, on the minute — what typing "5pm" gives.
        val at = (System.currentTimeMillis() / 60_000L + 2) * 60_000L
        val m = Ops.saveMetricForm(s, MetricForm(
            inputType = PanelInputType.REMINDER, reminderMode = "single",
            reminderItems = listOf(ReminderEditItem(text = text, schedule = AlarmEditItem(type = "once", time = hhmm(at)))),
        ))
        val shown = mutableListOf<String>()
        val fired = ReminderTicker(s, notifier = { title, _, _ -> shown += title }, onShown = { _, _ -> }).tick(at - 30_000L, at + 30_000L)
        assertEquals(1, s.entriesOf(m.optString("uid")).size)
        assertEquals(listOf(text.ifBlank { "Reminder " + hhmm(at) }), shown)
        return fired
    }

    @Test fun `with words`() = assertEquals(1, fireCount("call mom"))
    @Test fun `without words`() = assertEquals(1, fireCount(""))
}
