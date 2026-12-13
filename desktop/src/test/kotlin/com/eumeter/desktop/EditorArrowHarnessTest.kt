package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.StandingNotesScreen
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * ARROW KEYS IN THE STANDING EDITOR, on the real screen with real key
 * events. Jim (2026-09-23): "can't go up when on the left of a bullet
 * point, but only sometimes". Caret is put at the start of the LAST line
 * (Ctrl+End, Home), Up is pressed, then "X" is typed: where X lands says
 * where the caret went.
 */
class EditorArrowHarnessTest {

    private fun headText(s: DesktopStore, m: JSONObject): String =
        s.entriesOf(m.optString("uid"))
            .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.optLong("timestamp") }?.optString("valueText").orEmpty()

    private fun run(text: String, keys: List<Pair<Int, Int>>): String {
        val dir = Files.createTempDirectory("arrow").toFile()
        val s = DesktopStore(dir, "writer-A").also { it.load() }
        val a = Ops.createMetric(s, "alpha", "NOTE"); Ops.appendStandingVersion(s, a, text)
        var tab by androidx.compose.runtime.mutableStateOf("STANDING")
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme {
                val holder = rememberSaveableStateHolder()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (tab == "STANDING") holder.SaveableStateProvider("1:main:STANDING") {
                        StandingNotesScreen(s, initialUid = a.optString("uid"), onConsumedInitial = {})
                    } else holder.SaveableStateProvider("1:main:HOME") { androidx.compose.material3.Text("home") }
                }
            }
        }
        var now = 0L
        fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
        val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        val comp = java.awt.Canvas()
        fun key(code: Int, modifiers: Int = 0, ch: Char = java.awt.event.KeyEvent.CHAR_UNDEFINED) {
            fun awt(id: Int, c: Int, chr: Char) = androidx.compose.ui.input.key.KeyEvent(
                toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, now, modifiers, c, chr))!!,
            )
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
            if (ch != java.awt.event.KeyEvent.CHAR_UNDEFINED) scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch))
            frames(32)
        }
        try {
            frames(300)
            // Click into the body, then walk with keys so the start point is exact.
            scene.sendPointerEvent(PointerEventType.Press, Offset(300f, 110f), timeMillis = now); frames(16)
            scene.sendPointerEvent(PointerEventType.Release, Offset(300f, 110f), timeMillis = now); frames(50)
            for ((code, mods) in keys) key(code, mods)
            key(java.awt.event.KeyEvent.VK_X, 0, 'X')
            frames(100)
            tab = "HOME"; frames(200) // leave-save
            return headText(s, a)
        } finally { scene.close() }
    }

    // Down past the last line (clamped there), Home, then the Up under test.
    // (Ctrl+End is not a document-end move in this keymap, so Down it is.)
    private val toLastLineStartThenUp = List(8) { java.awt.event.KeyEvent.VK_DOWN to 0 } +
        (java.awt.event.KeyEvent.VK_HOME to 0) + (java.awt.event.KeyEvent.VK_UP to 0)

    @Test fun `up from the start of a bullet line reaches the line above`() =
        assertEquals("X- alpha\n- beta", run("- alpha\n- beta", toLastLineStartThenUp))

    @Test fun `up from a bullet under a line with hidden inline syntax`() =
        assertEquals("X- **alpha**\n- beta", run("- **alpha**\n- beta", toLastLineStartThenUp))

    @Test fun `up from a bullet under a plain line`() =
        assertEquals("Xalpha\n- beta", run("alpha\n- beta", toLastLineStartThenUp))

    @Test fun `up from a bullet under a heading`() =
        assertEquals("X# Alpha\n- beta", run("# Alpha\n- beta", toLastLineStartThenUp))

    private val SHIFT = java.awt.event.InputEvent.SHIFT_DOWN_MASK
    private val toLastLineStart = List(8) { java.awt.event.KeyEvent.VK_DOWN to 0 } + (java.awt.event.KeyEvent.VK_HOME to 0)

    // Shift+Up from the start of the last line extends over the blank line
    // above; typing then replaces the selection (blank line + newline gone).
    @Test fun `shift-up extends a selection across a blank line`() =
        assertEquals("alpha\nXbeta", run("alpha\n\nbeta", toLastLineStart + (java.awt.event.KeyEvent.VK_UP to SHIFT)))

    // Shift+Up from under a bullet list selects up into it — one line per press.
    @Test fun `shift-up twice selects two lines above a bullet`() =
        assertEquals("- one\nXtail", run("- one\n- two\n- three\ntail",
            toLastLineStart + (java.awt.event.KeyEvent.VK_UP to SHIFT) + (java.awt.event.KeyEvent.VK_UP to SHIFT)))

    @Test fun `up from a bullet under a wrapped long bullet`() {
        val long = "- " + "word ".repeat(60).trim()
        val out = run("$long\n- beta", toLastLineStartThenUp)
        println("HARNESS wrapped: X at ${out.indexOf('X')} of ${out.length}")
        // The visual line just above "- beta" is the LAST wrapped line of
        // the long bullet — well into its text, never its first word.
        assert(out.indexOf('X') in 60 until long.length) { "X landed at ${out.indexOf('X')}: ${out.take(80)}" }
    }
}
