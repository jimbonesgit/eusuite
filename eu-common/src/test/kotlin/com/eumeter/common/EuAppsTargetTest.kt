package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** EuApps.forTarget: an app tile's target (a phone's package, a computer's program) → the family app, strictly. */
class EuAppsTargetTest {

    @Test fun everyAppByItsPackageAndByItsProgram() {
        for (app in EuApps.ALL) {
            app.androidPackage?.let { assertEquals(it, app, EuApps.forTarget(it)) }
            app.desktopProgram?.let { p ->
                assertEquals(p, app, EuApps.forTarget(p))
                assertEquals(p, app, EuApps.forTarget("/opt/$p/bin/$p"))
                assertEquals(p, app, EuApps.forTarget("/opt/$p/bin/$p %U"))
                assertEquals(p, app, EuApps.forTarget("/home/someone/.local/bin/$p --new-window"))
                assertEquals(p, app, EuApps.forTarget("$p.desktop"))
                assertEquals(p, app, EuApps.forTarget("\"/opt/$p/bin/$p\" --x"))
            }
        }
    }

    @Test fun phoneToDesktopAndBack() {
        // what a phone tile keeps → the app whose desktop program the computer opens
        assertEquals("eufiles", EuApps.forTarget("com.eumeter.eufiles")?.desktopProgram)
        assertEquals("eutime", EuApps.forTarget("com.eumeter.euclock")?.desktopProgram)
        assertEquals("eusafe", EuApps.forTarget("com.eumeter.keys")?.desktopProgram)
        // what a computer keeps → the phone's package
        assertEquals("com.eumeter.eufiles", EuApps.forTarget("/opt/eufiles/bin/eufiles %U")?.androidPackage)
        assertEquals("com.eumeter.euclock", EuApps.forTarget("/opt/eutime/bin/eutime")?.androidPackage)
        assertEquals("com.eumeter.keys", EuApps.forTarget("/opt/eusafe/bin/eusafe")?.androidPackage)
        assertEquals("com.eumeter.app", EuApps.forTarget("/opt/eumeter/bin/eumeter %U")?.androidPackage)
    }

    @Test fun renamedAndOldIds() {
        // euhome's id is still com.eumeter.eulock: euhome, never eusafe
        assertEquals(EuApps.EUHOME, EuApps.forTarget("com.eumeter.eulock"))
        // euhome's desktop program (it has no desktopProgram in the list; its name is its program)
        assertEquals(EuApps.EUHOME, EuApps.forTarget("/opt/euhome/bin/euhome"))
        // programs under their former names: the renamed apps
        assertEquals(EuApps.EUTIME, EuApps.forTarget("/opt/euclock/bin/euclock"))
        assertEquals(EuApps.EUTIME, EuApps.forTarget("euclock.desktop"))
        assertEquals(EuApps.EUSAFE, EuApps.forTarget("/opt/eulock/bin/eulock"))
        assertEquals(EuApps.EUSAFE, EuApps.forTarget("com.eumeter.keys"))
        assertEquals(EuApps.EUTIME, EuApps.forTarget("com.eumeter.euclock"))
    }

    @Test fun othersAreNotGuessed() {
        listOf(
            "", "  ", "com.whatsapp", "org.mozilla.firefox", "firefox", "/usr/bin/firefox %u", "spotify",
            "https://web.whatsapp.com", "eu://eufiles/folder/x", "file:///opt/eufiles/bin/eufiles",
            "com.eumeter.eufiles.widgets",           // an id that is no app's
            "com.eumeter.app.debug",
            "/opt/thing/bin/eufiles-helper", "geufiles", "flatpak run org.gnome.Weather",
        ).forEach { assertNull(it, EuApps.forTarget(it)) }
    }
}
