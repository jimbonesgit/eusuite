package com.eumeter.desktop

import com.eumeter.desktop.ui.parseHexField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Typing a colour must mean the same thing on both devices — the phone's
 * parseHexInput rule (FavouriteColoursRow), ported so a value typed here and
 * one typed there land on the same colour.
 */
class HexFieldTest {

    @Test fun `six digits, with or without the hash`() {
        assertEquals("#3FA9F5", parseHexField("3FA9F5"))
        assertEquals("#3FA9F5", parseHexField("#3FA9F5"))
    }

    @Test fun `case and surrounding space do not matter`() {
        assertEquals("#3FA9F5", parseHexField("  #3fa9f5 "))
    }

    @Test fun `three digits expand the way CSS does`() {
        assertEquals("#FF0000", parseHexField("f00"))
        assertEquals("#AABBCC", parseHexField("#abc"))
    }

    @Test fun `anything else is refused rather than guessed at`() {
        assertNull("empty", parseHexField(""))
        assertNull("just a hash", parseHexField("#"))
        assertNull("not hex", parseHexField("ZZZZZZ"))
        assertNull("wrong length", parseHexField("12345"))
        assertNull("a colour name", parseHexField("red"))
    }
}
