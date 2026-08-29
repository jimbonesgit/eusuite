package com.eumeter.eusync.core

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * END TO END, the way the apps actually run it: state persisted to JSON and
 * reloaded between every run, two devices against one remote.
 */
class RoundTripTest {

    private lateinit var dirA: File
    private lateinit var dirB: File
    private lateinit var remote: PersistedFastPathTest.MemEndpointForPersist

    @Before fun setUp() {
        dirA = Files.createTempDirectory("rt-a").toFile()
        dirB = Files.createTempDirectory("rt-b").toFile()
        remote = PersistedFastPathTest.MemEndpointForPersist()
    }

    @After fun tearDown() { dirA.deleteRecursively(); dirB.deleteRecursively() }

    private fun roundTrip(state: Map<String, FileState>): MutableMap<String, FileState> {
        val o = JSONObject()
        state.forEach { (p, v) ->
            o.put(p, JSONObject().put("ref", v.ref).put("remoteSig", v.remoteSig)
                .put("localMd5", v.localMd5).put("localStat", v.localStat))
        }
        val back = JSONObject(o.toString())
        val out = mutableMapOf<String, FileState>()
        back.keys().forEach { k ->
            val e = back.optJSONObject(k) ?: return@forEach
            out[k] = FileState(e.optString("ref"), e.optString("remoteSig"),
                e.optString("localMd5"), e.optString("localStat"))
        }
        return out
    }

    /** Device A writes a journal line; device B must SEE it on its next
     *  run, and B's run after that must go quiet again. */
    @Test
    fun `a change on A reaches B and then settles`() {
        File(dirA, "data.json").writeText("record")
        File(dirA, "journal").mkdirs()
        File(dirA, "journal/a.jsonl").writeText("{\"n\":1}\n")

        // A settles.
        var sA = mutableMapOf<String, FileState>()
        var rA = MirrorSync(FileTree(dirA), remote).sync(sA)
        assertFalse(rA.skipped)
        var sigA = rA.signature
        sA = roundTrip(sA)

        // B joins and settles.
        var sB = mutableMapOf<String, FileState>()
        var rB = MirrorSync(FileTree(dirB), remote).sync(sB)
        assertFalse(rB.skipped)
        var sigB = rB.signature
        sB = roundTrip(sB)
        assertTrue("B got A's journal", File(dirB, "journal/a.jsonl").exists())

        // B is quiet: must skip.
        rB = MirrorSync(FileTree(dirB), remote).sync(sB, priorSignature = sigB)
        assertTrue("quiet B must skip", rB.skipped)
        sB = roundTrip(sB)

        // A appends. A pushes it.
        File(dirA, "journal/a.jsonl").writeText("{\"n\":1}\n{\"n\":2}\n")
        rA = MirrorSync(FileTree(dirA), remote).sync(sA, priorSignature = sigA)
        assertFalse("A must notice its own edit", rA.skipped)
        assertEquals(1, rA.pushed)
        sigA = rA.signature
        sA = roundTrip(sA)

        // *** THE CASE THAT WAS BROKEN *** B must see it.
        rB = MirrorSync(FileTree(dirB), remote).sync(sB, priorSignature = sigB)
        assertFalse("B must NOT skip — A's line is waiting", rB.skipped)
        assertEquals("B pulls A's journal", 1, rB.pulled)
        assertEquals("{\"n\":1}\n{\"n\":2}\n", File(dirB, "journal/a.jsonl").readText())
        sigB = rB.signature
        sB = roundTrip(sB)

        // And B settles again — the optimisation still pays off.
        rB = MirrorSync(FileTree(dirB), remote).sync(sB, priorSignature = sigB)
        assertTrue("B must go quiet after catching up", rB.skipped)

        // A too: A already has everything.
        rA = MirrorSync(FileTree(dirA), remote).sync(sA, priorSignature = sigA)
        assertTrue("A must go quiet", rA.skipped)
    }

    /** A change to a NON-journal file deep in the tree. The probe cannot
     *  see it — the daily backstop is what catches this, so the run
     *  legitimately skips. Documents the remaining bound. */
    @Test
    fun `a deep non-journal change is only caught by the backstop`() {
        File(dirA, "data.json").writeText("record")
        File(dirA, "rooms/kitchen").mkdirs()
        File(dirA, "rooms/kitchen/note.md").writeText("one")

        var sA = mutableMapOf<String, FileState>()
        val rA = MirrorSync(FileTree(dirA), remote).sync(sA)
        assertFalse(rA.skipped)
        val sigA = rA.signature
        sA = roundTrip(sA)

        // Someone else edits a room note directly on the remote.
        remote.files["rooms/kitchen/note.md"] = "two".toByteArray()

        val quiet = MirrorSync(FileTree(dirA), remote).sync(sA, priorSignature = sigA)
        // Honest about what the cheap probe can and cannot see.
        assertTrue("probe cannot see into rooms/ — backstop's job", quiet.skipped)

        // Withholding the signature (what the 24h backstop does) catches it.
        val thorough = MirrorSync(FileTree(dirA), remote).sync(sA, priorSignature = null)
        assertFalse(thorough.skipped)
        assertEquals(1, thorough.pulled)
        assertEquals("two", File(dirA, "rooms/kitchen/note.md").readText())
    }
}
