package com.eumeter.desktop

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.ReminderTicker
import com.eumeter.ui.time.configAfterReminderAnswered
import com.eumeter.ui.time.configWithReminderScheduleDisarmed
import com.eumeter.ui.time.doneReminderEntryUids
import com.eumeter.ui.time.parseReminders
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * PHONE DONE → MERGE → DESKTOP SHOWS IT DONE (Jim, 2026-11-30: "marking
 * a notif reminder done on mobile, never seemed to sync back to desktop
 * that it was done/read/whatever when other stuff did cross over properly
 * in the same time").
 *
 * Two writers on one folder, through the production load/merge. The
 * "phone" writes exactly what the phone's ReminderEngine writes: the
 * firing row (onFired), then the notification's Done (respond) — the
 * answer on that row and the one-off moved to done
 * (configAfterReminderAnswered, the phone's own function).
 */
class ReminderDoneSyncTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("reminder-done-sync").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun hhmm(ms: Long) = java.text.SimpleDateFormat("HH:mm").format(java.util.Date(ms))
    private fun iso(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd").format(java.util.Date(ms))

    /** A dated one-off reminder for [at], made on the desktop. */
    private fun makeReminder(desk: DesktopStore, at: Long): JSONObject = desk.newRow(T.METRICS) {
        put("name", "Bins")
        put("inputType", "REMINDER")
        put("createdAt", System.currentTimeMillis())
        put("isArchived", false)
        put("config", """{"reminderMode":"single","reminders":[{"text":"Bins","anchor":"${hhmm(at)}","once":true,"date":"${iso(at)}","armed":true}]}""")
    }

    /** The phone's onFired: the firing row, the one-off stood down. */
    private fun phoneFires(phone: DesktopStore, metricUid: String, at: Long): String {
        val uid = SyncStamp.reminderFireUid(metricUid, at, "Bins")
        val metric = phone.row(T.METRICS, metricUid)!!
        phone.newRow(T.ENTRIES) {
            // the derived identity, as the phone's logMetricEntry(uid = fireUid) gives it
            put("uid", uid)
            put("timestamp", at); put("metricId", metric.optLong("id")); put("metricUid", metricUid)
            put("valueText", "Bins"); put("note", "🔔 " + hhmm(at))
            put("isSummary", false); put("isReset", false); put("isBackfill", false); put("inRoomOnly", false)
        }
        return uid
    }

    /** The phone's respond (notification Done). */
    private fun phoneDone(phone: DesktopStore, metricUid: String, fireUid: String, at: Long) {
        val now = System.currentTimeMillis()
        phone.editRow(T.ENTRIES, fireUid) { put("valueInt", (now - at) / 1000); put("note", "🔔 ${hhmm(at)} · seen ${hhmm(now)}") }
        val metric = phone.row(T.METRICS, metricUid)!!
        val fired = configWithReminderScheduleDisarmed(metric.optString("config"), 0, 0)!!
        val done = configAfterReminderAnswered(fired, "Bins", at, fireUid, now)!!
        phone.editRow(T.METRICS, metricUid) { put("config", done) }
    }

    private fun DesktopStore.firingRow(uid: String) = row(T.ENTRIES, uid)

    private fun assertDoneOnDesktop(desk: DesktopStore, metricUid: String, fireUid: String) {
        val config = desk.row(T.METRICS, metricUid)!!.optString("config")
        assertTrue("the one-off has left the desktop's set", parseReminders(config).isEmpty())
        assertEquals(setOf(fireUid), doneReminderEntryUids(config))
        assertFalse("the firing is answered on the desktop", desk.firingRow(fireUid)!!.isNull("valueInt"))
    }

    @Test
    fun `phone done reaches the desktop, and the desktop's notification is withdrawn`() {
        val desk = DesktopStore(folder, "desk").also { it.load() }
        val at = (System.currentTimeMillis() / 60_000L - 5) * 60_000L
        val metric = makeReminder(desk, at)
        val metricUid = metric.getString("uid")
        val shown = mutableListOf<String>()
        val ticker = ReminderTicker(desk, notifier = { t, _, _ -> shown += t }, onShown = { _, _ -> })
        // The desktop was running at the moment: it fired too (same uid).
        ticker.tick(at - 30_000L, at + 30_000L)
        assertEquals(listOf("Bins"), shown)

        val phone = DesktopStore(folder, "phone").also { it.load() }
        val fireUid = SyncStamp.reminderFireUid(metricUid, at, "Bins")
        phoneDone(phone, metricUid, fireUid, at)

        desk.load()
        assertDoneOnDesktop(desk, metricUid, fireUid)
        // the notification showing here is done with: withdrawn, dot gone
        assertEquals(listOf(metric.optLong("id")), ticker.answeredElsewhere(mapOf(metric.optLong("id") to fireUid)))
    }

    @Test
    fun `a desktop that slept through it does not undo the phone's done`() {
        val desk = DesktopStore(folder, "desk").also { it.load() }
        val at = (System.currentTimeMillis() / 60_000L - 30) * 60_000L
        val metric = makeReminder(desk, at)
        val metricUid = metric.getString("uid")

        // The phone fires and is answered while the laptop sleeps.
        val phone = DesktopStore(folder, "phone").also { it.load() }
        val fireUid = phoneFires(phone, metricUid, at)
        phoneDone(phone, metricUid, fireUid, at)

        // The laptop wakes: its first tick spans the sleep, BEFORE the
        // phone's rows have been read. It used to write a fresh unanswered
        // firing and the stale set here, stamped newer than the phone's Done.
        val shown = mutableListOf<String>()
        val ticker = ReminderTicker(desk, notifier = { t, _, _ -> shown += t }, onShown = { _, _ -> })
        val wake = System.currentTimeMillis()
        ticker.tick(at - 3_600_000L, wake)
        assertTrue("nothing replayed before the phone's word is in", shown.isEmpty())
        assertEquals(null, desk.firingRow(fireUid))

        // The sync brings the phone's rows; the wait ends.
        desk.load()
        ticker.tick(wake, wake + 4 * 60_000L)
        assertTrue("a nudge answered on the phone never replays here", shown.isEmpty())
        assertDoneOnDesktop(desk, metricUid, fireUid)

        // …and the phone, reading the desktop back, still has it done.
        phone.load()
        assertDoneOnDesktop(phone, metricUid, fireUid)
    }

    @Test
    fun `with no word from elsewhere, a slept-through reminder still fires after the wait`() {
        val desk = DesktopStore(folder, "desk").also { it.load() }
        val at = (System.currentTimeMillis() / 60_000L - 30) * 60_000L
        val metric = makeReminder(desk, at)
        val shown = mutableListOf<String>()
        val ticker = ReminderTicker(desk, notifier = { t, _, _ -> shown += t }, onShown = { _, _ -> })
        val wake = System.currentTimeMillis()
        ticker.tick(at - 3_600_000L, wake)
        assertTrue(shown.isEmpty())
        ticker.tick(wake, wake + 4 * 60_000L)
        assertEquals(listOf("Bins"), shown)
        val fireUid = SyncStamp.reminderFireUid(metric.getString("uid"), at, "Bins")
        assertTrue(desk.firingRow(fireUid) != null)
        // fired and stood down: overdue until marked done, never next year
        val item = parseReminders(desk.row(T.METRICS, metric.getString("uid"))!!.optString("config")).single()
        assertFalse(item.armed)
        assertEquals(null, item.nextAt(System.currentTimeMillis()))
    }

    @Test
    fun `a dated one-off missed while eumeter was closed is caught up`() {
        val desk = DesktopStore(folder, "desk").also { it.load() }
        val at = (System.currentTimeMillis() / 60_000L - 90) * 60_000L
        makeReminder(desk, at)
        val shown = mutableListOf<String>()
        val ticker = ReminderTicker(desk, notifier = { t, _, _ -> shown += t }, onShown = { _, _ -> })
        val start = System.currentTimeMillis()
        // the app's first tick covers only the time since it started
        ticker.tick(start - 30_000L, start)
        assertTrue(shown.isEmpty())
        ticker.tick(start, start + 4 * 60_000L)
        assertEquals(listOf("Bins"), shown)
        // and only once
        ticker.tick(start + 4 * 60_000L, start + 8 * 60_000L)
        assertEquals(1, shown.size)
    }
}
