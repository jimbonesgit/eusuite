package com.eumeter.desktop

import androidx.compose.ui.unit.dp
import com.eumeter.desktop.ui.gutterFor
import com.eumeter.desktop.ui.pageWidthFor
import org.junit.Assert.assertEquals
import org.junit.Test

/** One page, at the chosen width or the window's; the spare width splits into two gutters. */
class HomeGuttersTest {
    @Test
    fun `the page takes the chosen width, or the window when narrower`() {
        assertEquals(520.dp, pageWidthFor(1200.dp, 520.dp))
        assertEquals(520.dp, pageWidthFor(520.dp, 520.dp))
        assertEquals(400.dp, pageWidthFor(400.dp, 520.dp))
        assertEquals(520.dp, pageWidthFor(0.dp, 520.dp))   // not yet measured
    }

    @Test
    fun `gutters share what is spare and are never negative`() {
        assertEquals(340.dp, gutterFor(1200.dp, 520.dp))
        assertEquals(0.dp, gutterFor(520.dp, 520.dp))
        assertEquals(0.dp, gutterFor(400.dp, 520.dp))
        assertEquals(40.dp, gutterFor(600.dp, 520.dp))
    }
}
