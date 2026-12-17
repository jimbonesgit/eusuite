package com.eumeter.ui.grid

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivingRowsTest {
    @Test fun `what is in view is always here, and nothing here goes away`() {
        assertEquals(0..20, grown(0..20, 5..18, 0))
        assertEquals("scrolled to before the rest came", 0..60, grown(0..20, 40..60, 0))
        assertEquals("and back up from below", 3..60, grown(40..60, 3..20, 0))
    }
    @Test fun `the rest comes a little at a time, from both sides, never above the first row`() {
        assertEquals(8..32, grown(10..30, 12..28, 2))
        assertEquals(0..32, grown(1..30, 1..28, 2))
    }
}
