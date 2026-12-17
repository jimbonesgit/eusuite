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

    /** A folder with no path (the phone's picker): a copy is kept before the original goes, and nothing goes without one. */
    @Test fun whatHasNoPathIsKeptAsACopyBeforeItGoes() {
        val far = File(tmp, "far").apply { File(this, "Work/notes").mkdirs(); File(this, "Work/notes/a.txt").writeText("kept") }
        var readable = true; var removable = true
        val bin = CopiedTrash(File(tmp, "own"),
            take = { from, _, to -> if (!readable) error("unreadable"); FileWalk.copyFresh(File(far, from.substringAfter('|')), to, {}, { false }) },
            remove = { from -> if (!removable) error("not allowed"); FileWalk.deleteTree(File(far, from.substringAfter('|'))) },
            put = { copy, from, name -> File(far, from.substringAfter('|')).also { it.parentFile.mkdirs(); FileWalk.copyFresh(copy, it, {}, { false }); assertEquals(name, it.name) } })
        val key = "saf:w|Work/notes"
        readable = false; assertTrue(runCatching { bin.trash(key, "notes", true, "Work/notes") }.isFailure)
        assertTrue("a copy that failed costs nothing", File(far, "Work/notes/a.txt").exists()); assertTrue(bin.list().isEmpty())
        readable = true; removable = false; assertTrue(runCatching { bin.trash(key, "notes", true, "Work/notes") }.isFailure)
        assertTrue("what wouldn't go isn't listed as deleted", bin.list().isEmpty())
        removable = true; bin.trash(key, "notes", true, "Work/notes")
        assertFalse(File(far, "Work/notes").exists())
        val item = bin.list().single(); assertEquals(key, item.from); assertEquals("Work/notes", item.originalPath); assertTrue(item.isDir)
        File(far, "Work").deleteRecursively()
        bin.restore(item.id)
        assertEquals("kept", File(far, "Work/notes/a.txt").readText()); assertTrue(bin.list().isEmpty())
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

    // ── 2026-12-13: a move to another disk is a copy and then the original removed ──

    @Test fun aMoveBetweenDisksCarriesTheNamesAListingLeavesOut() {
        val a = File(tmp, "proj").apply { mkdirs() }
        File(a, "main.c").writeText("int"); File(a, ".git").mkdirs(); File(a, ".git/HEAD").writeText("ref: main")
        File(a, "notes.txt~").writeText("draft"); File(a, ".nomedia").writeText("")
        val b = File(tmp, "usb/proj").apply { parentFile.mkdirs() }
        FileWalk.moveByCopy(a, b)
        assertFalse(a.exists())
        assertEquals("ref: main", File(b, ".git/HEAD").readText())
        assertEquals("draft", File(b, "notes.txt~").readText())
        assertTrue(File(b, ".nomedia").exists())
        assertEquals(4 to 17L, FileWalk.count(listOf(b)))
    }

    @Test fun aMoveBetweenDisksNeverEmptiesWhatALinkPointsTo() {
        val kept = File(tmp, "Documents").apply { mkdirs() }; File(kept, "thesis.txt").writeText("years")
        val a = File(tmp, "work").apply { mkdirs() }; File(a, "x.txt").writeText("x")
        Files.createSymbolicLink(File(a, "docs").toPath(), kept.toPath())
        Files.createSymbolicLink(File(a, "up").toPath(), a.toPath()) // a link to the folder it is in: no end if followed
        val b = File(tmp, "usb2/work").apply { parentFile.mkdirs() }
        FileWalk.moveByCopy(a, b)
        assertFalse(a.exists())
        assertEquals("years", File(kept, "thesis.txt").readText())
        assertTrue(Files.isSymbolicLink(File(b, "docs").toPath()))
        assertEquals(kept.toPath(), Files.readSymbolicLink(File(b, "docs").toPath()))
    }

    @Test fun emptyingTheTrashNeverEmptiesWhatALinkPointsTo() {
        val kept = File(tmp, "Pictures").apply { mkdirs() }; File(kept, "a.jpg").writeText("picture")
        val root = File(tmp, "Trash"); File(root, "files/old").mkdirs(); File(root, "info").mkdirs()
        Files.createSymbolicLink(File(root, "files/old/pics").toPath(), kept.toPath())
        File(root, "info/old.trashinfo").writeText("[Trash Info]\nPath=${tmp.absolutePath}/old\nDeletionDate=2026-12-01T10:00:00\n")
        FreedesktopTrash(root).deleteForever("old")
        assertFalse(File(root, "files/old").exists())
        assertEquals("picture", File(kept, "a.jpg").readText())
        // the phone's own trash, the same
        val vol = File(tmp, "vol2").apply { mkdirs() }
        val d = File(vol, "d").apply { mkdirs() }; Files.createSymbolicLink(File(d, "pics").toPath(), kept.toPath())
        val bin = EufilesTrash(vol); val item = bin.trash(d); bin.deleteForever(item.id)
        assertEquals("picture", File(kept, "a.jpg").readText())
    }

    @Test fun twoOfOneNameDeletedInTheSameMomentAreBothInTheTrash() {
        val vol = File(tmp, "vol3").apply { mkdirs() }
        val one = File(vol, "a/photo.jpg").apply { parentFile.mkdirs(); writeText("first") }
        val two = File(vol, "b/photo.jpg").apply { parentFile.mkdirs(); writeText("second") }
        val bin = EufilesTrash(vol)
        val i1 = bin.trash(one, at = 1_000L); val i2 = bin.trash(two, at = 1_000L)
        assertEquals(2, bin.list().size)
        assertEquals("first", bin.restore(i1.id).readText()); assertEquals("second", bin.restore(i2.id).readText())
    }

    @Test fun aFolderThatCannotBeReadIsNotCopiedAsAnEmptyOne() {
        val a = File(tmp, "locked").apply { mkdirs() }; File(a, "in").mkdirs(); File(a, "in/secret.txt").writeText("s")
        File(a, "in").setReadable(false)
        try {
            if (File(a, "in").listFiles() != null) return // running as root: nothing is unreadable
            val failed = runCatching { FileWalk.moveByCopy(a, File(tmp, "locked-moved")) }.isFailure
            assertTrue(failed); assertTrue(a.exists()); assertFalse(File(tmp, "locked-moved").exists())
        } finally { File(a, "in").setReadable(true) }
    }
}
