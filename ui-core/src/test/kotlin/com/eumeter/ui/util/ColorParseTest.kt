package com.eumeter.ui.util

import androidx.compose.ui.graphics.Color
import com.eumeter.ui.theme.AmberGlow
import com.eumeter.ui.theme.BoolFalseDefault
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The hex parser replaced `android.graphics.Color.parseColor`, which does not
 * exist off-device. Every colour a user has already saved flows through it on
 * BOTH platforms now, so a byte-order slip here would silently repaint the
 * whole grid. These pin the exact ARGB values.
 */
class ColorParseTest {

    @Test fun `parses six-digit hex as opaque`() {
        assertEquals(Color(0xFFD4860AL.toInt()), parseColorOrNull("#D4860A"))
    }

    @Test fun `parses without leading hash`() {
        assertEquals(Color(0xFFD4860AL.toInt()), parseColorOrNull("D4860A"))
    }

    @Test fun `channel order is R-G-B not reversed`() {
        // A deliberately asymmetric colour: reversing the channels would pass
        // a palindromic test like #D4D4D4 unnoticed.
        val c = parseColorOrNull("#102030")!!
        assertEquals(0x10 / 255f, c.red, 0.001f)
        assertEquals(0x20 / 255f, c.green, 0.001f)
        assertEquals(0x30 / 255f, c.blue, 0.001f)
        assertEquals(1f, c.alpha, 0.001f)
    }

    @Test fun `parses eight-digit hex with alpha`() {
        val c = parseColorOrNull("#80D4860A")!!
        assertEquals(0x80 / 255f, c.alpha, 0.001f)
        assertEquals(0xD4 / 255f, c.red, 0.001f)
    }

    @Test fun `expands three-digit shorthand`() {
        assertEquals(parseColorOrNull("#FFAA00"), parseColorOrNull("#FA0"))
    }

    @Test fun `every shipped preset parses`() {
        COLOUR_PRESETS.filterNotNull().forEach { hex ->
            assertEquals("preset $hex should parse", true, parseColorOrNull(hex) != null)
        }
        ROOM_COLOUR_SEQUENCE.forEach { hex ->
            assertEquals("room colour $hex should parse", true, parseColorOrNull(hex) != null)
        }
    }

    @Test fun `rejects junk rather than throwing`() {
        assertNull(parseColorOrNull(null))
        assertNull(parseColorOrNull(""))
        assertNull(parseColorOrNull("   "))
        assertNull(parseColorOrNull("not-a-colour"))
        assertNull(parseColorOrNull("#12345"))
        assertNull(parseColorOrNull("#GGGGGG"))
    }

    @Test fun `falls back when unparseable`() {
        assertEquals(AmberGlow, parseColorOrDefault("nonsense", AmberGlow))
        assertEquals(AmberGlow, parseColorOrDefault(null, AmberGlow))
    }

    // ── Two-slot colour model ───────────────────────────────────────────────

    private fun metric(complete: String? = null, incomplete: String? = null) =
        PanelMetric(id = 1, name = "m", inputType = PanelInputType.BOOLEAN,
            completeColorHex = complete, incompleteColorHex = incomplete)

    @Test fun `unset slots fall back to the defaults`() {
        assertEquals(AmberGlow, metric().completeColor())
        assertEquals(BoolFalseDefault, metric().incompleteColor())
    }

    @Test fun `a metric with no goal uses its identity colour`() {
        // goalMet = true is what callers without a goal concept pass.
        assertEquals(AmberGlow, metric().activeColor(goalMet = true))
    }

    @Test fun `active colour switches on the goal flag`() {
        val m = metric(complete = "#8FD46A", incomplete = "#D4555B")
        assertEquals(parseColorOrNull("#8FD46A"), m.activeColor(goalMet = true))
        assertEquals(parseColorOrNull("#D4555B"), m.activeColor(goalMet = false))
    }

    // ── Contrast ────────────────────────────────────────────────────────────

    @Test fun `default palette keeps one text colour across the goal animation`() {
        // The 0.385 threshold exists precisely so amber and warm-grey agree.
        assertEquals(
            contrastingContentColor(AmberGlow),
            contrastingContentColor(BoolFalseDefault),
        )
    }

    @Test fun `clearly light colours flip to dark text`() {
        assertEquals(
            com.eumeter.ui.theme.BackgroundDeep,
            contrastingContentColor(parseColorOrNull("#D4D45B")!!),
        )
    }
}
