// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EuFlickTest {
    private fun sent(text: String) = text.codePoints().toArray().map { EuFlick.sent(it) }.joinToString("")

    @Test fun `what the 12 keys show is what Mozc's table is sent`() {
        // the very strokes of tests/mozc/twelve_keys_flick.txt, which Mozc's own tool turns into these words
        assertEquals("j&/|", sent("にほんこ"))
        assertEquals("1w2$;", sent("ありかとう"))
        assertEquals('*', EuFlick.sent(EuFlick.MODIFIER))
        assertEquals("#,?!>", sent("、。？！…"))
        assertEquals("8tuv^", sent("や（ゆ）よ"))
        assertNull(EuFlick.sent('a'.code)); assertNull(EuFlick.sent('が'.code)); assertNull(EuFlick.sent(' '.code))
    }

    @Test fun `no two things shown are sent as the same character`() {
        val all = EuFlick.KEYS.flatMap { key -> EuFlick.Way.values().map { key.shown(it) } } + EuFlick.MODIFIER
        assertEquals(56, all.size); assertEquals(56, all.toSet().size)
        assertEquals(56, all.map { EuFlick.sent(it) }.toSet().size)
    }

    @Test fun `a flick goes the way the finger went most`() {
        val slop = 20
        assertEquals(EuFlick.Way.CENTRE, EuFlick.way(100, 100, 110, 85, slop))
        assertEquals(EuFlick.Way.LEFT, EuFlick.way(100, 100, 60, 110, slop))
        assertEquals(EuFlick.Way.RIGHT, EuFlick.way(100, 100, 160, 80, slop))
        assertEquals(EuFlick.Way.UP, EuFlick.way(100, 100, 110, 40, slop))
        assertEquals(EuFlick.Way.DOWN, EuFlick.way(100, 100, 90, 170, slop))
        assertEquals('に'.code, EuFlick.flick('な'.code, EuFlick.Way.LEFT))
        assertEquals('ほ'.code, EuFlick.flick('は'.code, EuFlick.Way.DOWN))
        assertEquals('ん'.code, EuFlick.flick('わ'.code, EuFlick.Way.UP))
        assertEquals('な'.code, EuFlick.flick('な'.code, EuFlick.Way.CENTRE))
        assertEquals('x'.code, EuFlick.flick('x'.code, EuFlick.Way.LEFT))
    }

    @Test fun `only the middle of a key can be flicked or turned over`() {
        assertTrue(EuFlick.flicks('あ'.code)); assertTrue(EuFlick.flicks('、'.code))
        assertFalse(EuFlick.flicks('い'.code)); assertFalse(EuFlick.flicks(EuFlick.MODIFIER))
        assertTrue(EuFlick.toggles('か'.code)); assertTrue(EuFlick.toggles(EuFlick.MODIFIER)); assertFalse(EuFlick.toggles('き'.code))
    }
}
