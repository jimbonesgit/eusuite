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
}
