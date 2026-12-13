package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.ui.HomeEditGrid
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.HomeAdapter
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE BUMP PREVIEW, in the real edit grid. Jim (2026-09-30): "live
 * movement options before dropping to show where things go like android
 * home screen". A tile is dragged onto a neighbour's edge and HELD: the
 * neighbour must be drawn at the cell it will land in before the button is
 * let go, go back when the pointer moves away, and — the point of it — the
 * release must store exactly what was shown.
 *
 * What is DRAWN is read off the rendered frame (a tile's fill at a cell's
 * centre), not off the composition's state, so this fails if the preview
 * is computed but never reaches the screen.
 */
class BumpPreviewHarnessTest {

    // The pane under test: 16dp in from the scene's corner, density 1.
    private val pad = 16f
    private val paneWidth = 800f - 2 * pad
    private val gap = 8f
    private val cellH = 36f
    private val cellW = (paneWidth - gap * 7) / 8
    private val colStride = cellW + gap
    private val rowStride = cellH + gap

    /** Scene position of the centre of a 2×2 tile whose top-left cell is (col,row). */
    private fun tileCentre(col: Int, row: Int) = Offset(
        pad + col * colStride + (2 * cellW + gap) / 2f,
        pad + row * rowStride + (2 * cellH + gap) / 2f,
    )

    /** Three 2×2 panels in a row: a (0,0) · b (2,0) · c (4,0); returns ids. */
    private fun store(): Pair<DesktopStore, List<Long>> {
        val dir = Files.createTempDirectory("bump").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        val ids = listOf("a", "b", "c").map { name ->
            val m = Ops.saveMetricForm(s, MetricForm(name = name, inputType = PanelInputType.BOOLEAN))
            PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id"))
            PanelOps.panelsOf(s.ownLayout()!!).last().optLong("id")
        }
        return s to ids
    }

    private fun cellOf(s: DesktopStore, id: Long): Pair<Int, Int> =
        PanelOps.panelsOf(s.ownLayout()!!).first { it.optLong("id") == id }
            .let { it.optInt("gridCol") to it.optInt("gridRow") }

    private class Run(
        val scene: ImageComposeScene,
        val frames: (Long) -> Unit,
        val now: () -> Long,
        val shot: (String) -> org.jetbrains.skia.Image,
    )

    /** The pick set the grid reported last (the host's editPicked). */
    private var picked by androidx.compose.runtime.mutableStateOf(emptySet<Long>())

    private fun drive(s: DesktopStore, act: Run.() -> Unit) {
        val scene = ImageComposeScene(width = 800, height = 420, density = Density(1f)) {
            EumeterTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    // The home's own wiring: panels re-read on each store revision.
                    val revision by s.revision.collectAsState()
                    val adapter = remember { HomeAdapter(s) }
                    val panels = remember(revision) { adapter.panels(s.ownLayout()) }
                    // The home's edit grid (the shared EditTileGrid), faceless:
                    // each tile is its plain edit fill.
                    HomeEditGrid(
                        store = s,
                        panels = panels,
                        doorRooms = emptyMap(),
                        carriedFor = { null },
                        onDropOnDoor = { _, _, _, _ -> },
                        onMoveToPage = { _, _ -> },
                        onDetachChild = {},
                        onExtractMetric = { _, _ -> },
                        onRemove = {},
                        onExit = {},
                        picked = picked,
                        onPickedChange = { picked = it },
                    )
                }
            }
        }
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
        fun shot(name: String): org.jetbrains.skia.Image {
            now = System.currentTimeMillis() - t0
            val img = scene.render(now * 1_000_000L)
            System.getenv("SHOT_DIR")?.let { d ->
                File(d).mkdirs()
                File(d, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            return img
        }
        try {
            frames(200)
            Run(scene, ::frames, { now }, ::shot).act()
        } finally { scene.close() }
    }

    /** The colour drawn at a scene position. */
    private fun org.jetbrains.skia.Image.at(p: Offset): Int {
        val bmp = org.jetbrains.skia.Bitmap()
        bmp.allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(width, height))
        org.jetbrains.skia.Canvas(bmp).drawImage(this, 0f, 0f)
        return bmp.getColor(p.x.toInt(), p.y.toInt())
    }

    /** A point inside a 2×2 tile at (col,row) that no label, pill, ghost
     *  or floating label covers: low on its left edge. */
    private fun probe(col: Int, row: Int) = Offset(
        pad + col * colStride + 6f,
        pad + row * rowStride + (2 * cellH + gap) - 22f,
    )

    @Test
    fun `a held drag shows the bumped tile where the drop then puts it`() {
        val (s, ids) = store()
        val (a, b, c) = ids
        assertEquals(listOf(0 to 0, 2 to 0, 4 to 0), ids.map { cellOf(s, it) })

        drive(s) {
            val rest = shot("1-rest")
            val tileFill = rest.at(probe(2, 0))
            val emptyFill = rest.at(probe(2, 2))
            assertTrue("a tile's fill must differ from the empty grid", tileFill != emptyFill)

            // Pick a up by its centre and carry it one column right: its
            // landing (1,0) overlaps b's left edge — a DISPLACE, not a merge.
            val grab = tileCentre(0, 0)
            val held = Offset(grab.x + colStride, grab.y)
            scene.sendPointerEvent(PointerEventType.Move, grab, timeMillis = now())
            frames(32)
            scene.sendPointerEvent(PointerEventType.Press, grab, timeMillis = now())
            frames(32)
            for (i in 1..8) {
                scene.sendPointerEvent(
                    PointerEventType.Move,
                    Offset(grab.x + colStride * i / 8f, grab.y), timeMillis = now(),
                )
                frames(16)
            }

            // What the release WILL do, asked of the rule the release uses.
            val predicted = PanelOps.displacementLanding(s, a, 1, 0, b)!!
            println("HARNESS predicted landing for b=$predicted")
            assertEquals(
                GridEdit.GhostState.DISPLACE,
                GridEdit.ghostStateFor(a, 1, 0, 2, 2, PanelOps.boxesOf(s, a)),
            )

            // HELD, not released: past the dwell (DISPLACE_DWELL_MS) and the
            // slide, b is DRAWN at its landing and its own cell is empty
            // grid — while nothing is stored yet.
            frames(400 + com.eumeter.ui.gesture.GestureSpec.DISPLACE_DWELL_MS)
            val mid = shot("2-held-mid-drag")
            assertEquals("stored positions untouched mid-drag", 2 to 0, cellOf(s, b))
            assertEquals("stored positions untouched mid-drag", 0 to 0, cellOf(s, a))
            assertEquals("b drawn at its predicted cell", tileFill, mid.at(probe(predicted.first, predicted.second)))
            assertEquals("c has not moved", tileFill, mid.at(probe(4, 0)))
            // b's own cell, right of the ghost (the ghost covers columns 1–2).
            assertEquals("b is gone from its own cell", emptyFill, mid.at(probe(3, 0)))

            // Pointer moves on to free space (rows below, clear of the cell
            // b was previewed in): b slides back.
            val away = Offset(held.x, held.y + 5 * rowStride)
            for (i in 1..6) {
                scene.sendPointerEvent(
                    PointerEventType.Move,
                    Offset(held.x, held.y + 5 * rowStride * i / 6f), timeMillis = now(),
                )
                frames(16)
            }
            frames(400)
            val back = shot("3-moved-away")
            assertEquals("b back on its own cell", tileFill, back.at(probe(2, 0)))
            assertEquals("the previewed cell is empty again", emptyFill, back.at(probe(predicted.first, predicted.second)))

            // Back over b's edge, hold, and let go.
            for (i in 1..6) {
                scene.sendPointerEvent(
                    PointerEventType.Move,
                    Offset(away.x, away.y - 5 * rowStride * i / 6f), timeMillis = now(),
                )
                frames(16)
            }
            frames(400 + com.eumeter.ui.gesture.GestureSpec.DISPLACE_DWELL_MS)
            val again = shot("4-held-again")
            assertEquals(tileFill, again.at(probe(predicted.first, predicted.second)))
            scene.sendPointerEvent(PointerEventType.Release, held, timeMillis = now())
            // Every frame from the release on: b stays on its previewed cell
            // and never shows on its old one — no trip back while the write
            // comes round, none when the settle hold lets go.
            val justAfter = shot("5-just-released")
            val deadline = System.currentTimeMillis() + 1500 // past the settle hold
            var watched = 0
            while (System.currentTimeMillis() < deadline) {
                val f = scene.render(now() * 1_000_000L + ++watched)
                assertEquals("frame $watched after release", tileFill, f.at(probe(predicted.first, predicted.second)))
                assertEquals("frame $watched after release", emptyFill, f.at(probe(3, 0)))
                frames(12)
            }
            println("HARNESS frames watched after release=$watched")
            val settled = shot("6-settled")

            // WHAT WAS SHOWN IS WHAT WAS STORED.
            assertEquals("the mover landed where its ghost was", 1 to 0, cellOf(s, a))
            assertEquals("the bumped tile is stored where it was previewed", predicted, cellOf(s, b))
            assertEquals(4 to 0, cellOf(s, c))
            // …and drawn there, from the first frame after release to rest:
            // no trip back to the old cell on the way.
            assertEquals(tileFill, justAfter.at(probe(predicted.first, predicted.second)))
            assertEquals(tileFill, settled.at(probe(predicted.first, predicted.second)))
            assertEquals(tileFill, settled.at(probe(1, 0)))
        }
    }

    /** THE POINTER DIALECT: a right-click on a tile is the mouse's hold — it
     *  picks the tile, and never moves it, however the pointer drifts. */
    @Test
    fun `a right-click picks a tile and never drags it`() {
        val (s, ids) = store()
        val (_, b, _) = ids
        drive(s) {
            val at = tileCentre(2, 0)
            val right = androidx.compose.ui.input.pointer.PointerButtons(isSecondaryPressed = true)
            scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = now())
            frames(32)
            scene.sendPointerEvent(
                PointerEventType.Press, at, timeMillis = now(), buttons = right,
                button = androidx.compose.ui.input.pointer.PointerButton.Secondary,
            )
            frames(32)
            // Drift well past the drag slop with the right button held.
            scene.sendPointerEvent(PointerEventType.Move, Offset(at.x + 3 * colStride, at.y), timeMillis = now(), buttons = right)
            frames(32)
            scene.sendPointerEvent(
                PointerEventType.Release, Offset(at.x + 3 * colStride, at.y), timeMillis = now(),
                buttons = androidx.compose.ui.input.pointer.PointerButtons(),
                button = androidx.compose.ui.input.pointer.PointerButton.Secondary,
            )
            frames(100)
            assertEquals("a right-drag never moves the tile", 2 to 0, cellOf(s, b))
            assertEquals(setOf(b), picked)
        }
    }
}
