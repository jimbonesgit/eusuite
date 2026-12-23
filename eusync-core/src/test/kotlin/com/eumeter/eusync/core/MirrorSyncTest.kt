package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The mirror algorithm (docs/EUSYNC_SPEC.md §3) against a fake in-memory
 * endpoint and a real [FileTree]: pull, push, no-op, both-sides conflict
 * (remote preserved under the merge engine's conflict name, local pushed),
 * and deletion propagation ONLY against an unchanged other side.
 */
class MirrorSyncTest {

    /** In-memory endpoint: path → bytes; refs are "mem:<path>". */
    private class MemEndpoint : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"

        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')

        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seenDirs = mutableSetOf<String>()
            for (path in files.keys) {
                if (dir.isNotEmpty() && !path.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) path else path.removePrefix("$dir/")
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seenDirs.add(name)) {
                        out += Endpoint.Entry(
                            "mem:" + (if (dir.isEmpty()) name else "$dir/$name"),
                            name, true, null,
                        )
                    }
                } else {
                    out += Endpoint.Entry(
                        "mem:$path", name, false, Digest.md5(files.getValue(path)),
                    )
                }
            }
            return out
        }

        override fun download(ref: String): ByteArray = files.getValue(pathOf(ref))

        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            val dir = pathOf(dirRef)
            val path = if (dir.isEmpty()) name else "$dir/$name"
            files[path] = bytes
            return "mem:$path" to Digest.md5(bytes)
        }

        override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
            files[pathOf(ref)] = bytes
            return Digest.md5(bytes)
        }

        override fun createDir(parentRef: String, name: String): String {
            val dir = pathOf(parentRef)
            return "mem:" + (if (dir.isEmpty()) name else "$dir/$name")
        }

        override fun delete(ref: String) {
            files.remove(pathOf(ref))
        }
    }

    private lateinit var localDir: File
    private lateinit var remote: MemEndpoint
    private lateinit var state: MutableMap<String, FileState>

    @Before
    fun setUp() {
        localDir = Files.createTempDirectory("eusync-mirror-test").toFile()
        remote = MemEndpoint()
        state = mutableMapOf()
    }

    @After
    fun tearDown() {
        localDir.deleteRecursively()
    }

    private fun sync() = MirrorSync(FileTree(localDir), remote).sync(state)

    private fun sync(prior: String?) =
        MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = prior)

    /**
     * A sync must record WHICH files moved, not just how many. "2 pushed"
     * with no way to learn what those two were is the same information
     * twice over.
     */
    @Test
    fun `the result names the files it moved`() {
        remote.files["theirs.md"] = "from them".toByteArray()
        File(localDir, "mine.md").writeText("from me")
        val r = sync()
        assertEquals(listOf("theirs.md"), r.pulledPaths)
        assertEquals(listOf("mine.md"), r.pushedPaths)
        assertEquals(r.pulled, r.pulledPaths.size)
        assertEquals(r.pushed, r.pushedPaths.size)
    }

    // ── One device must never conflict with itself ───────────────────────

    /**
     * THE REAL BUG. A run that dies partway through used to discard every
     * agreement it had already made — including for files that transferred
     * perfectly. The next run then had no record for them, so they were
     * "first sight": both sides read as changed, and the mirror wrote
     * conflict copies. One device, no second writer, conflicting with
     * itself.
     *
     * State is now persisted as each transfer completes, so a failed run
     * costs only the transfer that failed.
     */
    @Test
    fun `state survives a run that fails partway`() {
        remote.files["a.md"] = "one".toByteArray()
        remote.files["b.md"] = "two".toByteArray()
        val checkpointed = mutableMapOf<String, FileState>()
        val failing = object : Endpoint by remote {
            var downloads = 0
            override fun download(ref: String): ByteArray {
                if (++downloads > 1) throw java.io.IOException("connection dropped")
                return remote.download(ref)
            }
        }
        runCatching {
            MirrorSync(
                FileTree(localDir), failing,
                onCheckpoint = { checkpointed.clear(); checkpointed.putAll(it) },
            ).sync(state)
        }
        // The first file DID transfer — its agreement must be on record.
        assertTrue(
            "a completed transfer must be remembered even though the run died",
            checkpointed.keys.any { it == "a.md" || it == "b.md" },
        )
    }

    /**
     * And the consequence: with that state kept, the next run treats the
     * already-synced file as known and does NOT invent a conflict.
     */
    @Test
    fun `a remembered file is not first sight on the next run`() {
        remote.files["data.json"] = "shared".toByteArray()
        sync()
        assertTrue(state.containsKey("data.json"))
        // Same content on both sides, state intact: nothing to do, no conflict.
        val again = sync()
        assertEquals(0, again.conflicts)
    }

    /**
     * GENUINE first sight — no state, and the two sides really differ —
     * still keeps BOTH. This is a real second device's edit, and dropping
     * either version would be data loss. It is the one case where conflict
     * copies are correct.
     */
    @Test
    fun `genuine first sight with different content keeps both`() {
        File(localDir, "data.json").writeText("this device")
        remote.files["data.json"] = "another device".toByteArray()
        val r = MirrorSync(FileTree(localDir), remote).sync(state)
        assertEquals(1, r.conflicts)
        assertEquals(1, r.conflictPaths.size)
        // Neither version is lost.
        assertEquals("this device", String(remote.files["data.json"]!!))
        assertTrue(localDir.listFiles()!!.any { it.readText() == "another device" })
    }

    @Test
    fun `identical content on first sight is not a conflict`() {
        File(localDir, "data.json").writeText("same")
        remote.files["data.json"] = "same".toByteArray()
        val r = MirrorSync(FileTree(localDir), remote).sync(state)
        assertEquals(0, r.conflicts)
    }

    // ── The unchanged fast path ──────────────────────────────────────────
    // Skipping a run is only ever safe when NOTHING observable moved. These
    // pin that: a genuinely idle mirror skips, and every kind of real change
    // still runs.

    /**
     * THE POINT OF THE FAST PATH. An idle check must cost METADATA, not a
     * read of every file. Hashing the whole mirror to decide whether to
     * skip work costs more than the work — and over SAF, where each read is
     * an IPC round trip, it is what made every launch feel heavy.
     */
    @Test
    fun `an unchanged check reads no file contents`() {
        remote.files["a.md"] = "one".toByteArray()
        remote.files["b.md"] = "two".toByteArray()
        val sig = sync().signature
        var reads = 0
        val counting = object : LocalTree {
            private val inner = FileTree(localDir)
            override fun files() = inner.files()
            override fun read(relpath: String): ByteArray? {
                reads++
                return inner.read(relpath)
            }
            override fun write(relpath: String, bytes: ByteArray) = inner.write(relpath, bytes)
            override fun delete(relpath: String) = inner.delete(relpath)
            override fun siblingNames(relpath: String) = inner.siblingNames(relpath)
            override fun stat(relpath: String) = inner.stat(relpath)
        }
        // What the first run brought is read once more by the first check after it (StatTrust: what eusync wrote
        // itself is not believed by size and time until it has been looked at again, its tick having passed)...
        val later = { System.currentTimeMillis() + 10_000 }
        val first = MirrorSync(counting, remote, now = later).sync(state, priorSignature = sig)
        assertTrue("nothing changed, so it should skip", first.skipped)
        assertEquals("each file brought is read once", 2, reads)
        // ...and never after.
        reads = 0
        val r = MirrorSync(counting, remote, now = later).sync(state, priorSignature = sig)
        assertTrue("nothing changed, so it should skip", r.skipped)
        assertEquals("an idle check must not read file contents", 0, reads)
    }

    @Test
    fun `an unchanged mirror skips the whole walk`() {
        remote.files["data.json"] = "x".toByteArray()
        val first = sync()
        assertFalse(first.skipped)
        val sig = first.signature
        assertNotNull(sig)
        val second = sync(sig)
        assertTrue("nothing moved, so nothing should be walked", second.skipped)
    }

    @Test
    fun `a local edit still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        File(localDir, "data.json").writeText("changed locally")
        val r = sync(sig)
        assertFalse("a local change must never be skipped", r.skipped)
        assertEquals(1, r.pushed)
    }

    @Test
    fun `a new local file still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        File(localDir, "new.md").writeText("brand new")
        val r = sync(sig)
        assertFalse(r.skipped)
        assertEquals(1, r.pushed)
    }

    @Test
    fun `a remote change from another device still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        // Another participant writes: the root listing's signature moves.
        remote.files["data.json"] = "written elsewhere".toByteArray()
        val r = sync(sig)
        assertFalse("another device's write must never be skipped", r.skipped)
        assertEquals(1, r.pulled)
    }

    @Test
    fun `a new remote file still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        remote.files["theirs.md"] = "new from them".toByteArray()
        val r = sync(sig)
        assertFalse(r.skipped)
        assertEquals(1, r.pulled)
    }

    /**
     * THE BACKSTOP. Callers withhold the signature when a full walk is due,
     * which must force a real walk even though nothing looks changed —
     * catching anything the metadata check could have missed (a rewrite
     * with identical size and mtime).
     */
    @Test
    fun `withholding the signature forces a full walk`() {
        remote.files["data.json"] = "x".toByteArray()
        sync()
        // Same state, but the caller decided a thorough pass is due.
        val r = sync(null)
        assertFalse("a due full walk must not be skipped", r.skipped)
    }

    /** No prior signature — a first run, or an upgrade — always walks. */
    @Test
    fun `no prior signature always runs`() {
        remote.files["data.json"] = "x".toByteArray()
        sync()
        val r = sync(null)
        assertFalse(r.skipped)
    }

    /** The reserved bookkeeping key must never be mistaken for a file. */
    @Test
    fun `the root signature key is not treated as a file`() {
        remote.files["data.json"] = "x".toByteArray()
        sync()
        assertTrue(state.containsKey(MirrorSync.ROOT_SIG_KEY))
        // It must not appear locally, nor be pushed to the remote.
        assertFalse(File(localDir, MirrorSync.ROOT_SIG_KEY).exists())
        assertFalse(remote.files.keys.any { it.contains("root-sig") })
    }

    @Test
    fun `pull, push, then steady state`() {
        remote.files["data.json"] = "remote record".toByteArray()
        remote.files["journal/w1.jsonl"] = "line".toByteArray()
        File(localDir, "local.md").writeText("local note")

        val first = sync()
        assertEquals(2, first.pulled)
        assertEquals(1, first.pushed)
        assertEquals("remote record", File(localDir, "data.json").readText())
        assertEquals("local note", String(remote.files.getValue("local.md")))

        val second = sync()
        // The WORDING is SyncNote's business (and now distinguishes a fast
        // path from a full pass that found nothing); what matters here is
        // that a steady state carries nothing and says as much.
        assertEquals(0, second.pulled)
        assertEquals(0, second.pushed)
        assertEquals(0, second.conflicts)
        assertEquals(0, second.deleted)
        assertEquals(
            SyncNote.summarise(0, 0, 0, 0, second.skipped),
            second.note(),
        )
    }

    @Test
    fun `both-sides change preserves the remote as a conflict copy and pushes local`() {
        remote.files["data.json"] = "v1".toByteArray()
        sync()
        // Diverge both sides.
        remote.files["data.json"] = "remote v2".toByteArray()
        File(localDir, "data.json").writeText("local v2")

        val r = sync()
        assertEquals(1, r.conflicts)
        // Local pushed; remote's version kept locally under the exact
        // conflict name the merge engine heals.
        assertEquals("local v2", String(remote.files.getValue("data.json")))
        val conflict = File(localDir, "data.conflict-1.json")
        assertTrue(conflict.exists())
        assertEquals("remote v2", conflict.readText())
    }

    @Test
    fun `deletions propagate only against an unchanged other side`() {
        remote.files["stale.md"] = "old".toByteArray()
        // the record itself beside it: a folder emptied of EVERY file reads as an
        // unmounted drive and stops the run (RecordFolderMissingTest)
        remote.files["data.json"] = "{}".toByteArray()
        sync()
        // Local healing deleted it; remote unchanged → propagate.
        File(localDir, "stale.md").delete()
        val r = sync()
        assertEquals(1, r.deleted)
        assertFalse(remote.files.containsKey("stale.md"))

        // But a remote-deleted file that changed locally is RE-UPLOADED.
        remote.files["keep.md"] = "v1".toByteArray()
        sync()
        remote.files.remove("keep.md")
        File(localDir, "keep.md").writeText("v2 with new info")
        val r2 = sync()
        assertEquals(1, r2.pushed)
        assertEquals("v2 with new info", String(remote.files.getValue("keep.md")))
    }
}
