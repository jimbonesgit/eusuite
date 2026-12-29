package com.eumeter.eufiles.desktop

import com.eumeter.desk.DesktopApps
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "OPEN WITH…": FOR NOW OR FOR GOOD (Jim, 2026-12-27: "open with menu needs to have switch to make it the default
 * or just once"). The real screens off screen, on a MADE-UP computer: two programs for PDF in a folder of the
 * test's own, a mimeapps.list of the test's own (never this computer's, docs/TESTS.md), programs that are `true`.
 */
class OpenWithTest {
    private class Computer(home: File) {
        val usr = File(home, "made-up/usr/share"); val config = File(home, "made-up/config")
        val list = File(config, "mimeapps.list")
        val apps = DesktopApps(File(home, "made-up/data"), listOf(usr), config, emptyList(), listOf("GNOME"), emptyList(), null) { cmd ->
            // `gio mime <kind> <program>` stood in for: the line in the person's list
            if (cmd[0] == "gio") { list.parentFile.mkdirs(); list.writeText("[Default Applications]\n${cmd[2]}=${cmd[3]}\n") }
            cmd[0] == "gio"
        }
        init {
            fun entry(id: String, name: String) = File(usr, "applications/$id").apply { parentFile.mkdirs() }
                .writeText("[Desktop Entry]\nType=Application\nName=$name\nExec=true %f\nMimeType=application/pdf;\n")
            entry("org.gnome.Papers.desktop", "Papers"); entry("euview.desktop", "euview")
            File(usr, "applications/gnome-mimeapps.list").writeText("[Default Applications]\napplication/pdf=org.gnome.Papers.desktop\n")
        }
    }

    private fun stage(act: suspend Stage.(Computer, Item) -> Unit) =
        Stage.play("Docs", set = { home -> File(home, "Docs").mkdirs(); File(home, "Docs/Lease.pdf").writeText("%PDF-1.4\n%made up\n") },
            beside = { OpenWithDialog(it) }) {
            val c = Computer(home); lib.desktopApps = c.apps
            val f = File(home, "Docs/Lease.pdf")
            act(c, Item(Loc("fs", f.absolutePath), f.name, false, f.length(), f.lastModified(), "application/pdf"))
        }

    private fun Stage.says(part: String) = words().any { part in it }

    @Test fun `just this once is how it begins, and it remembers nothing`() = stage { c, lease ->
        lib.openItemWith(lease); until("the menu") { shows("Just this once") && shows("Papers") }
        assertTrue(shows("Always"))
        shot("open-with-1-just-once")
        click("euview"); until("handed over") { lib.openWithAsk == null && lib.lastNote?.contains("with euview") == true }
        settle(300)
        assertFalse("nothing is written", c.list.exists())
        assertNull(c.apps.personsDefault("application/pdf"))
    }

    @Test fun `always makes it the kind's default where the desktop keeps it, and the menu shows it and changes it`() = stage { c, lease ->
        lib.openItemWith(lease); until("the menu") { shows("Always") && shows("Papers") }
        click("Always"); until("said") { says("from now on") }
        shot("open-with-2-always")
        click("euview"); until("kept") { c.apps.personsDefault("application/pdf")?.id == "euview.desktop" }
        until("said so") { lib.lastNote == "euview opens files of this kind from now on." }
        lib.openItemWith(lease); until("the menu") { shows("Your default for this kind") && shows("Just this once") }
        shot("open-with-3-default-shown")
        click("Always"); until("said") { says("from now on") }
        click("Papers"); until("changed") { c.apps.personsDefault("application/pdf")?.id == "org.gnome.Papers.desktop" }
    }
}
