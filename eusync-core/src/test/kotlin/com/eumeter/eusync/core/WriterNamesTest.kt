package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WriterNamesTest {

    private val record = """
        {"writers":[
          {"writerId":"aaa","name":"Pixel 8","userName":"Jim"},
          {"writerId":"bbb","name":"desk laptop"},
          {"writerId":"ccc","name":"Ana's phone","userName":"Ana"}
        ]}
    """.trimIndent()

    @Test fun `parses device and user names`() {
        val w = WriterNames.parse(record)
        assertEquals(3, w.size)
        assertEquals("Pixel 8", w["aaa"]?.device)
        assertEquals("Jim", w["aaa"]?.user)
        assertNull("no user name recorded", w["bbb"]?.user)
    }

    @Test fun `display pairs person and machine when they differ`() {
        val w = WriterNames.parse(record)
        assertEquals("Jim · Pixel 8", w["aaa"]?.display)
        assertEquals("desk laptop", w["bbb"]?.display)
    }

    @Test fun `this device is named as such, not by the user's own name`() {
        val w = WriterNames.parse(record)
        assertEquals("this device", WriterNames.display(w, "aaa", selfId = "aaa"))
        assertEquals("Jim · Pixel 8", WriterNames.display(w, "aaa", selfId = "bbb"))
    }

    @Test fun `an unknown writer stays distinguishable`() {
        // Never "unknown" for everyone — two strangers must remain two.
        val w = WriterNames.parse(record)
        val one = WriterNames.display(w, "0123456789abcdef")
        val two = WriterNames.display(w, "fedcba9876543210")
        assertTrue("must not show the full id", one.length < 20)
        assertTrue("two unknowns must differ", one != two)
    }

    @Test fun `a missing writer id says so plainly`() {
        assertEquals("an unknown device", WriterNames.display(emptyMap(), null))
        assertEquals("an unknown device", WriterNames.display(emptyMap(), ""))
    }

    @Test fun `a record without writers is not an error`() {
        assertTrue(WriterNames.parse("{}").isEmpty())
        assertTrue(WriterNames.parse(null).isEmpty())
        assertTrue(WriterNames.parse("not json at all").isEmpty())
    }

    @Test fun `a journal path names its writer`() {
        assertEquals("aaa", WriterNames.writerOfJournal("journal/aaa.jsonl"))
        assertEquals("aaa", WriterNames.writerOfJournal("rooms/kitchen/journal/aaa.jsonl"))
        assertNull(WriterNames.writerOfJournal("standing-notes/a.md"))
    }

    @Test fun `a journal conflict copy still names its writer`() {
        // The copy keeps the writer id with the marker appended — the whole
        // point is to say WHOSE log this is.
        assertEquals("aaa", WriterNames.writerOfJournal("journal/aaa.conflict-1.jsonl"))
        assertEquals(
            "aaa", WriterNames.writerOfJournal("journal/aaa.sync-conflict-20260101.jsonl"),
        )
    }

    // ── The device roster ───────────────────────────────────────────────

    private class MemTree(val files: MutableMap<String, String>) : LocalTree {
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]?.toByteArray()
        override fun write(relpath: String, bytes: ByteArray) { files[relpath] = String(bytes) }
        override fun delete(relpath: String) { files.remove(relpath) }
        override fun siblingNames(relpath: String) = emptySet<String>()
        // size:mtime — the roster reads both from here.
        override fun stat(relpath: String): String? =
            files[relpath]?.let { "${it.length}:${1_700_000_000_000L + it.length}" }
    }

    @Test fun `lists every device that has written, with its chosen name`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record,
            "journal/aaa.jsonl" to "x".repeat(10),
            "journal/bbb.jsonl" to "x".repeat(20),
        ))
        val devices = WriterNames.devicesIn(tree)
        assertEquals(3, devices.size)
        assertEquals(
            setOf("Jim · Pixel 8", "desk laptop", "Ana · Ana's phone"),
            devices.map { it.label }.toSet(),
        )
    }

    @Test fun `this device sorts first and is marked`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record,
            "journal/aaa.jsonl" to "x",
            "journal/bbb.jsonl" to "x".repeat(50),
        ))
        val devices = WriterNames.devicesIn(tree, selfWriterId = "bbb")
        assertEquals("bbb", devices.first().writerId)
        assertTrue(devices.first().isSelf)
        assertTrue(devices.drop(1).none { it.isSelf })
    }

    @Test fun `a device that wrote but was never named still appears`() {
        // An unidentified device is still one you should be able to see —
        // hiding it would be the opposite of the point.
        val tree = MemTree(mutableMapOf(
            "data.json" to record,
            "journal/zzz999888.jsonl" to "x",
        ))
        val devices = WriterNames.devicesIn(tree)
        val stranger = devices.single { it.writerId == "zzz999888" }
        assertTrue("must be flagged as unnamed", stranger.unnamed)
        assertTrue("but still labelled distinguishably", stranger.label.contains("zzz999"))
    }

    @Test fun `a named device with no journal still appears`() {
        val tree = MemTree(mutableMapOf("data.json" to record))
        assertEquals(3, WriterNames.devicesIn(tree).size)
    }

    @Test fun `conflict copies of a journal do not invent extra devices`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record,
            "journal/aaa.jsonl" to "x",
            "journal/aaa.conflict-1.jsonl" to "y",
        ))
        val devices = WriterNames.devicesIn(tree)
        assertEquals("one device, not two", 1, devices.count { it.writerId == "aaa" })
    }

    @Test fun `archived journals are not counted as separate devices`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record,
            "journal/aaa.jsonl" to "x",
            "journal/archive/aaa-12345.jsonl" to "old",
        ))
        assertEquals(3, WriterNames.devicesIn(tree).size)
    }

    @Test fun `an empty folder lists nothing rather than failing`() {
        assertTrue(WriterNames.devicesIn(MemTree(mutableMapOf())).isEmpty())
    }
}
