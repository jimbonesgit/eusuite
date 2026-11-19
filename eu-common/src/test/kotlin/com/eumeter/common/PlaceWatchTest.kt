package com.eumeter.common

import com.eumeter.common.PlaceWatch.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceWatchTest {
    private val w = PlaceWatch()
    private val home = PlaceWatch.Place("home", "Home", 51.3400, 12.3700)
    private val places = listOf(home)
    // ~0.0009° latitude ≈ 100 m
    private fun north(m: Double) = home.lat + m / 111_195.0

    @Test fun arriveAndLeaveWithHysteresis() {
        var s = PlaceWatch.State()
        // first fix far away: a start, no event
        var (s1, e1) = w.step(s, places, north(500.0), home.lon, 20.0, 1_000L); s = s1
        assertTrue(e1.isEmpty())
        val (s2, e2) = w.step(s, places, north(50.0), home.lon, 20.0, 61_000L); s = s2
        assertEquals(listOf(Kind.ARRIVE), e2.map { it.kind })
        // just past the radius but inside the hysteresis band: still in
        val (s3, e3) = w.step(s, places, north(130.0), home.lon, 20.0, 121_000L); s = s3
        assertTrue(e3.isEmpty()); assertTrue("home" in s.inside)
        val (s4, e4) = w.step(s, places, north(200.0), home.lon, 20.0, 181_000L); s = s4
        assertEquals(listOf(Kind.LEAVE), e4.map { it.kind })
        assertEquals("home", e4.single().place.key)
    }

    @Test fun vagueFixesAreIgnored() {
        val start = PlaceWatch.State(emptySet(), 1_000L)
        val (s, e) = w.step(start, places, home.lat, home.lon, 500.0, 2_000L)
        assertEquals(start, s); assertTrue(e.isEmpty())
    }

    @Test fun aGapRestartsWithoutEvents() {
        val away = PlaceWatch.State(emptySet(), 1_000L)
        val (s, e) = w.step(away, places, home.lat, home.lon, 10.0, 1_000L + w.gapMs + 1)
        assertTrue(e.isEmpty()); assertTrue("home" in s.inside)
    }

    @Test fun aPlaceNoLongerSavedDropsSilently() {
        val inside = PlaceWatch.State(setOf("home"), 1_000L)
        val (s, e) = w.step(inside, emptyList(), home.lat, home.lon, 10.0, 2_000L)
        assertTrue(e.isEmpty()); assertTrue(s.inside.isEmpty())
    }

    @Test fun stateRoundTrip() {
        val s = PlaceWatch.State(setOf("a", "b"), 42L)
        assertEquals(s, PlaceWatch.State.parse(s.toJson()))
        assertEquals(PlaceWatch.State(), PlaceWatch.State.parse("junk"))
    }
}
