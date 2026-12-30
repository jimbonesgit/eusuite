package com.eumeter.euclock.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * eutime's boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `a stopwatch is named in what the keyboard leaves`() {
        var saved: String? = null
        LowBox { com.eumeter.euclock.NameDialog("New stopwatch", "", "Add", about = "Kept on the grid: start it, reset it, use it again.", onSave = { saved = it }, onDismiss = { saved = "dismissed" }) }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("New stopwatch"))
            b.press("Name"); b.type("made up watch"); b.shot("low-eutime-name")
            b.fits("made up watch", "Add", "Cancel"); b.press("Add"); assertEquals("made up watch", saved)
        }
    }
}
