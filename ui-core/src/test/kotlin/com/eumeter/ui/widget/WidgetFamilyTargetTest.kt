package com.eumeter.ui.widget

import com.eumeter.common.EuApps
import com.eumeter.ui.panel.unlinkedAppName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A family app's tile made on one device links up on the other (WidgetSpec.familyApp / phonePackage). */
class WidgetFamilyTargetTest {
    private fun phoneTile(pkg: String) = WidgetSpec.parse("""{"widget":"app","package":"$pkg"}""")!!
    private fun desktopTile(cmd: String) = WidgetSpec.parse("""{"widget":"app","desktopTarget":"$cmd"}""")!!

    @Test fun phoneTileIsTheDesktopProgram() {
        assertEquals("eufiles", phoneTile("com.eumeter.eufiles").familyApp?.desktopProgram)
        assertEquals("eutime", phoneTile("com.eumeter.euclock").familyApp?.desktopProgram)
        assertEquals(EuApps.EUHOME, phoneTile("com.eumeter.eulock").familyApp)
        assertEquals(EuApps.EUSAFE, phoneTile("com.eumeter.keys").familyApp)
    }

    @Test fun desktopTileIsThePhonePackage() {
        assertEquals("com.eumeter.eufiles", desktopTile("/opt/eufiles/bin/eufiles").phonePackage)
        assertEquals("com.eumeter.euclock", desktopTile("/opt/eutime/bin/eutime").phonePackage)
        assertEquals("com.eumeter.euclock", desktopTile("/opt/euclock/bin/euclock").phonePackage)
        assertEquals("com.eumeter.keys", desktopTile("/opt/eusafe/bin/eusafe").phonePackage)
        // the phone's own choice always wins
        val both = WidgetSpec.parse("""{"widget":"app","package":"com.other","desktopTarget":"/opt/eufiles/bin/eufiles"}""")!!
        assertEquals("com.other", both.phonePackage)
    }

    @Test fun nothingWrittenBack() {
        // linking up is read-only: the config keeps exactly what it had
        val cfg = phoneTile("com.eumeter.eufiles").toConfig()
        assertEquals("com.eumeter.eufiles", org.json.JSONObject(cfg).getString("package"))
        assertEquals(false, org.json.JSONObject(cfg).has("desktopTarget"))
    }

    @Test fun othersUntouched() {
        assertNull(phoneTile("com.whatsapp").familyApp)
        assertEquals("", desktopTile("/usr/bin/firefox").phonePackage)
        assertEquals("com.whatsapp", phoneTile("com.whatsapp").phonePackage)
        // a link, a file, a shortcut keep their own ways
        assertNull(WidgetSpec.parse("""{"widget":"shortcut","package":"com.eumeter.eufiles","shortcut":"x"}""")!!.familyApp)
        assertNull(WidgetSpec.parse("""{"widget":"web","url":"https://example.com"}""")!!.familyApp)
    }

    @Test fun unlinkedNameIsTheFamilyName() {
        // was "Eumeter" (the package's first word) for every family app
        assertEquals("eufiles", unlinkedAppName("App", phoneTile("com.eumeter.eufiles")))
        assertEquals("eutime", unlinkedAppName("", phoneTile("com.eumeter.euclock")))
        assertEquals("My files", unlinkedAppName("My files", phoneTile("com.eumeter.eufiles")))
        assertEquals("Whatsapp", unlinkedAppName("App", phoneTile("com.whatsapp")))
    }
}
