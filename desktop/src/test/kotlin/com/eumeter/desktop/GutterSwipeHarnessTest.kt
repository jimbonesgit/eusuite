package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.ui.PageGutter
import com.eumeter.desktop.ui.pageSwipe
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * HEADLESS HARNESS for the sideways push over a page gutter.
 *
 * Jim's trackpad (probe, 2026-09-23) sends a sideways push as DISCRETE
 * steps: a gentle push is ONE step, an ordinary one two steps 50–180 ms
 * apart, a long one four to six over half a second. In the app each step
 * is an X11 button-6/7 press that AWT renumbers to 4/5 (PageSwipe.kt).
 * One push must turn ONE page wherever the pointer is — over the grid,
 * or over a gutter.
 */
class GutterSwipeHarnessTest {

    private fun run(x: Float, steps: List<Long>, asScroll: Boolean = false, asStep: Boolean = false): List<String> {
        val flips = mutableListOf<String>()
        val scene = ImageComposeScene(width = 1000, height = 600, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().pageSwipe(enabled = true) { flips += "grid$it" })
                    PageGutter(
                        width = 300.dp, direction = +1, hasPage = true,
                        onFlip = { flips += "gutter$it" }, onResize = {}, onResizeEnd = {},
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        try {
            val source = javax.swing.JPanel()
            // REAL TIME. PressVote reads the wall clock; a frame loop that
            // sleeps a nominal 16 ms per frame runs slow under load, so a
            // 150 ms gap between presses became 250+ real ms and read as
            // two pushes (a harness flake, not the app). Wait by the clock.
            val t0 = System.currentTimeMillis()
            var now = 0L
            // EVERY FRAME'S PICTURE IS CLOSED (2026-12-07). render() hands back a picture held outside Java's heap
            // (2.4 MB here); this loop draws about 250 a second, Java's own heap stays small so nothing collects
            // them, and the eleven tests of this class together grew to over 7 GB: twice the machine ran out of
            // memory during a full :desktop:test and the kernel took the working session with it.
            fun frames(ms: Long) {
                val end = System.currentTimeMillis() + ms
                while (System.currentTimeMillis() < end) {
                    now = System.currentTimeMillis() - t0
                    scene.render(now * 1_000_000L).close()
                    Thread.sleep(4)
                }
                now = System.currentTimeMillis() - t0
            }
            val pos = Offset(x, 300f)
            scene.sendPointerEvent(PointerEventType.Enter, pos, timeMillis = now)
            scene.sendPointerEvent(PointerEventType.Move, pos, timeMillis = now)
            frames(100)
            var last = 0L
            for (t in steps) {
                frames(t - last); last = t
                if (asScroll) {
                    // The OTHER shape a sideways step can take: a scroll
                    // event carrying one notch of horizontal delta.
                    scene.sendPointerEvent(PointerEventType.Scroll, pos, scrollDelta = Offset(1f, 0f), timeMillis = now)
                    scene.render(now * 1_000_000L).close()
                    continue
                }
                if (asStep) {
                    // What reaches a window since 2027-01-01: each press made one wheel step (eu-desk SidewaysPush).
                    val step = com.eumeter.desk.SidewaysPush.Step(source, SideButtonEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED, now, x.toInt(), 300, 5), left = false)
                    scene.sendPointerEvent(PointerEventType.Scroll, pos, scrollDelta = Offset(1f, 0f), timeMillis = now, nativeEvent = step)
                    scene.render(now * 1_000_000L).close()
                    continue
                }
                // AWT button 5 = a "scroll right" step on this hardware.
                val press = SideButtonEvent(source, java.awt.event.MouseEvent.MOUSE_PRESSED, now, x.toInt(), 300, 5)
                scene.sendPointerEvent(PointerEventType.Press, pos, timeMillis = now, nativeEvent = press)
                scene.render(now * 1_000_000L).close()
                val release = SideButtonEvent(source, java.awt.event.MouseEvent.MOUSE_RELEASED, now, x.toInt(), 300, 5)
                scene.sendPointerEvent(PointerEventType.Release, pos, timeMillis = now, nativeEvent = release)
                scene.render(now * 1_000_000L).close()
            }
            frames(600) // past the vote window and the burst gap
        } finally {
            scene.close()
        }
        println("HARNESS x=$x steps=$steps flips=$flips")
        return flips
    }

    @Test fun `one gentle step over the grid turns one page`() = assertEquals(listOf("grid1"), run(200f, listOf(0)))
    @Test fun `two steps over the grid turn one page`() = assertEquals(listOf("grid1"), run(200f, listOf(0, 150)))
    @Test fun `six steps over the grid turn one page`() = assertEquals(listOf("grid1"), run(200f, listOf(0, 64, 122, 216, 308, 487)))
    @Test fun `one gentle step over the gutter turns one page`() = assertEquals(listOf("gutter1"), run(850f, listOf(0)))
    @Test fun `two steps over the gutter turn one page`() = assertEquals(listOf("gutter1"), run(850f, listOf(0, 150)))
    @Test fun `six steps over the gutter turn one page`() = assertEquals(listOf("gutter1"), run(850f, listOf(0, 64, 122, 216, 308, 487)))

    // The same pushes arriving as SCROLL DELTAS (one notch each): one push
    // is still one page, and two pushes 400 ms apart are two.
    @Test fun `six scroll notches over the grid turn one page`() =
        assertEquals(listOf("grid1"), run(200f, listOf(0, 64, 122, 216, 308, 487), asScroll = true))
    @Test fun `two scroll notches over the gutter turn one page`() =
        assertEquals(listOf("gutter1"), run(850f, listOf(0, 150), asScroll = true))
    @Test fun `two separate scroll pushes turn two pages`() =
        assertEquals(listOf("grid1", "grid1"), run(200f, listOf(0, 60, 500, 560), asScroll = true))
    @Test fun `two separate press pushes turn two pages`() =
        assertEquals(listOf("grid1", "grid1"), run(200f, listOf(0, 60, 500, 560)))

    // And as the steps the family makes of them: still one push, one page, as the presses were.
    @Test fun `one made step turns one page, over the grid and over the gutter`() {
        assertEquals(listOf("grid1"), run(200f, listOf(0), asStep = true)); assertEquals(listOf("gutter1"), run(850f, listOf(0), asStep = true))
    }
    @Test fun `six made steps turn one page`() = assertEquals(listOf("grid1"), run(200f, listOf(0, 64, 122, 216, 308, 487), asStep = true))
    @Test fun `two separate pushes of made steps turn two pages`() =
        assertEquals(listOf("grid1", "grid1"), run(200f, listOf(0, 60, 500, 560), asStep = true))
}
