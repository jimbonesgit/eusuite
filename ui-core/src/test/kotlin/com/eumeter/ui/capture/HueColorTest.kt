package com.eumeter.ui.capture

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * hsvColor replaced android.graphics.Color.HSVToColor, which does not exist
 * off device. Every hue the user picks — and the whole colour wheel — flows
 * through it, so the primaries are pinned: a wrong channel order here would
 * silently recolour every capture.
 */
class HueColorTest {

    private fun assertColor(expected: Color, actual: Color) {
        assertEquals(expected.red, actual.red, 0.01f)
        assertEquals(expected.green, actual.green, 0.01f)
        assertEquals(expected.blue, actual.blue, 0.01f)
    }

    @Test fun `primaries land on the right channels`() {
        assertColor(Color.Red, hsvColor(0f, 1f, 1f))
        assertColor(Color.Green, hsvColor(120f, 1f, 1f))
        assertColor(Color.Blue, hsvColor(240f, 1f, 1f))
    }

    @Test fun `secondaries mix the expected pairs`() {
        assertColor(Color.Yellow, hsvColor(60f, 1f, 1f))
        assertColor(Color.Cyan, hsvColor(180f, 1f, 1f))
        assertColor(Color.Magenta, hsvColor(300f, 1f, 1f))
    }

    @Test fun `zero saturation is greyscale`() {
        assertColor(Color.White, hsvColor(200f, 0f, 1f))
        assertColor(Color.Black, hsvColor(200f, 0f, 0f))
    }

    @Test fun `zero value is black at any hue`() {
        assertColor(Color.Black, hsvColor(0f, 1f, 0f))
        assertColor(Color.Black, hsvColor(270f, 1f, 0f))
    }

    @Test fun `hue wraps rather than clipping`() {
        assertColor(hsvColor(0f, 1f, 1f), hsvColor(360f, 1f, 1f))
        assertColor(hsvColor(10f, 1f, 1f), hsvColor(370f, 1f, 1f))
        // Negative hues wrap too — the arc maths can produce them.
        assertColor(hsvColor(350f, 1f, 1f), hsvColor(-10f, 1f, 1f))
    }

    @Test fun `every colour is opaque`() {
        listOf(0f, 90f, 180f, 270f).forEach { hue ->
            assertEquals(1f, hsvColor(hue, 1f, 1f).alpha, 0.001f)
        }
    }

    @Test fun `the arc sweep runs violet to red without repeating`() {
        // The phone's arc covers hue 270 down to 0; sampled swatches must be
        // distinct or the picker offers the same colour twice.
        val swatches = (0..11).map { i -> hueColor(270f * (1f - i / 11f)) }
        assertEquals(swatches.size, swatches.distinct().size)
        assertColor(Color.Red, swatches.last())
    }
}
