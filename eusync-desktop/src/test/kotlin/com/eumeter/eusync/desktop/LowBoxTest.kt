package com.eumeter.eusync.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * eusync's boxes with a field in them are the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `an invite is typed and joined in what the keyboard leaves`() {
        var joined: Pair<String, String>? = null
        LowBox { JoinDialog("A made-up name", onDismiss = { }) { invite, name -> joined = invite to name } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("Join a shared room"))
            b.wheelTo("Invite"); b.press("Invite"); b.type("made-up-invite"); b.shot("low-eusync-join")
            b.fits("made-up-invite", "Join", "Cancel"); b.press("Join"); assertEquals("made-up-invite" to "A made-up name", joined)
        }
    }
}
