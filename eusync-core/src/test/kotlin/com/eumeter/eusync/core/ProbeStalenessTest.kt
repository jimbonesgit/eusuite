package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The probe lives in `state` under ROOT_SIG_KEY; a QUICK pass mutates the
 * same `state` without refreshing it. These pin down that the combination
 * can never authorise a skip over a change that is genuinely waiting.
 */
class ProbeStalenessTest {

    private lateinit var dir: File
    private lateinit var remote: PersistedFastPathTest.MemEndpointForPersist

    @Before fun setUp() {
        dir = Files.createTempDirectory("probe-stale").toFile()
        remote = PersistedFastPathTest.MemEndpointForPersist()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    /**
     * A quick pull brings a journal in. The FULL run afterwards still holds
     * the OLD probe, so it must not skip — the probe it recorded described
     * a remote from before the journal moved.
     */
    @Test
    fun `a full run after a quick pull does not skip over the change`() {
        File(dir, "data.json").writeText("record")
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("{\"n\":1}\n")

        val state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(dir), remote).sync(state)
        assertFalse(first.skipped)
        val sig = first.signature

        // Another device writes while we are quiet.
        remote.files["journal/other.jsonl"] = "{\"o\":1}\n".toByteArray()

        // A QUICK pull takes it — this is what the 15-minute pass does.
        val got = MirrorSync(FileTree(dir), remote).pullRecentChanges(state, "me")
        assertEquals("quick pull brings it in", 1, got!!.pulled)
        assertTrue(File(dir, "journal/other.jsonl").exists())

        // RoomSync nulls the local signature when a quick pass moved
        // something. The next full run therefore walks, and must settle
        // cleanly rather than conflicting with what the quick pass wrote.
        val full = MirrorSync(FileTree(dir), remote).sync(state, priorSignature = null)
        assertFalse(full.skipped)
        assertEquals("nothing to conflict — the quick pass already agreed", 0, full.conflicts)
        assertEquals(0, full.pulled)
        assertEquals(0, full.pushed)
    }

    /**
     * THE DANGEROUS ONE. A quick pull that changes NOTHING (same content,
     * new signature) leaves the local signature standing. If the stale
     * ROOT_SIG_KEY then matched, a real waiting change could be skipped.
     */
    @Test
    fun `a quiet quick pass never hides a later change`() {
        File(dir, "data.json").writeText("record")
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("{\"n\":1}\n")

        val state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(dir), remote).sync(state)
        assertFalse(first.skipped)
        val sig = first.signature

        // Quiet quick pass: nothing to bring.
        val got = MirrorSync(FileTree(dir), remote).pullRecentChanges(state, "me")
        assertEquals("nothing moved", 0, got!!.pulled)

        // Signature survives (RoomSync leaves it). Now another device writes.
        remote.files["journal/other.jsonl"] = "{\"o\":1}\n".toByteArray()

        val full = MirrorSync(FileTree(dir), remote).sync(state, priorSignature = sig)
        assertFalse("the waiting change MUST be seen", full.skipped)
        assertEquals(1, full.pulled)
        assertTrue(File(dir, "journal/other.jsonl").exists())
    }

    /**
     * A quick PUSH changes the remote. The probe recorded before it is now
     * stale in the other direction — it describes a remote without our
     * push. A later full run must not mistake that for someone else's
     * change and must settle without conflicting with our own upload.
     */
    @Test
    fun `a quick push settles cleanly on the next full run`() {
        File(dir, "data.json").writeText("record")
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("{\"n\":1}\n")

        val state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(dir), remote).sync(state)
        assertFalse(first.skipped)

        // We append and quick-push, exactly as QuickPushUseCase does.
        File(dir, "journal/me.jsonl").writeText("{\"n\":1}\n{\"n\":2}\n")
        val one = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/me.jsonl")
        assertEquals("our line goes up", 1, one!!.pushed)
        assertEquals("{\"n\":1}\n{\"n\":2}\n", String(remote.files["journal/me.jsonl"]!!))

        // RoomSync nulls the signature (moved), so the next full run walks.
        val full = MirrorSync(FileTree(dir), remote).sync(state, priorSignature = null)
        assertFalse(full.skipped)
        assertEquals("our own push must never become a conflict", 0, full.conflicts)
        assertEquals(0, full.pushed)
        assertEquals(0, full.pulled)
    }
}
