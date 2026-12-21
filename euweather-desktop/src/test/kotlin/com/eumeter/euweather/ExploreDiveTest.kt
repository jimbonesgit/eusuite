package com.eumeter.euweather

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BoxCol
import com.eumeter.euweather.core.BoxFigures
import com.eumeter.euweather.core.Deep
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.World
import com.eumeter.euweather.core.WorldView
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EXPLORE'S PICTURES ARE WAYS DOWN (Jim, 2026-12-21): the dial's month tapped again, the map tapped, held and
 * pinched, and the trail of a dive. Drawn with the desktop's Compose and pressed with made-up fingers; nothing is
 * read from anyone's record and nothing is fetched.
 */
@OptIn(ExperimentalComposeUiApi::class)
class ExploreDiveTest {
    private fun scene(w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit): Pair<ImageComposeScene, () -> Unit> {
        val host = DeskHost(DeskBack())
        val s = ImageComposeScene(w, h, Density(1f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) { com.eumeter.look.EuFamily(true) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } } }
        }
        var t = 0L
        val tick = { s.render(t); t += 16_000_000L; Thread.sleep(2) }
        repeat(5) { tick() }
        return s to tick
    }

    /** A finger down and up at [at]; [holdMs] of real time between them (a hold is timed by the clock, not by frames). */
    private fun tap(s: ImageComposeScene, tick: () -> Unit, at: Offset, holdMs: Int = 0) {
        s.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch); repeat(2) { tick() }
        repeat(holdMs / 10) { Thread.sleep(10); tick() }
        s.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch); repeat(3) { tick() }
    }

    @Test fun theTrailGoesDownSidewaysAndBack() {
        val d = Dive("52.52_13.41", listOf(Stop.Month(7)))
        val deep = d.down(Stop.Years(7, Deep.HIGH)).down(Stop.Days(7, Deep.HIGH, 2003)).down(Stop.Course(Deep.HIGH, 2003))
        assertEquals("52.52_13.41|month:7/years:7:high/days:7:high:2003/course:high:2003", deep.code)
        assertEquals(deep, Dive.of(deep.code))
        // a stop already passed is gone back to: the trail never grows round in circles
        assertEquals(2, deep.down(Stop.Years(7, Deep.HIGH)).stops.size)
        assertEquals(listOf(Stop.Month(7), Stop.Years(7, Deep.RAIN)), d.down(Stop.Years(7, Deep.HIGH)).swap(Stop.Years(7, Deep.RAIN)).stops)
        assertEquals(3, deep.up()!!.stops.size); assertNull("up from the first stop closes it", d.up())
        assertNull(Dive.of(null)); assertNull(Dive.of("nonsense")); assertNull(Dive.of("1_2|days:13:high:2003")); assertNull(Dive.of("1_2|years:7:nosuch"))
        for (s in listOf(Stop.Months(Deep.RAIN), Stop.Month(0), Stop.Years(0, Deep.MEAN), Stop.Often(7, Deep.LOW), Stop.Days(2, Deep.FROST_DAYS, 1999), Stop.Course(Deep.SUN, 2020))) assertEquals(s, Stop.of(s.code))
    }

    @Test fun theDialsMonthTappedAgainGoesDown() {
        val box = listOf(BoxFigures(BoxCol.HIGH, FloatArray(12) { 10f + it }, 15f), BoxFigures(BoxCol.LOW, FloatArray(12) { 2f + it }, 7f))
        var month by mutableStateOf(1); val again = ArrayList<Int>()
        val (s, tick) = scene(300, 300) { Box(Modifier.size(300.dp)) { YearDial(box, Units(), month, { month = it }, { "M$it" }, { "$it" }, onAgain = { again += it }) } }
        val april = Offset(150f + 100f, 150f)                 // three o'clock: the fourth month
        tap(s, tick, april); assertEquals("the first tap picks", 4, month); assertTrue(again.isEmpty())
        tap(s, tick, april); assertEquals("the second goes down", listOf(4), again); assertEquals(4, month)
        tap(s, tick, Offset(150f, 150f)); assertEquals("so do the figures in the middle", listOf(4, 4), again)
        tap(s, tick, Offset(150f, 150f - 100f)); assertEquals(1, month); assertEquals(2, again.size)
        s.close()
    }

    @Test fun theMapIsTappedHeldAndPinched() {
        val berlin = Place("Berlin", "Germany", 52.52, 13.41); val quito = Place("Quito", "Ecuador", -0.18, -78.47)
        var view by mutableStateOf(WorldView())
        val taken = ArrayList<String>(); val spots = ArrayList<Pair<Double, Double>>(); val held = ArrayList<String>()
        val w = 720; val h = (720f * World.rows / World.COLS).toInt()
        val (s, tick) = scene(w, h) {
            WorldMap(listOf(berlin, quito), listOf(berlin), { taken += it.name }, { la, lo -> spots += la to lo }, view = view, onView = { view = it }, onHold = { p, la, lo -> held += p?.name ?: "${Math.round(la)} ${Math.round(lo)}" })
        }
        fun at(p: Place) = Offset(view.sx(World.x(p.lon), w.toFloat()), view.sy(World.y(p.lat), h.toFloat()))
        // every saved place answers a tap, not only the one looked at
        tap(s, tick, at(quito)); tap(s, tick, at(berlin)); assertEquals(listOf("Quito", "Berlin"), taken)
        // the open sea is a spot of its own
        tap(s, tick, Offset(view.sx(World.x(-30.0), w.toFloat()), view.sy(World.y(0.0), h.toFloat())))
        assertEquals(1, spots.size); assertEquals(0.0, spots[0].first, 1.5); assertEquals(-30.0, spots[0].second, 1.5)
        // a hold hands the place, or the spot, over to be put beside
        tap(s, tick, at(quito), holdMs = 900); assertEquals(listOf("Quito"), held); assertEquals("a hold is not a tap", 2, taken.size)
        tap(s, tick, Offset(view.sx(World.x(-30.0), w.toFloat()), view.sy(World.y(0.0), h.toFloat())), holdMs = 900); assertEquals(listOf("Quito", "0 -30"), held)
        // at the whole world a finger's drag is the page's: the map stays
        s.sendPointerEvent(PointerEventType.Press, Offset(300f, 100f), type = PointerType.Touch); tick()
        for (i in 1..6) { s.sendPointerEvent(PointerEventType.Move, Offset(300f + i * 15f, 100f), type = PointerType.Touch); tick() }
        s.sendPointerEvent(PointerEventType.Release, Offset(390f, 100f), type = PointerType.Touch); tick()
        assertEquals(WorldView(), view)
        val spotsBefore = spots.size
        // Ctrl and the wheel come closer about the pointer; the plain wheel at the whole world is the page's
        s.sendPointerEvent(PointerEventType.Scroll, at(berlin), scrollDelta = Offset(0f, -1f)); tick(); assertEquals(1f, view.zoom, 1e-6f)
        val b = at(berlin)
        s.sendPointerEvent(PointerEventType.Scroll, b, scrollDelta = Offset(0f, -3f), keyboardModifiers = androidx.compose.ui.input.pointer.PointerKeyboardModifiers(isCtrlPressed = true)); tick()
        assertTrue("closer: ${view.zoom}", view.zoom > 1.5f); assertEquals("Berlin stays under the pointer", b.x, at(berlin).x, 1.5f)
        // closer than the whole world, a drag moves the map and a tap still finds the place where it now is
        val before = view
        s.sendPointerEvent(PointerEventType.Press, Offset(300f, 100f), type = PointerType.Touch); tick()
        for (i in 1..6) { s.sendPointerEvent(PointerEventType.Move, Offset(300f + i * 15f, 100f), type = PointerType.Touch); tick() }
        s.sendPointerEvent(PointerEventType.Release, Offset(390f, 100f), type = PointerType.Touch); repeat(3) { tick() }
        assertTrue("dragged right, the middle moved west", view.x < before.x); assertEquals(before.zoom, view.zoom, 1e-6f); assertEquals("a drag is not a tap", spotsBefore, spots.size)
        tap(s, tick, at(berlin)); assertEquals(listOf("Quito", "Berlin", "Berlin"), taken)
        s.close()
    }
}
