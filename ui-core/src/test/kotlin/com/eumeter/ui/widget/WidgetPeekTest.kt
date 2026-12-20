package com.eumeter.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A clock hidden until tapped (WidgetSpec.peek) is kept in the tile's own config, and only when on. */
class WidgetPeekTest {
    @Test fun `kept and read back, with a place`() {
        val c = WidgetSpec(WidgetKind.CLOCK, zone = "Asia/Tokyo", peek = true).toConfig("""{"panelName":"x"}""")
        val back = WidgetSpec.parse(c)!!
        assertTrue(back.peek)
        assertEquals("Asia/Tokyo", back.zone)
    }

    @Test fun `an ordinary clock stores nothing, and turning it off clears it`() {
        assertFalse(WidgetSpec(WidgetKind.CLOCK).toConfig().contains("peek"))
        val off = WidgetSpec.parse(WidgetSpec(WidgetKind.CLOCK, peek = true).toConfig())!!.copy(peek = false).toConfig("""{"widget":"clock","peek":true}""")
        assertFalse(off.contains("peek"))
    }
}
