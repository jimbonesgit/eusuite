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
import com.eumeter.desktop.ui.Tab
import com.eumeter.ui.model.PanelInputType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * SWITCHING WORKSPACE TABS KEEPS EACH TAB WHERE IT WAS (Jim, 2026-11-27:
 * "jumping between tabs … jumps between scroll levels"). The real scaffold:
 * a screen is scrolled in the first tab, the second tab is brought up and
 * the first one again — and the first one must look exactly as it was left,
 * pixel for pixel below the strip (a control proves the scroll moved it).
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class TabScrollKeptHarnessTest {

    /**
     * ONE THREAD TOUCHES THE SCENE (2026-12-13). On 2026-12-07 this class deadlocked and the whole suite sat for 25
     * minutes: the test's own thread was drawing a scene while the event thread, where the app's effects that ask
     * for the main dispatcher run, was flushing the same scene, each holding what the other wanted. Every touch of
     * a scene here (making it, drawing, sending a pointer or a key, closing) now happens ON the event thread, one
     * short step at a time, so the app's own work there runs between the steps and never beside them.
     */
    private fun <T> ui(step: () -> T): T {
        if (java.awt.EventQueue.isDispatchThread()) return step()
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(step) }
        return out!!.getOrThrow()
    }

    /** And should it ever hang again, it fails by itself in minutes, naming the thread that is stuck and where. */
    @get:org.junit.Rule
    val limit: org.junit.rules.Timeout = org.junit.rules.Timeout.builder()
        .withTimeout(4, java.util.concurrent.TimeUnit.MINUTES).withLookingForStuckThread(true).build()

    private fun seeded(): DesktopStore {
        val dir = Files.createTempDirectory("tabscroll").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        val now = System.currentTimeMillis()
        repeat(60) { i ->
            val m = Ops.createMetric(s, "Metric %02d".format(i), PanelInputType.INTEGER.name)
            repeat(3) { j -> Ops.logEntry(s, m, valueInt = (i + j).toLong(), timestamp = now - (i * 3 + j) * 3_600_000L) }
        }
        val note = Ops.createMetric(s, "Long note", "NOTE")
        Ops.appendStandingVersion(s, note, (1..300).joinToString("\n") { "Line $it of a long note, written to be scrolled through." })
        noteUid = note.optString("uid")
        val paged = Ops.createMetric(s, "Paged note", "NOTE")
        Ops.appendStandingVersion(s, paged, listOf("Alpha", "Beta").joinToString("\n") { p ->
            "## $p\n" + (1..200).joinToString("\n") { "$p line $it, written to be scrolled through." } })
        pagedUid = paged.optString("uid")
        return s
    }
    private var noteUid = ""
    private var pagedUid = ""
    private companion object { const val PAGE_A_X = 180f; const val PAGE_B_X = 270f; const val PAGE_Y = 169f }

    private fun ctrl(k: Key, shift: Boolean = false) {
        ui { Hotkeys.handler?.invoke(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = true, isShiftPressed = shift)) }
    }

    /** The pixels below the strips (the clock and the tab titles above may change on their own). */
    private fun body(scene: ImageComposeScene, t0: Long, shot: String? = null): IntArray {
        val img = ui { scene.render(System.nanoTime() - t0) }
        if (shot != null) java.io.File("build/tabscroll").apply { mkdirs() }.resolve("$shot.png").writeBytes(img.encodeToData()!!.bytes)
        val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
        // the screen itself: below the greeting and the strip, above the capture bar (its orb breathes)
        val top = 160; val bottom = 800; val left = 100
        val out = IntArray((bmp.width - left) * (bottom - top))
        var n = 0
        for (y in top until bottom) for (x in left until bmp.width) out[n++] = bmp.getColor(x, y)
        img.close()
        return out
    }

    private class Drive(val scene: ImageComposeScene, val settle: (Long) -> Unit)
    private fun click(d: Drive, at: Offset) = click(d.scene, at)
    private fun click(scene: ImageComposeScene, at: Offset) {
        ui { scene.sendPointerEvent(PointerEventType.Move, at) }
        ui { scene.sendPointerEvent(PointerEventType.Press, at, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true), button = androidx.compose.ui.input.pointer.PointerButton.Primary) }
        ui { scene.sendPointerEvent(PointerEventType.Release, at, button = androidx.compose.ui.input.pointer.PointerButton.Primary) }
    }

    /**
     * [tab] scrolled in the first workspace, after [prep] (a view chosen, a sub-tab, a page); then [away] and [back]
     * (by default: the other workspace and this one again); the screen must be as it was left.
     */
    private fun kept(
        tab: Tab,
        name: String = tab.name,
        prep: Drive.() -> Unit = {},
        away: Drive.() -> Unit = { ctrl(Key.Tab) },
        back: Drive.() -> Unit = { ctrl(Key.Tab) },
        /** Scroll up rather than down (a note opens at its end). */
        up: Boolean = false,
    ) {
        val s = seeded()
        val first = JSONObject().put("tab", if (tab == Tab.STANDING) "STANDING" else "HOME").put("active", true)
        if (tab == Tab.STANDING) first.put("note", if (name == "PAGES") pagedUid else noteUid)
        Prefs.setWorkspacesJson(JSONArray().put(first).toString())
        Prefs.setNoteCaret(noteUid, 0, 0)
        val t0 = System.nanoTime()
        val scene = ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) {
            EumeterTheme { MainScaffold(s, onRelink = {}) }
        } }
        fun settle(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { ui { scene.render(System.nanoTime() - t0).close() }; Thread.sleep(8) }
        }
        val drive = Drive(scene, ::settle)
        try {
            settle(2_000)
            ctrl(Key.T); settle(800)                     // a second tab
            ctrl(Key.Tab); settle(800)                   // back to the first
            if (tab != Tab.STANDING) ctrl(listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)[tab.ordinal])
            settle(1_500)
            prep(drive); settle(1_500)
            val atTop = body(scene, t0, "$name-top")
            repeat(12) {
                ui { scene.sendPointerEvent(PointerEventType.Move, Offset(600f, 600f)) }
                ui { scene.sendPointerEvent(PointerEventType.Scroll, Offset(600f, 600f), scrollDelta = Offset(0f, if (up) -3f else 3f)) }
                settle(40)
            }
            settle(1_000)
            val left = body(scene, t0, "$name-left")
            assertFalse("the $name screen did not scroll (the control)", left.contentEquals(atTop))
            away(drive); settle(1_500)
            body(scene, t0, "$name-away")
            back(drive)
            ui { scene.sendPointerEvent(PointerEventType.Move, Offset(600f, 600f)) }   // where the scrolling pointer was
            settle(1_500)
            val again = body(scene, t0, "$name-back")
            val differ = left.indices.count { left[it] != again[it] }
            assertTrue("$name came back changed: $differ pixels differ", differ == 0)
        } finally { ui { scene.close() } }
    }

    /** A RESTART: the tab's screen scrolled, eumeter closed, started again on the saved strip — where it was. */
    private fun keptAcrossRestart(tab: Tab) {
        val s = seeded()
        Prefs.setWorkspacesJson(JSONArray().put(JSONObject().put("tab", tab.name).put("active", true)).toString())
        val t0 = System.nanoTime()
        fun scene() = ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}) } } }
        fun settle(scene: ImageComposeScene, ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { ui { scene.render(System.nanoTime() - t0).close() }; Thread.sleep(8) }
        }
        val first = scene()
        val left: IntArray
        try {
            settle(first, 2_500)
            val atTop = body(first, t0, "RESTART-$tab-top")
            repeat(12) {
                ui { first.sendPointerEvent(PointerEventType.Move, Offset(600f, 600f)) }
                ui { first.sendPointerEvent(PointerEventType.Scroll, Offset(600f, 600f), scrollDelta = Offset(0f, 3f)) }
                settle(first, 40)
            }
            ui { first.sendPointerEvent(PointerEventType.Move, Offset(1150f, 860f)) }
            settle(first, 2_000)
            left = body(first, t0, "RESTART-$tab-left")
            assertFalse("the $tab screen did not scroll (the control)", left.contentEquals(atTop))
        } finally { ui { first.close() } }
        println("strip after the first run: " + Prefs.workspacesJson())
        val second = scene()
        try {
            ui { second.sendPointerEvent(PointerEventType.Move, Offset(1150f, 860f)) }
            settle(second, 2_500)
            val again = body(second, t0, "RESTART-$tab-again")
            val differ = left.indices.count { left[it] != again[it] }
            assertTrue("$tab came back elsewhere after a restart: $differ pixels differ", differ == 0)
        } finally { ui { second.close() } }
    }

    @Test fun `the metrics list comes back where it was after a restart`() = keptAcrossRestart(Tab.METRICS)
    @Test fun `the log comes back where it was after a restart`() = keptAcrossRestart(Tab.LOG)

    @Test fun `the log keeps its scroll`() = kept(Tab.LOG)
    @Test fun `the log's timeline keeps its view and scroll`() = kept(Tab.LOG, "TIMELINE", prep = { click(this, Offset(171f, 129f)) })
    @Test fun `the metrics list keeps its scroll`() = kept(Tab.METRICS)
    @Test fun `the metrics' Active list keeps its sub-tab and scroll`() = kept(Tab.METRICS, "ACTIVE", prep = { click(this, Offset(646f, 177f)) })
    @Test fun `the metrics' sub-tabs each keep their own scroll`() =
        kept(Tab.METRICS, "SUBTABS", away = { click(this, Offset(646f, 177f)) }, back = { click(this, Offset(289f, 177f)) })
    @Test fun `a standing note keeps its scroll`() = kept(Tab.STANDING)
    @Test fun `a note's pages each keep their own place`() =
        kept(Tab.STANDING, "PAGES", away = {
            // page B, read from its top: its place must not become A's
            click(this, Offset(PAGE_B_X, PAGE_Y)); settle(400)
            repeat(40) { ui { scene.sendPointerEvent(PointerEventType.Scroll, Offset(600f, 600f), scrollDelta = Offset(0f, -6f)) }; settle(10) }
            settle(800)
        }, back = { click(this, Offset(PAGE_A_X, PAGE_Y)) }, up = true)
}
