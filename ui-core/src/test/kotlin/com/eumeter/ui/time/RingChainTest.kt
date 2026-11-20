package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Alarms must ring: a sound that can't be read falls down the chain, and only a real sound counts as sounding. */
class RingChainTest {
    private val chain = RingChain.candidates("file:///own/copy.mp3", "alarm", "ringtone", "notification")

    @Test fun `the chosen sound first then the phone's defaults`() {
        assertEquals(listOf("file:///own/copy.mp3", "alarm", "ringtone", "notification"), chain)
        assertEquals(listOf("alarm", "ringtone"), RingChain.candidates(null, "alarm", "ringtone", null))
    }

    @Test fun `an unreadable custom copy falls through to the default alarm`() {
        val tried = mutableListOf<String>()
        val r = RingChain.play(chain, { tried += it; if (it.startsWith("file:")) throw SecurityException("can't read") else true }) { error("no tone needed") }
        assertEquals("alarm", r.played)
        assertTrue(r.sounding)
        assertEquals(listOf("file:///own/copy.mp3", "alarm"), tried)
    }

    @Test fun `nothing plays - the generated tone`() {
        var toned = false
        val r = RingChain.play(chain, { false }) { toned = true; true }
        assertTrue(toned && r.toneOnly && r.sounding)
    }

    @Test fun `not even a tone - reported silent so a guard rings again`() {
        val r = RingChain.play(chain, { false }) { false }
        assertFalse(r.sounding)
    }
}
