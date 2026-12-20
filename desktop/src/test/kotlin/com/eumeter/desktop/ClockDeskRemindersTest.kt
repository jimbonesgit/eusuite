package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.RemindersAct
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.ClockDesk
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.reminder.FamilyReminderPage
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A REMINDER TAPPED IN eucalendar OR eutime (Jim, 2026-12-20), as eumeter
 * desktop answers it (`clock-reminders`): the whole set with what came of the
 * past ones, and every act of eumeter's own manager on it.
 */
class ClockDeskRemindersTest {
    private lateinit var folder: File
    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-clock-reminders").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun desk(s: DesktopStore) = ClockDesk(s, DesktopTimers({ listOf(s) }, CoroutineScope(Dispatchers.Unconfined), loadRuns = { null }, saveRuns = {}, notifier = { _, _, _ -> }))
    private fun store() = DesktopStore(folder, "desk").also { it.load() }
    private fun ask(d: ClockDesk, a: RemindersAct) = FamilyClock.RemindersPage.parse(d.answer(FamilyClock.OP_REMINDERS, a.toJson()))!!
    private fun words(p: FamilyClock.RemindersPage) = parseReminderEditItems("""{"reminders":${p.reminders}}""").map { it.text }

    private fun house(s: DesktopStore, vararg items: ReminderEditItem, mode: String = "manager"): String {
        val m = Ops.createMetric(s, "House", "REMINDER")
        s.editRow(T.METRICS, m.getString("uid")) { put("config", JSONObject().put("reminderMode", mode).put("reminders", remindersToJson(items.toList())).toString()) }
        return m.getString("uid")
    }

    @Test fun `the page brings every reminder and what came of the past ones`() {
        val s = store(); val d = desk(s)
        val uid = house(s, ReminderEditItem("Take the bins out", schedule = AlarmEditItem(type = "daily", time = "09:00")), ReminderEditItem("Post the letter"))
        val m = s.row(T.METRICS, uid)!!
        Ops.logEntry(s, m, valueText = "Take the bins out", note = "🔔 09:00", timestamp = 1_000L)
        Ops.logEntry(s, m, valueText = "Take the bins out", valueInt = 240, note = "🔔 09:00 · seen 09:04\nrain", timestamp = 2_000L)
        val p = ask(d, RemindersAct(uid))
        assertTrue(p.ok); assertEquals("House", p.name); assertFalse(p.single)
        assertEquals(listOf("Take the bins out", "Post the letter"), words(p))
        assertEquals(listOf(2_000L, 1_000L), p.history.map { it.at })
        assertEquals(240L, p.history[0].secs); assertNull(p.history[1].secs)
        assertEquals("gone", ask(d, RemindersAct("no-such")).why)
        val other = Ops.createMetric(s, "Weight", "NUMERIC").getString("uid")
        assertEquals("only a reminder's metric is ever read this way", "gone", ask(d, RemindersAct(other)).why)
    }

    @Test fun `done takes it off, writes it down, and it can be brought back`() {
        val s = store(); val d = desk(s)
        val uid = house(s, ReminderEditItem("Take the bins out"), ReminderEditItem("Post the letter"))
        val p = ask(d, RemindersAct(uid, "done", index = 0, text = "Post the letter", entry = "e-1"))
        assertEquals("the one that says so, not the one at that place", listOf("Take the bins out"), words(p))
        assertEquals("Post the letter", p.history.single().text); assertTrue(p.history.single().restorable)
        val back = ask(d, RemindersAct(uid, "restore", entry = "e-1"))
        assertEquals(setOf("Take the bins out", "Post the letter"), words(back).toSet())
        assertEquals(emptyList<FamilyClock.Happened>(), back.history)
    }

    @Test fun `a past ring is answered and noted, and one that is no more is said`() {
        val s = store(); val d = desk(s)
        val uid = house(s, ReminderEditItem("Take the bins out", schedule = AlarmEditItem(type = "daily", time = "09:00")))
        val e = Ops.logEntry(s, s.row(T.METRICS, uid)!!, valueText = "Take the bins out", note = "🔔 09:00", timestamp = System.currentTimeMillis() - 60_000L).getString("uid")
        assertTrue(ask(d, RemindersAct(uid, "answer", entry = e)).history.single().secs != null)
        assertTrue(ask(d, RemindersAct(uid, "note", entry = e, text = "both bins")).history.single().note.endsWith("\nboth bins"))
        assertEquals(listOf("Take the bins out"), words(ask(d, RemindersAct(uid))))
        val late = ask(d, RemindersAct(uid, "arm", index = 0, text = "Something else", on = false))
        assertFalse(late.ok); assertEquals("moved", late.why)
        assertTrue(s.row(T.ENTRIES, e)!!.isLive)
    }

    @Test fun `a single reminder is renamed with its words, a name the person gave stays`() {
        val s = store(); val d = desk(s)
        val uid = house(s, ReminderEditItem("Call Anna"), mode = "single")
        s.editRow(T.METRICS, uid) { put("name", "Call Anna") }
        fun arr(t: String) = remindersToJson(listOf(ReminderEditItem(t))).toString()
        assertEquals("Call Anna and Bo", ask(d, RemindersAct(uid, "set", base = arr("Call Anna"), items = arr("Call Anna and Bo"))).name)
        s.editRow(T.METRICS, uid) { put("name", "Family") }
        assertEquals("Family", ask(d, RemindersAct(uid, "set", base = arr("Call Anna and Bo"), items = arr("Call Bo"))).name)
    }

    /** The page itself, drawn over this desk. SHOT_DIR keeps the pictures (made-up reminders). */
    @Test fun `the page shows the tapped reminder's words and time, and draws whole`() {
        val s = store(); val d = desk(s)
        val now = System.currentTimeMillis()
        val uid = house(s,
            ReminderEditItem("Take the bins out: green one this week, the code for the gate is on the fridge", schedule = AlarmEditItem(type = "weekly", time = "19:30", weekdays = listOf("SUN", "WED"))),
            ReminderEditItem("Post the letter to the council"), ReminderEditItem("Drink water", schedule = AlarmEditItem(type = "interval", everyValue = "2", everyUnit = "hours")))
        val m = s.row(T.METRICS, uid)!!
        for (i in 1..4) Ops.logEntry(s, m, valueText = "Drink water", valueInt = if (i == 2) null else 60L * i, note = "🔔 1$i:00", timestamp = now - i * 7_200_000L)
        Ops.logEntry(s, m, valueText = "Take the bins out: green one this week, the code for the gate is on the fridge", valueInt = 720, note = "🔔 19:30 · seen 19:42\nboth bins", timestamp = now - 3 * 86_400_000L)
        Ops.logEntry(s, m, valueText = "Ring the plumber", valueInt = 0, note = "✓ done 09:10", timestamp = now - 4 * 86_400_000L)
        for ((name, w) in listOf("phone" to 420, "desk" to 900)) {
            val scene = ImageComposeScene(width = w, height = 1500, density = Density(1f)) {
                com.eumeter.look.EuFamily(true) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                            FamilyReminderPage(uid, 0, "Take the bins out: green one this week, the code for the gate is on the fridge", null, { ask(d, it) }, {}, {}, {})
                        }
                    }
                }
            }
            try {
                for (i in 0..40) { Thread.sleep(25); scene.render(i * 25_000_000L).close() }
                val png = scene.render(1_100_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                assertTrue(png.size > 20_000)
                System.getenv("SHOT_DIR")?.let { File(it, "reminder-$name.png").writeBytes(png) }
            } finally { scene.close() }
        }
    }
}
