package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchivesTest {
    private val tmp: File = Files.createTempDirectory("eufiles-zip").toFile()

    @Test fun compressListAndExtractRoundTrip() {
        val src = File(tmp, "Trip").apply { mkdirs() }
        File(src, "a.txt").writeText("aaa"); File(src, "pics").mkdirs(); File(src, "pics/p.jpg").writeText("jpg"); File(src, ".DS_Store").writeText("x")
        val zip = File(tmp, "trip.zip")
        assertEquals(2, Archives.compress(listOf(src), zip))
        val entries = Archives.list(zip)
        assertTrue(entries.any { it.path == "Trip/pics/p.jpg" && !it.isDir })
        assertEquals(listOf("Trip"), Archives.children(entries, "").map { it.name })
        assertEquals(listOf("pics", "a.txt"), Archives.children(entries, "Trip").map { it.name })
        val out = Archives.extract(zip, tmp)
        assertEquals("trip", out.name)
        assertEquals("jpg", File(out, "Trip/pics/p.jpg").readText())
        // a second extraction never overwrites: a fresh folder
        assertEquals("trip (2)", Archives.extract(zip, tmp).name)
        // only part of it
        val part = Archives.extract(zip, File(tmp, "only").apply { mkdirs() }, only = setOf("Trip/pics"))
        assertTrue(File(part, "Trip/pics/p.jpg").exists()); assertFalse(File(part, "Trip/a.txt").exists())
    }

    @Test fun impliedFoldersAppearWhenTheArchiveOmitsThem() {
        val zip = File(tmp, "bare.zip")
        ZipOutputStream(zip.outputStream()).use { z -> z.putNextEntry(ZipEntry("x/y/z.txt")); z.write("z".toByteArray()); z.closeEntry() }
        val e = Archives.list(zip)
        assertTrue(e.any { it.path == "x" && it.isDir }); assertTrue(e.any { it.path == "x/y" && it.isDir })
    }

    @Test fun zipSlipIsStopped() {
        val zip = File(tmp, "evil.zip")
        ZipOutputStream(zip.outputStream()).use { z -> z.putNextEntry(ZipEntry("../../escaped.txt")); z.write("no".toByteArray()); z.closeEntry() }
        val dest = File(tmp, "dest").apply { mkdirs() }
        val msg = runCatching { Archives.extract(zip, dest) }.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("outside"))
        assertFalse(File(tmp, "escaped.txt").exists())
    }

    @Test fun duplicatesAreConfirmedByContent() {
        val s = InvSource("u", "U", "d", "D", "This device", false)
        val inv = Inventory(s, listOf(InvEntry("a.bin", false, 2000), InvEntry("b/a-copy.bin", false, 2000), InvEntry("c.bin", false, 2000),
            InvEntry("small1", false, 10), InvEntry("small2", false, 10)))
        val cands = Duplicates.candidates(listOf(inv))
        assertEquals(1, cands.size)                      // the 2000-byte trio; the tiny ones are below the floor
        val content = mapOf("a.bin" to "H1", "b/a-copy.bin" to "H1", "c.bin" to "H2")
        val groups = Duplicates.confirm(cands, { content[it.entry.path] })
        assertEquals(1, groups.size)
        assertEquals(setOf("a.bin", "b/a-copy.bin"), groups[0].places.map { it.entry.path }.toSet())
        assertEquals(2000L, groups[0].spare)
        assertEquals(Hashing.sha256("abc".byteInputStream()), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }
}

class TarTest {
    private val tmp: File = Files.createTempDirectory("eufiles-tar").toFile()

    /** Builds tar archives with the system's own tar, so the reader is checked against real output. */
    private fun sysTar(args: List<String>, dir: File): Boolean = runCatching {
        ProcessBuilder(listOf("tar") + args).directory(dir).redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)

    @Test fun readsAndExtractsRealTarAndTgz() {
        val src = File(tmp, "proj").apply { mkdirs() }
        File(src, "readme.md").writeText("hello")
        val deep = "d".repeat(60) + "/" + "e".repeat(60)      // > 100 chars: long-name handling
        File(src, deep).mkdirs(); File(src, "$deep/f.txt").writeText("deep")
        if (!sysTar(listOf("-cf", "p.tar", "proj"), tmp) || !sysTar(listOf("-czf", "p.tgz", "proj"), tmp)) return   // no tar here: nothing to check against
        for (name in listOf("p.tar", "p.tgz")) {
            val entries = Archives.list(File(tmp, name))
            assertTrue(name, entries.any { it.path == "proj/readme.md" && it.size == 5L })
            assertTrue(name, entries.any { it.path == "proj/$deep/f.txt" })
            val out = Archives.extract(File(tmp, name), File(tmp, "out-$name").apply { mkdirs() })
            assertEquals("hello", File(out, "proj/readme.md").readText())
            assertEquals("deep", File(out, "proj/$deep/f.txt").readText())
        }
        val part = Archives.extract(File(tmp, "p.tgz"), File(tmp, "part").apply { mkdirs() }, only = setOf("proj/readme.md"))
        assertTrue(File(part, "proj/readme.md").exists()); assertFalse(File(part, "proj/$deep/f.txt").exists())
    }

    /** A tap on an entry opens it: that one file comes out to a cache file, whole, the archive left as it was. */
    @Test fun oneEntryIsReadOutOfZipTarTgzAndGz() {
        val src = File(tmp, "box").apply { mkdirs() }
        File(src, "a.txt").writeText("first"); File(src, "sub").mkdirs(); File(src, "sub/b.txt").writeText("second one")
        val zip = File(tmp, "box.zip"); Archives.compress(listOf(src), zip)
        val names = mutableListOf("box.zip")
        if (sysTar(listOf("-cf", "box.tar", "box"), tmp) && sysTar(listOf("-czf", "box.tar.gz", "box"), tmp)) names += listOf("box.tar", "box.tar.gz")
        for (name in names) {
            val a = File(tmp, name); val before = a.length()
            val out = File(tmp, "opened-$name/b.txt")
            assertEquals(name, "second one", Archives.readEntry(a, "box/sub/b.txt", out, 1024).readText())
            assertEquals(name, "first", Archives.readEntry(a, "box/a.txt", out, 1024).readText())   // the last one is overwritten
            // past the limit: refused, and nothing half-written is left
            val msg = runCatching { Archives.readEntry(a, "box/sub/b.txt", out, 4) }.exceptionOrNull()?.message.orEmpty()
            assertTrue("$name: $msg", msg.contains("too large")); assertFalse(name, out.exists())
            // a folder, or a name that isn't there, is not a file to open
            assertTrue(name, runCatching { Archives.readEntry(a, "box/sub", out, 1024) }.isFailure)
            assertTrue(name, runCatching { Archives.readEntry(a, "box/nope.txt", out, 1024) }.isFailure)
            assertEquals(name, before, a.length())
        }
        val gz = File(tmp, "lone.txt.gz")
        java.util.zip.GZIPOutputStream(gz.outputStream()).use { it.write("gz!".toByteArray()) }
        val e = Archives.list(gz).single()
        assertEquals("gz!", Archives.readEntry(gz, e.path, File(tmp, "opened-gz/${e.name}"), 1024).readText())
    }

    @Test fun singleGzUnpacksBesideIt() {
        val gz = File(tmp, "notes.txt.gz")
        java.util.zip.GZIPOutputStream(gz.outputStream()).use { it.write("gz!".toByteArray()) }
        assertEquals(Archives.Kind.GZ, Archives.kindOf(gz.name))
        assertEquals(Archives.Kind.TGZ, Archives.kindOf("a.tar.gz"))
        val out = Archives.extract(gz, tmp)
        assertEquals("notes.txt", out.name); assertEquals("gz!", out.readText())
    }
}
