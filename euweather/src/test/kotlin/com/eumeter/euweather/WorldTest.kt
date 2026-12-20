package com.eumeter.euweather

import com.eumeter.euweather.core.ELSEWHERE
import com.eumeter.euweather.core.World
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Explore's map of the world: land where there is land, day where it is day. */
class WorldTest {
    private fun land(lat: Double, lon: Double) = World.land(((lon + 180) / World.STEP).toInt(), ((World.TOP - lat) / World.STEP).toInt())

    @Test fun landAndSea() {
        for ((lat, lon) in listOf(51.0 to 11.0, 0.0 to 25.0, -25.0 to 134.0, 60.0 to 100.0, -10.0 to -55.0, 45.0 to 3.0)) assertTrue("$lat $lon", land(lat, lon))
        for ((lat, lon) in listOf(0.0 to -30.0, 30.0 to -50.0, -40.0 to 90.0, 10.0 to -140.0)) assertFalse("$lat $lon", land(lat, lon))
    }

    @Test fun dayAndNight() {
        val noon = Instant.parse("2026-12-20T12:00:00Z")
        assertTrue(World.day(0.0, 0.0, noon)); assertFalse(World.day(0.0, 180.0, noon))
        assertFalse("the northern winter has no sun", World.day(80.0, 0.0, noon)); assertTrue("the southern summer never loses it", World.day(-80.0, 180.0, noon))
        assertTrue(World.day(80.0, 180.0, Instant.parse("2026-06-21T12:00:00Z")))
    }

    @Test fun elsewhereIsAllOnTheMapAndOnlyOnce() {
        assertEquals(ELSEWHERE.size, ELSEWHERE.map { it.place.key }.toSet().size)
        for (e in ELSEWHERE) { assertTrue(World.x(e.place.lon) in 0f..1f); assertTrue(World.y(e.place.lat) in 0f..1f) }
        assertEquals("12° S, 34° E", World.spoken(-12.3, 34.4))
    }
}
