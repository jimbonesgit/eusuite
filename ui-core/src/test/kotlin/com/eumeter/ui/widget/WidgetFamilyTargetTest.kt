package com.eumeter.ui.widget

import com.eumeter.common.EuApps
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.panel.unlinkedAppName
import com.eumeter.ui.util.label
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

    private fun spec(json: String) = WidgetSpec.parse(json)!!

    /** The one rule for a tile's face and name, both ways, for every app: made here, made there, an older path or name. */
    @Test fun everyAppsTileIsThatAppOnBothDevices() {
        for (app in EuApps.ALL) {
            val made = buildList {
                add("""{"widget":"app","package":"${app.androidPackage}"}""")
                add("""{"widget":"program","package":"${app.androidPackage}"}""")
                add("""{"widget":"hosted","hostedId":3,"hostedProvider":"${app.androidPackage}/.Some"}""")
                add("""{"widget":"shortcut","package":"${app.androidPackage}","shortcut":"x"}""")
                add("""{"widget":"link","url":"eu://${app.name}/thing/1?label=Anna"}""")
                add("""{"widget":"app","url":"eu://${app.name}/thing/1"}""")
                for (n in EuApps.everNamed(app.name)) {
                    for (cmd in listOf(n, "/opt/$n/bin/$n", "/opt/$n/bin/$n %U", "/home/jim/.local/bin/$n %u", "/usr/share/eusuite/$n/start", "/usr/bin/$n %F", "$n.desktop"))
                        add("""{"widget":"app","desktopTarget":"$cmd"}""")
                }
            }
            for (m in made) for (phone in listOf(true, false)) assertEquals("$m phone=$phone", app, spec(m).familyOn(phone))
        }
    }

    @Test fun theDevicesOwnChoiceComesFirst() {
        val s = spec("""{"widget":"app","package":"com.whatsapp","desktopTarget":"/opt/eumessages/bin/eumessages"}""")
        assertNull(s.familyOn(true)); assertEquals(EuApps.EUMESSAGES, s.familyOn(false))
        val t = spec("""{"widget":"app","package":"com.eumeter.eufiles","desktopTarget":"nautilus"}""")
        assertEquals(EuApps.EUFILES, t.familyOn(true)); assertNull(t.familyOn(false))
        // a basic is itself, whatever it opens; a website and other people's apps are nobody's
        assertNull(spec("""{"widget":"email","package":"com.eumeter.eumail"}""").familyOn(true))
        for (o in listOf("""{"widget":"web","url":"https://example.com"}""", """{"widget":"app","package":"com.whatsapp"}""", """{"widget":"app","desktopTarget":"firefox"}""", """{"widget":"app"}""", """{"widget":"torch"}"""))
            WidgetSpec.parse(o)?.let { assertNull(o, it.familyOn(true)); assertNull(o, it.familyOn(false)) }
    }

    @Test fun aNameThePersonGaveStands() {
        fun shown(name: String, json: String) = with(PanelMetric(7, name, PanelInputType.WIDGET, config = json)) { label() }
        val phone = """{"widget":"app","package":"com.eumeter.eubooks"}"""
        assertEquals("eubooks", shown("App", phone)); assertEquals("eubooks", shown("", phone)); assertEquals("eubooks", shown("Eubooks", phone))
        assertEquals("My shelf", shown("My shelf", phone))
        // the app's own name from before its rename is the app's name, not the person's
        assertEquals("eutime", shown("euclock", """{"widget":"app","package":"com.eumeter.euclock"}"""))
        assertEquals("eusafe", shown("eulock", """{"widget":"app","package":"com.eumeter.keys"}"""))
        assertEquals("euhome", shown("eulock", """{"widget":"app","package":"com.eumeter.eulock"}"""))
        // a name set in the tile's settings, a link's label, another app's tile called like one of ours: as they are
        assertEquals("euclock", shown("App", """{"widget":"app","package":"com.eumeter.euclock","displayName":"euclock"}"""))
        assertEquals("Anna", shown("Anna", """{"widget":"link","url":"eu://eumessages/thread/1"}"""))
        assertEquals("eufiles", shown("eufiles", """{"widget":"app","package":"com.whatsapp"}"""))
    }

    @Test fun whatAPressSays() {
        assertEquals("eubooks isn't on this phone", FamilyTiles.absent(EuApps.EUBOOKS, true))
        assertEquals("eubooks isn't installed on this computer", FamilyTiles.absent(EuApps.EUBOOKS, false))
        assertEquals("eumusic is an app for phones. There is none for a computer.", FamilyTiles.absent(EuApps.EUMUSIC, false))
        assertEquals(true, FamilyTiles.offered(EuApps.EUBOOKS, false, euinstallerHere = true))
        assertEquals(false, FamilyTiles.offered(EuApps.EUBOOKS, false, euinstallerHere = false))
        for (a in listOf(EuApps.EUMUSIC, EuApps.EUMAPS, EuApps.EUKEYBOARD)) assertEquals(false, FamilyTiles.offered(a, false, true))
        assertEquals(true, FamilyTiles.offered(EuApps.EUHOME, false, true))
        assertEquals(false, FamilyTiles.offered(EuApps.EUINSTALLER, true, true))
        assertEquals("eu://euinstaller/app/eutube", FamilyTiles.page(EuApps.EUTUBE).format())
    }

    /** One file for both sides: the computer's resources and the phone's assets are this folder. */
    @Test fun everyAppHasItsMark() {
        val dir = java.io.File("src/marks/family-marks")
        for (app in EuApps.ALL) {
            val f = java.io.File(dir, "${app.name}.png")
            org.junit.Assert.assertTrue("${app.name} has no mark: add it to scripts/family_icons.py and run its `tiles`", f.isFile)
            val img = javax.imageio.ImageIO.read(f)
            assertEquals(app.name, 216 to 216, img.width to img.height)
        }
        assertEquals(EuApps.ALL.map { "${it.name}.png" }.toSet(), dir.list()!!.toSet())
        org.junit.Assert.assertTrue("the phone carries them", "assets.srcDir(\"../ui-core/src/marks\")" in java.io.File("../app/build.gradle.kts").readText())
        org.junit.Assert.assertTrue("the computer carries them", "resources.srcDir(\"../ui-core/src/marks\")" in java.io.File("../desktop/build.gradle.kts").readText())
    }

    /**
     * NO FAMILY APP IS EVER A DEAD TILE (Jim, 2026-12-28: "why cant eumeter know what eumusic and eutube and eukeyboard
     * are", asked before). For EVERY app of the list, on a phone and on a computer, on it or not: its tile is that app,
     * says its name and has its mark; and a phone app made here has a launcher entry, which is what eumeter is allowed
     * to see of another app (its manifest's <queries>). A new app of the family fails here until it has all of them.
     */
    @Test fun noFamilyAppIsEverADeadTile() {
        val marks = java.io.File("src/marks/family-marks")
        val made = java.io.File("..").listFiles()!!.filter { java.io.File(it, "build.gradle.kts").isFile }
            .mapNotNull { d -> Regex("applicationId = \"([^\"]+)\"").find(java.io.File(d, "build.gradle.kts").readText())?.let { it.groupValues[1] to d } }.toMap()
        org.junit.Assert.assertTrue("found the phone apps made here: ${made.keys}", made.size > 10)
        for (app in EuApps.ALL) {
            val tiles = listOfNotNull(app.androidPackage?.let { phoneTile(it) }, app.desktopProgram?.let { desktopTile("/opt/$it/bin/$it") }, desktopTile(app.name))
            for (tile in tiles) for (phone in listOf(true, false)) {
                assertEquals("${app.name}: whose tile, phone=$phone", app, tile.familyOn(phone))
                assertEquals("${app.name}: its name", app.name, with(PanelMetric(7, "App", PanelInputType.WIDGET, config = tile.toConfig())) { label() })
                assertEquals("${app.name}: its name where it is not installed", app.name, unlinkedAppName("App", tile))
                org.junit.Assert.assertTrue("${app.name}: what a press says where it is not installed", FamilyTiles.absent(app, phone).contains(app.name))
            }
            org.junit.Assert.assertTrue("${app.name} has no mark (scripts/family_icons.py tiles)", java.io.File(marks, "${app.name}.png").length() > 500)
            made[app.androidPackage]?.let { dir ->
                val manifest = java.io.File(dir, "src/main/AndroidManifest.xml").readText()
                org.junit.Assert.assertTrue("${app.name} has no launcher entry: eumeter could not see it on a phone", "android.intent.category.LAUNCHER" in manifest)
            }
        }
    }

    @Test fun unlinkedNameIsTheFamilyName() {
        // was "Eumeter" (the package's first word) for every family app
        assertEquals("eufiles", unlinkedAppName("App", phoneTile("com.eumeter.eufiles")))
        assertEquals("eutime", unlinkedAppName("", phoneTile("com.eumeter.euclock")))
        assertEquals("My files", unlinkedAppName("My files", phoneTile("com.eumeter.eufiles")))
        assertEquals("Whatsapp", unlinkedAppName("App", phoneTile("com.whatsapp")))
    }
}
