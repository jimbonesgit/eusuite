package com.eumeter.ui.filesmanager

import org.junit.Assert.assertEquals
import org.junit.Test

class SideOrderTest {
    private val suggested = listOf("app", "home", "recent", "starred", "docs", "music", "trash")

    @Test fun `nothing stored shows the suggested order`() {
        assertEquals(suggested, SideOrder.shown(suggested, null))
    }

    @Test fun `a dragged row lands where it was dropped and stays there`() {
        val stored = SideOrder.moved(suggested, from = 6, to = 1, stored = null)
        assertEquals(listOf("app", "trash", "home", "recent", "starred", "docs", "music"), stored)
        assertEquals(stored, SideOrder.shown(suggested, stored))
    }

    @Test fun `a row that appears later takes its place from the suggestion`() {
        val stored = listOf("music", "app", "home", "recent", "starred", "docs", "trash")
        // a drive is plugged in: suggested between music and trash
        val withDrive = listOf("app", "home", "recent", "starred", "docs", "music", "usb", "trash")
        assertEquals(listOf("music", "usb", "app", "home", "recent", "starred", "docs", "trash"), SideOrder.shown(withDrive, stored))
        // a new row suggested first goes first
        assertEquals("new", SideOrder.shown(listOf("new") + suggested, stored).first())
    }

    @Test fun `a row that is away keeps its place for when it returns`() {
        val all = listOf("app", "usb", "home", "trash")
        val stored = listOf("usb", "app", "home", "trash")
        val without = listOf("app", "home", "trash")
        assertEquals(without, SideOrder.shown(without, stored))
        // dragged while the drive is unplugged: trash to the top
        val after = SideOrder.moved(SideOrder.shown(without, stored), from = 2, to = 0, stored = stored)
        assertEquals(listOf("usb", "trash", "app", "home"), after)
        assertEquals(listOf("usb", "trash", "app", "home"), SideOrder.shown(all, after))
    }

    @Test fun `a drop outside the list changes nothing`() {
        assertEquals(suggested, SideOrder.moved(suggested, 2, 99, null))
    }
}
