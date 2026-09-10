package com.eumeter.ui.panel

import androidx.compose.ui.text.style.TextAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/**
 * Panel text overrides. The invariant that matters most is ABSENCE: an
 * untouched panel must store nothing, so its config is byte-identical to
 * what it was before this feature existed, and a panel arriving from a
 * device that has never heard of text styling reads as the default rather
 * than as an override to zero.
 */
class PanelTextStyleTest {

    @Test fun `a config with no textStyle reads as the default`() {
        assertTrue(PanelTextStyle.of("""{"panelName":"Sleep"}""").isDefault)
        assertTrue(PanelTextStyle.of("{}").isDefault)
        assertTrue("blank", PanelTextStyle.of("").isDefault)
        assertTrue("null", PanelTextStyle.of(null).isDefault)
        assertTrue("unparseable", PanelTextStyle.of("not json").isDefault)
    }

    @Test fun `the default writes NO key at all`() {
        val out = PanelTextStyle.apply("""{"panelName":"Sleep"}""", PanelTextStyle.NONE)
        assertFalse("no textStyle key", JSONObject(out).has("textStyle"))
        assertEquals("and the rest is untouched", "Sleep", JSONObject(out).optString("panelName"))
    }

    @Test fun `resetting removes a style that was there`() {
        val styled = PanelTextStyle.apply("{}", PanelTextStyle(sizeDelta = 4, bold = true))
        assertTrue(JSONObject(styled).has("textStyle"))
        val cleared = PanelTextStyle.apply(styled, PanelTextStyle.NONE)
        assertFalse(JSONObject(cleared).has("textStyle"))
    }

    @Test fun `a style round-trips through the config`() {
        val style = PanelTextStyle(
            sizeDelta = 3,
            bold = false,
            italic = true,
            colorHex = "#3FA9F5",
            align = TextAlign.Center,
            monospace = true,
        )
        assertEquals(style, PanelTextStyle.of(PanelTextStyle.apply("{}", style)))
    }

    @Test fun `bold distinguishes 'off' from 'unset'`() {
        // "normal" is a real choice — it overrides a panel whose design is
        // bold — and must not collapse into "no opinion".
        val off = PanelTextStyle.of(PanelTextStyle.apply("{}", PanelTextStyle(bold = false)))
        assertEquals(false, off.bold)
        assertFalse(off.isDefault)
        assertEquals(null, PanelTextStyle.of("{}").bold)
    }

    @Test fun `styling never disturbs other keys`() {
        val before = """{"panelName":"Sleep","colorHex":"#112233","showFrontPage":true}"""
        val after = PanelTextStyle.apply(before, PanelTextStyle(sizeDelta = 2))
        val o = JSONObject(after)
        assertEquals("Sleep", o.optString("panelName"))
        assertEquals("#112233", o.optString("colorHex"))
        assertTrue(o.optBoolean("showFrontPage"))
    }

    @Test fun `an absurd stored size is clamped rather than trusted`() {
        val wild = """{"textStyle":{"sizeDelta":9999}}"""
        assertEquals(16, PanelTextStyle.of(wild).sizeDelta)
        val tiny = """{"textStyle":{"sizeDelta":-9999}}"""
        assertEquals(-8, PanelTextStyle.of(tiny).sizeDelta)
    }

    @Test fun `alignment stores as a name, not an ordinal`() {
        val out = PanelTextStyle.apply("{}", PanelTextStyle(align = TextAlign.End))
        assertEquals("end", JSONObject(out).getJSONObject("textStyle").optString("align"))
        assertEquals(TextAlign.End, PanelTextStyle.of(out).align)
    }
}
