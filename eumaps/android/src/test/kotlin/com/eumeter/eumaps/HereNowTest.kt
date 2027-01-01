package com.eumeter.eumaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which of the places the phone already knows is the one shown in the first picture (T81). */
class HereNowTest {
    private val now = 1_800_000_000_000L
    private fun at(minutesAgo: Int, accuracy: Float?, lat: Double = 13.75) = HereNow.Known(lat, 100.5, accuracy, now - minutesAgo * 60_000L)

    @Test fun `a satellite fix of two minutes ago is kept over a mast's wide circle of now`() {
        val gps = at(2, 6f); val mast = at(0, 1500f)
        assertEquals(gps, HereNow.best(listOf(mast, gps), now))
    }

    @Test fun `a fine place of this morning gives way to a rough one of now`() {
        val morning = at(5 * 60, 6f); val mast = at(0, 1500f)
        assertEquals(mast, HereNow.best(listOf(morning, mast), now))
    }

    @Test fun `an old place is still a place when it is the only one, and none is none`() {
        val old = at(3 * 24 * 60, null)
        assertEquals(old, HereNow.best(listOf(old), now))
        assertNull(HereNow.best(emptyList(), now))
        assertNull(HereNow.best(listOf(HereNow.Known(1.0, 1.0, 5f, 0L)), now))
    }

    @Test fun `what the page reads is plain numbers whatever the phone's language`() {
        assertEquals("{\"lat\":13.750000,\"lon\":100.500000,\"accuracy\":6.0,\"at\":$now}", at(0, 6f).json())
        assertEquals("{\"lat\":13.750000,\"lon\":100.500000,\"accuracy\":null,\"at\":$now}", at(0, null).json())
    }
}
