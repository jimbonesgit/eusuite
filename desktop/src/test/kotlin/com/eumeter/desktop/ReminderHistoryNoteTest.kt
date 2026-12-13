package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.RemindersScreen
import com.eumeter.desktop.ui.setReminderHistoryNote
import com.eumeter.ui.reminder.reminderNoteSeen
import com.eumeter.ui.reminder.reminderNoteText
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A NOTE ON A PAST REMINDER (Jim, 2026-11-17) lives in the firing's own
 * entry row, under the engine's stamp. These hold it to the record: it
 * crosses between two writers of one folder, survives a reload, and
 * neither it nor the stamp is ever lost to the other.
 */
class ReminderHistoryNoteTest {
    private fun firing(s: DesktopStore, text: String = "call mom", stamp: String = "🔔 09:00"): Pair<String, String> {
        val m = Ops.createMetric(s, "chores", "REMINDER")
        val e = Ops.logEntry(s, m, valueText = text, note = stamp, timestamp = 1_700_000_000_000L)
        return m.optString("uid") to e.optString("uid")
    }
    private fun note(s: DesktopStore, entry: String) = s.row(T.ENTRIES, entry)?.strOrNull("note")

    @Test
    fun `the note crosses to the other writer and back, stamp intact`() {
        val folder = Files.createTempDirectory("reminder-note").toFile()
        try {
            val a = DesktopStore(folder, "writer-a").also { it.load() }
            val (metric, entry) = firing(a)
            val b = DesktopStore(folder, "writer-b").also { it.load() }

            // B writes the note; A sees it under the stamp A wrote.
            setReminderHistoryNote(b, metric, entry, "cancelled, she was ill")
            a.load()
            assertEquals("🔔 09:00\ncancelled, she was ill", note(a, entry))
            assertEquals("writer-b", a.row(T.ENTRIES, entry)!!.optString("writerId"))

            // A answers the firing (the stamp moves) — the words stay.
            a.editRow(T.ENTRIES, entry) { put("valueInt", 240L); put("note", reminderNoteSeen(note(a, entry), "09:04")) }
            b.load()
            assertEquals("🔔 09:00 · seen 09:04\ncancelled, she was ill", note(b, entry))

            // B rewrites the words on the row as it is NOW: "seen" stays.
            setReminderHistoryNote(b, metric, entry, "cancelled, rebooked for Friday")
            a.load()
            assertEquals("🔔 09:00 · seen 09:04\ncancelled, rebooked for Friday", note(a, entry))
            assertEquals(240L, a.row(T.ENTRIES, entry)!!.optLong("valueInt"))

            // A fresh reader of the folder (a restore, a new device) has it.
            val c = DesktopStore(folder, "writer-c").also { it.load() }
            assertEquals("cancelled, rebooked for Friday", reminderNoteText(note(c, entry)))

            // Cleared: the stamp alone is left, everywhere.
            setReminderHistoryNote(a, metric, entry, "")
            b.load()
            assertEquals("🔔 09:00 · seen 09:04", note(b, entry))
        } finally { folder.deleteRecursively() }
    }

    @Test
    fun `a note that changes nothing writes nothing, and another metric's row is refused`() {
        val folder = Files.createTempDirectory("reminder-note").toFile()
        try {
            val s = DesktopStore(folder, "writer-a").also { it.load() }
            val (metric, entry) = firing(s)
            setReminderHistoryNote(s, metric, entry, "went fine")
            val stamped = s.row(T.ENTRIES, entry)!!.optLong("updatedAt")
            setReminderHistoryNote(s, metric, entry, "  went fine ")
            assertEquals(stamped, s.row(T.ENTRIES, entry)!!.optLong("updatedAt"))
            setReminderHistoryNote(s, "some-other-metric", entry, "not mine")
            assertEquals("🔔 09:00\nwent fine", note(s, entry))
        } finally { folder.deleteRecursively() }
    }

    /** THE REAL SCREEN: tap the history line, type, and the words are in
     *  the record without any Save; they show under the line afterwards;
     *  a record that moves while the field is open does not take the
     *  typing back. */
    @Test
    fun `tapping a history line opens the note, typing is saved, the record cannot take it back`() {
        val folder = Files.createTempDirectory("reminder-note").toFile()
        val s = DesktopStore(folder, "writer-a").also { it.load() }
        val (metric, entry) = firing(s)
        s.editRow(T.METRICS, metric) { put("config", """{"reminderMode":"manager","reminders":[]}""") }
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    RemindersScreen(s, initialDeep = "reminders:$metric")
                }
            }
        }
        var now = 0L
        fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
        fun settle(ms: Long) { Thread.sleep(ms); frames(ms) }
        fun shot(name: String) {
            val d = System.getenv("SHOT_DIR") ?: return
            File(d, "$name.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        fun click(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), timeMillis = now); frames(16)
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), timeMillis = now); frames(16)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), timeMillis = now); frames(32)
        }
        val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        val comp = java.awt.Canvas()
        fun awt(id: Int, code: Int, ch: Char) = androidx.compose.ui.input.key.KeyEvent(
            toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, now, 0, code, ch))!!,
        )
        fun type(text: String) {
            for (ch in text) {
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch))
                frames(16)
            }
        }
        try {
            frames(300)
            shot("note-0-closed")
            click(300f, LINE_Y); frames(100)
            shot("note-1-open")
            type("cancelled")
            // Inside the debounce the record moves under the open field:
            // the firing is answered elsewhere.
            s.editRow(T.ENTRIES, entry) { put("note", reminderNoteSeen(note(s, entry), "09:04")) }
            frames(50)
            type(" ill")
            settle(600)
            shot("note-2-typed")
            assertEquals("🔔 09:00 · seen 09:04\ncancelled ill", note(s, entry))
            // Closing by tapping the line again: the note shows under it.
            click(300f, LINE_Y); frames(100)
            shot("note-3-shown")
            assertEquals("🔔 09:00 · seen 09:04\ncancelled ill", note(s, entry))
            assertTrue(s.entriesOf(metric).size == 1)
        } finally { scene.close(); folder.deleteRecursively() }
    }

    private companion object { const val LINE_Y = 215f }
}
