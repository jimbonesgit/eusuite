package com.eumeter.eufiles.desktop

import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The desktop's side of 2026-11-23's GNOME Files round: links, deleting for good, permissions, the same drive, reading text. */
class DesktopGnomeTest {
    private val tmp: File = Files.createTempDirectory("eufiles-gnome").toFile()
    private val lib = DesktopLibrary(CoroutineScope(Job().apply { cancel() }), DeskConfig(File(tmp, "cfg.properties")))

    @Test fun deletingForGoodNeverFollowsALink() {
        val kept = File(tmp, "kept").apply { mkdirs() }
        File(kept, "precious.txt").writeText("keep me")
        val doomed = File(tmp, "doomed").apply { mkdirs() }
        File(doomed, "a.txt").writeText("a")
        Files.createSymbolicLink(File(doomed, "to-kept").toPath(), kept.toPath())
        lib.deleteTree(doomed)
        assertFalse(doomed.exists())
        assertEquals("keep me", File(kept, "precious.txt").readText())
        // a link on its own goes, what it points to stays
        val link = File(tmp, "link")
        Files.createSymbolicLink(link.toPath(), kept.toPath())
        lib.deleteTree(link)
        assertFalse(Files.isSymbolicLink(link.toPath())); assertTrue(File(kept, "precious.txt").exists())
    }

    @Test fun aListingShowsWhereALinkPoints() = runBlocking {
        val dir = File(tmp, "d").apply { mkdirs() }
        File(dir, "real.txt").writeText("x")
        Files.createSymbolicLink(File(dir, "rel").toPath(), File("real.txt").toPath())
        val items = lib.list(Loc("fs", dir.absolutePath), showHidden = false).associateBy { it.name }
        assertEquals(File(dir, "real.txt").absolutePath, items["rel"]?.link)
        assertNull(items["real.txt"]?.link)
    }

    @Test fun permissionsReadAndTheBitsRoundTrip() {
        val f = File(tmp, "p.txt").apply { writeText("x") }
        Files.setPosixFilePermissions(f.toPath(), lib.permsOf(0b111_101_000))
        val p = lib.permissions(Item(Loc("fs", f.absolutePath), f.name, false))!!
        assertEquals("rwxr-x---", p.text)
        assertEquals(0b110_100_100, lib.modeOf(lib.permsOf(0b110_100_100)))
    }

    @Test fun oneFolderIsOnItsOwnDriveAndTextIsRead() = runBlocking {
        val a = Loc("fs", File(tmp, "a").apply { mkdirs() }.absolutePath)
        val b = Loc("fs", File(tmp, "b").apply { mkdirs() }.absolutePath)
        assertTrue(lib.sameDrive(a, b))
        val t = File(tmp, "t.txt").apply { writeText("hello there") }
        assertEquals("hello", lib.readText(Item(Loc("fs", t.absolutePath), t.name, false), 5))
    }
}
