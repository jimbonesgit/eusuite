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
            while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L) }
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

    /** THE PLAIN CASE, every way of finishing the time field. */
    @Test
    fun `a time added to a fresh reminder is kept`() {
        val steps = mapOf<String, Rig.() -> Unit>(
            "enter" to { settle(700); click(50f, 215f); frames(50); type("5pm"); enter() },
            "inside the debounce" to { click(50f, 215f); frames(16); type("5pm"); enter() },
            "done, no enter" to { settle(700); click(50f, 215f); frames(50); type("5pm"); click(845f, 264f) },
            "tab" to { settle(700); type("\t"); frames(50); type("5pm"); enter() },
            "closed and reopened" to {
                settle(700); click(845f, 264f); frames(100); click(200f, 85f); frames(100)
                click(50f, 215f); frames(50); type("5pm"); enter(); frames(100); click(845f, 264f)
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
            r.click(50f, 283f); r.frames(50); r.type("5pm"); r.enter(); r.frames(100)   // its time first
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
            r.click(50f, 215f); r.frames(50); r.type("5pm"); r.enter(); r.settle(700); r.shot("merge-3-open")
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

    /** THE CHECK clears a reminder like ✕ does; the difference is the record
     *  (Jim, 2026-10-01: "clearing it by saying done is different from
     *  saying delete"). */
    @Test
    fun `done clears a reminder and records it, delete only clears`() {
        val r = rig("""[{"text":"bins","anchor":"07:00","once":true,"armed":true},{"text":"water plants","none":true,"armed":true}]""")
        try {
            r.frames(300)
            r.click(812f, 85f); r.frames(200); r.shot("done-1")           // the check on "bins"
            assertEquals(listOf("water plants"), r.stored().map { it.text })
            val rows = r.s.entriesOf(r.uid)
            assertEquals(1, rows.size)
            assertEquals("bins", rows[0].optString("valueText"))
            assertEquals(0L, rows[0].optLong("valueInt", -1L))
            r.click(860f, 85f); r.frames(200); r.shot("done-2")           // ✕ on "water plants"
            assertEquals(emptyList<String>(), r.stored().map { it.text })
            assertEquals(1, r.s.entriesOf(r.uid).size)
        } finally { r.scene.close() }
    }
}
