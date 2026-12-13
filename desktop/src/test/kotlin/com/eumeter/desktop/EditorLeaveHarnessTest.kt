package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.StandingNotesScreen
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * HEADLESS REPLAY of the desktop leave/return sequence Jim hit: edit note
 * A, press Home, open note B, close it, reopen A — and the edit was gone
 * from the screen. Drives the REAL StandingNotesScreen under the same
 * SaveableStateHolder the tab host uses, typing through real key events.
 */
class EditorLeaveHarnessTest {

    private fun headText(s: DesktopStore, m: JSONObject): String =
        s.entriesOf(m.optString("uid"))
            .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.optLong("timestamp") }?.optString("valueText").orEmpty()

    private fun run(waitForAutosave: Boolean): Pair<String, String> {
        val dir = Files.createTempDirectory("leave").toFile()
        val s = DesktopStore(dir, "writer-A").also { it.load() }
        val a = Ops.createMetric(s, "alpha", "NOTE"); Ops.appendStandingVersion(s, a, "alpha text")
        val b = Ops.createMetric(s, "beta", "NOTE"); Ops.appendStandingVersion(s, b, "beta text")
        var tab by mutableStateOf("STANDING")
        var initial by mutableStateOf<String?>(a.optString("uid"))
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme {
                val holder = rememberSaveableStateHolder()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (tab == "STANDING") {
                        holder.SaveableStateProvider("1:main:STANDING") {
                            StandingNotesScreen(s, initialUid = initial, onConsumedInitial = { initial = null })
                        }
                    } else {
                        holder.SaveableStateProvider("1:main:HOME") { Text("home") }
                    }
                }
            }
        }
        var now = 0L
        fun frames(ms: Long) {
            var t = 0L
            while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }
            now += ms
        }
        fun shot(name: String) {
            val d = System.getenv("SHOT_DIR") ?: return
            val img = scene.render((now + 1) * 1_000_000L)
            File(d, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        fun click(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), timeMillis = now)
            frames(16)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), timeMillis = now)
            frames(16)
        }
        // Compose's own AWT→Compose key conversion is file-internal; reflection
        // keeps the harness on the same path a real keyboard takes.
        val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        fun type(text: String) {
            val comp = java.awt.Canvas()
            for (ch in text) {
                fun awt(id: Int, code: Int) = androidx.compose.ui.input.key.KeyEvent(
                    toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, now, 0, code, ch))!!,
                )
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code))
                frames(16)
            }
        }
        try {
            frames(300)
            shot("${waitForAutosave}-1-open-a")
            click(300f, 110f)
            frames(50)
            type(" EDITED")
            frames(100)
            shot("${waitForAutosave}-2-typed")
            if (waitForAutosave) { Thread.sleep(2600); frames(100) }
            val afterTyping = headText(s, a)
            tab = "HOME"; frames(100)
            val afterHome = headText(s, a)
            initial = b.optString("uid"); tab = "STANDING"; frames(300)
            shot("${waitForAutosave}-3-open-b")
            tab = "HOME"; frames(100)
            initial = a.optString("uid"); tab = "STANDING"; frames(300)
            shot("${waitForAutosave}-4-reopen-a")
            // Type one more char and leave: the leave-save writes docNow(),
            // which is exactly what the editor is SHOWING.
            click(300f, 110f); frames(50)
            type("!")
            tab = "HOME"; frames(100)
            val shown = headText(s, a)
            println("autosave=$waitForAutosave typed=$afterTyping home=$afterHome shown=$shown")
            return afterHome to shown
        } finally {
            scene.close()
        }
    }

    @Test
    fun `edit survives home, another note, and reopen (leave-save)`() {
        val (afterHome, shown) = run(waitForAutosave = false)
        assertEquals("alpha text EDITED", afterHome)
        assertEquals("alpha text EDITED!", shown)
    }

    @Test
    fun `edit survives home, another note, and reopen (autosaved)`() {
        val (afterHome, shown) = run(waitForAutosave = true)
        assertEquals("alpha text EDITED", afterHome)
        assertEquals("alpha text EDITED!", shown)
    }

    /** A long list renders with hanging indents and fold arrows — a shot for
     *  the eye (SHOT_DIR), and a crash guard for the paragraph-per-line path. */
    @Test
    fun `wrapped list lines hang under their prose`() {
        val dir = Files.createTempDirectory("hang").toFile()
        val s = DesktopStore(dir, "writer-A").also { it.load() }
        val a = Ops.createMetric(s, "lists", "NOTE")
        Ops.appendStandingVersion(
            s, a,
            listOf(
                "A plain paragraph that is long enough to wrap around the end of the editor's measure and continue on a second line.",
                "- a bullet whose text is long enough to wrap onto a second and third line so the hanging indent shows itself",
                "    - a nested bullet under it that also runs long enough to wrap past the right edge of the editor",
                "    plain continuation line indented by four spaces that is long enough to wrap onto the next line as well",
                "- [ ] a task that is long enough to wrap onto a second line so its text lines up under the box",
                "1. a numbered item that wraps onto a second line to show the number hanging in the margin",
                "> a quotation long enough to wrap onto a second line, with the bar hanging in the margin",
                "last plain line",
            ).joinToString("\n"),
        )
        var initial by mutableStateOf<String?>(a.optString("uid"))
        val scene = ImageComposeScene(width = 700, height = 820, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    StandingNotesScreen(s, initialUid = initial, onConsumedInitial = { initial = null })
                }
            }
        }
        try {
            var t = 0L
            while (t < 400) { t += 16; scene.render(t * 1_000_000L).close() }
            System.getenv("SHOT_DIR")?.let { d ->
                val img = scene.render((t + 1) * 1_000_000L)
                File(d, "hanging.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            assertEquals(8, headText(s, a).split("\n").size)
        } finally {
            scene.close()
        }
    }
}
