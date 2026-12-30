package com.eumeter.eumessages.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * eumessages' boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `a time is typed and set in what the keyboard leaves`() {
        var set: Pair<Int, Int>? = null; var closed = false
        LowBox { TimeAsk("Answer later, at", close = { closed = true }) { h, m -> set = h to m } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("Answer later, at"))
            b.type("8:30"); b.shot("low-eumessages-time")
            b.fits("8:30", "Set", "Cancel"); b.press("Set"); assertEquals(8 to 30, set); assertEquals(true, closed)
        }
    }

    /** The field has the keys as the box opens, with nothing pressed: where there is room too, as with the material box. */
    @Test fun `with room the time is typed at once`() = LowBox(low = false) { TimeAsk("Answer later, at", close = { }) { _, _ -> } }.use { b -> b.type("8:30"); assertTrue(b.has("8:30") && b.has("Answer later, at")) }
}
