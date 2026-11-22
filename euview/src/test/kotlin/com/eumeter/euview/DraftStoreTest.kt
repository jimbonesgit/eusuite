package com.eumeter.euview

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Drafts.kt: what was typed and not saved is parked whole, found again by its file, and gone once saved or discarded. */
class DraftStoreTest {
    private fun dir(): File = File.createTempFile("drafts", "").let { it.delete(); it.mkdirs(); it.deleteOnExit(); it }

    @Test fun parkedIsFoundAgainByTheSameFileAndKindOnly() {
        val s = DraftStore(dir())
        assertTrue(s.park("content://a/1", "text", "typed".toByteArray()))
        assertArrayEquals("typed".toByteArray(), s.load("content://a/1", "text"))
        assertNull(s.load("content://a/2", "text"))
        assertNull(s.load("content://a/1", "pdf"))
        // a newer draft replaces the older one
        s.park("content://a/1", "text", "typed more".toByteArray())
        assertEquals("typed more", String(s.load("content://a/1", "text")!!))
    }

    @Test fun clearedOnSaveOrDiscard() {
        val d = dir()
        val s = DraftStore(d)
        s.park("k", "text", "x".toByteArray())
        assertTrue(s.park("k", "text", null))
        assertNull(s.load("k", "text"))
        assertEquals(0, d.listFiles()!!.size)
        // clearing what was never parked is no error
        assertTrue(s.park("never", "pdf", null))
    }

    @Test fun survivesANewStoreOverTheSameFolder() {
        // the process ended and euview started again
        val d = dir()
        DraftStore(d).park("k", "text", "kept".toByteArray())
        assertEquals("kept", String(DraftStore(d).load("k", "text")!!))
    }

    @Test fun aWholeFileDraftIsOnlyOfferedOverTheFileItWasMadeFrom() {
        val s = DraftStore(dir())
        s.park("k", "pdf", byteArrayOf(1, 2, 3), stamp = 1000)
        assertArrayEquals(byteArrayOf(1, 2, 3), s.load("k", "pdf", stamp = 1000))
        // the file was replaced by another (a different size): the draft is taken away, not put over it
        assertNull(s.load("k", "pdf", stamp = 2000))
        assertNull(s.load("k", "pdf", stamp = 1000))
    }

    @Test fun namesNothingOfThePersonsInItsFolder() {
        val d = dir()
        DraftStore(d).park("content://docs/Secret plan.txt", "text", "x".toByteArray())
        val name = d.listFiles()!!.single().name
        assertFalse(name.contains("Secret"))
        assertTrue(name.endsWith(".text"))
    }

    @Test fun refusesWhatIsTooBigAndKeepsNothingHalfWritten() {
        val d = dir()
        val s = DraftStore(d)
        assertFalse(s.park("k", "pdf", ByteArray(DraftStore.MAX_BYTES + 1)))
        assertNull(s.load("k", "pdf"))
        File(d, "left.tmp").writeBytes(byteArrayOf(1))
        s.prune()
        assertEquals(0, d.listFiles()!!.size)
    }

    @Test fun pruneDropsTheOldAndTheOldestBeyondTheBudget() {
        val d = dir()
        var now = 1_000_000_000_000L
        val s = DraftStore(d) { now }
        s.park("old", "text", ByteArray(10)); s.park("mid", "text", ByteArray(10)); s.park("new", "text", ByteArray(10))
        val day = 24L * 3600 * 1000
        fun age(key: String, days: Long) = d.listFiles()!!.first { it.name.startsWith(DraftStore.hash(key)) }.setLastModified(now - days * day)
        age("old", 200); age("mid", 5); age("new", 1)
        s.prune()
        assertNull(s.load("old", "text"))
        assertEquals(10, s.load("mid", "text")!!.size)
        // room for one only: the newest stays
        s.prune(maxTotal = 20)
        assertNull(s.load("mid", "text"))
        assertEquals(10, s.load("new", "text")!!.size)
    }
}
