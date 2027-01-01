package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.LayoutGridScreen
import com.eumeter.ui.grid.edgePushed
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.neighbourPage
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE REAL HOME, a tile carried with the mouse to the page on the right, where the page numbers have a gap (0, 4):
 * it made a new page between the two, and from there another, never the page meant (T83, Jim, 2027-01-01).
 */
class HomePageCarryHarnessTest {

    private fun store(vararg pages: Int): DesktopStore {
        val s = DesktopStore(Files.createTempDirectory("carry").toFile(), writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", JSONArray()).put("panelMetrics", JSONArray()))
        pages.forEachIndexed { i, page ->
            val m = Ops.saveMetricForm(s, MetricForm(name = "m$i", inputType = PanelInputType.BOOLEAN))
            PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id"))
            PanelOps.move(s, PanelOps.panelsOf(s.ownLayout()!!).last().optLong("id"), 0, 0, page)
        }
        return s
    }
    private fun DesktopStore.tiles() = PanelOps.panelsOf(ownLayout()!!)
    private fun DesktopStore.pageOf(i: Int) = tiles()[i].optInt("gridPage")

    /** The first tile picked up and carried by [path]; [let go] at the end. A picture on the way when asked. */
    private fun carry(s: DesktopStore, path: List<Pair<Offset, Long>>, shown: MutableList<Int> = mutableListOf(), shot: String? = null, page: Int = 0) {
        val scene = ImageComposeScene(width = 1200, height = 700, density = Density(1f)) {
            EumeterTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    LayoutGridScreen(s, roomStore = null, onPageShown = { shown += it })
                }
            }
        }
        val t0 = System.currentTimeMillis()
        fun now() = System.currentTimeMillis() - t0
        fun frames(ms: Long) { val end = now() + ms; while (now() < end) { scene.render(now() * 1_000_000L).close(); Thread.sleep(4) } }
        fun send(t: PointerEventType, at: Offset, down: Boolean, b: PointerButton?) =
            scene.sendPointerEvent(t, at, timeMillis = now(), buttons = PointerButtons(isPrimaryPressed = down && b != PointerButton.Secondary, isSecondaryPressed = down && b == PointerButton.Secondary), button = b)
        try {
            frames(300)
            val start = path.first().first
            send(PointerEventType.Enter, start, false, null); send(PointerEventType.Move, start, false, null)
            // to the page meant, by the right gutter, a click each
            repeat(page) {
                val g = Offset(1150f, 350f)
                send(PointerEventType.Move, g, false, null); frames(60)
                send(PointerEventType.Press, g, true, PointerButton.Primary); frames(30)
                send(PointerEventType.Release, g, false, PointerButton.Primary); frames(600)
            }
            // a right click on empty space: arrange
            val empty = Offset(600f, 600f)
            send(PointerEventType.Move, empty, false, null)
            send(PointerEventType.Press, empty, true, PointerButton.Secondary); frames(30)
            send(PointerEventType.Release, empty, false, PointerButton.Secondary); frames(300)
            send(PointerEventType.Move, start, false, null)
            send(PointerEventType.Press, start, true, PointerButton.Primary); frames(60)
            var at = start
            for ((to, wait) in path) {
                repeat(6) { k -> send(PointerEventType.Move, at + (to - at) * ((k + 1) / 6f), true, null); frames(16) }
                at = to; frames(wait)
            }
            shot?.let { n -> System.getenv("SHOT_DIR")?.let { d -> File(d, n).writeBytes(scene.render(now() * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
            send(PointerEventType.Release, at, false, PointerButton.Primary); frames(600)
        } finally { scene.close() }
    }
    private val tile = Offset(380f, 50f)
    private val beside = Offset(1000f, 200f)

    @Test fun `the page beside is the next one that exists, a new one only past the end`() {
        assertEquals(4, neighbourPage(listOf(0, 4), 0, +1)); assertEquals(0, neighbourPage(listOf(0, 4), 4, -1))
        assertEquals(5, neighbourPage(listOf(0, 4), 4, +1)); assertEquals(-1, neighbourPage(listOf(0, 4), 0, -1))
        assertEquals(-2, neighbourPage(listOf(-2, 0), 0, -1))
    }

    @Test fun `held beside the page, the tile goes to the next page, and the page shown is that one`() {
        val s = store(0, 4, 0); val shown = mutableListOf<Int>()
        carry(s, listOf(tile to 0L, beside to 1200L), shown)
        assertEquals(4, s.pageOf(0)); assertEquals(4, shown.last())
        val (a, b) = s.tiles()[0] to s.tiles()[1]
        assertTrue("it lies on no other tile", a.optInt("gridCol") != b.optInt("gridCol") || a.optInt("gridRow") != b.optInt("gridRow"))
    }

    @Test fun `let go beside the page, it goes there without the wait`() {
        val s = store(0, 4, 0)
        carry(s, listOf(tile to 0L, beside to 120L), shot = "carry-next.png")
        assertEquals(4, s.pageOf(0))
    }

    @Test fun `alone on a page between two, it goes to either of them`() {
        for ((to, page) in listOf(beside to 4, Offset(200f, 200f) to 0)) {
            val s = store(1, 0, 4)
            carry(s, listOf(tile to 0L, to to 120L), page = 1)
            assertEquals(page, s.pageOf(0))
        }
    }

    @Test fun `let go beside the last page it stays, held there it makes a new one`() {
        val s = store(0, 0)
        carry(s, listOf(tile to 0L, beside to 120L)); assertEquals(0, s.pageOf(0))
        val t = store(0, 0)
        carry(t, listOf(tile to 0L, beside to 1200L)); assertEquals(1, t.pageOf(0))
    }

    @Test fun `the edge lights for a tile pushed off the page, not for a small one set down in the last column`() {
        // a phone's page 360 wide, one dp one px, the edge 18: a 40 wide tile, a 170 wide one
        fun at(finger: Float, grab: Float, w: Float, start: Float = 180f) = edgePushed(finger, start, finger - grab, w, 360f, 18f, 1f)
        assertEquals(0, at(345f, 25f, 40f)); assertEquals(0, at(18f, 18f, 40f))
        assertEquals(+1, at(345f, 20f, 170f)); assertEquals(-1, at(10f, 85f, 170f))
        assertEquals(+1, at(356f, 38f, 40f)); assertEquals(-1, at(2f, 2f, 40f))
        assertEquals("taken there and moved straight down", 0, at(356f, 36f, 40f, start = 356f))
        assertEquals(0, at(180f, 85f, 170f))
    }

    @Test fun `let go inside the page, it stays on the page`() {
        val s = store(0, 4)
        carry(s, listOf(tile to 0L, Offset(700f, 300f) to 1200L))
        assertEquals(0, s.pageOf(0))
    }
}
