package com.eumeter.desktop

import com.eumeter.common.EuApps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.DesktopWidgetHost
import com.eumeter.desktop.ui.FamilyMarks
import com.eumeter.ui.widget.WidgetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * EVERY FAMILY APP'S TILE ON A COMPUTER (Jim, 2026-12-25: "even when a eusuite product isnt on it, it should know the icon";
 * "eutube for example is on this device but icon is not proper"): installed or not, made here, made on the phone, or made
 * when the program was somewhere else or called something else.
 */
class FamilyTilesTest {
    private val dir: File = Files.createTempDirectory("eu-family-tiles").toFile()
    private val here = HashSet<EuApps.App>()
    private val store = DesktopStore(dir, writerId = "desk-t", deviceName = "Desk").also { it.load() }
    private val host = DesktopWidgetHost(store, isHere = { it in here })
    @After fun clean() { dir.deleteRecursively() }

    /** Every way a tile of [app] can have been made. None of these programs is on the machine a test runs on by these paths. */
    private fun tiles(app: EuApps.App): List<WidgetSpec> = buildList {
        add("""{"widget":"app","package":"${app.androidPackage}"}""")
        for (n in EuApps.everNamed(app.name)) {
            add("""{"widget":"app","desktopTarget":"/nowhere/opt/$n/bin/$n"}"""); add("""{"widget":"app","desktopTarget":"/nowhere/.local/bin/$n %u"}""")
        }
        add("""{"widget":"link","url":"eu://${app.name}/thing/1"}""")
    }.map { WidgetSpec.parse(it)!! }

    @Test fun everyAppInstalledOrNot() {
        for (app in EuApps.ALL) for (s in tiles(app)) {
            here.clear()
            val absent = host.iconFor(s)
            assertNotNull("$s", absent); assertFalse("$s is faded while ${app.name} is not here", host.available(s))
            here += app
            assertTrue("$s works at once when ${app.name} is here", host.available(s))
            assertSame("the very same drawing", absent, host.iconFor(s)); assertSame(FamilyMarks.of(app), absent)
        }
    }

    @Test fun aPressSaysItIsNotHere() {
        for (app in EuApps.ALL) for (s in tiles(app)) {
            host.absent = null
            host.configure(1, "x", s)
            assertEquals("$s", app, host.absent); assertNull(host.linkAsk); assertNull(host.problem)
        }
    }

    /** A basic pointed at a family program that has moved opens that app, wherever it is now; one that is gone is said. */
    @Test fun aBasicWithAnOldCommand() {
        val s = WidgetSpec.parse("""{"widget":"browser","desktopTarget":"/nowhere/.local/bin/eubrowser"}""")!!
        assertNull(host.familyApp(s)); assertTrue(host.available(s))
        host.run(1, "Browser", s)
        assertEquals(EuApps.EUBROWSER, host.absent)
    }

    @Test fun theirOwnOtherAppsStayAsTheyAre() {
        val w = WidgetSpec.parse("""{"widget":"app","package":"com.whatsapp"}""")!!
        assertFalse(host.available(w)); assertNull(host.iconFor(w))
        assertTrue(host.available(WidgetSpec.parse("""{"widget":"app","desktopTarget":"/usr/bin/thing"}""")!!))
        host.configure(1, "WhatsApp", w); assertNull(host.absent)
    }

    @Test fun oneThatCameSinceIsSeenByTheTilesAlreadyDrawn() {
        val s = tiles(EuApps.EUTUBE).first()
        fun look() { host.refreshFamily(); Thread.sleep(300) }
        look(); val before = host.appsRev
        look(); assertEquals("nothing changed, nothing moves", before, host.appsRev)
        here += EuApps.EUTUBE; look()
        assertEquals(before + 1, host.appsRev); assertTrue(host.available(s))
    }
}
