package com.eumeter.eusync.desktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayHostTest {
    @Test
    fun `gdbus boxed boolean is read`() {
        assertTrue(TrayHost.parseAnswer("(<true>,)\n"))
        assertFalse(TrayHost.parseAnswer("(<false>,)\n"))
    }

    @Test
    fun `busctl boolean is read`() {
        assertTrue(TrayHost.parseAnswer("b true\n"))
        assertFalse(TrayHost.parseAnswer("b false\n"))
    }

    @Test
    fun `no watcher on the bus is not ready`() {
        // gdbus prints its error to stderr; stdout is empty.
        assertFalse(TrayHost.parseAnswer(""))
        assertFalse(TrayHost.parseAnswer(null))
        assertFalse(TrayHost.parseAnswer("Error: GDBus.Error:org.freedesktop.DBus.Error.ServiceUnknown"))
    }
}
