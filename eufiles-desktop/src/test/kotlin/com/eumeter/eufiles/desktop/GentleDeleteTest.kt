package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Jim, 2026-12-17: "it jumps to full completely wipe delete, but we normally prefer archiving and tombstones". */
class GentleDeleteTest {
    private fun docs(home: File) { File(home, "Docs/Sub").mkdirs(); File(home, "Docs/Sub/in.txt").writeText("in"); listOf("a.txt", "b.txt", "c.txt").forEach { File(home, "Docs/$it").writeText(it) } }
    private fun Stage.f(n: String) = File(home, "Docs/$n")
    private fun Stage.binned(n: String) = File(home, ".local/share/Trash/files/$n")

    @Test fun `Delete goes to the trash with no question, and Undo puts it back where it was`() = Stage.play("Docs", set = ::docs) {
        click(place("b.txt").center, ctrl = true)
        key(Key.Delete)
        until("b.txt is in the trash") { binned("b.txt").exists() && !f("b.txt").exists() }
        assertFalse("nothing is asked", shows("Cancel"))
        until("the row goes") { !shows("b.txt") }
        until("Undo is offered") { shows("Undo") }
        click("Undo")
        until("it is back") { f("b.txt").exists() && shows("b.txt") }
        assertEquals("b.txt", f("b.txt").readText()); assertFalse(binned("b.txt").exists())
    }

    @Test fun `the menu's Delete is the gentle one too, for a folder with things in it`() = Stage.play("Docs", set = ::docs) {
        click(place("Sub").center, button = PointerButton.Secondary)
        click("Delete")
        until("the folder is in the trash, whole") { File(binned("Sub"), "in.txt").exists() && !f("Sub").exists() }
        assertFalse(shows("Cancel"))
    }

    @Test fun `deleting for good is its own press, always asked, and says what`() = Stage.play("Docs", set = ::docs) {
        click(place("a.txt").center, ctrl = true); click(place("b.txt").center, ctrl = true)
        key(Key.Delete, shift = true)
        until("asked") { shows("Delete 2 items for good?") }
        assertTrue(f("a.txt").exists() && f("b.txt").exists())
        click("Cancel"); settle(300)
        assertTrue("a no keeps them", f("a.txt").exists() && f("b.txt").exists())
        key(Key.Delete, shift = true); until("asked again") { shows("Delete for good") }
        click("Delete for good")
        until("gone") { !f("a.txt").exists() && !f("b.txt").exists() }
        assertFalse("and not in the trash", binned("a.txt").exists())
    }

    @Test fun `where no trash can keep it, it is asked first and never quietly wiped`() = Stage.play("Docs", set = { home ->
        docs(home)
        // the trash folder can't be made: something else has its name
        File(home, ".local/share").mkdirs(); File(home, ".local/share/Trash").apply { mkdirs(); setWritable(false) }
    }) {
        click(place("c.txt").center, ctrl = true); key(Key.Delete)
        until("asked") { shows("Delete “c.txt” for good?") }
        assertTrue("said why", words().any { "There is no trash here to keep it." in it })
        assertTrue(f("c.txt").exists())
        File(home, ".local/share/Trash").setWritable(true)
    }

    @Test fun `deleting what is gone already says so quietly and the row goes`() = Stage.play("Docs", set = ::docs) {
        val at = place("a.txt").center
        click(at, ctrl = true)
        f("a.txt").delete(); key(Key.Delete)
        until("the row goes") { !shows("a.txt") }
        assertEquals(null, lib.problem)
    }

    // ── another drive's own trash ──

    @Test fun `a drive's trash keeps its paths from the drive's top, and lists and restores`() {
        val top = Files.createTempDirectory("eufiles-drive").toFile()
        try {
            val f = File(top, "Photos/summer 1%.jpg").apply { parentFile.mkdirs(); writeText("x") }
            val home = File(top, "elsewhere").apply { mkdirs() }
            val bin = com.eumeter.ui.files.core.FreedesktopTrash(File(top, ".Trash-1"), top)
            bin.trash(f)
            assertFalse(f.exists())
            assertTrue("relative, as the standard says", File(top, ".Trash-1/info").listFiles()!!.single().readText().contains("Path=Photos/summer%201%25.jpg"))
            val item = bin.list().single()
            assertEquals(f.absolutePath, item.originalPath)
            assertEquals(f, bin.restore(item.id)); assertEquals("x", f.readText())
            assertTrue(home.isDirectory)
        } finally { top.deleteRecursively() }
    }

    /** /dev/shm is another drive than /tmp's on this computer: a real second drive to delete on, where there is one. */
    @Test fun `what lies on another drive goes to that drive's trash and is listed with the rest`() {
        val shm = File("/dev/shm"); org.junit.Assume.assumeTrue(shm.isDirectory && shm.canWrite())
        val home = Files.createTempDirectory("eufiles-home").toFile()
        val there = Files.createTempDirectory(shm.toPath(), "eufiles-drive").toFile()
        val uid = Files.getAttribute(home.toPath(), "unix:uid")
        val own = File(shm, ".Trash-$uid"); org.junit.Assume.assumeTrue(!own.exists())
        org.junit.Assume.assumeTrue(Files.getFileStore(home.toPath()) != Files.getFileStore(shm.toPath()))
        try {
            val bins = DeskTrash(home, File(home, "Trash"), mounts = { emptyList() })
            val f = File(there, "n.txt").apply { writeText("n") }
            assertTrue(bins.keeps(f)); bins.trash(f)
            assertTrue("on its own drive, nothing copied", File(own, "files/n.txt").exists()); assertFalse(File(home, "Trash").exists())
            val item = bins.list().single(); assertEquals(f.absolutePath, item.originalPath)
            bins.restore(item.id); assertEquals("n", f.readText())
        } finally { there.deleteRecursively(); own.deleteRecursively(); home.deleteRecursively() }
    }

    @Test fun `what is in a trash already has no further trash`() {
        val home = Files.createTempDirectory("eufiles-home").toFile()
        try {
            val bins = DeskTrash(home, File(home, "Trash"), mounts = { emptyList() })
            val f = File(home, "n.txt").apply { writeText("n") }
            bins.trash(f); assertFalse(bins.keeps(File(home, "Trash/files/n.txt")))
        } finally { home.deleteRecursively() }
    }
}
