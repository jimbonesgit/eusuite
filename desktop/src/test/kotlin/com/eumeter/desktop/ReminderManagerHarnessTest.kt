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
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.RemindersScreen
import com.eumeter.ui.util.parseReminderEditItems
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * HEADLESS REPLAY of adding a reminder in the desktop manager (Jim,
 * 2026-09-30: "it instantly adds while you're still typing, but then
 * adding a reminder time after it's made just insta deleted it"). Drives
 * the REAL RemindersScreen over a real store, typing through key events.
 */
class ReminderManagerHarnessTest {
    private val RESTORE_Y = 267f


    private class Rig(val s: DesktopStore, val uid: String, home: Boolean = false, scaffold: Boolean = false, height: Int = 600) {
        val openNew = androidx.compose.runtime.mutableStateOf(false)
        val visible = androidx.compose.runtime.mutableStateOf(true)
        val scene = if (scaffold) ImageComposeScene(width = 1200, height = 800, density = Density(1f)) {
            com.eumeter.desktop.ui.EumeterTheme { com.eumeter.desktop.ui.MainScaffold(s, onRelink = {}) }
        } else ImageComposeScene(width = 900, height = height, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (home) com.eumeter.desktop.ui.LayoutGridScreen(
                        s, roomStore = null,
                        openNewMetric = openNew.value, onNewMetricHandled = { openNew.value = false },
                    )
                    else if (visible.value) RemindersScreen(s, initialDeep = "reminders:$uid")
                }
            }
        }
        var now = 0L
        fun frames(ms: Long) {
            var t = 0L
            while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }
            now += ms
        }
        fun settle(ms: Long) { Thread.sleep(ms); frames(ms) }
        fun shot(name: String) {
            val d = System.getenv("SHOT_DIR") ?: return
            val img = scene.render((now + 1) * 1_000_000L)
            File(d, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        fun click(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), timeMillis = now)
            frames(16)
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), timeMillis = now)
            frames(16)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), timeMillis = now)
            frames(32)
        }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        private fun awt(id: Int, code: Int, ch: Char) = androidx.compose.ui.input.key.KeyEvent(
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
        fun enter() = type("\n")
        fun stored() = parseReminderEditItems(s.row(T.METRICS, uid)?.optString("config"))
        fun raw() = s.row(T.METRICS, uid)?.optString("config")
    }

    private fun rig(reminders: String = "[]"): Rig {
        val dir = Files.createTempDirectory("reminders").toFile()
        val s = DesktopStore(dir, "writer-A").also { it.load() }
        val m = Ops.createMetric(s, "chores", "REMINDER")
        s.editRow(T.METRICS, m.optString("uid")) { put("config", """{"reminderMode":"manager","reminders":$reminders}""") }
        return Rig(s, m.optString("uid"))
    }

    /** THE PLAIN CASE, every way of finishing the time field. (Done sits at
     *  y=287: the one-off's always-present day line, 2026-10-09, is 40px
     *  under the time row.) */
    @Test
    fun `a time added to a fresh reminder is kept`() {
        val steps = mapOf<String, Rig.() -> Unit>(
            "enter" to { settle(700); click(50f, 199f); frames(50); type("5pm"); enter() },
            "inside the debounce" to { click(50f, 199f); frames(16); type("5pm"); enter() },
            "done, no enter" to { settle(700); click(50f, 199f); frames(50); type("5pm"); click(845f, 287f) },
            "tab" to { settle(700); type("\t"); frames(50); type("5pm"); enter() },
            "closed and reopened" to {
                settle(700); click(845f, 287f); frames(100); click(200f, 85f); frames(100)
                click(50f, 199f); frames(50); type("5pm"); enter(); frames(100); click(845f, 287f)
            },
        )
        for ((name, step) in steps) {
            val r = rig()
            try {
                r.frames(300)
                r.click(90f, 124f); r.frames(100)
                r.type("call mom")
                r.step()
                r.settle(700)
                val item = r.stored().singleOrNull()
                assertEquals(name, "call mom", item?.text)
                assertEquals(name, "once", item?.schedule?.type)
                assertEquals(name, "17:00", item?.schedule?.time)
            } finally { r.scene.close() }
        }
    }

    /**
     * THE PHONE'S ECHO (Jim, 2026-10-22: "time enter for reminder manager
     * doesn't show until save and exit"). On the phone every keystroke's
     * write comes back from the database a beat later, OLDEST FIRST. Typing
     * "5pm" writes 05:00 and then 17:00; the 05:00 echo landing after the
     * 17:00 write was read as somebody else changing the time back, and the
     * time on screen went with it. The desktop store answers at once, which
     * is why only the phone showed it. Replayed here with a lagging host.
     */
    @Test
    fun `a lagging record does not take back a time being typed`() {
        val start = listOf(com.eumeter.ui.util.ReminderEditItem(text = "call mom"))
        val items = androidx.compose.runtime.mutableStateOf(start)
        val writes = mutableListOf<List<com.eumeter.ui.util.ReminderEditItem>>()
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    com.eumeter.ui.reminder.ReminderManagerContent(
                        title = "chores", items = items.value,
                        onItemsChange = { _, next -> writes += next },
                        onToggleArmed = { _, _ -> }, onBack = {}, onOpenSettings = {},
                        showBack = false,
                    )
                }
            }
        }
        val r = object {
            var now = 0L
            fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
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
            fun shot(n: String) = System.getenv("SHOT_DIR")?.let { d ->
                java.io.File(d, "$n.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        try {
            r.frames(300)
            r.click(200f, 85f); r.frames(200)          // open the row
            r.shot("lag-0-open")
            r.click(50f, 199f); r.frames(50)           // the time field
            r.type("5pm"); r.frames(100)
            r.type("\n"); r.frames(100)
            val sent = writes.toList()
            // The echoes now arrive, oldest first.
            for (w in sent) { items.value = w; r.frames(120) }
            r.shot("lag-1-echoed")
            r.click(845f, 287f); r.frames(300)         // Done
            r.shot("lag-2-done")
            val finalWrite = writes.last().single()
            assertEquals("writes: " + writes.map { it.single().schedule.time }, "17:00", finalWrite.schedule.time)
            assertEquals("once", finalWrite.schedule.type)
        } finally { scene.close() }
    }

    /**
     * THE DELETION (replayed 2026-09-30). A row is started, the manager is
     * left, the record gains a reminder from elsewhere (the phone, the
     * other door to this set), and the row is finished: the manager wrote
     * its older copy over the record and the newcomer was gone.
     */
    @Test
    fun `a reminder that arrived meanwhile survives finishing a half-made row`() {
        val r = rig("""[{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(90f, 147f); r.frames(100)                 // Add reminder: a new row, open
            r.click(50f, 267f); r.frames(50); r.type("5pm"); r.enter(); r.frames(100)   // its time first
            r.visible.value = false; r.frames(100)            // …left to check something
            r.s.editRow(T.METRICS, r.uid) {
                put("config", """{"reminderMode":"manager","reminders":[{"text":"water plants","none":true,"armed":true},{"text":"from the phone","anchor":"09:00","armed":true}]}""")
            }
            r.visible.value = true; r.frames(300); r.shot("merge-1-back")
            // The half-made row is still there, below what arrived.
            r.click(300f, 292f); r.frames(50); r.type("call mom"); r.settle(700); r.shot("merge-2-typed")
            val now = r.stored()
            assertEquals(listOf("water plants", "from the phone", "call mom"), now.map { it.text })
            assertEquals("17:00", now[2].schedule.time)
        } finally { r.scene.close() }
    }

    /** The same with the manager never left: a row is open when the record moves. */
    @Test
    fun `a reminder that arrives while a row is open survives the next edit`() {
        val r = rig("""[{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(200f, 85f); r.frames(100)                 // open the row
            r.s.editRow(T.METRICS, r.uid) {
                put("config", """{"reminderMode":"manager","reminders":[{"text":"water plants","none":true,"armed":true},{"text":"from the phone","anchor":"09:00","armed":true}]}""")
            }
            r.frames(100)
            r.click(50f, 199f); r.frames(50); r.type("5pm"); r.enter(); r.settle(700); r.shot("merge-3-open")
            val now = r.stored()
            assertEquals(listOf("water plants", "from the phone"), now.map { it.text })
            assertEquals("17:00", now[0].schedule.time)
        } finally { r.scene.close() }
    }

    /** A one-off that fired and stood itself down is not re-armed by an
     *  edit to another row made from a copy taken before it fired. */
    @Test
    fun `a stand-down that landed while a row is open is kept`() {
        val r = rig("""[{"text":"bins","anchor":"07:00","once":true,"armed":true},{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300); r.shot("arm-0")
            r.click(200f, 152f); r.frames(100); r.shot("arm-1")   // open "water plants"
            r.s.editRow(T.METRICS, r.uid) {
                put("config", com.eumeter.ui.time.configWithReminderArmed(optString("config"), 0, false))
            }
            r.frames(100)
            r.click(800f, 225f); r.frames(50)                 // caret to the end of its text
            r.type(" now"); r.settle(700); r.shot("arm-2")
            val now = r.stored()
            assertEquals(listOf("bins", "water plants now"), now.map { it.text })
            assertEquals(false, now[0].armed)
        } finally { r.scene.close() }
    }

    /**
     * ENTER IS SAVE (Jim, 2026-09-30): in a reminder that already exists
     * it saves and closes — it must not open a new reminder below. Proven
     * by typing on afterwards: a new row would have taken the letters.
     */
    @Test
    fun `enter in an existing reminder saves and opens nothing`() {
        val r = rig("""[{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(200f, 85f); r.frames(100)                 // open it
            r.click(800f, 158f); r.frames(50)                 // caret to the end of its text
            r.type(" daily"); r.enter(); r.frames(100); r.shot("enter-1-saved")
            r.type("zzz"); r.settle(700); r.shot("enter-2-after")
            assertEquals(listOf("water plants daily"), r.stored().map { it.text })
        } finally { r.scene.close() }
    }

    /** …while a run built fresh from the foot is still one Enter apart, and
     *  the empty row the last Enter opened is not kept. */
    @Test
    fun `enter builds a run from the foot and leaves no empty reminder`() {
        val r = rig("""[{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(90f, 147f); r.frames(100)                 // Add reminder
            r.type("call mom"); r.enter(); r.frames(100)
            r.type("bins"); r.enter(); r.frames(100); r.shot("run-1-built")
            r.enter(); r.frames(100); r.shot("run-2-closed")  // Enter in the empty one: gone
            r.type("zzz"); r.settle(700)
            assertEquals(listOf("water plants", "call mom", "bins"), r.stored().map { it.text })
            // Leaving with an empty row open and coming back finds no row nobody made.
            r.click(90f, 281f); r.frames(100); r.shot("run-3-added")
            r.visible.value = false; r.frames(100)
            r.visible.value = true; r.frames(300); r.shot("run-4-back")
            r.type("zzz"); r.settle(700)
            assertEquals(listOf("water plants", "call mom", "bins"), r.stored().map { it.text })
        } finally { r.scene.close() }
    }

    /** THE CHECK clears a reminder like ✕ does, records it, and can be undone —
     *  right away, or from the history (Jim, 2026-10-01). */
    @Test
    fun `done clears and records, undo brings it back, delete only clears`() {
        val r = rig("""[{"text":"bins","anchor":"07:00","once":true,"armed":true},{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(812f, 85f); r.frames(200); r.shot("done-1")           // the check on "bins"
            assertEquals(listOf("water plants"), r.stored().map { it.text })
            val rows = r.s.entriesOf(r.uid)
            assertEquals(1, rows.size)
            assertEquals("bins", rows[0].optString("valueText"))
            assertEquals(0L, rows[0].optLong("valueInt", -1L))
            r.click(505f, 147f); r.frames(200); r.shot("done-2-undone")    // Undo: the family chip's far end, centred on the line below
            assertEquals(listOf("water plants", "bins"), r.stored().map { it.text })
            assertEquals(0, r.s.entriesOf(r.uid).size)
            assertEquals("07:00", r.stored()[1].schedule.time)
            r.click(812f, 152f); r.frames(200)                              // check "bins" again (now second)
            assertEquals(listOf("water plants"), r.stored().map { it.text })
            r.frames(9_000)                                                 // the quick Undo has gone
            r.shot("done-3-history")
            r.click(860f, 85f); r.frames(200)                               // ✕ on "water plants"
            assertEquals(emptyList<String>(), r.stored().map { it.text })
            assertEquals(1, r.s.entriesOf(r.uid).size)
            r.shot("done-3b-empty")
            r.click(853f, RESTORE_Y); r.frames(200); r.shot("done-4-restored")  // Restore in the history
            assertEquals(listOf("bins"), r.stored().map { it.text })
            assertEquals(0, r.s.entriesOf(r.uid).size)
        } finally { r.scene.close() }
    }
}
