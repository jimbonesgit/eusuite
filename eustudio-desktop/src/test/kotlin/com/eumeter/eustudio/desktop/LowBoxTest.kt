package com.eumeter.eustudio.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * eustudio's boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `a track is named in what the keyboard leaves`() {
        var named: String? = null
        LowBox { com.eumeter.eustudio.studio.RenameDialog("", onClose = { }) { named = it } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.words().count { it.first == "Rename" } > 1)
            b.press("Name"); b.type("made up track"); b.shot("low-eustudio-rename")
            b.fits("made up track", "Rename", "Cancel"); b.press("Rename"); assertEquals("made up track", named)
        }
    }
}
