package com.eumeter.ui.cabinet

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerListSortTest {
    private fun item(name: String, kind: DrawerListItem.Kind, modified: Long? = null, size: Long? = null) =
        DrawerListItem(key = "$kind:$name", kind = kind, name = name, modifiedAt = modified, sizeBytes = size)

    private val items = listOf(
        item("zeta note", DrawerListItem.Kind.NOTE, modified = 300L, size = 30L),
        item("alpha drawer", DrawerListItem.Kind.DRAWER, modified = 100L),
        item("beta file", DrawerListItem.Kind.FILE, modified = 200L, size = 2000L),
        item("gamma cabinet", DrawerListItem.Kind.CABINET, modified = 400L),
        item("delta note", DrawerListItem.Kind.NOTE, modified = 50L, size = 5L),
    )

    private fun names(sort: DrawerSort, ascending: Boolean) = sortDrawerItems(items, sort, ascending).map { it.name }

    @Test fun `by name keeps folders first in both directions`() {
        assertEquals(listOf("alpha drawer", "gamma cabinet", "beta file", "delta note", "zeta note"), names(DrawerSort.NAME, true))
        assertEquals(listOf("gamma cabinet", "alpha drawer", "zeta note", "delta note", "beta file"), names(DrawerSort.NAME, false))
    }

    @Test fun `by modified keeps folders first in both directions`() {
        assertEquals(listOf("alpha drawer", "gamma cabinet", "delta note", "beta file", "zeta note"), names(DrawerSort.MODIFIED, true))
        assertEquals(listOf("gamma cabinet", "alpha drawer", "zeta note", "beta file", "delta note"), names(DrawerSort.MODIFIED, false))
    }

    @Test fun `by kind ascending reads cabinet, drawer, note, file`() {
        assertEquals(listOf("gamma cabinet", "alpha drawer", "delta note", "zeta note", "beta file"), names(DrawerSort.KIND, true))
    }

    @Test fun `by kind descending puts notes above drawers - the direction is visible`() {
        assertEquals(listOf("beta file", "delta note", "zeta note", "alpha drawer", "gamma cabinet"), names(DrawerSort.KIND, false))
        // The two directions must differ: a pinned folders-first order made the arrow a no-op.
        assert(names(DrawerSort.KIND, true) != names(DrawerSort.KIND, false))
    }
}
