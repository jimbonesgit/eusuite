package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE ORDINARY RUN CARRIES WHAT CHANGED HERE — and lists nothing else.
 *
 * eumeter's "I just wrote the record" poke used to end in a recursive walk
 * of every remote folder whenever the local fingerprint had moved, which
 * is always. On a record with an imported cabinet that meant minutes of
 * listing folders that had not changed since the import, after every
 * capture (Jim). pushLocalChanges must cost what changed: one local
 * listing, then a request or two per file that actually moved.
 */
class LocalChangesCarryTest {

    private lateinit var dir: File
    private lateinit var remote: CountingEndpoint

    private class CountingEndpoint : Endpoint {
        val inner = PersistedFastPathTest.MemEndpointForPersist()
        var lists = 0
        override val rootRef get() = inner.rootRef
        override fun list(dirRef: String): List<Endpoint.Entry> {
            lists++
            return inner.list(dirRef)
        }
        override fun download(ref: String) = inner.download(ref)
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) =
            inner.uploadNew(dirRef, name, bytes)
        override fun uploadUpdate(ref: String, bytes: ByteArray) = inner.uploadUpdate(ref, bytes)
        override fun createDir(parentRef: String, name: String) = inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    @org.junit.Before fun setUp() {
        dir = Files.createTempDirectory("local-changes").toFile()
        remote = CountingEndpoint()
    }

    @org.junit.After fun tearDown() { dir.deleteRecursively() }

    private fun write(rel: String, text: String) {
        val f = File(dir, rel)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    /** A record with a big cabinet, fully agreed by one walk. */
    private fun settledRecord(): MutableMap<String, FileState> {
        write("data.json", "{\"v\":1}")
        write("journal/w1.jsonl", "line1\n")
        for (drawer in 1..30) for (note in 1..5) {
            write("cabinets/box/drawer$drawer/note$note.md", "# note $drawer/$note")
        }
        write("cabinets/box/drawer1/photo.png", "png")
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).sync(state)
        return state
    }

    @Test
    fun `carries changed files without walking the cabinets`() {
        val state = settledRecord()
        // Something happened: eumeter rewrote the record and appended a line.
        Thread.sleep(5)
        write("data.json", "{\"v\":2}")
        write("journal/w1.jsonl", "line1\nline2\n")
        File(dir, "data.json").setLastModified(System.currentTimeMillis() + 2_000)
        File(dir, "journal/w1.jsonl").setLastModified(System.currentTimeMillis() + 2_000)

        remote.lists = 0
        val r = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!

        assertEquals(setOf("data.json", "journal/w1.jsonl"), r.pushedPaths.toSet())
        assertEquals("{\"v\":2}", String(remote.inner.files["data.json"]!!))
        assertEquals("line1\nline2\n", String(remote.inner.files["journal/w1.jsonl"]!!))
        assertTrue("touched only the root and journal/: ${remote.lists}", remote.lists <= 2)
        assertEquals(0, r.declined)
        // The agreement moved with the file, so the next pass opens nothing.
        val again = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!
        assertTrue(again.skipped)
        assertEquals(0, again.pushed)
    }

    @Test
    fun `a rendered cabinet note is never pushed, the walk's rule`() {
        val state = settledRecord()
        File(dir, "cabinets/box/drawer3/note2.md").writeText("# rewritten")
        File(dir, "cabinets/box/drawer3/note2.md").setLastModified(System.currentTimeMillis() + 2_000)
        val r = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!
        assertEquals(0, r.pushed)
        // The walk never published it either — a rendering is not a record.
        assertNull(remote.inner.files["cabinets/box/drawer3/note2.md"])
    }

    @Test
    fun `a file that moved on both sides is left for the walk, never clobbered`() {
        val state = settledRecord()
        remote.inner.files["data.json"] = "{\"v\":\"theirs\"}".toByteArray()
        write("data.json", "{\"v\":\"mine\"}")
        File(dir, "data.json").setLastModified(System.currentTimeMillis() + 2_000)
        val r = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!
        assertEquals(0, r.pushed)
        assertEquals(1, r.declined)
        assertEquals("{\"v\":\"theirs\"}", String(remote.inner.files["data.json"]!!))
    }

    @Test
    fun `a file with no recorded stat is read once and then settled`() {
        val state = settledRecord()
        // A blank stat, as a pull leaves behind: read, found unchanged,
        // stat filled in — never pushed, never read again.
        val k = state["cabinets/box/drawer1/photo.png"]!!
        state["cabinets/box/drawer1/photo.png"] = k.copy(localStat = "")
        val r = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!
        assertEquals(0, r.pushed)
        assertFalse(state["cabinets/box/drawer1/photo.png"]!!.localStat.isEmpty())
    }

    @Test
    fun `a new local file goes up, creating only its own folders`() {
        val state = settledRecord()
        write("quick-notes/new.md", "hello")
        remote.lists = 0
        val r = MirrorSync(FileTree(dir), remote).pushLocalChanges(state)!!
        assertEquals(listOf("quick-notes/new.md"), r.pushedPaths)
        assertEquals("hello", String(remote.inner.files["quick-notes/new.md"]!!))
        assertTrue("root + quick-notes only: ${remote.lists}", remote.lists <= 2)
    }
}
