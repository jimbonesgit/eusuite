package com.eumeter.eusync.desktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayFallbackTest {
    private val maps = listOf(
        "7f00a0000000-7f00a0010000 r--p 00000000 fd:01 1  /usr/lib/x86_64-linux-gnu/libayatana-appindicator3.so.1.0.0",
        "7f00a0010000-7f00a0030000 r-xp 00010000 fd:01 1  /usr/lib/x86_64-linux-gnu/libayatana-appindicator3.so.1.0.0",
        "7f00a0030000-7f00a0040000 rw-p 00030000 fd:01 1  /usr/lib/x86_64-linux-gnu/libayatana-appindicator3.so.1.0.0",
        "7f00b0000000-7f00b0100000 r-xp 00000000 fd:01 2  /usr/lib/x86_64-linux-gnu/libgtk-3.so.0.2404.0",
        "7f00c0000000-7f00c0001000 r-xp 00000000 00:00 0",
        "not a mapping at all",
    )

    @Test
    fun `code addresses inside the library's text mapping are accepted`() {
        assertTrue(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00a0011000L, 0x7f00a002fff8L))
    }

    @Test
    fun `an address in the library's read-only or data mapping is refused`() {
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00a0001000L))
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00a0031000L))
    }

    @Test
    fun `an address in another library is refused`() {
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00b0001000L))
    }

    @Test
    fun `a null slot is refused`() {
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0L))
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3"))
    }

    @Test
    fun `every address must qualify`() {
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00a0011000L, 0x7f00b0001000L))
    }

    @Test
    fun `the end of a mapping is exclusive`() {
        assertFalse(TrayFallback.pointersInsideLibrary(maps, "appindicator3", 0x7f00a0030000L))
    }
}
