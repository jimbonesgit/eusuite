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
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.LayoutGridScreen
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE REAL HOME, three pages, one gutter click. Jim (2026-09-23): "the
 * next page buttons you added take to last page not next" — everything
 * ran to the last page. This drives LayoutGridScreen itself and records
 * every page it shows.
 */
class HomePageFlipHarnessTest {

    private fun store(): DesktopStore {
        val dir = Files.createTempDirectory("flip").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        for (page in 0..2) {
            val m = Ops.saveMetricForm(s, MetricForm(name = "m$page", inputType = PanelInputType.BOOLEAN))
            PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id"))
            val pid = PanelOps.panelsOf(s.ownLayout()!!).last().optLong("id")
            PanelOps.setPage(s, pid, page)
        }
        return s
    }

    private fun drive(act: (scene: ImageComposeScene, frames: (Long) -> Unit, now: () -> Long) -> Unit): List<Int> {
        val s = store()
        val shown = mutableListOf<Int>()
        val scene = ImageComposeScene(width = 1200, height = 700, density = Density(1f)) {
            EumeterTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    LayoutGridScreen(s, roomStore = null, onPageShown = { shown += it })
                }
            }
        }
        // REAL TIME: PressVote reads the wall clock, so simulated frames
        // that run slow under load read one push as two (a harness flake).
        val t0 = System.currentTimeMillis()
        var now = 0L
        fun frames(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                now = System.currentTimeMillis() - t0
                scene.render(now * 1_000_000L).close()
                Thread.sleep(4)
            }
            now = System.currentTimeMillis() - t0
        }
        try {
            frames(300)
            act(scene, ::frames) { now }
            frames(800)
            System.getenv("SHOT_DIR")?.let { d ->
                val img = scene.render((now + 1) * 1_000_000L)
                File(d, "home-gutters.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally { scene.close() }
        println("HARNESS pages shown=$shown")
        return shown
    }

    @Test
    fun `clicking the right gutter once shows the next page, not the last`() {
        val shown = drive { scene, frames, now ->
            val pos = Offset(1100f, 450f)
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now())
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now())
            frames(100)
            scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now())
            frames(32)
            scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now())
            frames(32)
        }
        assertEquals(listOf(0, 1), shown)
    }

    @Test
    fun `hovering long enough for the tooltip, then clicking twice, walks 0-1-2`() {
        val shown = drive { scene, frames, now ->
            val pos = Offset(1100f, 450f)
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now())
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now())
            frames(1500) // the tooltip has long appeared
            repeat(2) {
                scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now())
                frames(48)
                scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now())
                frames(700) // past the slide
            }
        }
        assertEquals(listOf(0, 1, 2), shown)
    }

    @Test
    fun `six sideways steps over a hovered gutter show the next page only`() {
        val shown = drive { scene, frames, now ->
            val pos = Offset(1100f, 450f)
            val source = javax.swing.JPanel()
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now())
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now())
            frames(1500)
            var last = 0L
            for (t in listOf(0L, 64L, 122L, 216L, 308L, 487L)) {
                frames(t - last); last = t
                val press = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED, now(), 0, 1100, 450, 1, false, 5)
                scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now(), nativeEvent = press)
                frames(16)
                val release = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_RELEASED, now(), 0, 1100, 450, 1, false, 5)
                scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now(), nativeEvent = release)
            }
        }
        assertEquals(listOf(0, 1), shown)
    }

    @Test
    fun `two sideways pushes over the grid walk 0-1-2, not 0-1-1`() {
        val shown = drive { scene, frames, now ->
            val pos = Offset(600f, 450f)
            val source = javax.swing.JPanel()
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now())
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now())
            frames(100)
            repeat(2) {
                val press = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED, now(), 0, 600, 450, 1, false, 5)
                scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now(), nativeEvent = press)
                frames(16)
                val release = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_RELEASED, now(), 0, 600, 450, 1, false, 5)
                scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now(), nativeEvent = release)
                frames(700) // past the vote, the slide and the burst gap
            }
        }
        assertEquals(listOf(0, 1, 2), shown)
    }

    @Test
    fun `one sideways step over the grid shows the next page`() {
        val shown = drive { scene, frames, now ->
            val pos = Offset(600f, 450f)
            val source = javax.swing.JPanel()
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now())
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now())
            frames(100)
            val press = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED, now(), 0, 600, 450, 1, false, 5)
            scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now(), nativeEvent = press)
            frames(16)
            val release = java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_RELEASED, now(), 0, 600, 450, 1, false, 5)
            scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now(), nativeEvent = release)
            frames(16)
        }
        assertEquals(listOf(0, 1), shown)
    }
}
