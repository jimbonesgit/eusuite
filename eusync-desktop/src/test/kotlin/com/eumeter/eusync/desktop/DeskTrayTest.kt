package com.eumeter.eusync.desktop

import com.eumeter.desk.FamilyTray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskTrayTest {
    private fun words(nearby: Boolean, did: (String) -> Unit = {}) = trayMenu(
        "record carried", nearby, { did("quick") }, { did("full") }, { did("clip") }, { did("file") }, { did("window") }, { did("quit") },
    )

    private fun text(i: FamilyTray.Item) = when (i) {
        is FamilyTray.Item.Line -> i.text
        is FamilyTray.Item.Action -> i.text
        FamilyTray.Item.Separator -> "-"
    }

    @Test fun `the menu says what is up first, then what can be done`() {
        assertEquals(listOf("record carried", "Quick sync", "Full check", "Show / hide window", "Quit"), words(false).map(::text))
        assertTrue(words(false).first() is FamilyTray.Item.Line)
    }

    @Test fun `Nearby's two lines stand after Full check, and every line does its own thing`() {
        val done = ArrayList<String>()
        val menu = words(true) { done += it }
        assertEquals("Send clipboard to phone", text(menu[3]))
        assertEquals("Send a file to phone\u2026", text(menu[4]))
        menu.filterIsInstance<FamilyTray.Item.Action>().forEach { it.run() }
        assertEquals(listOf("quick", "full", "clip", "file", "window", "quit"), done)
    }

    @Test fun `closing goes to the tray, and quits where no tray icon can show`() {
        assertEquals(WindowClose.TO_TRAY, closeDoes(noTrayAtAll = false))
        assertEquals(WindowClose.QUIT, closeDoes(noTrayAtAll = true))
        assertTrue("stops when this window is closed" in NO_TRAY_WORDS)
        assertTrue('—' !in NO_TRAY_WORDS)
    }

    @Test fun `every state has its picture, its soft edges kept`() {
        for (n in listOf("tray-idle.png", "tray-error.png") + (1..4).map { "tray-sync-$it.png" }) {
            val p = TrayPictures.of(n)
            assertNotNull(n, p)
            val alpha = p!!.last().argb.filterIndexed { i, _ -> i % 4 == 0 }.map { it.toInt() and 0xff }
            assertTrue("$n is empty", alpha.any { it == 255 })
            assertTrue("$n lost its soft edges", alpha.any { it in 1..254 })
        }
    }
}
