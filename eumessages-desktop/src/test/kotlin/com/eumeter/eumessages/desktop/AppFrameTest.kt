package com.eumeter.eumessages.desktop

import com.eumeter.desk.EuShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A program itself, opened from By app (AppFrame): which window is whose. (The order is ByAppTest's and HomeTest's.) */
class AppFrameTest {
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
