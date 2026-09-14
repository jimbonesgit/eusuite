package com.eumeter.eusync.core

import com.eumeter.app.domain.sync.Journal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixedRoomTest {
    private class MemEndpoint : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"
        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')
        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seen = mutableSetOf<String>()
            for (path in files.keys) {
                if (dir.isNotEmpty() && !path.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) path else path.removePrefix("$dir/")
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seen.add(name)) out += Endpoint.Entry("mem:" + (if (dir.isEmpty()) name else "$dir/$name"), name, true, null)
                } else out += Endpoint.Entry("mem:$path", name, false, Digest.md5(files.getValue(path)))
            }
            return out
        }
        override fun download(ref: String) = files.getValue(pathOf(ref))
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            val dir = pathOf(dirRef); val p = if (dir.isEmpty()) name else "$dir/$name"
            files[p] = bytes; return "mem:$p" to Digest.md5(bytes)
        }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[pathOf(ref)] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String): String {
            val dir = pathOf(parentRef); val p = if (dir.isEmpty()) name else "$dir/$name"
            return "mem:$p"  // a directory exists once something is in it
        }
        override fun delete(ref: String) { files.remove(pathOf(ref)) }
    }

    private fun journal(writer: String, rows: Int) =
        (listOf(Journal.headerLine(writer)) + List(rows) { """{"table":"pulses","row":{"uid":"$writer$it"}}""" })
            .joinToString("\n", postfix = "\n").toByteArray()

    @Test fun `prepare makes revoked, the journal folder and six empty slots, once`() {
        val ep = MemEndpoint()
        ep.files["data.json"] = "{}".toByteArray()
        val made = FixedRoom.prepare(ep, ep.rootRef)
        assertTrue(made.contains(Revocations.FILE_NAME))
        assertEquals(6, ep.files.keys.count { it.startsWith("journal/slot-") })
        assertTrue(FixedRoom.prepare(ep, ep.rootRef).isEmpty())
    }

    @Test fun `free slots are hidden and a claimed slot reads as the writer's journal`() {
        val ep = MemEndpoint()
        ep.files["data.json"] = "{}".toByteArray()
        FixedRoom.prepare(ep, ep.rootRef)
        ep.files["journal/host.jsonl"] = journal("host", 2)
        val fixed = FixedRoomEndpoint(ep, setOf(ep.rootRef), me = "alice")
        val journalRef = fixed.list(ep.rootRef).first { it.isDir && it.name == "journal" }.ref
        assertEquals(listOf("host.jsonl"), fixed.list(journalRef).map { it.name })
        // Alice's engine creates her journal: that is a claim.
        val (ref, _) = fixed.uploadNew(journalRef, "alice.jsonl", journal("alice", 3))
        assertEquals("mem:journal/slot-1.jsonl", ref)
        assertEquals(setOf("host.jsonl", "alice.jsonl"), fixed.list(journalRef).map { it.name }.toSet())
        // A second engine (Bob, fresh run) sees Alice's slot by its header.
        val bob = FixedRoomEndpoint(ep, setOf(ep.rootRef), me = "bob")
        val bobJournal = bob.list(ep.rootRef).first { it.isDir && it.name == "journal" }.ref
        assertEquals(setOf("host.jsonl", "alice.jsonl"), bob.list(bobJournal).map { it.name }.toSet())
        val (bobRef, _) = bob.uploadNew(bobJournal, "bob.jsonl", journal("bob", 1))
        assertEquals("mem:journal/slot-2.jsonl", bobRef)
    }

    @Test fun `missing names what a joiner has not picked yet`() {
        val ep = MemEndpoint()
        ep.files["data.json"] = "{}".toByteArray()
        assertTrue(FixedRoom.missing(ep, ep.rootRef).any { it.contains("journal") })
        FixedRoom.prepare(ep, ep.rootRef)
        assertEquals(emptyList<String>(), FixedRoom.missing(ep, ep.rootRef))
    }

    @Test fun `the joiner's tree exposes only the fixed set`() {
        val ep = MemEndpoint()
        val tree = object : LocalTree {
            override fun files() = setOf("data.json", "revoked.json", "journal/me.jsonl", "standing-notes/x.md", "journal/archive/old.jsonl", "audio/a.m4a")
            override fun read(relpath: String): ByteArray? = null
            override fun write(relpath: String, bytes: ByteArray) {}
            override fun delete(relpath: String) {}
            override fun siblingNames(relpath: String) = emptySet<String>()
        }
        assertEquals(setOf("data.json", "revoked.json", "journal/me.jsonl"), FixedRoomLocalTree(tree).files())
        assertNull(FixedRoom.writerOf(ByteArray(0)))
        assertEquals("w1", FixedRoom.writerOf(journal("w1", 0)))
    }
}
