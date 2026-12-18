package com.eumeter.eumessages.desktop

import com.eumeter.desk.EuShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each app as itself (AppFrame): the tiles, their order and orbs, and which window is whose. */
class AppFrameTest {
    private fun src(pkg: String, t: Long, on: Boolean = true) = Source(pkg, on, t, 0)

    @Test fun tilesKeepTheOrderTheyWereFirstSeenInAndCountUnreadConversations() {
        val (tiles, order) = AppFrame.tiles(
            listOf(src(Sources.WHATSAPP, 900), src(Sources.SIGNAL, 500), src("org.telegram.messenger", 100), src("com.discord", 0), src("com.Slack", 50, on = false)),
            unread = listOf(Sources.WHATSAPP, Sources.WHATSAPP, Sources.SIGNAL),
            order = listOf(Sources.SIGNAL), mailAlone = false, isMail = { false },
        )
        // Signal was there first; the new ones follow in the order they came (oldest message first); nothing silent, nothing switched off
        assertEquals(listOf(Sources.SIGNAL, "org.telegram.messenger", Sources.WHATSAPP), tiles.map { it.pkg })
        assertEquals(listOf(1, 0, 2), tiles.map { it.unread })
        assertEquals(listOf(Sources.SIGNAL, "org.telegram.messenger", Sources.WHATSAPP), order)
        // a newer message never moves a tile
        val again = AppFrame.tiles(listOf(src("org.telegram.messenger", 9_999), src(Sources.WHATSAPP, 900), src(Sources.SIGNAL, 500)), emptyList(), order, false) { false }.first
        assertEquals(listOf(Sources.SIGNAL, "org.telegram.messenger", Sources.WHATSAPP), again.map { it.pkg })
    }

    @Test fun mailProgramsAreTilesOnlyWhileMailShowsHereByItself() {
        val s = listOf(src("desktop:thunderbird", 10), src(Sources.SIGNAL, 5))
        assertEquals(listOf(Sources.SIGNAL), AppFrame.tiles(s, emptyList(), emptyList(), mailAlone = false) { it == "desktop:thunderbird" }.first.map { it.pkg })
        assertEquals(2, AppFrame.tiles(s, emptyList(), emptyList(), mailAlone = true) { it == "desktop:thunderbird" }.first.size)
    }

    private fun win(title: String, program: String, entry: String) = EuShell.Other("w-$title", title, program, entry, "", false)

    @Test fun aProgramsWindowIsFoundByItsEntryOrNameAWebMessengerByItsTitle() {
        val ws = listOf(
            win("Mozilla Firefox", "Firefox", "/usr/share/applications/firefox.desktop"),
            win("(2) WhatsApp — eubrowser", "eubrowser", "eubrowser.desktop"),
            win("Signal", "Signal", "/usr/share/applications/signal-desktop.desktop"),
            win("Telegram (3)", "Telegram Desktop", "org.telegram.desktop.desktop"),
        )
        assertEquals("w-Signal", AppFrame.windowFor("Signal", "/opt/Signal/signal-desktop", ws)?.id)
        assertEquals("w-Telegram (3)", AppFrame.windowFor("Telegram", "/usr/bin/telegram-desktop", ws)?.id)
        assertEquals("w-(2) WhatsApp — eubrowser", AppFrame.windowFor("WhatsApp", "/home/a/.local/share/eubrowser/firefox/firefox", ws)?.id)
        // a web messenger is never the whole browser picked by name
        assertNull(AppFrame.windowFor("Discord", "/usr/lib/firefox/firefox", ws))
        assertTrue(AppFrame.isBrowser("/snap/firefox/123/usr/lib/firefox/firefox")); assertFalse(AppFrame.isBrowser("/opt/Signal/signal-desktop"))
    }

    @Test fun aWebMessengerHasItsOwnPagesAddress() {
        assertEquals("https://web.whatsapp.com/", Sources.siteOf(Sources.WHATSAPP))
        assertEquals("https://messenger.com/", Sources.siteOf("com.facebook.orca"))
        assertNull(Sources.siteOf(Sources.SIGNAL))
    }
}
