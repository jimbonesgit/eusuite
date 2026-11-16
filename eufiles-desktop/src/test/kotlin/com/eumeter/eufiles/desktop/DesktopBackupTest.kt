package com.eumeter.eufiles.desktop

import com.eumeter.ui.files.core.InvSource
import com.eumeter.ui.files.core.Inventory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopBackupTest {
    private val tmp: File = Files.createTempDirectory("eufiles-test").toFile()
    private val cfg = DeskConfig(File(tmp, "cfg.properties"))
    // a scope that never runs anything: the test drives backup() directly
    private val lib = DesktopLibrary(CoroutineScope(Job().apply { cancel() }), cfg)

    @Test fun backupCopiesKeepsVersionsAndNeverDeletes() {
        val src = File(tmp, "Docs").apply { mkdirs() }
        File(src, "a.txt").writeText("one")
        File(src, "sub").mkdirs(); File(src, "sub/b.txt").writeText("bee")
        File(src, ".hidden").writeText("x")
        val rec = File(tmp, "eumeter").apply { mkdirs() }
        val folder = DeskFolder("f1", "Docs", src.absolutePath, "This device", false, backup = true)
        cfg.folders = listOf(folder)

        val entries = lib.walk(src, showHidden = false)
        assertEquals(setOf("a.txt", "sub", "sub/b.txt"), entries.map { it.path }.toSet())   // hidden skipped

        fun inv() = Inventory(InvSource("f1", "Docs", cfg.deviceId, "pc", "This device", false, backup = true), lib.walk(src, false))
        lib.backup(rec, cfg.folders[0], inv())
        val bdir = File(rec, "eufiles/backup/${cfg.deviceId}/f1")
        assertEquals("one", File(bdir, "a.txt").readText())
        assertEquals("bee", File(bdir, "sub/b.txt").readText())
        assertTrue(cfg.folders[0].backedUpAt > 0)
        // the copy was read once through a digest: the manifest carries each file's SHA-256
        val oneHash = com.eumeter.ui.files.core.Hashing.sha256("one".byteInputStream())
        assertTrue(File(rec, "eufiles/backup/${cfg.deviceId}/f1/.eufiles-backup.jsonl").readText().contains(oneHash))

        // change a file (new mtime), delete another
        Thread.sleep(1100)
        File(src, "a.txt").writeText("two!")
        File(src, "sub/b.txt").delete()
        lib.backup(rec, cfg.folders[0], inv())
        assertEquals("two!", File(bdir, "a.txt").readText())
        val versions = bdir.listFiles()!!.filter { it.name.startsWith(".v") && it.name.endsWith("-a.txt") }
        assertEquals(1, versions.size); assertEquals("one", versions[0].readText())
        assertTrue("a deleted file's copy stays", File(bdir, "sub/b.txt").exists())
        val manifest = File(bdir, ".eufiles-backup.jsonl").readText()
        assertTrue(manifest.contains("\"p\":\"sub/b.txt\"") && manifest.contains("\"r\":"))
    }

    @Test fun freeNameNeverOverwrites() {
        val d = File(tmp, "d").apply { mkdirs() }
        File(d, "x.txt").writeText("1")
        assertEquals("x (2).txt", lib.freeName(d, "x.txt"))
        assertEquals("y.txt", lib.freeName(d, "y.txt"))
        assertFalse(File(d, "x (2).txt").exists())
    }
}
