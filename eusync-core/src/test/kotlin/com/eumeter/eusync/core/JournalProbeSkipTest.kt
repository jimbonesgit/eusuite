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
 * THE SKIP MUST SEE INTO journal/.
 *
 * The cheap check used to fingerprint the ROOT LISTING ONLY. Folders carry
 * no signature — WebDAV returns null for them, a Drive folder has no md5 —
 * so a note another device wrote to `journal/<writer>.jsonl` left the root
 * listing byte-for-byte identical and the run skipped, having looked at the
 * one place that could not tell it anything. Cross-device change lands in
 * journal/ essentially always, which is why it looked like sync was either
 * a full thorough walk or nothing at all.
 */
class JournalProbeSkipTest {

    private lateinit var localDir: File
    private lateinit var remote: PersistedFastPathTest.MemEndpointForPersist

    @Before fun setUp() {
        localDir = Files.createTempDirectory("journal-probe").toFile()
        remote = PersistedFastPathTest.MemEndpointForPersist()
    }

    @After fun tearDown() { localDir.deleteRecursively() }

    private fun settle(): Pair<MutableMap<String, FileState>, String?> {
        val state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(localDir), remote).sync(state)
        assertFalse("first run walks", first.skipped)
        return state to first.signature
    }

    /** A quiet record still takes the cheap path — the optimisation must
     *  actually pay off, not be disabled into permanent thoroughness. */
    @Test
    fun `an untouched record still skips`() {
        remote.files["data.json"] = "record".toByteArray()
        remote.files["journal/alice.jsonl"] = "{\"a\":1}\n".toByteArray()
        val (state, sig) = settle()

        val second = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = sig)
        assertTrue("nothing moved — the run must skip", second.skipped)
    }

    /** THE BUG: another device appends to its journal. The root listing is
     *  unchanged, so the old check skipped and the note never arrived. */
    @Test
    fun `another device's journal append is never skipped`() {
        remote.files["data.json"] = "record".toByteArray()
        remote.files["journal/alice.jsonl"] = "{\"a\":1}\n".toByteArray()
        val (state, sig) = settle()

        // Bob writes. Nothing at the TOP LEVEL moves — journal/ is a folder.
        remote.files["journal/bob.jsonl"] = "{\"b\":2}\n".toByteArray()

        val second = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = sig)
        assertFalse("a journal append must be seen, not skipped", second.skipped)
        assertEquals("bob's line must arrive", 1, second.pulled)
        assertTrue(File(localDir, "journal/bob.jsonl").exists())
    }

    /** The same blindness for an EDIT to a journal that already existed. */
    @Test
    fun `an edit to an existing journal is never skipped`() {
        remote.files["data.json"] = "record".toByteArray()
        remote.files["journal/alice.jsonl"] = "{\"a\":1}\n".toByteArray()
        val (state, sig) = settle()

        remote.files["journal/alice.jsonl"] = "{\"a\":1}\n{\"a\":2}\n".toByteArray()

        val second = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = sig)
        assertFalse("a journal edit must be seen", second.skipped)
        assertEquals(1, second.pulled)
    }
}
