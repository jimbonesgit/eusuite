package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.ui.model.PanelInputType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * CTRL+SHIFT+T BRINGS BACK THE TAB CLOSED LAST, WHERE IT WAS AND AS IT WAS (Jim, 2026-12-14: "ctrl shift t in
 * eumeter doesnt work proper, make sure actually recovers last tab as it was"). The real scaffold, real keys: tabs
 * holding different things, the middle one scrolled and closed, brought back; several closed come back newest
 * first, each at its place; a tab closed before a restart still comes back after it. What the strip holds is read
 * as eumeter itself keeps it (Prefs' saved strip); "as it was" is the screen, pixel for pixel.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class ClosedTabReopenHarnessTest {
    /** One thread touches the scene (as TabScrollKeptHarnessTest, 2026-12-13). */
    private fun <T> ui(step: () -> T): T {
        if (java.awt.EventQueue.isDispatchThread()) return step()
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(step) }
        return out!!.getOrThrow()
    }

    @get:org.junit.Rule
    val limit: org.junit.rules.Timeout = org.junit.rules.Timeout.builder()
        .withTimeout(4, java.util.concurrent.TimeUnit.MINUTES).withLookingForStuckThread(true).build()

    private var noteUid = ""
    private fun seeded(): DesktopStore {
        val dir = Files.createTempDirectory("closedtab").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", JSONArray()).put("panelMetrics", JSONArray()))
        val now = System.currentTimeMillis()
        repeat(60) { i ->
            val m = Ops.createMetric(s, "Metric %02d".format(i), PanelInputType.INTEGER.name)
            repeat(3) { j -> Ops.logEntry(s, m, valueInt = (i + j).toLong(), timestamp = now - (i * 3 + j) * 3_600_000L) }
        }
        val note = Ops.createMetric(s, "Long note", "NOTE")
        Ops.appendStandingVersion(s, note, (1..300).joinToString("\n") { "Line $it of a long note, written to be scrolled through." })
        noteUid = note.optString("uid")
        return s
    }

    private fun ctrl(k: Key, shift: Boolean = false) {
        ui { Hotkeys.handler?.invoke(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = true, isShiftPressed = shift)) }
    }

    private class Run(val scene: ImageComposeScene, val t0: Long)
    private fun ClosedTabReopenHarnessTest.start(s: DesktopStore): Run {
        val t0 = System.nanoTime()
        return Run(ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}) } } }, t0)
    }
    private fun Run.settle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { ui { scene.render(System.nanoTime() - t0).close() }; Thread.sleep(8) }
    }
    /** The screen below the strips (the clock and the capture bar's orb change on their own). */
    private fun Run.body(shot: String): IntArray {
        val img = ui { scene.render(System.nanoTime() - t0) }
        java.io.File("build/closedtab").apply { mkdirs() }.resolve("$shot.png").writeBytes(img.encodeToData()!!.bytes)
        val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
        val top = 160; val bottom = 800; val left = 100
        val out = IntArray((bmp.width - left) * (bottom - top))
        var n = 0
        for (y in top until bottom) for (x in left until bmp.width) out[n++] = bmp.getColor(x, y)
        img.close()
        return out
    }

    private fun tab(name: String, active: Boolean = false) = JSONObject().put("tab", name).put("active", active)
    private fun strip(vararg tabs: JSONObject) { Prefs.setWorkspacesJson(JSONArray(tabs.toList()).toString()); Prefs.setClosedTabsJson("[]") }
    /** The strip as eumeter keeps it: each tab's screen, the one in front marked. */
    private fun kept(): List<String> = JSONArray(Prefs.workspacesJson()).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { o -> o.getString("tab") + (if (o.optString("note").isNotEmpty()) ":" + o.getString("note") else "") + if (o.optBoolean("active")) "*" else "" }
    }
    private fun closedKept(): Int = JSONArray(Prefs.closedTabsJson() ?: "[]").length()

    @Test fun `the middle tab, closed, comes back where it was and as it was`() {
        val s = seeded()
        strip(tab("HOME", active = true), tab("METRICS"), tab("STANDING").put("note", noteUid).put("title", "Long note").put("titleTab", "STANDING"))
        val r = start(s)
        try {
            r.settle(2_500)
            ctrl(Key.Tab); r.settle(1_500)                       // the middle tab: the metrics list
            assertEquals(listOf("HOME", "METRICS*", "STANDING:$noteUid"), kept())
            val atTop = r.body("middle-top")
            repeat(12) {
                ui { r.scene.sendPointerEvent(PointerEventType.Move, Offset(600f, 600f)) }
                ui { r.scene.sendPointerEvent(PointerEventType.Scroll, Offset(600f, 600f), scrollDelta = Offset(0f, 3f)) }
                r.settle(40)
            }
            ui { r.scene.sendPointerEvent(PointerEventType.Move, Offset(1150f, 860f)) }
            r.settle(2_000)
            val left = r.body("middle-left")
            assertFalse("the metrics list did not scroll (the control)", left.contentEquals(atTop))

            ctrl(Key.W); r.settle(1_500)
            assertEquals("closed: the tab before it is in front", listOf("HOME*", "STANDING:$noteUid"), kept())
            assertEquals(1, closedKept())
            assertFalse("the closed tab's screen is still shown (the control)", left.contentEquals(r.body("middle-closed")))

            ctrl(Key.T, shift = true)
            ui { r.scene.sendPointerEvent(PointerEventType.Move, Offset(1150f, 860f)) }
            r.settle(2_500)
            assertEquals("back between its old neighbours, in front", listOf("HOME", "METRICS*", "STANDING:$noteUid"), kept())
            assertEquals(0, closedKept())
            val again = r.body("middle-back")
            val differ = left.indices.count { left[it] != again[it] }
            assertTrue("the tab came back changed: $differ pixels differ", differ == 0)

            // Ctrl+T is still a new tab, at the end
            ctrl(Key.T); r.settle(800)
            assertEquals(listOf("HOME", "METRICS", "STANDING:$noteUid", "HOME*"), kept())
        } finally { ui { r.scene.close() } }
    }

    @Test fun `several closed tabs come back newest first, each at its own place, with what they held`() {
        val s = seeded()
        strip(tab("HOME", active = true), tab("LOG"), tab("METRICS"),
            tab("STANDING").put("note", noteUid).put("title", "Long note").put("titleTab", "STANDING"), tab("QUICK_NOTES"))
        val r = start(s)
        try {
            r.settle(2_500)
            repeat(3) { ctrl(Key.Tab); r.settle(900) }           // the note's tab
            assertEquals(listOf("HOME", "LOG", "METRICS", "STANDING:$noteUid*", "QUICK_NOTES"), kept())
            ctrl(Key.W); r.settle(900)
            assertEquals(listOf("HOME", "LOG", "METRICS*", "QUICK_NOTES"), kept())
            ctrl(Key.Tab, shift = true); r.settle(900)           // the log's tab
            ctrl(Key.W); r.settle(900)
            assertEquals(listOf("HOME*", "METRICS", "QUICK_NOTES"), kept())
            assertEquals(2, closedKept())

            ctrl(Key.T, shift = true); r.settle(1_200)
            assertEquals("the log, closed last, first", listOf("HOME", "LOG*", "METRICS", "QUICK_NOTES"), kept())
            ctrl(Key.T, shift = true); r.settle(1_500)
            assertEquals("then the note, at its place, on its note", listOf("HOME", "LOG", "METRICS", "STANDING:$noteUid*", "QUICK_NOTES"), kept())
            val title = JSONArray(Prefs.workspacesJson()).getJSONObject(3).optString("title")
            assertEquals("Long note", title)
            assertTrue("the note itself is on screen again, not the list of notes", s.rows(com.eumeter.desktop.model.T.METRICS).any { it.optString("uid") == noteUid })

            ctrl(Key.T, shift = true); r.settle(800)
            assertEquals("nothing more to bring back: nothing opens", 5, kept().size)
        } finally { ui { r.scene.close() } }
    }

    @Test fun `a tab closed before a restart still comes back after it`() {
        val s = seeded()
        strip(tab("HOME", active = true), tab("METRICS"), tab("LOG"))
        val first = start(s)
        try {
            first.settle(2_500)
            ctrl(Key.Tab); first.settle(1_200)
            ctrl(Key.W); first.settle(1_200)
            assertEquals(listOf("HOME*", "LOG"), kept())
        } finally { ui { first.scene.close() } }
        val second = start(s)
        try {
            second.settle(2_500)
            assertEquals(listOf("HOME*", "LOG"), kept())
            ctrl(Key.T, shift = true); second.settle(1_500)
            assertEquals(listOf("HOME", "METRICS*", "LOG"), kept())
        } finally { ui { second.scene.close() } }
    }
}
