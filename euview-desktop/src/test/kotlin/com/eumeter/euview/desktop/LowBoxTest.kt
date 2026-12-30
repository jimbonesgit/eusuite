package com.eumeter.euview.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * euview's boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `a page is typed and gone to in what the keyboard leaves`() {
        var gone: Int? = null
        LowBox { GoToPage(count = 40, current = 2, onDismiss = { gone = -1 }) { gone = it } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("Go to page"))
            b.type("17"); b.shot("low-euview-page")
            b.fits("17", "Go", "Cancel"); b.press("Go"); assertEquals(16, gone)
        }
    }

    /** The field has the keys as the box opens, with nothing pressed: where there is room too, as with the material box. */
    @Test fun `with room the page is typed at once`() = LowBox(low = false) { GoToPage(count = 40, current = 2, onDismiss = { }) { } }.use { b -> b.type("17"); assertTrue(b.has("17") && b.has("Go to page")) }
}
