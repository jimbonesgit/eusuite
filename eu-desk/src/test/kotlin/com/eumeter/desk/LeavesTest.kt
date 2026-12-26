package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What an app wrote into the desktop's own settings is noted, and undone by what the note names and nothing else (Leaves). Made-up apps, temp folders, a stand-in for gsettings. */
class LeavesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/eutest-lock/"
    private val other = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/custom0/"

    private class Desk(var list: String) {
        val ran = ArrayList<List<String>>(); var refuses = false
        fun run(cmd: List<String>): String? {
            ran += cmd
            if (refuses) return null
            return when {
                cmd.take(2) == listOf("gsettings", "get") -> list
                cmd.take(2) == listOf("gsettings", "set") -> { list = cmd[4]; "" }
                else -> ""
            }
        }
    }

    @Test fun notedOnceForgottenWhenThePersonRemovesItAndOnlyTheTwoKindsAreTaken() {
        val data = tmp.newFolder("data")
        assertEquals(emptyList<String>(), Leaves.read("eutest", data))
        Leaves.note("eutest", Leaves.GNOME_KEY, key, data); Leaves.note("eutest", Leaves.GNOME_KEY, key, data)
        Leaves.note("eutest", Leaves.AUTOSTART, "eutest.desktop", data)
        assertEquals(listOf("gnome-key $key", "autostart eutest.desktop"), Leaves.read("eutest", data))
        assertEquals(File(data, "eusuite/leaves/eutest"), Leaves.file("eutest", data))
        // nothing but a place of one of the two kinds is ever written down
        for ((k, p) in listOf("run" to "rm -rf x", Leaves.GNOME_KEY to "/org/gnome/desktop/interface/", Leaves.GNOME_KEY to key + "../x/", Leaves.GNOME_KEY to key.dropLast(1),
            Leaves.AUTOSTART to "../../.bashrc", Leaves.AUTOSTART to "a/b.desktop", Leaves.AUTOSTART to "eutest.sh", Leaves.AUTOSTART to ".desktop")) Leaves.note("eutest", k, p, data)
        Leaves.note("../eutest", Leaves.AUTOSTART, "eutest.desktop", data); Leaves.note("", Leaves.AUTOSTART, "eutest.desktop", data)
        assertEquals(2, Leaves.read("eutest", data).size); assertEquals(listOf("eutest"), File(data, "eusuite/leaves").list()!!.toList())
        Leaves.forget("eutest", Leaves.GNOME_KEY, key, data)
        assertEquals(listOf("autostart eutest.desktop"), Leaves.read("eutest", data))
        Leaves.forget("eutest", Leaves.AUTOSTART, "eutest.desktop", data)
        assertFalse("nothing noted: no file", Leaves.file("eutest", data).exists())
    }

    @Test fun takenOffItsShortcutAndItsStartAtLoginGoAndThePersonsOwnStay() {
        val data = tmp.newFolder("data"); val config = tmp.newFolder("config")
        val entry = File(config, "autostart/eutest.desktop").apply { parentFile.mkdirs(); writeText("[Desktop Entry]\n") }
        val theirs = File(config, "autostart/their-own.desktop").apply { writeText("[Desktop Entry]\n") }
        Leaves.note("eutest", Leaves.GNOME_KEY, key, data); Leaves.note("eutest", Leaves.AUTOSTART, "eutest.desktop", data)
        val d = Desk("['$other', '$key']")
        assertEquals(emptyList<String>(), Leaves.undo("eutest", data, config, d::run))
        assertEquals("the person's other shortcut stays", "['$other']", d.list)
        assertTrue(d.ran.any { it == listOf("gsettings", "reset", "org.gnome.settings-daemon.plugins.media-keys.custom-keybinding:$key", "binding") })
        assertFalse(entry.exists()); assertTrue(theirs.exists()); assertFalse("the note goes with them", Leaves.file("eutest", data).exists())
        // nothing noted: nothing is run at all
        val quiet = Desk("['$other']"); assertEquals(emptyList<String>(), Leaves.undo("eutest", data, config, quiet::run)); assertEquals(0, quiet.ran.size)
        // the only shortcut there was: the list is written empty in the desktop's own form
        Leaves.note("eutest", Leaves.GNOME_KEY, key, data)
        val last = Desk("['$key']"); Leaves.undo("eutest", data, config, last::run); assertEquals("@as []", last.list)
    }

    @Test fun whatCannotBeUndoneIsSaidAndStaysNotedAndALineOfAnotherShapeIsNeverActedOn() {
        val data = tmp.newFolder("data"); val config = tmp.newFolder("config")
        Leaves.note("eutest", Leaves.GNOME_KEY, key, data)
        val d = Desk("['$key']").also { it.refuses = true }
        val left = Leaves.undo("eutest", data, config, d::run)
        assertEquals(1, left.size); assertTrue(left[0], "Custom Shortcuts: remove it there" in left[0])
        assertEquals("still noted, for the next try", listOf("gnome-key $key"), Leaves.read("eutest", data))
        // a file somebody else wrote lines into: nothing outside the two shapes is touched
        val victim = File(config, "important.conf").apply { writeText("keep") }
        File(config, "autostart").mkdirs()
        Leaves.file("eutest", data).writeText("autostart ../important.conf\nautostart ../../x.desktop\ngnome-key /org/gnome/desktop/interface/\nrm -rf /\n")
        val ok = Desk("['$other']")
        val said = Leaves.undo("eutest", data, config, ok::run)
        assertEquals(4, said.size); assertTrue(victim.exists()); assertEquals("no settings tool was run for them", 0, ok.ran.size)
        assertEquals(emptyList<String>(), Leaves.undo("../eutest", data, config, ok::run))
    }
}
