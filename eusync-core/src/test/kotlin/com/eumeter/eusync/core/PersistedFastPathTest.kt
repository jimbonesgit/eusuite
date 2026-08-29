package com.eumeter.eusync.core

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Reproduces the REAL sequence: sync, persist state the way the apps do
 * (JSON to disk), reload it, sync again. The fast path must engage on the
 * second run — if it does not, every launch walks everything.
 */
class PersistedFastPathTest {

    private lateinit var localDir: File
    private lateinit var remote: MemEndpointForPersist

    class MemEndpointForPersist : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"
        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')
        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seen = mutableSetOf<String>()
            for (p in files.keys) {
                if (dir.isNotEmpty() && !p.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) p else p.removePrefix("$dir/")
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seen.add(name)) out += Endpoint.Entry(
                        "mem:" + (if (dir.isEmpty()) name else "$dir/$name"), name, true, null,
                    )
                } else {
                    val full = if (dir.isEmpty()) name else "$dir/$name"
                    out += Endpoint.Entry("mem:$full", name, false, Digest.md5(files[full]!!))
                }
            }
            return out
        }
        override fun download(ref: String) = files[pathOf(ref)]!!
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            val dir = pathOf(dirRef)
            val full = if (dir.isEmpty()) name else "$dir/$name"
            files[full] = bytes
            return "mem:$full" to Digest.md5(bytes)
        }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
            files[pathOf(ref)] = bytes
            return Digest.md5(bytes)
        }
        override fun createDir(parentRef: String, name: String): String {
            val dir = pathOf(parentRef)
            return "mem:" + (if (dir.isEmpty()) name else "$dir/$name")
        }
        override fun delete(ref: String) { files.remove(pathOf(ref)) }
    }

    @Before fun setUp() {
        localDir = Files.createTempDirectory("persist-test").toFile()
        remote = MemEndpointForPersist()
    }

    @After fun tearDown() { localDir.deleteRecursively() }

    /** Serialise/deserialise exactly as EusyncStore and DeskPrefs do. */
    private fun roundTrip(state: Map<String, FileState>): MutableMap<String, FileState> {
        val o = JSONObject()
        state.forEach { (p, v) ->
            o.put(p, JSONObject().put("ref", v.ref).put("remoteSig", v.remoteSig)
                .put("localMd5", v.localMd5))
        }
        val text = o.toString()
        val back = JSONObject(text)
        val out = mutableMapOf<String, FileState>()
        back.keys().forEach { k ->
            val e = back.optJSONObject(k) ?: return@forEach
            out[k] = FileState(e.optString("ref"), e.optString("remoteSig"), e.optString("localMd5"))
        }
        return out
    }

    @Test
    fun `second run skips after state is persisted and reloaded`() {
        remote.files["data.json"] = "record".toByteArray()
        File(localDir, "note.md").writeText("a note")

        var state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(localDir), remote).sync(state)
        assertTrue("first run walks", !first.skipped)
        val sig = first.signature
        println("FIRST_SIGNATURE=" + sig)

        // Persist and reload, as the apps do between launches.
        state = roundTrip(state)
        println("STATE_KEYS_AFTER_RELOAD=" + state.size)
        println("HAS_ROOT_SIG=" + state.containsKey(MirrorSync.ROOT_SIG_KEY))

        val second = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = sig)
        println("SECOND_SKIPPED=" + second.skipped)
        assertTrue("second run must skip — nothing changed", second.skipped)
    }

    /**
     * THE REPORTED FAILURE: edit a standing note, tap sync, nothing goes.
     *
     * The cheap check compares size+mtime. An edit that leaves the file the
     * same LENGTH — swapping a word, fixing a typo, retyping a line — and
     * lands in the same mtime tick reads as "unchanged", so an explicit
     * "sync now" answered "nothing had changed on either side" and the edit
     * sat unsynced. A hand-asked run must never consult that guess.
     */
    @Test
    fun `a same-size edit is invisible to the cheap check`() {
        remote.files["data.json"] = "record".toByteArray()
        val note = File(localDir, "note.md")
        note.writeText("aaaa")

        var state = mutableMapOf<String, FileState>()
        val first = MirrorSync(FileTree(localDir), remote).sync(state)
        assertTrue("first run walks", !first.skipped)
        val sig = first.signature
        state = roundTrip(state)

        // Same length, same mtime — exactly the edit the metadata check
        // cannot see.
        val mtime = note.lastModified()
        note.writeText("bbbb")
        note.setLastModified(mtime)

        val skipped = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = sig)
        assertTrue(
            "the cheap check cannot see a same-size same-mtime edit — which " +
                "is exactly why a hand-asked sync must not use it",
            skipped.skipped,
        )
        assertEquals(
            "and so the edit never reached the server",
            "aaaa", String(remote.files["note.md"]!!),
        )
    }

    /**
     * The fix: a THOROUGH run passes no prior signature, so it always walks
     * and always carries the edit. This is what a manual "sync now", and a
     * run triggered by eumeter finishing a write, now do.
     */
    @Test
    fun `a thorough run carries an edit the cheap check would miss`() {
        remote.files["data.json"] = "record".toByteArray()
        val note = File(localDir, "note.md")
        note.writeText("aaaa")

        var state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(localDir), remote).sync(state)
        state = roundTrip(state)

        val mtime = note.lastModified()
        note.writeText("bbbb")
        note.setLastModified(mtime)

        // priorSignature = null is what `thorough` means at this seam.
        val run = MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = null)
        assertTrue("a thorough run must walk", !run.skipped)
        assertEquals("the edit reaches the server", 1, run.pushed)
        assertEquals("bbbb", String(remote.files["note.md"]!!))
    }

    /**
     * ONE DEVICE MUST NEVER PRODUCE A JOURNAL CONFLICT.
     *
     * The reported case: six "conflicts", each a wall of JSON in journal/,
     * on a setup that has only ever had one device. Wiping the per-file
     * state (changing carrier, re-picking the folder) makes every file
     * first sight, and any file whose bytes differ then becomes a conflict
     * copy — including eusync's own append-only logs, which nobody can
     * possibly arbitrate.
     */
    @Test
    fun `a journal never becomes a conflict copy on first sight`() {
        val header = """{"kind":"eumeter-journal","version":1,"writerId":"w1"}"""
        remote.files["journal/w1.jsonl"] =
            "$header\n{\"table\":\"pulses\",\"row\":{\"uid\":\"remote-row\"}}\n".toByteArray()
        File(localDir, "journal").mkdirs()
        File(localDir, "journal/w1.jsonl")
            .writeText("$header\n{\"table\":\"pulses\",\"row\":{\"uid\":\"local-row\"}}\n")

        // No state at all — exactly what a wiped/changed carrier looks like.
        val state = mutableMapOf<String, FileState>()
        val r = MirrorSync(FileTree(localDir), remote).sync(state)

        assertEquals("no conflict copy may be written", 0, r.conflicts)
        assertTrue(
            "and none may be reported",
            r.conflictPaths.none { it.contains("journal") },
        )
        val merged = File(localDir, "journal/w1.jsonl").readText()
        assertTrue("this device's rows survive", merged.contains("local-row"))
        assertTrue("the server's rows survive", merged.contains("remote-row"))
        assertEquals(
            "one header only", 1,
            merged.lines().count { it.contains("eumeter-journal") },
        )
    }

    @Test
    fun `a journal changed on both sides combines rather than conflicting`() {
        val header = """{"kind":"eumeter-journal","version":1,"writerId":"w1"}"""
        remote.files["journal/w1.jsonl"] = "$header\nA\n".toByteArray()
        File(localDir, "journal").mkdirs()
        File(localDir, "journal/w1.jsonl").writeText("$header\nA\n")

        var state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(localDir), remote).sync(state)
        state = roundTrip(state)

        // Both sides append independently — the real two-writer shape.
        File(localDir, "journal/w1.jsonl").writeText("$header\nA\nB-local\n")
        remote.files["journal/w1.jsonl"] = "$header\nA\nB-remote\n".toByteArray()

        val r = MirrorSync(FileTree(localDir), remote).sync(state)
        assertEquals("still no conflict", 0, r.conflicts)
        val merged = File(localDir, "journal/w1.jsonl").readText()
        assertTrue(merged.contains("B-local"))
        assertTrue(merged.contains("B-remote"))
    }

    @Test
    fun `a real note conflict is still preserved as a copy`() {
        // The self-resolving path must not swallow genuine disagreements.
        remote.files["standing-notes/a.md"] = "theirs".toByteArray()
        File(localDir, "standing-notes").mkdirs()
        File(localDir, "standing-notes/a.md").writeText("mine")

        val state = mutableMapOf<String, FileState>()
        val r = MirrorSync(FileTree(localDir), remote).sync(state)
        assertEquals("a real disagreement is still kept both ways", 1, r.conflicts)
    }
}
