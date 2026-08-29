package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * ONE FILE, CARRIED WITHOUT WALKING.
 *
 * eumeter's quick push writes a single journal file and names it. Listing
 * the whole record to find a file we were already told about is what made
 * "take a note, see it on the desktop" take minutes: the remote walk is one
 * sequential request PER FOLDER, and on a record with rooms that dominates
 * the run before any bytes move.
 */
class TargetedCarryTest {

    private lateinit var dir: File
    private lateinit var remote: CountingEndpoint

    /** Counts listings, so "did it walk?" is answerable. */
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
        override fun uploadUpdate(ref: String, bytes: ByteArray) =
            inner.uploadUpdate(ref, bytes)
        override fun createDir(parentRef: String, name: String) =
            inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    @org.junit.Before fun setUp() {
        dir = Files.createTempDirectory("targeted-carry").toFile()
        remote = CountingEndpoint()
    }

    @org.junit.After fun tearDown() { dir.deleteRecursively() }

    private fun write(rel: String, text: String) {
        val f = File(dir, rel)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    @Test
    fun `carries one file without listing the whole record`() {
        // A record with plenty of folders the carry must NOT walk.
        listOf(
            "quick-notes/a.md", "standing-notes/b.md", "audio/c.m4a",
            "exports/d.csv", "rooms/Gym/quick-notes/e.md",
            "rooms/Gym/sessions/f.csv", "rooms/Kitchen/quick-notes/g.md",
        ).forEach { write(it, "x") }
        write("journal/w1.jsonl", """{"kind":"eumeter-journal"}""")

        val state = mutableMapOf<String, FileState>()
        remote.lists = 0
        val r = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")!!

        assertEquals("the file is carried", 1, r.pushed)
        assertEquals("journal/w1.jsonl", r.pushedPaths.single())
        assertTrue(
            "must touch only the path's own folders, not the tree: ${remote.lists}",
            remote.lists <= 3,
        )
        assertEquals(
            """{"kind":"eumeter-journal"}""",
            String(remote.inner.files["journal/w1.jsonl"]!!),
        )
    }

    @Test
    fun `a second carry of unchanged content does nothing`() {
        write("journal/w1.jsonl", "a")
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")

        remote.lists = 0
        val again = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")!!
        assertTrue("nothing to send", again.skipped)
        assertEquals("and no network at all", 0, remote.lists)
    }

    @Test
    fun `an appended journal is carried again`() {
        write("journal/w1.jsonl", "a")
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")

        write("journal/w1.jsonl", "a\nb")
        val r = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")!!
        assertEquals(1, r.pushed)
        assertEquals("a\nb", String(remote.inner.files["journal/w1.jsonl"]!!))
    }

    @Test
    fun `it refuses when the remote also moved, leaving it to a full run`() {
        // A quick push must NEVER clobber a change it cannot reason about.
        write("journal/w1.jsonl", "a")
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")

        // Someone else wrote the remote copy.
        remote.inner.files["journal/w1.jsonl"] = "theirs".toByteArray()
        write("journal/w1.jsonl", "a\nmine")

        assertNull(
            "must decline, so the caller falls back to a proper run",
            MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl"),
        )
        assertEquals(
            "and must not have overwritten them",
            "theirs", String(remote.inner.files["journal/w1.jsonl"]!!),
        )
    }

    @Test
    fun `a missing local file declines rather than pretending`() {
        assertNull(
            MirrorSync(FileTree(dir), remote)
                .syncOnePath(mutableMapOf(), "journal/nope.jsonl"),
        )
    }

    @Test
    fun `the agreement it records is honoured by a later full walk`() {
        // The carry must leave state a full run recognises, or the next
        // walk sees an unknown file and treats it as first sight.
        write("journal/w1.jsonl", "a")
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/w1.jsonl")

        val full = MirrorSync(FileTree(dir), remote).sync(state)
        assertEquals("no conflict, no re-push", 0, full.conflicts + full.pushed)
    }
}
