package com.eumeter.look

import com.eumeter.ui.cabinet.DrawerSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The family's sort/view memory and pick rule (EuListControls.kt, FAMILY_UI.md §12). */
class EuListControlsTest {
    private class MapMemory : EuListMemory {
        val map = mutableMapOf<String, String>()
        override fun read(slot: String) = map[slot]
        override fun write(slot: String, value: String) { map[slot] = value }
    }

    private val keys = DrawerSort.keys
    private val default = EuSort(DrawerSort.NAME, true)

    @Test fun pickFlipsTheCurrentKeyAndStartsANewOneItsOwnWay() {
        val byName = EuSort(DrawerSort.NAME, true)
        assertEquals(EuSort(DrawerSort.NAME, false), EuSorts.pick(byName, keys.first { it.key == DrawerSort.NAME }))
        // Dates and sizes start newest / largest first, names and kinds A→Z.
        assertEquals(EuSort(DrawerSort.MODIFIED, false), EuSorts.pick(byName, keys.first { it.key == DrawerSort.MODIFIED }))
        assertEquals(EuSort(DrawerSort.SIZE, false), EuSorts.pick(byName, keys.first { it.key == DrawerSort.SIZE }))
        assertEquals(EuSort(DrawerSort.KIND, true), EuSorts.pick(EuSort(DrawerSort.SIZE, false), keys.first { it.key == DrawerSort.KIND }))
    }

    @Test fun encodingIsTheCabinetsOldForm() {
        assertEquals("MODIFIED:desc", EuSorts.encode(EuSort(DrawerSort.MODIFIED, false)))
        assertEquals("NAME:asc", EuSorts.encode(EuSort(DrawerSort.NAME, true)))
        // What eumeter stored before the shared control reads back unchanged.
        assertEquals(EuSort(DrawerSort.OPENED, false), EuSorts.decode("OPENED:desc", keys, default))
        assertEquals(EuSort(DrawerSort.SIZE, true), EuSorts.decode("SIZE", keys, default))
    }

    @Test fun nothingStoredOrAKeyNoLongerOfferedGivesTheDefault() {
        assertEquals(default, EuSorts.decode(null, keys, default))
        assertEquals(default, EuSorts.decode("", keys, default))
        assertEquals(default, EuSorts.decode("COLOUR:desc", keys, default))
        assertEquals(default, EuSorts.read(null, "x", keys, default))
    }

    @Test fun eachScreenRemembersItsOwnOrderAndView() {
        val m = MapMemory()
        EuSorts.write(m, "cabinets", EuSort(DrawerSort.SIZE, false))
        EuSorts.write(m, "quick-notes", EuSort(DrawerSort.NAME, false))
        assertEquals(EuSort(DrawerSort.SIZE, false), EuSorts.read(m, "cabinets", keys, default))
        assertEquals(EuSort(DrawerSort.NAME, false), EuSorts.read(m, "quick-notes", keys, default))
        assertEquals("SIZE:desc", m.map["list.cabinets.sort"])

        assertEquals(true, EuSorts.readView(m, "files", defaultList = true))
        EuSorts.writeView(m, "files", listView = false)
        assertEquals(false, EuSorts.readView(m, "files", defaultList = true))
        assertEquals("grid", m.map["list.files.view"])
        assertNull(m.map["list.cabinets.view"])
    }

    @Test fun stringKeysWorkToo() {
        val one = listOf(EuSortKey("date", "Date", startsAscending = false))
        val start = EuSort("date", false)
        assertEquals(EuSort("date", true), EuSorts.pick(start, one[0]))
        assertEquals(EuSort("date", true), EuSorts.decode("date:asc", one, start))
    }

    @Test fun aTableWithItsOwnOrderCyclesBackToIt() {
        // euweather's tables: figures largest first, then smallest, then the table's own order.
        val high = EuSortKey("high", "High", startsAscending = false)
        val day = EuSortKey("day", "Day", startsAscending = true)
        val first = EuSorts.cycle(null, high)
        assertEquals(EuSort("high", false), first)
        val second = EuSorts.cycle(first, high)
        assertEquals(EuSort("high", true), second)
        assertNull(EuSorts.cycle(second, high))
        // Another column starts its own way, whatever stood before.
        assertEquals(EuSort("day", true), EuSorts.cycle(second, day))
        assertEquals(EuSort("day", false), EuSorts.cycle(EuSort("day", true), day))
    }
}
