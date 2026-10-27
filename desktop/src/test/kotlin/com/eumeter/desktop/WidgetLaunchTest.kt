package com.eumeter.desktop

import com.eumeter.desktop.ui.DesktopWidgetHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A widget's click on the desktop either opens something or SAYS why not
 * (Jim, 2026-10-27: "some desktop buttons doing nothing, like browser").
 */
class WidgetLaunchTest {
    @Test
    fun `schemes are addresses, drives and commands are not`() {
        assertTrue(DesktopWidgetHost.isAddress("https://example.org"))
        assertTrue(DesktopWidgetHost.isAddress("web.whatsapp.com"))
        // The quiet failures: a scheme with no "://" and no dot ran as a shell command.
        assertTrue(DesktopWidgetHost.isAddress("about:blank"))
        assertTrue(DesktopWidgetHost.isAddress("mailto:"))
        assertTrue(DesktopWidgetHost.isAddress("ms-settings:"))
        assertFalse(DesktopWidgetHost.isAddress("C:\\Program Files\\x.exe"))
        assertFalse(DesktopWidgetHost.isAddress("firefox"))
        assertFalse(DesktopWidgetHost.isAddress("loginctl lock-session"))
        assertFalse(DesktopWidgetHost.isAddress("~/bin/thing"))
    }

    @Test
    fun `a program that is not there is named at once`() {
        var problem: String? = null
        DesktopWidgetHost.launch("no-such-program-eumeter-3f9a --flag") { problem = it }
        assertEquals("No program called “no-such-program-eumeter-3f9a” on this computer.", problem)
    }

    @Test
    fun `a program that dies at once is reported with its last line`() {
        val latch = CountDownLatch(1)
        var problem: String? = null
        DesktopWidgetHost.launch("sh -c 'echo first; echo broken >&2; exit 3'") { problem = it; latch.countDown() }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals("“sh” stopped at once (code 3): broken", problem)
    }

    @Test
    fun `a program that starts cleanly says nothing`() {
        var problem: String? = null
        DesktopWidgetHost.launch("sh -c 'exit 0'") { problem = it }
        Thread.sleep(1500)
        assertNull(problem)
    }

    @Test
    fun `nothing linked says so`() {
        var problem: String? = null
        DesktopWidgetHost.launch("   ") { problem = it }
        assertTrue(problem!!.startsWith("Nothing to open yet"))
    }
}
