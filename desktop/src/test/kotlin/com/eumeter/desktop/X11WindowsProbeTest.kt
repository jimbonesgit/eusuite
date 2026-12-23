package com.eumeter.desktop

import com.eumeter.desktop.ui.X11Windows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The Xlib mapping, read-only: lists what is open on the X display this
 * test runs under. Never activates anything: a test must not pull a window
 * over whoever is working.
 *
 * A probe run by hand, and only when asked for by name (2026-12-22): what is
 * open on a person's screen is theirs, so the suite has no display at all
 * (docs/TESTS.md) and this one needs both EUMETER_X11_PROBE and
 * -Peu.test.session=1. Until then it listed the windows of whoever ran the
 * tests, classes and names, into the test report.
 */
class X11WindowsProbeTest {

    @Test
    fun `the client list reads with classes and pids`() {
        assumeTrue(System.getenv("EUMETER_X11_PROBE") != null)
        assumeTrue(!System.getenv("DISPLAY").isNullOrBlank())
        val windows = X11Windows.openWindows()
        // Something is always open under a running session — at least the
        // JVM running this test has no window, so allow an empty list but
        // require that whatever came back is well-formed.
        windows.forEach { (cls, name, pid) ->
            assertTrue("class or name present: $cls/$name", cls.isNotBlank() || name.isNotBlank())
            assertTrue("pid is non-negative", pid >= 0)
        }
        println("X11 windows seen: " + windows.joinToString { "${it.first}/${it.second}#${it.third}" })
    }

    @Test
    fun `keys name the program behind a command`() {
        val keys = X11Windows.keysFor("flatpak run org.mozilla.firefox")
        assertTrue(keys.toString(), "org.mozilla.firefox" in keys && "firefox" in keys)
        assertTrue("wrapper words are not keys", "flatpak" !in keys && "run" !in keys)
        val env = X11Windows.keysFor("env GDK_BACKEND=x11 code --no-sandbox")
        assertTrue(env.toString(), "code" in env && "env" !in env)
        assertTrue(X11Windows.keysFor("   ").isEmpty())
    }
}
