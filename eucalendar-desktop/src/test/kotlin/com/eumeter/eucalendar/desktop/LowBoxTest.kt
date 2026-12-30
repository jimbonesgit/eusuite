package com.eumeter.eucalendar.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * eucalendar's boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `a calendar is named in what the keyboard leaves`() {
        var made: String? = null
        LowBox { com.eumeter.eucalendar.shared.NameDialog("New calendar", "", "Add", onDismiss = { made = "dismissed" }) { made = it } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("New calendar"))
            b.press("Name"); b.type("made up calendar"); b.shot("low-eucalendar-name")
            b.fits("made up calendar", "Add", "Cancel"); b.press("Add"); assertEquals("made up calendar", made)
        }
    }
}
