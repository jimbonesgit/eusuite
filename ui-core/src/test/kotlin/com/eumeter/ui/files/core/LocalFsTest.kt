package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalFsTest {
    private val tmp: File = Files.createTempDirectory("eufiles-fs").toFile()

    @Test fun walkSkipsHiddenClutterAndTheTrash() {
        val r = File(tmp, "r").apply { mkdirs() }
        File(r, "a.txt").writeText("a"); File(r, ".h").writeText("h"); File(r, ".DS_Store").writeText("x")
        File(r, EufilesTrash.DIR).mkdirs(); File(r, "Android").mkdirs(); File(r, "d").mkdirs(); File(r, "d/b.txt").writeText("bb")
        assertEquals(setOf("a.txt", "Android", "d", "d/b.txt"), FileWalk.walk(r, false).map { it.path }.toSet())
        assertEquals(setOf("a.txt", "d", "d/b.txt"), FileWalk.walk(r, false, androidTop = true).map { it.path }.toSet())
        assertTrue(FileWalk.walk(r, true).any { it.path == ".h" })
    }

    @Test fun copyMoveAndInside() {
        val a = File(tmp, "a").apply { mkdirs() }; File(a, "x.txt").writeText("x"); File(a, "in").mkdirs(); File(a, "in/y.txt").writeText("yy")
        val b = File(tmp, "b")
        assertEquals(2, FileWalk.copyTree(a, b))
        assertEquals("yy", File(b, "in/y.txt").readText())
        assertTrue(FileWalk.isInside(File(a, "in"), a)); assertFalse(FileWalk.isInside(b, a))
        val c = File(tmp, "c"); FileWalk.move(b, c)
        assertFalse(b.exists()); assertEquals("x", File(c, "x.txt").readText())
        assertEquals("x (2).txt", FileWalk.freeName(c, "x.txt"))
    }

    @Test fun eufilesTrashTrashesRestoresAndPurges() {
        val vol = File(tmp, "vol").apply { mkdirs() }
        val f = File(vol, "Docs/note.txt").apply { parentFile.mkdirs(); writeText("keep me") }
        val bin = EufilesTrash(vol)
        val item = bin.trash(f)
        assertFalse(f.exists())
        assertEquals(listOf("note.txt"), bin.list().map { it.name })
        // something new took the name meanwhile: restore goes beside it, never over it
        f.writeText("newer")
        val back = bin.restore(item.id)
        assertEquals("note (2).txt", back.name); assertEquals("keep me", back.readText()); assertEquals("newer", f.readText())
        assertTrue(bin.list().isEmpty())
        val old = bin.trash(File(vol, "Docs/note (2).txt"))
        bin.purgeOld(now = old.deletedAt + 31 * 86_400_000L)
        assertTrue(bin.list().isEmpty())
    }

    @Test fun freedesktopTrashIsReadAndRestored() {
        val t = File(tmp, "Trash").apply { File(this, "files").mkdirs(); File(this, "info").mkdirs() }
        val dest = File(tmp, "home/My Docs"); dest.mkdirs()
        File(t, "files/plan.pdf").writeText("pdf")
        File(t, "info/plan.pdf.trashinfo").writeText("[Trash Info]\nPath=${dest.absolutePath.replace(" ", "%20")}/plan.pdf\nDeletionDate=2026-11-13T10:15:00\n")
        val bin = FreedesktopTrash(t)
        val items = bin.list()
        assertEquals(1, items.size); assertEquals("plan.pdf", items[0].name); assertEquals("${dest.absolutePath}/plan.pdf", items[0].originalPath)
        val back = bin.restore(items[0].id)
        assertEquals("pdf", back.readText()); assertTrue(bin.list().isEmpty())
    }
}
