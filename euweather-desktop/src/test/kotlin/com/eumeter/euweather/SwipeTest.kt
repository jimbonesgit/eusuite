package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * TURNING A PAGE TAKES THE SAME PUSH EITHER WAY (Jim, 2026-12-16: "going left is way harder than going right").
 * Three places, the middle one shown; the same movement once to each side, by trackpad and by finger.
 */
@OptIn(ExperimentalComposeUiApi::class)
class SwipeTest {
    private val a = Place("Aachen", "", 50.8, 6.1); private val b = Place("Berlin", "", 52.5, 13.4); private val c = Place("Celle", "", 52.6, 10.1)
    @After fun back() { OpenMeteo.standIn = null }

    /** Which place is shown after [act]; the window is 600 × 800 and starts on the middle place. */
    private fun after(w: Int = 600, act: (ImageComposeScene, tick: () -> Unit) -> Unit): String {
        val home = kotlin.io.path.createTempDirectory("euweather-swipe").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
        for (p in listOf(a, b, c)) store.add(p)
        store.select(b)
        val one = javaClass.getResource("/live/one.json")?.readText() ?: java.io.File("../euweather/src/test/resources/live/one.json").readText()
        OpenMeteo.standIn = { url -> if ("api.open-meteo.com/v1/forecast" in url && "models=" !in url) one.toByteArray() else throw java.net.UnknownHostException("stood in") }
        val host = DeskHost(DeskBack(), store)
        val scene = ImageComposeScene(w, 800, Density(1f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(store, 0) } }
            }
        }
        var t = 0L
        val tick = { scene.render(t); t += 16_000_000L; Thread.sleep(4) }
        repeat(60) { tick() }
        act(scene, tick)
        repeat(120) { tick() }
        scene.close(); home.deleteRecursively()
        return store.selected!!.name
    }

    private fun down(s: ImageComposeScene, tick: () -> Unit, w: Int, scrolled: Int) { if (scrolled > 0) { repeat(scrolled) { s.sendPointerEvent(PointerEventType.Scroll, Offset(w / 2f, 600f), scrollDelta = Offset(0f, 3f)); tick() }; repeat(30) { tick() } } }

    private fun trackpad(dx: Float, steps: Int, y: Float, gap: Int = 1) = after { s, tick ->
        s.sendPointerEvent(PointerEventType.Move, Offset(300f, y))
        repeat(steps) { s.sendPointerEvent(PointerEventType.Scroll, Offset(300f, y), scrollDelta = Offset(dx, 0f)); repeat(gap) { tick() } }
    }

    private fun finger(dx: Float, y: Float, steps: Int = 8, w: Int = 600, scrolled: Int = 0) = after(w) { s, tick ->
        down(s, tick, w, scrolled)
        var x = w / 2f - dx / 2
        s.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch); tick()
        repeat(steps) { x += dx / steps; s.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = PointerType.Touch); tick() }
        s.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
    }

    /** By trackpad, and by finger above and below the graph and with the page scrolled down. (On the graph a drag reads the hours, either way.) */
    @Test fun theSameEitherWay() {
        for (n in listOf(1, 3)) assertEquals("trackpad, $n steps", trackpad(-1f, n, 700f, 4) == a.name, trackpad(1f, n, 700f, 4) == c.name)
        assertEquals(a.name, trackpad(-1f, 3, 700f, 4))
        for ((y, scrolled) in listOf(130f to 0, 700f to 0, 400f to 8)) {
            assertEquals("finger at $y, left", a.name, finger(150f, y, w = 411, scrolled = scrolled))
            assertEquals("finger at $y, right", c.name, finger(-150f, y, w = 411, scrolled = scrolled))
        }
    }
}
