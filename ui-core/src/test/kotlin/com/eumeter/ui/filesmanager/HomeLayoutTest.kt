package com.eumeter.ui.filesmanager

import com.eumeter.ui.filesmanager.FolderLayout.Cell
import com.eumeter.ui.filesmanager.HomeLayout.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val parts = listOf(Part.RECENT, Part.DEVICE, Part.STARRED, Part.BOOKMARKS, Part.OTHERS)
    private val suggested = HomeLayout.suggested(parts)
    private val pin = HomeLayout.pinKey(Loc("fs", "/home/me/Projects"))
    private val pin2 = HomeLayout.pinKey(Loc("fs", "/home/me/tax.pdf"))

    private fun overlaps(m: Map<String, Cell>): Boolean {
        val seen = HashSet<Pair<Int, Int>>()
        for (c in m.values) for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) if (!seen.add((c.col + dc) to (c.row + dr))) return true
        return false
    }

    @Test fun `the suggestion is every part the full width in the designed order`() {
        assertEquals(parts.map { it.key }, suggested.keys.toList())
        assertTrue(suggested.values.all { it.col == 0 && it.colSpan == 8 })
        assertEquals(listOf(0, 3, 8, 9, 11), suggested.values.map { it.row })
        assertEquals(suggested, HomeLayout.cells(null, emptySet(), parts))
        assertEquals(suggested, HomeLayout.normal(suggested, parts))
    }

    @Test fun `a shortcut lands at the foot and the next one beside it`() {
        val one = HomeLayout.added(suggested, parts, pin)
        assertEquals(Cell(0, 14, 2, 2), one[pin])
        val two = HomeLayout.added(one, parts, pin2)
        assertEquals(Cell(2, 14, 2, 2), two[pin2])
        assertFalse(overlaps(two))
    }

    @Test fun `a default tile can be taken off and put back, and what was under it closes up`() {
        val without = HomeLayout.removed(suggested, parts, Part.RECENT.key)
        assertFalse(Part.RECENT.key in without)
        assertEquals(0, without.getValue(Part.DEVICE.key).row)
        assertEquals(listOf(Part.RECENT), HomeLayout.off(without, parts))
        // kept as taken off: it does not come back by itself
        assertEquals(without, HomeLayout.cells(without, setOf(Part.RECENT.key), parts))
        val back = HomeLayout.added(without, parts, Part.RECENT.key)
        assertEquals(8, back.getValue(Part.RECENT.key).colSpan)
        assertEquals(emptyList<Part>(), HomeLayout.off(back, parts))
    }

    @Test fun `a part the device gains later appears at the foot unless it was taken off`() {
        val arranged = HomeLayout.added(suggested, parts, pin)
        val gained = parts + Part.RECORD
        val now = HomeLayout.cells(arranged, emptySet(), gained)
        assertTrue(Part.RECORD.key in now)
        assertEquals(now.values.maxOf { it.row }, now.getValue(Part.RECORD.key).row)
        assertFalse(overlaps(now))
        assertFalse(Part.RECORD.key in HomeLayout.cells(arranged, setOf(Part.RECORD.key), gained))
        // and a part this device no longer has is not drawn
        assertFalse(Part.OTHERS.key in HomeLayout.cells(arranged, emptySet(), parts - Part.OTHERS))
    }

    @Test fun `moving and resizing never overlap and never leave empty rows`() {
        var m = HomeLayout.added(HomeLayout.added(suggested, parts, pin), parts, pin2)
        m = HomeLayout.moved(m, parts, pin, 0, 0)
        assertEquals(0, m.getValue(pin).row)
        assertFalse(overlaps(m))
        m = HomeLayout.resized(m, parts, pin, 4, 9, widthDp = 720f)
        assertEquals(4, m.getValue(pin).colSpan)
        assertEquals(4, m.getValue(pin).rowSpan)     // a shortcut is at most four rows tall
        m = HomeLayout.resized(m, parts, Part.DEVICE.key, 4, 1, widthDp = 720f)
        assertEquals(4, m.getValue(Part.DEVICE.key).colSpan)
        assertEquals(Part.DEVICE.rows, m.getValue(Part.DEVICE.key).rowSpan)    // a part is as tall as it is
        assertFalse(overlaps(m))
        val rows = m.values.flatMap { c -> (c.row until c.row + c.rowSpan) }.toSet()
        assertEquals((0..rows.max()).toSet(), rows)
    }

    @Test fun `a part is never narrower than it can be read`() {
        // a phone: 360 dp, a column is 45 dp, so a part needs 6 columns; a shortcut 2
        assertEquals(6, HomeLayout.minCols(Part.DEVICE.key, 360f))
        assertEquals(2, HomeLayout.minCols(pin, 360f))
        val m = HomeLayout.resized(suggested, parts, Part.DEVICE.key, 2, 5, widthDp = 360f)
        assertEquals(6, m.getValue(Part.DEVICE.key).colSpan)
    }

    @Test fun `tiles set side by side on a wide window stand one under another on a narrow one`() {
        // Recent and This device side by side, half the width each
        val side = HomeLayout.normal(mapOf(
            Part.RECENT.key to Cell(0, 0, 4, 3), Part.DEVICE.key to Cell(4, 0, 4, 5), pin to Cell(0, 5, 2, 2), pin2 to Cell(2, 5, 2, 2)), parts)
        assertEquals(side, HomeLayout.drawn(side, 1000f))
        val narrow = HomeLayout.drawn(side, 360f)
        assertEquals(Cell(0, 0, 8, 3), narrow[Part.RECENT.key])
        assertEquals(Cell(0, 3, 8, 5), narrow[Part.DEVICE.key])
        // the shortcuts still fit side by side, below
        assertEquals(8, narrow.getValue(pin).row)
        assertEquals(narrow.getValue(pin).row, narrow.getValue(pin2).row)
        assertFalse(overlaps(narrow))
        // the suggestion is the same at any width
        assertEquals(suggested, HomeLayout.drawn(suggested, 320f))
    }
}
