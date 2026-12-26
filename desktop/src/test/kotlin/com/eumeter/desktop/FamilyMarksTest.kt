package com.eumeter.desktop

import com.eumeter.common.EuApps
import com.eumeter.desktop.ui.DesktopApp
import com.eumeter.desktop.ui.FamilyMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A family app's tile on the desktop is the phone's drawing (Jim, 2026-12-19: "same logos same grid same all that"). */
class FamilyMarksTest {
    @Test fun everyFamilyAppHasThePhonesTileDrawing() {
        for (app in EuApps.ALL) {
            val mark = FamilyMarks.of(app)
            assertNotNull("${app.name}: no family-marks/${app.name}.png (python3 scripts/family_icons.py tiles)", mark)
            assertEquals("${app.name}: the phone's tile size", 216, mark!!.width)
            assertEquals(216, mark.height)
        }
    }

    @Test fun aMenuEntryIsKnownAsItsFamilyApp() {
        assertEquals(EuApps.EUFILES, FamilyMarks.appOf(DesktopApp("eufiles.desktop", "eufiles", "/opt/eufiles/bin/eufiles %U")))
        assertEquals(EuApps.EUMAIL, FamilyMarks.appOf(DesktopApp("eumail.desktop", "eumail", "eumail")))
        assertEquals(EuApps.EUTUBE, FamilyMarks.appOf(DesktopApp("eutube.desktop", "eutube", "/usr/share/eusuite/eutube/start")))
        assertNull(FamilyMarks.appOf(DesktopApp("org.gnome.Nautilus.desktop", "Files", "nautilus --new-window")))
        assertNull(FamilyMarks.appOf(null))
    }
}
