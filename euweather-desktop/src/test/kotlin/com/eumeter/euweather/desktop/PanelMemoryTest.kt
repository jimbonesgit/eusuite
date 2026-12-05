package com.eumeter.euweather.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.Point

/** Where the tray's panel was dragged to, and where its icon was last clicked, kept in euweather's settings file (TrayPanel's PanelMemory). */
class PanelMemoryTest {
    @Test fun `the place it was dragged to outlives the program, and can be forgotten`() {
        val home = kotlin.io.path.createTempDirectory("euweather-panel").toFile()
        try {
            val m = PanelMemory.InPrefs(DeskEnv(home).prefs)
            assertNull(m.corner); assertNull(m.icon)
            m.corner = Point(1700, 300); m.icon = Point(4800, 16)
            // read again from the file, as the next start does
            val next = PanelMemory.InPrefs(DeskEnv(home).prefs)
            assertEquals(Point(1700, 300), next.corner)
            assertEquals(Point(4800, 16), next.icon)
            // a screen left of the main one has places below zero
            next.corner = Point(-1200, 40)
            assertEquals(Point(-1200, 40), PanelMemory.InPrefs(DeskEnv(home).prefs).corner)
            // "Back under the tray icon"
            next.corner = null
            assertNull(PanelMemory.InPrefs(DeskEnv(home).prefs).corner)
            assertEquals(Point(4800, 16), PanelMemory.InPrefs(DeskEnv(home).prefs).icon)
        } finally { home.deleteRecursively() }
    }

    @Test fun `a broken line is no place`() {
        val home = kotlin.io.path.createTempDirectory("euweather-panel").toFile()
        try {
            val prefs = DeskEnv(home).prefs
            prefs.edit().putString("tray_panel_at", "12,").apply()
            assertNull(PanelMemory.InPrefs(prefs).corner)
        } finally { home.deleteRecursively() }
    }
}
