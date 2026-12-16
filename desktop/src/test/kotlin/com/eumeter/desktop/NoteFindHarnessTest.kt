package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.StandingNotesScreen
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.KeyEvent.VK_ENTER
import java.awt.event.KeyEvent.VK_ESCAPE
import java.awt.event.KeyEvent.VK_F3
import java.io.File
import java.nio.file.Files

/**
 * CTRL+F IN THE REAL NOTE EDITOR, by real keys: finding, stepping and closing
 * write nothing and change nothing, and the next letter typed lands on the
 * match found.
 */
class NoteFindHarnessTest {
    private val body = (listOf("- first Café line", "    - nested café", "plain") + List(60) { "filler line $it" } + listOf("last cafe here", "end")).joinToString("\n")

    private fun inNote(block: Harness.() -> Unit) {
        val dir = Files.createTempDirectory("find").toFile()
        val s = DesktopStore(dir, "writer-A").also { it.load() }
        val a = Ops.createMetric(s, "alpha", "NOTE"); Ops.appendStandingVersion(s, a, body)
        var initial by mutableStateOf<String?>(a.optString("uid"))
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    StandingNotesScreen(s, initialUid = initial, onConsumedInitial = { initial = null })
                }
            }
        }
        try { Harness(scene, s, a.optString("uid")).apply { frames(500); block() } } finally { scene.close() }
    }

    private class Harness(val scene: ImageComposeScene, val s: DesktopStore, val uid: String) {
        var now = 0L
        fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
        fun shot(name: String) {
            val d = System.getenv("SHOT_DIR") ?: return
            File(d, "$name.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        private fun send(id: Int, code: Int, ch: Char, mods: Int = 0) =
            scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, now, mods, code, ch))!!))
        fun type(text: String) {
            for (ch in text) {
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                send(java.awt.event.KeyEvent.KEY_PRESSED, code, ch)
                send(java.awt.event.KeyEvent.KEY_TYPED, 0, ch)
                send(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)
                frames(32)
            }
        }
        fun press(code: Int, shift: Boolean = false) {
            val m = if (shift) java.awt.event.InputEvent.SHIFT_DOWN_MASK else 0
            send(java.awt.event.KeyEvent.KEY_PRESSED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED, m)
            send(java.awt.event.KeyEvent.KEY_RELEASED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED, m)
            frames(400)
        }
        fun versions() = s.entriesOf(uid).filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
        fun head() = versions().maxByOrNull { it.optLong("timestamp") }!!.optString("valueText")
        fun ctrlF() { assertTrue(Hotkeys.finds.open()); frames(200) }
    }

    @Test fun `finding writes nothing, however long it stands`() = inNote {
        ctrlF(); type("cafe"); press(VK_ENTER); press(VK_ENTER, shift = true); press(VK_F3)
        shot("find-open")
        Thread.sleep(2600); frames(200)
        assertEquals("no version was written", 1, versions().size)
        press(VK_ESCAPE)
        Thread.sleep(2600); frames(200)
        assertEquals(1, versions().size)
        assertEquals(body, head())
    }

    /** Where the caret ends up, proved by what one typed letter does to the record. */
    private fun typedAt(keys: Harness.() -> Unit): String {
        var out = ""
        inNote {
            ctrlF(); type("cafe"); keys(); press(VK_ESCAPE); assertFalse("the bar is gone", Hotkeys.finds.close())
            type("#"); Thread.sleep(2600); frames(200)
            out = head()
        }
        return out
    }

    @Test fun `Escape leaves the caret on the match and typing replaces nothing`() {
        // the note opens with its caret at the end: the search goes round to the first match
        assertEquals(body.replaceFirst("Café", "#Café"), typedAt { })
        assertEquals(body.replaceFirst("café", "#café"), typedAt { press(VK_ENTER) })
        assertEquals(body.replace("last cafe", "last #cafe"), typedAt { shot("find-first"); press(VK_ENTER, shift = true); shot("find-last") })
        assertEquals(body.replace("last cafe", "last #cafe"), typedAt { press(VK_F3); press(VK_F3) })
    }

    @Test fun `no match leaves the caret where it stood`() {
        inNote {
            ctrlF(); type("zzz"); press(VK_ENTER); press(VK_ESCAPE)
            type("#"); Thread.sleep(2600); frames(200)
            assertEquals("$body#", head())
        }
    }

    @Test fun `the screen's answer goes with the screen`() {
        inNote { assertTrue(Hotkeys.finds.open()) }
        assertFalse(Hotkeys.finds.open())
    }
}
