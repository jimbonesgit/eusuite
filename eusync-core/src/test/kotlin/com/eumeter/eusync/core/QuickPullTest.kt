package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * PULLING OTHER DEVICES' CHANGES MUST BE CHEAP.
 *
 * Every device appends to `journal/<writerId>.jsonl`, and all of them live
 * in ONE flat folder — so a single listing shows what everyone has done.
 * That is what makes it safe to run often, which is what makes a note taken
 * on the phone appear here without waiting for a full pass.
 */
class QuickPullTest {

    private lateinit var dir: File
    private lateinit var remote: CountingEndpoint

    private class CountingEndpoint : Endpoint {
        val inner = PersistedFastPathTest.MemEndpointForPersist()
        var lists = 0
        var downloads = 0
        override val rootRef get() = inner.rootRef
        override fun list(dirRef: String): List<Endpoint.Entry> {
            lists++; return inner.list(dirRef)
        }
        override fun download(ref: String): ByteArray { downloads++; return inner.download(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) =
            inner.uploadNew(dirRef, name, bytes)
        override fun uploadUpdate(ref: String, bytes: ByteArray) = inner.uploadUpdate(ref, bytes)
        override fun createDir(parentRef: String, name: String) = inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    @org.junit.Before fun setUp() {
        dir = Files.createTempDirectory("quick-pull").toFile()
        remote = CountingEndpoint()
    }
    @org.junit.After fun tearDown() { dir.deleteRecursively() }

    private fun tree() = FileTree(dir)

    @Test
    fun `another device's journal arrives`() {
        remote.inner.files["journal/other.jsonl"] = "their changes".toByteArray()
        val state = mutableMapOf<String, FileState>()

        val r = tree().let { MirrorSync(it, remote).pullRecentChanges(state, "me") }!!
        assertEquals(1, r.pulled)
        assertEquals("their changes", File(dir, "journal/other.jsonl").readText())
    }

    @Test
    fun `it costs one folder listing, not a walk`() {
        // Plenty of other folders that must NOT be listed.
        listOf("quick-notes/a.md", "rooms/Gym/sessions/s.csv", "audio/x.m4a")
            .forEach { remote.inner.files[it] = "x".toByteArray() }
        remote.inner.files["journal/other.jsonl"] = "j".toByteArray()

        remote.lists = 0
        MirrorSync(tree(), remote).pullRecentChanges(mutableMapOf(), "me")
        // Root, journal/, rooms/ and each room's top level — every room
        // folder is a sync surface, so its journal must be looked for —
        // but never quick-notes/, audio/ or a room's sessions/: bounded
        // listings, not a walk.
        assertTrue("root + journal + rooms + room only, got ${remote.lists}", remote.lists <= 4)
    }

    @Test
    fun `a place's background picture rides along, main and room`() {
        // The write-once picture beside data.json (BackgroundFormat): a
        // listing the quick pull already holds, so it arrives in the same
        // pass as the journals — not on the nightly walk.
        remote.inner.files["background-1700000000000-aaaa.jpg"] = "main picture".toByteArray()
        remote.inner.files["rooms/Gym/background-1700000000001-bbbb.png"] = "room picture".toByteArray()
        remote.inner.files["rooms/Gym/journal/other.jsonl"] = "j".toByteArray()
        val state = mutableMapOf<String, FileState>()

        val r = MirrorSync(tree(), remote).pullRecentChanges(state, "me")!!
        assertEquals(3, r.pulled)
        assertEquals("main picture", File(dir, "background-1700000000000-aaaa.jpg").readText())
        assertEquals("room picture", File(dir, "rooms/Gym/background-1700000000001-bbbb.png").readText())
        // Settled: the next pass downloads nothing for them.
        remote.downloads = 0
        val again = MirrorSync(tree(), remote).pullRecentChanges(state, "me")!!
        assertEquals(0, again.pulled)
        assertEquals(0, remote.downloads)
    }

    @Test
    fun `a room's journal arrives on the quick pull`() {
        remote.inner.files["rooms/Gym/journal/other.jsonl"] = "in-room changes".toByteArray()
        val state = mutableMapOf<String, FileState>()

        val r = MirrorSync(tree(), remote).pullRecentChanges(state, "me")!!
        assertEquals(1, r.pulled)
        assertEquals("in-room changes", File(dir, "rooms/Gym/journal/other.jsonl").readText())
    }

    @Test
    fun `a moved local journal is never overwritten by the pull`() {
        File(dir, "journal").mkdirs()
        File(dir, "journal/other.jsonl").writeText("agreed\nmy local append\n")
        remote.inner.files["journal/other.jsonl"] = "agreed\ntheir append\n".toByteArray()
        val state = mutableMapOf(
            "journal/other.jsonl" to FileState("journal/other.jsonl", "old-sig", Digest.md5("agreed\n".toByteArray()), ""),
        )

        val r = MirrorSync(tree(), remote).pullRecentChanges(state, "me")!!
        assertEquals(0, r.pulled)
        assertEquals("agreed\nmy local append\n", File(dir, "journal/other.jsonl").readText())
    }

    @Test
    fun `an unchanged journal is not downloaded again`() {
        remote.inner.files["journal/other.jsonl"] = "j".toByteArray()
        val state = mutableMapOf<String, FileState>()
        MirrorSync(tree(), remote).pullRecentChanges(state, "me")

        remote.downloads = 0
        val again = MirrorSync(tree(), remote).pullRecentChanges(state, "me")!!
        assertEquals("no transfer at all", 0, remote.downloads)
        assertTrue(again.skipped)
    }

    @Test
    fun `our own journal is never pulled over the top of itself`() {
        remote.inner.files["journal/me.jsonl"] = "stale remote copy".toByteArray()
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("my newer local work")

        MirrorSync(tree(), remote).pullRecentChanges(mutableMapOf(), "me")
        assertEquals(
            "our own work must not be overwritten",
            "my newer local work", File(dir, "journal/me.jsonl").readText(),
        )
    }

    @Test
    fun `it never pushes and never deletes`() {
        // A local-only journal must be left completely alone: absence on
        // the server proves nothing, and this path does not reconcile.
        File(dir, "journal").mkdirs()
        File(dir, "journal/local-only.jsonl").writeText("mine")
        remote.inner.files["journal/other.jsonl"] = "theirs".toByteArray()

        val r = MirrorSync(tree(), remote).pullRecentChanges(mutableMapOf(), "me")!!
        assertEquals("never pushes", 0, r.pushed)
        assertEquals("never deletes", 0, r.deleted)
        assertTrue(File(dir, "journal/local-only.jsonl").exists())
        assertTrue("local-only" !in remote.inner.files.keys.joinToString())
    }

    @Test
    fun `a record with no journal folder yet is quiet, not an error`() {
        remote.inner.files["data.json"] = "{}".toByteArray()
        val r = MirrorSync(tree(), remote).pullRecentChanges(mutableMapOf(), "me")!!
        assertTrue(r.skipped)
        assertEquals(0, r.pulled)
    }

    @Test
    fun `what it pulls is recognised by a later full walk`() {
        remote.inner.files["journal/other.jsonl"] = "theirs".toByteArray()
        val state = mutableMapOf<String, FileState>()
        MirrorSync(tree(), remote).pullRecentChanges(state, "me")

        val full = MirrorSync(tree(), remote).sync(state)
        assertEquals("no conflict, no re-transfer", 0, full.conflicts + full.pulled + full.pushed)
    }
}
