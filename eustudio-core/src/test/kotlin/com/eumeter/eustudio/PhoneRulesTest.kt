package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The rules the phone adds: the note grid under a finger, taps on the screen, the shelf of projects and a project as one file. */
class PhoneRulesTest {
    private val a = Note(0.0, 1.0, 60)
    private val b = Note(1.0, 0.25, 60)
    private val c = Note(2.0, 2.0, 62)

    @Test fun aFingerFindsANoteAndItsEnd() {
        val notes = listOf(a, b, c)
        assertEquals(RollTouch.Part.BODY, RollTouch.hit(notes, 0.2, 60, 0.1)!!.part)
        assertEquals(RollTouch.Part.END, RollTouch.hit(notes, 0.9, 60, 0.1)!!.part)
        assertEquals(c, RollTouch.hit(notes, 3.9, 62, 0.1)!!.note)
        assertNull(RollTouch.hit(notes, 0.5, 61, 0.1))
        assertNull(RollTouch.hit(notes, 1.6, 60, 0.1))
        // just past a short note still touches it (a fingertip of slop), and between two the nearer middle wins
        assertEquals(b, RollTouch.hit(notes, 1.3, 60, 0.1)!!.note)
        assertEquals(b, RollTouch.hit(notes, 1.02, 60, 0.1)!!.note)
        assertEquals(a, RollTouch.hit(notes, 0.95, 60, 0.1)!!.note)
        // a short note keeps a body: its end is never more than half of it
        assertEquals(RollTouch.Part.BODY, RollTouch.hit(notes, 1.05, 60, 0.5)!!.part)
    }

    @Test fun aTapOnAnEmptyPlaceAddsOneStep() {
        assertEquals(Note(1.25, 0.25, 64), RollTouch.added(1.37, 64, 0.25, 4.0))
        assertEquals(Note(3.5, 0.5, 64), RollTouch.added(3.6, 64, 0.5, 4.0))
        assertEquals(Note(3.0, 1.0, 64), RollTouch.added(3.9, 64, 1.0, 4.0))
        // the last step of a pattern that does not end on the grid is cut at its end
        assertEquals(Note(3.0, 0.5, 64), RollTouch.added(3.2, 64, 1.0, 3.5))
        assertNull(RollTouch.added(4.0, 64, 0.25, 4.0))
        assertNull(RollTouch.added(-0.1, 64, 0.25, 4.0))
        assertNull(RollTouch.added(1.0, 128, 0.25, 4.0))
    }

    @Test fun lengthsChangeOnTheGridAndStayInThePattern() {
        val r = RollTouch.resized(listOf(a, b, c), setOf(a, c), 0.6, 0.25, 4.0)
        assertEquals(listOf(1.5, 0.25, 2.0), r.notes.map { it.length })       // c already reaches the end
        assertEquals(setOf(a.copy(length = 1.5), c), r.chosen)
        val s = RollTouch.resized(listOf(a, b), setOf(a, b), -5.0, 0.25, 4.0)
        assertEquals(listOf(0.25, 0.25), s.notes.map { it.length })
        assertEquals(listOf(a, b), RollTouch.resized(listOf(a, b), emptySet(), 1.0, 0.25, 4.0).notes)
    }

    @Test fun zoomIsHeldBetweenItsEnds() {
        assertEquals(120f, RollTouch.zoom(60f, 2f, 12f, 240f))
        assertEquals(240f, RollTouch.zoom(200f, 2f, 12f, 240f))
        assertEquals(12f, RollTouch.zoom(20f, 0.1f, 12f, 240f))
    }

    @Test fun tapsOnTheScreenBecomeARhythmAtTheirOwnTempo() {
        // four taps half a second apart, begun whenever: 120 a minute, one on every beat
        val (h, tempo) = RollTouch.tapped(listOf(7.3, 7.8, 8.3, 8.8), 90.0, 0.25, 36, 4.0)!!
        assertEquals(120.0, tempo!!, 1.0)
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0), h.notes.map { it.start })
        assertTrue(h.notes.all { it.pitch == 36 })
        assertNull(RollTouch.tapped(listOf(1.0), 90.0, 0.25, 36, 4.0))
    }

    private fun shelf(): File = TestKit.tempDir()

    @Test fun theShelfListsProjectsNewestFirstByTheirOwnNames() {
        val home = shelf()
        val one = Library.folderFor(home, "First tune").also { ProjectFiles.write(it, Starter.project("First tune")) }
        File(one, ProjectFiles.PROJECT).setLastModified(1_000_000)
        File(one, ProjectFiles.INSTRUMENTS).listFiles()!!.forEach { it.setLastModified(1_000_000) }
        File(one, ProjectFiles.PATTERNS).listFiles()!!.forEach { it.setLastModified(1_000_000) }
        val two = Library.folderFor(home, "First tune").also { ProjectFiles.write(it, Starter.project("Second")) }
        File(home, "not-a-project").mkdirs()
        assertEquals("first-tune", one.name)
        assertEquals("first-tune-2", two.name)
        assertEquals(listOf("Second", "First tune"), Library.list(home).map { it.name })
    }

    @Test fun aProjectLeavesAsOneFileAndComesBackTheSame() {
        val home = shelf()
        val dir = Library.folderFor(home, "Tune").also { ProjectFiles.write(it, Starter.project("Tune")); ProjectFiles.layFormatDoc(it) }
        File(dir, ProjectFiles.SAMPLES).mkdirs()
        Wav.write(File(dir, "samples/take-1.wav"), FloatArray(4410) { Math.sin(it / 10.0).toFloat() }, 1, 44100)
        File(dir, "notes-to-self.txt").writeText("not part of the project")
        val bytes = ByteArrayOutputStream().also { Library.zip(dir, it) }.toByteArray()
        val other = shelf()
        val back = Library.unzip(ByteArrayInputStream(bytes), other, "brought-in")
        assertEquals("tune", back.name)
        assertEquals(ProjectFiles.read(dir).project, ProjectFiles.read(back).project)
        assertTrue(File(back, "samples/take-1.wav").isFile)
        assertFalse(File(back, "notes-to-self.txt").exists())
        // again beside itself: a second folder, the first untouched
        assertEquals("tune-2", Library.unzip(ByteArrayInputStream(bytes), other, "brought-in").name)
        assertEquals(2, Library.list(other).size)
        assertTrue(other.listFiles()!!.none { it.name.startsWith(".") })
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> for ((n, t) in entries) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    @Test fun aZipHeldAtItsTopOrThatReachesOutsideIsHandled() {
        val home = shelf()
        val src = shelf().also { ProjectFiles.write(it, Starter.project("Flat")) }
        val entries = Library.files(src).map { (rel, f) -> rel to f.readText() }.toTypedArray()
        val outside = File(home.parentFile, "escaped-${System.nanoTime()}.json")
        val back = Library.unzip(ByteArrayInputStream(zipOf(*entries, "../${outside.name}" to "{}", "/abs.json" to "{}", "instruments/../../x.json" to "{}", "extra.exe" to "x")), home, "brought-in")
        assertEquals("flat", back.name)
        assertNotNull(ProjectFiles.read(back).project)
        assertFalse(outside.exists())
        assertFalse(File(back, "extra.exe").exists())
        assertTrue(Library.safe("tune/patterns/a.json"))
        assertFalse(Library.safe("tune/../a.json"))
        assertFalse(Library.safe("/a.json"))
        assertFalse(Library.safe("c:/a.json"))
        assertFalse(Library.safe(".hidden/a.json"))
    }

    @Test fun aZipWithNoProjectIsSaidAndLeavesNothing() {
        val home = shelf()
        val e = runCatching { Library.unzip(ByteArrayInputStream(zipOf("readme.txt" to "hello")), home, "x") }.exceptionOrNull()
        assertTrue(e is IOException && e.message!!.contains("not an eustudio project"))
        assertEquals(0, home.listFiles()!!.size)
        val broken = runCatching { Library.unzip(ByteArrayInputStream(zipOf("p/project.json" to "{ not json")), home, "x") }.exceptionOrNull()
        assertTrue(broken is IOException)
        assertEquals(0, home.listFiles()!!.size)
    }
}
