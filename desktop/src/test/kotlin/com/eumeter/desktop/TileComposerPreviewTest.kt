package com.eumeter.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.look.EuListMemory
import com.eumeter.look.LocalEuListMemory
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.TileChannel
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.TileDrop
import com.eumeter.ui.model.TilePath
import com.eumeter.ui.model.TileSource
import com.eumeter.ui.model.TileTree.BAR
import com.eumeter.ui.model.TileTree.COLOUR
import com.eumeter.ui.model.enrichPanels
import com.eumeter.ui.model.tileLiveOf
import com.eumeter.ui.panel.TileComposer
import com.eumeter.ui.panel.TileDragState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

/**
 * The tile composer drawn off-screen at a phone's width and a desktop's so
 * it can be LOOKED at (build/icon-preview/tile-composer-*.png), and its
 * carrying driven with real pointer events, by mouse and by finger. Made-up
 * metrics only: nothing here reads a record.
 */
class TileComposerPreviewTest {
    private val now = System.currentTimeMillis()
    private val steps = PanelMetric(1, "Steps", PanelInputType.NUMERIC, uid = "u1", unit = "steps",
        config = """{"accumulate":true,"goalValue":10000,"resetMode":"fixed","periodResetAnchor":"04:00"}""")
    private val water = PanelMetric(2, "Water", PanelInputType.NUMERIC, uid = "u2", unit = "ml",
        config = """{"accumulate":true,"goalValue":1500,"resetMode":"fixed","periodResetAnchor":"04:00"}""")
    private val entries = listOf(3200.0, 2100.0, 1500.0).mapIndexed { i, v ->
        PanelEntry(id = 100L + i, metricId = 1, timestamp = now - (i + 1) * 20 * 60_000L, valueNumeric = v)
    } + PanelEntry(id = 200, metricId = 2, timestamp = now - 90 * 60_000L, valueNumeric = 600.0)
    private val panels = listOf(steps, water).mapIndexed { i, m -> PanelWithContent(PanelBox(m.id, i, 0, 2, 1), listOf(m)) }
    // The engine's own pass: it also leaves the tiles a look may follow where the composer asks for them.
    private val enriched = enrichPanels(panels, entries, now)
    private val live = tileLiveOf(enriched, { id -> entries.filter { it.metricId == id } })

    private val fresh = TileSource.Fresh(6.0)
    private val rich = TileChannels(
        TileChannel(follow = TileSource.Reversed(fresh)),
        TileChannel(on = true, from = FillFrom.BOTTOM, follow = TileSource.AllOf(listOf(
            TileSource.Goal,
            TileSource.AnyOf(listOf(TileSource.Of("u2", TileSource.Goal), TileSource.Active)),
            TileSource.Reversed(TileSource.PeriodPassed),
        ))),
    )

    @Composable
    private fun Framed(dialect: PointerDialect, list: Boolean, content: @Composable () -> Unit) {
        com.eumeter.look.EuFamily(dark = true) {
            CompositionLocalProvider(
                LocalPointerDialect provides dialect,
                // The shelf as one list, where a test wants every ingredient's grip on screen.
                LocalEuListMemory provides if (list) EuListMemory.of({ slot -> "list".takeIf { "view" in slot.lowercase() } }, { _, _ -> }) else null,
            ) { Surface(color = Color(0xFF14110E), modifier = Modifier.fillMaxSize()) { content() } }
        }
    }

    private fun save(scene: ImageComposeScene, name: String, nanos: Long) {
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, name).writeBytes(scene.render(nanos).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
    }

    private fun shot(name: String, w: Int, h: Int, dialect: PointerDialect, board: TileChannels, metricId: Long? = 1) {
        val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f)) {
            Framed(dialect, list = false) {
                TileComposer(board, {}, Color(0xFFD4860A), Color(0xFF3A3530), "Steps", unit = "steps", metricId = metricId, liveOf = { live(it) })
            }
        }
        try {
            // The live tile and the other tiles arrive a moment after the first frame.
            var t = 0L
            repeat(30) { scene.render(t); t += 30_000_000L; Thread.sleep(5) }
            save(scene, name, t + 700_000_000L)
        } finally { scene.close() }
    }

    @Test fun pictures() {
        shot("tile-composer-phone.png", 360, 1500, PointerDialect.Touch, rich)
        shot("tile-composer-phone-start.png", 360, 900, PointerDialect.Touch, TileChannels.DEFAULT)
        shot("tile-composer-desktop.png", 1040, 760, PointerDialect.Mouse, rich)
        shot("tile-composer-new-metric.png", 360, 640, PointerDialect.Touch, TileChannels(null, TileChannel(on = true)), metricId = null)
    }

    // ── Carrying, with a pointer ────────────────────────────────────────────

    private class Stage(val scene: ImageComposeScene, val drag: TileDragState, val board: () -> TileChannels) {
        private val t0 = System.currentTimeMillis()
        var nowMs = 0L
        fun frames(ms: Long = 40) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                nowMs = System.currentTimeMillis() - t0
                scene.render(nowMs * 1_000_000L)
                Thread.sleep(4)
            }
        }

        /** Presses on the grip for [key], carries it to [to] in small steps, and (with [release]) lets go. */
        fun carry(key: Any?, to: Offset, type: PointerType, release: Boolean = true) {
            val from = assertNotNull("a grip for $key", drag.gripCentre(key)).let { drag.gripCentre(key)!! }
            val held = PointerButtons(isPrimaryPressed = true)
            val button = if (type == PointerType.Mouse) PointerButton.Primary else null
            if (type == PointerType.Mouse) { scene.sendPointerEvent(PointerEventType.Move, from, timeMillis = nowMs, type = type); frames(20) }
            scene.sendPointerEvent(PointerEventType.Press, from, timeMillis = nowMs, type = type, buttons = held, button = button)
            frames(30)
            val steps = 14
            for (i in 1..steps) {
                val at = Offset(from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps)
                scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = nowMs, type = type, buttons = held)
                frames(16)
            }
            if (release) letGo(to, type)
        }

        fun letGo(at: Offset, type: PointerType) {
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = nowMs, type = type, buttons = PointerButtons(),
                button = if (type == PointerType.Mouse) PointerButton.Primary else null)
            frames(80)
        }

        fun box(vararg path: Int) = drag.boxes().first { it.path == path.toList() }
        fun zone(channel: Int) = drag.zones().first { it.channel == channel }
    }

    private fun stage(w: Int, h: Int, dialect: PointerDialect, start: TileChannels, act: Stage.() -> Unit) {
        var board by mutableStateOf(start)
        val drag = TileDragState()
        val scene = ImageComposeScene(width = w, height = h, density = Density(1f)) {
            Framed(dialect, list = true) {
                TileComposer(board, { board = it }, Color(0xFFD4860A), Color(0xFF3A3530), "Steps", unit = "steps", metricId = 1, drag = drag, liveOf = { live(it) })
            }
        }
        try {
            val s = Stage(scene, drag) { board }
            s.frames(160)
            s.act()
        } finally { scene.close() }
    }

    private val a = TileSource.Goal
    private val b = TileSource.Active
    private val c = TileSource.Count(3.0)
    private val plain = TileChannels(null, TileChannel(on = true, follow = TileSource.AllOf(listOf(a, b, c))))

    private fun carryCases(w: Int, h: Int, dialect: PointerDialect, type: PointerType, tag: String) {
        // Reorder within its group: the last card carried to the top edge of the first.
        stage(w, h, dialect, plain) {
            val first = box(BAR, 0)
            carry(listOf(BAR, 2), Offset(first.left + 120f, first.top + 3f), type)
            assertEquals(TileSource.AllOf(listOf(c, a, b)), board().fill!!.follow)
        }
        // To the other channel: a bar's card carried onto the colour's heading; the colour follows it and nothing else.
        stage(w, h, dialect, plain) {
            val colour = zone(COLOUR)
            carry(listOf(BAR, 1), Offset(colour.left + 60f, colour.top + 14f), type, release = false)
            assertEquals(TileDrop.Wire(COLOUR), drag.drop)
            save(scene, "tile-composer-carry-$tag.png", nowMs * 1_000_000L)
            letGo(Offset(colour.left + 60f, colour.top + 14f), type)
            assertEquals(b, board().saturation!!.follow)
            assertEquals(TileSource.AllOf(listOf(a, c)), board().fill!!.follow)
        }
        // Onto another card: the composer asks how the two are put together and changes nothing until it is answered.
        stage(w, h, dialect, plain) {
            val colour = box(COLOUR)
            val at = Offset(colour.left + 120f, (colour.top + colour.bottom) / 2f)
            carry(listOf(BAR, 0), at, type, release = false)
            assertEquals(TileDrop.Onto(listOf(COLOUR)), drag.drop)
            letGo(at, type)
            assertEquals(plain, board())
            save(scene, "tile-composer-join-$tag.png", nowMs * 1_000_000L)
        }
        // Off everything: the card is taken away. Carried to the very edge beside the channels, where no channel is.
        stage(w, h, dialect, plain) {
            val bar = zone(BAR)
            carry(listOf(BAR, 1), Offset(bar.left - 6f, bar.top + 20f), type, release = false)
            assertEquals(TileDrop.Out, drag.drop)
            letGo(Offset(bar.left - 6f, bar.top + 20f), type)
            assertEquals(TileSource.AllOf(listOf(a, c)), board().fill!!.follow)
        }
    }

    @Test fun `cards are carried with the mouse on a desktop's width`() = carryCases(1040, 900, PointerDialect.Mouse, PointerType.Mouse, "desktop")

    @Test fun `cards are carried with a finger on a phone's width`() = carryCases(360, 1500, PointerDialect.Touch, PointerType.Touch, "phone")

    @Test fun `an ingredient is carried from the shelf onto a channel and into a group`() {
        // Beside the board on a desktop's width, the shelf as a list: "Logged this period" onto the bar's heading.
        stage(1040, 900, PointerDialect.Mouse, TileChannels.DEFAULT) {
            val bar = zone(BAR)
            carry("active", Offset(bar.left + 60f, bar.top + 14f), PointerType.Mouse)
            assertEquals(TileChannel(on = true, follow = TileSource.Active), board().fill)
        }
        stage(1040, 900, PointerDialect.Mouse, plain) {
            val second = box(BAR, 1)
            carry("met", Offset(second.left + 120f, second.top + 3f), PointerType.Mouse)
            assertEquals(TileSource.AllOf(listOf(a, TileSource.GoalMet, b, c)), board().fill!!.follow)
        }
    }

    @Test fun `the live tile reads the metric's own entries`() {
        val l = live(1)!!
        // 6 800 of 10 000 steps; water is at 600 of 1 500.
        assertEquals(0.68f, l.reader(now)(TileSource.Goal), 0.01f)
        assertEquals(0.4f, l.reader(now)(TileSource.Of("u2", TileSource.Goal)), 0.01f)
        val look = l.look(TileChannels(TileChannel(on = false), TileChannel(on = true, follow = TileSource.Count(6.0))), now)
        assertEquals(1f, look.saturation!!, 0f)
        assertEquals(0.5f, look.fill!!.fraction, 0.001f)
        assertEquals("3200", l.latestWords)
    }

    @Suppress("unused") private fun path(vararg p: Int): TilePath = p.toList()
}
