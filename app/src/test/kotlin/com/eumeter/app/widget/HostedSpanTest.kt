package com.eumeter.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostedSpanTest {
    @Test fun launcherCellsBecomeGridSpans() {
        assertEquals(8 to 4, hostedSpan(4, 2))      // a cell is a standard panel: 2 columns, 2 rows
        assertEquals(4 to 2, hostedSpan(2, 1))
        assertEquals(4 to 4, hostedSpan(2, 2))
        assertEquals(2 to 2, hostedSpan(1, 1))
        assertEquals(8 to 8, hostedSpan(5, 4))      // never wider than the page
    }

    @Test fun unknownSizeLeavesTheDefault() {
        assertNull(hostedSpan(0, 0))
        assertNull(hostedSpan(2, 0))
    }

    @Test fun inboxHandsOverOnce() {
        PinInbox.take()
        val spec = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.HOSTED, hostedId = 7)
        PinInbox.offer(PinInbox.Pending("Weather", spec, 4 to 2))
        assertEquals(1, PinInbox.take().size)
        assertEquals(0, PinInbox.take().size)
    }
}
