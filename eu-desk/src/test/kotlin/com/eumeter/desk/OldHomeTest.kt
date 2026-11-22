package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.desk.OldHome.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A renamed app's folders come along by a rename: never a copy, never a delete, and never when both names hold something. */
class OldHomeTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tree(root: File): Map<String, String> =
        root.walkTopDown().filter { it.isFile }.associate { it.relativeTo(root).path to it.readText() }

    @Test fun theOldFolderBecomesTheNewOneWithEverythingInIt() {
        val old = tmp.newFolder("share", "eulock")
        File(old, "local/vault").mkdirs()
        File(old, "local/vault/dev0000000000001.eulock").writeText("sealed line\n")
        File(old, "local/eulock.json").writeText("{}")
        File(old, "carry/backups").mkdirs()
        File(old, "carry/backups/list").writeText("x")
        val before = tree(old)
        val new = File(tmp.root, "share/eusafe")
        assertEquals(Outcome.MOVED, OldHome.adoptOldHome(old, new))
        assertFalse(old.exists())
        assertEquals(before, tree(new))
        // a second start finds nothing left to do
        assertEquals(Outcome.NOTHING, OldHome.adoptOldHome(old, new))
        assertEquals(before, tree(new))
    }

    @Test fun nothingOldIsNothingToDo() {
        val new = File(tmp.root, "eusafe")
        assertEquals(Outcome.NOTHING, OldHome.adoptOldHome(File(tmp.root, "eulock"), new))
        assertFalse(new.exists())
        // a plain file under the old name is not a home
        File(tmp.root, "eulock").writeText("a file")
        assertEquals(Outcome.NOTHING, OldHome.adoptOldHome(File(tmp.root, "eulock"), new))
        assertEquals("a file", File(tmp.root, "eulock").readText())
    }

    @Test fun bothThereTouchesNeither() {
        val old = tmp.newFolder("eulock").also { File(it, "device.json").writeText("old") }
        val new = tmp.newFolder("eusafe").also { File(it, "device.json").writeText("new") }
        assertEquals(Outcome.BOTH, OldHome.adoptOldHome(old, new))
        assertEquals("old", File(old, "device.json").readText())
        assertEquals("new", File(new, "device.json").readText())
    }

    @Test fun anEmptyNewFolderDoesNotHideTheOldOne() {
        val old = tmp.newFolder("euclock").also { File(it, "book.json").writeText("{}") }
        val new = tmp.newFolder("eutime")
        assertEquals(Outcome.MOVED, OldHome.adoptOldHome(old, new))
        assertEquals("{}", File(new, "book.json").readText())
        assertFalse(old.exists())
    }

    @Test fun anAppsConfigAndDataBothComeAlong() {
        val config = tmp.newFolder("config"); val data = tmp.newFolder("data")
        File(config, "eulock").mkdirs(); File(config, "eulock/device.json").writeText("record")
        File(data, "eulock/local").mkdirs(); File(data, "eulock/local/x.eulock").writeText("line")
        val a = OldHome.adoptFor(EuApps.EUSAFE, listOf(config, data), oldRunning = { false })
        assertEquals(2, a.moved.size)
        assertNull(a.notice)
        assertEquals("record", File(config, "eusafe/device.json").readText())
        assertEquals("line", File(data, "eusafe/local/x.eulock").readText())
        // nothing under the old name and nothing to say on the next start
        val again = OldHome.adoptFor(EuApps.EUSAFE, listOf(config, data), oldRunning = { false })
        assertTrue(again.steps.isEmpty())
    }

    @Test fun bothNamesHoldingSomethingIsSaidAndLeft() {
        val config = tmp.newFolder("config"); val data = tmp.newFolder("data")
        File(config, "euclock").mkdirs(); File(config, "euclock/euclock.properties").writeText("tab=2\n")
        File(config, "eutime").mkdirs(); File(config, "eutime/euclock.properties").writeText("tab=0\n")
        File(data, "euclock").mkdirs(); File(data, "euclock/book.json").writeText("{}")
        val a = OldHome.adoptFor(EuApps.EUTIME, listOf(config, data), oldRunning = { false })
        assertEquals(listOf(Outcome.BOTH, Outcome.MOVED), a.steps.map { it.outcome })
        assertNotNull(a.notice)
        assertTrue(a.notice!!.contains(File(config, "euclock").path) && a.notice!!.contains(File(config, "eutime").path))
        assertEquals("tab=2\n", File(config, "euclock/euclock.properties").readText())
        assertEquals("tab=0\n", File(config, "eutime/euclock.properties").readText())
        assertEquals("{}", File(data, "eutime/book.json").readText())
    }

    @Test fun nothingIsMovedFromUnderTheOldProgramWhileItRuns() {
        val data = tmp.newFolder("data")
        File(data, "eulock/local").mkdirs(); File(data, "eulock/local/x.eulock").writeText("line")
        val a = OldHome.adoptFor(EuApps.EUSAFE, listOf(data), oldRunning = { it == "eulock" })
        assertEquals(listOf(Outcome.BUSY), a.steps.map { it.outcome })
        assertNotNull(a.notice)
        assertEquals("line", File(data, "eulock/local/x.eulock").readText())
        assertFalse(File(data, "eusafe").exists())
    }

    @Test fun anAppThatWasNeverRenamedHasNothingToAdopt() {
        val data = tmp.newFolder("data").also { File(it, "eufiles").mkdirs() }
        assertTrue(OldHome.adoptFor(EuApps.EUFILES, listOf(data), oldRunning = { false }).steps.isEmpty())
    }
}
