package com.eumeter.widgetkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneMathTest {
    @Test fun tonesSurviveBeingKept() {
        val t = WidgetTones(0x99102030.toInt(), 0xFF5B8FD4.toInt(), 0xFFFFFFFF.toInt())
        assertEquals(t, WidgetTones.decode(t.encode()))
    }

    @Test fun unreadableTonesAreTheFamilyDefaults() {
        assertEquals(WidgetTones(), WidgetTones.decode(null))
        assertEquals(WidgetTones(), WidgetTones.decode("zz,1"))
        assertEquals(0xFF1C1815.toInt(), WidgetTones().background)
        assertEquals(0xFFD4860A.toInt(), WidgetTones().accent)
    }

    @Test fun hexIsReadInEveryFormEumeterAccepts() {
        assertEquals("#3FA9F5", normaliseHex("3fa9f5"))
        assertEquals("#3FA9F5", normaliseHex(" #3FA9F5 "))
        assertEquals("#AABBCC", normaliseHex("#abc"))
        assertNull(normaliseHex("#12345"))
        assertNull(normaliseHex("grey"))
        assertNull(normaliseHex(""))
        assertEquals(0xFFD4860A.toInt(), hexToArgb("#D4860A"))
        assertEquals("#D4860A", argbToHex(0x80D4860A.toInt()))
    }

    @Test fun alphaKeepsTheColour() {
        val a = withAlpha(0xFF1C1815.toInt(), 0.6f)
        assertEquals("#1C1815", argbToHex(a))
        assertEquals(0.6f, alphaOf(a), 0.01f)
    }

    @Test fun hslGivesThePrimaries() {
        assertEquals("#FF0000", argbToHex(hslToArgb(0f, 1f, 0.5f)))
        assertEquals("#00FF00", argbToHex(hslToArgb(120f, 1f, 0.5f)))
        assertEquals("#0000FF", argbToHex(hslToArgb(240f, 1f, 0.5f)))
        assertEquals("#FFFFFF", argbToHex(hslToArgb(50f, 1f, 1f)))
    }

    @Test fun presetsAreAllColours() {
        (TonePresets.background + TonePresets.accent + TonePresets.text).forEach { assertEquals(it, normaliseHex(it)) }
        assertEquals("#1C1815", TonePresets.background.first())
        assertEquals("#D4860A", TonePresets.accent.first())
    }

    @Test fun sizesReadFromOneEumeterCellToALaunchers4x2() {
        assertTrue(WidgetSize(45, 45).tile)                 // one eumeter cell
        assertTrue(WidgetSize(74, 90).tile)                 // a launcher's 1×1
        val twoByOne = WidgetSize(160, 80)                  // a launcher's 2×1
        assertFalse(twoByOne.tile); assertFalse(twoByOne.tall); assertFalse(twoByOne.short)
        val strip = WidgetSize(180, 45)                     // four eumeter cells in a row
        assertFalse(strip.tile); assertTrue(strip.short)
        val big = WidgetSize(330, 170)                      // a launcher's 4×2
        assertTrue(big.tall); assertTrue(big.wide)
        assertEquals(4, big.rows())
        assertEquals(1, WidgetSize(160, 60).rows())
        assertEquals(0, WidgetSize(160, 45).rows())
    }

    // ── What fits a face (2026-11-17 second look) ──

    @Test fun theLineUnderTheValueNeedsItsHeight() {
        assertFalse(WidgetSize(160, 72).detailFits)        // a low 2×1: it would be sliced through
        assertTrue(WidgetSize(160, 80).detailFits)
        assertTrue(WidgetSize(320, 180).detailFits)
        assertFalse(WidgetSize(50, 50).detailFits)         // one cell has no such line at all
    }

    @Test fun aSentenceTakesTwoLinesOnlyWhenItsWordsFit() {
        // A launcher's 2×1 with a glyph and "21°" (about 45 dp): some 43 dp are left beside it.
        val narrow = sideRoom(160, glyph = true, valueDp = 45f)
        assertEquals(43f, narrow, 0.01f)
        assertEquals(1, sideLines(short = false, roomDp = narrow, longestWordDp = 80f))      // "Thunderstorm" would be cut in two
        // A 4×2: room for words.
        val wide = sideRoom(320, glyph = true, valueDp = 45f)
        assertEquals(2, sideLines(short = false, roomDp = wide, longestWordDp = 80f))
        // One short row is one line whatever fits.
        assertEquals(1, sideLines(short = true, roomDp = wide, longestWordDp = 10f))
        // No glyph and no value: the whole width but the edges and the gap.
        assertEquals(126f, sideRoom(160, glyph = false, valueDp = 0f), 0.01f)
    }
}
