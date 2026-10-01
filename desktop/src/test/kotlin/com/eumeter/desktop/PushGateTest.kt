package com.eumeter.desktop

import com.eumeter.desktop.ui.PushGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One push, one page: a page turned closes the push; only a 250 ms silence opens a new one. */
class PushGateTest {
    private var now = 1_000L
    private val gate = PushGate { now }

    @Test
    fun `a push turns one page however many events it carries`() {
        var flips = 0
        for (t in listOf(0L, 64L, 122L, 216L, 308L, 487L)) {
            now = 1_000L + t
            gate.event()
            if (gate.open) { flips++; gate.flipped() }
        }
        assertEquals(1, flips)
    }

    @Test
    fun `silence of the burst gap starts a new push`() {
        gate.event(); gate.flipped()
        now += 249; assertFalse(gate.event()); assertFalse(gate.open)
        now += 250; assertTrue(gate.event()); assertTrue(gate.open)
    }
}
