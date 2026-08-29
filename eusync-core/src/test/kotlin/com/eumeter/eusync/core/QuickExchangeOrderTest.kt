package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * PUSH AND PULL MUST NOT DISRUPT EACH OTHER.
 *
 * A quick exchange sends our own journal and receives everyone else's.
 * Those are DISJOINT files by construction — a journal is written by
 * exactly one device — so neither order can lose data. These tests pin
 * that, because the safety of running the exchange often depends on it.
 */
class QuickExchangeOrderTest {

    private lateinit var dir: File
    private lateinit var remote: PersistedFastPathTest.MemEndpointForPersist

    @org.junit.Before fun setUp() {
        dir = Files.createTempDirectory("quick-order").toFile()
        remote = PersistedFastPathTest.MemEndpointForPersist()
        File(dir, "journal").mkdirs()
    }
    @org.junit.After fun tearDown() { dir.deleteRecursively() }

    @Test
    fun `pushing ours and pulling theirs both land, in either order`() {
        File(dir, "journal/me.jsonl").writeText("my line")
        remote.files["journal/them.jsonl"] = "their line".toByteArray()

        val state = mutableMapOf<String, FileState>()
        val m = MirrorSync(FileTree(dir), remote)

        // Push then pull — the order the exchange actually uses.
        m.syncOnePath(state, "journal/me.jsonl")
        m.pullRecentChanges(state, "me")

        assertEquals("ours went up", "my line", String(remote.files["journal/me.jsonl"]!!))
        assertEquals(
            "theirs came down", "their line",
            File(dir, "journal/them.jsonl").readText(),
        )
    }

    @Test
    fun `pulling first changes nothing about the push`() {
        File(dir, "journal/me.jsonl").writeText("my line")
        remote.files["journal/them.jsonl"] = "their line".toByteArray()

        val state = mutableMapOf<String, FileState>()
        val m = MirrorSync(FileTree(dir), remote)

        m.pullRecentChanges(state, "me")
        m.syncOnePath(state, "journal/me.jsonl")

        assertEquals("my line", String(remote.files["journal/me.jsonl"]!!))
        assertEquals("their line", File(dir, "journal/them.jsonl").readText())
    }

    @Test
    fun `a pull never touches our own journal even when the remote has an older copy`() {
        // The disruption that WOULD matter: our own work being overwritten
        // by a stale server copy of it.
        File(dir, "journal/me.jsonl").writeText("my newer work")
        remote.files["journal/me.jsonl"] = "stale".toByteArray()

        MirrorSync(FileTree(dir), remote).pullRecentChanges(mutableMapOf(), "me")
        assertEquals("my newer work", File(dir, "journal/me.jsonl").readText())
    }

    @Test
    fun `an exchange leaves nothing for a full pass to redo`() {
        // If the quick path left the record in a state the thorough pass
        // disagreed with, every full run would churn — the opposite of the
        // point.
        File(dir, "journal/me.jsonl").writeText("mine")
        remote.files["journal/them.jsonl"] = "theirs".toByteArray()
        remote.files["data.json"] = "{}".toByteArray()
        File(dir, "data.json").writeText("{}")

        val state = mutableMapOf<String, FileState>()
        val m = MirrorSync(FileTree(dir), remote)
        m.syncOnePath(state, "journal/me.jsonl")
        m.pullRecentChanges(state, "me")

        val full = MirrorSync(FileTree(dir), remote).sync(state)
        assertEquals("nothing re-transferred", 0, full.pulled + full.pushed)
        assertEquals("and no conflicts invented", 0, full.conflicts)
    }

    @Test
    fun `repeated exchanges are quiet once in step`() {
        File(dir, "journal/me.jsonl").writeText("mine")
        remote.files["journal/them.jsonl"] = "theirs".toByteArray()
        val state = mutableMapOf<String, FileState>()
        val m = MirrorSync(FileTree(dir), remote)
        m.syncOnePath(state, "journal/me.jsonl")
        m.pullRecentChanges(state, "me")

        val again = MirrorSync(FileTree(dir), remote)
        assertTrue(again.syncOnePath(state, "journal/me.jsonl")!!.skipped)
        assertTrue(again.pullRecentChanges(state, "me")!!.skipped)
    }
}
