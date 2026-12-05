package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The device roster against synthetic record folders: the person's own
 * devices apart from the people in their shared rooms, phantom segment
 * "devices" gone, and old installs listed as old (2026-11-26).
 */
class DeviceRosterTest {

    private class MemTree(val files: MutableMap<String, String>) : LocalTree {
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]?.toByteArray()
        override fun write(relpath: String, bytes: ByteArray) { files[relpath] = String(bytes) }
        override fun delete(relpath: String) { files.remove(relpath) }
        override fun siblingNames(relpath: String) = emptySet<String>()
        // Every file "pulled just now" — the roster must not believe it.
        override fun stat(relpath: String): String? = files[relpath]?.let { "${it.length}:$NOW" }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val DAY = 24 * 3600 * 1000L
        const val ME = "user-me"
        const val ANA = "user-ana"
    }

    private fun writer(id: String, name: String?, userUid: String?, userName: String? = null, at: Long = NOW - 100 * DAY) =
        buildString {
            append("{\"writerId\":\"$id\",\"uid\":\"$id\"")
            if (name != null) append(",\"name\":\"$name\"")
            if (userUid != null) append(",\"userUid\":\"$userUid\"")
            if (userName != null) append(",\"userName\":\"$userName\"")
            append(",\"updatedAt\":$at}")
        }

    private fun record(vararg writers: String, roomName: String? = null) = buildString {
        append("{\"version\":2,\"metricEntries\":[{\"uid\":\"e1\",\"updatedAt\":1}],")
        if (roomName != null) append("\"rooms\":[{\"uid\":\"r1\",\"name\":\"$roomName\"}],")
        append("\"writers\":[").append(writers.joinToString(",")).append("]}")
    }

    /** A live journal whose last row was written at [at]. */
    private fun journal(id: String, at: Long) =
        "{\"kind\":\"eumeter-journal\",\"version\":1,\"writerId\":\"$id\"}\n" +
            "{\"table\":\"metricEntries\",\"row\":{\"uid\":\"x$at\",\"updatedAt\":${at - 5000}}}\n" +
            "{\"table\":\"notes\",\"row\":{\"uid\":\"y$at\",\"updatedAt\":$at}}\n"

    @Test fun `people in a shared room are theirs, under the room, never mine`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(
                writer("phone", "Pixel 8", ME, "Jim"),
                writer("laptop", "desk laptop", ME, "Jim"),
                // the main record's writers registry also picked Ana up
                writer("ana-phone", "Ana's phone", ANA, "Ana"),
            ),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/laptop.jsonl" to journal("laptop", NOW - 2 * DAY),
            "rooms/kitchen/data.json" to record(
                writer("phone", "Pixel 8", ME, "Jim"),
                writer("ana-phone", "Ana's phone", ANA, "Ana"),
                writer("ana-tablet", "Tab S9", ANA, "Ana"),
                roomName = "Kitchen",
            ),
            "rooms/kitchen/journal/phone.jsonl" to journal("phone", NOW - DAY),
            "rooms/kitchen/journal/ana-phone.jsonl" to journal("ana-phone", NOW - 3 * DAY),
            "rooms/kitchen/journal/ana-tablet.jsonl" to journal("ana-tablet", NOW - 90 * DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals(listOf("phone", "laptop"), r.mine.map { it.writerId })
        assertTrue(r.old.isEmpty())
        assertTrue(r.strangers.isEmpty())
        val kitchen = r.rooms.single()
        assertEquals("Kitchen", kitchen.name)
        assertEquals("rooms/kitchen", kitchen.path)
        assertEquals(listOf("ana-phone", "ana-tablet"), kitchen.others.map { it.writerId })
        assertEquals("Ana", kitchen.others.first().person)
        assertEquals(NOW - 3 * DAY, kitchen.others.first().lastWriteMs)
        assertEquals(DeviceRoster.Status.QUIET, kitchen.others.last().status)
        // the main record's name, not the room's pseudonym
        assertEquals("Jim", r.mine.first().person)
    }

    @Test fun `journal segments never become devices of their own`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/phone.1790000000000.jsonl" to "{}",
            "journal/phone.1795000000000.jsonl" to "{}",
            "journal/phone.conflict-1.jsonl" to "{}",
            "journal/archive/phone-17.jsonl" to "{}",
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals(listOf("phone"), (r.mine + r.old).map { it.writerId })
        assertEquals("phone", WriterNames.writerOfJournal("journal/phone.1790000000000.jsonl"))
        assertEquals(1, WriterNames.devicesIn(tree).size)
    }

    @Test fun `a segment's stamp says when a device last wrote`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME), writer("tab", "Tab", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            // live file just a header after a roll; the segment says when
            "journal/tab.jsonl" to "{\"kind\":\"eumeter-journal\",\"writerId\":\"tab\"}\n",
            "journal/tab.${NOW - 10 * DAY}.jsonl" to "{}",
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals(NOW - 10 * DAY, r.mine.single { it.writerId == "tab" }.lastWriteMs)
    }

    @Test fun `a fresh pull's file dates do not make old devices current`() {
        // Every file's mtime is NOW (MemTree.stat); the content says 200 days.
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME), writer("old-laptop", "ThinkPad", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/old-laptop.jsonl" to journal("old-laptop", NOW - 200 * DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        val old = r.old.single()
        assertEquals("old-laptop", old.writerId)
        assertEquals(DeviceRoster.Status.QUIET, old.status)
        assertEquals(NOW - 200 * DAY, old.lastWriteMs)
    }

    @Test fun `a reinstall replaces the earlier install of the same name`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(
                writer("phone-new", "Pixel 8", ME),
                writer("phone-old", "Pixel 8", ME),
                writer("laptop", "desk laptop", ME),
            ),
            "journal/phone-new.jsonl" to journal("phone-new", NOW - DAY),
            "journal/phone-old.jsonl" to journal("phone-old", NOW - 20 * DAY),
            "journal/laptop.jsonl" to journal("laptop", NOW - DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "laptop", now = NOW)
        val old = r.old.single()
        assertEquals("phone-old", old.writerId)
        assertEquals(DeviceRoster.Status.REPLACED, old.status)
        assertEquals("phone-new", old.replacedBy)
        assertEquals(setOf("laptop", "phone-new"), r.mine.map { it.writerId }.toSet())
    }

    @Test fun `two current devices with one name are both kept`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("a", "Phone", ME), writer("b", "Phone", ME)),
            "journal/a.jsonl" to journal("a", NOW - DAY),
            "journal/b.jsonl" to journal("b", NOW - 2 * DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = null, now = NOW)
        assertEquals(2, r.mine.size)
        assertTrue(r.old.isEmpty())
    }

    @Test fun `a test run that never named itself is old, not a mystery device`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/0f3c9a77test.jsonl" to journal("0f3c9a77test", NOW - 30 * DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        val ghost = r.old.single()
        assertEquals(DeviceRoster.Status.NEVER_NAMED, ghost.status)
        assertNull(ghost.name)
        assertTrue("never an id dressed up as a name", !ghost.label.contains("0f3c"))
        assertEquals("0f3c9a77", ghost.shortId)
    }

    @Test fun `a removed device is listed as removed, not current`() {
        val revoked = Revocations.render(listOf(Revocations.Entry("laptop", at = NOW - DAY)))
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME), writer("laptop", "desk laptop", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/laptop.jsonl" to journal("laptop", NOW - DAY),
            "revoked.json" to revoked,
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals(DeviceRoster.Status.REMOVED, r.old.single().status)
        assertEquals(NOW - DAY, r.old.single().removedAt)
    }

    @Test fun `a device with nothing left in the folder is old`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME), writer("gone", "Old phone", ME)),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals("gone", r.old.single().writerId)
    }

    @Test fun `someone else writing into the record itself is shown apart`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(writer("phone", "Pixel 8", ME), writer("x", "Ana's phone", ANA, "Ana")),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/x.jsonl" to journal("x", NOW - DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = "phone", now = NOW)
        assertEquals(listOf("phone"), r.mine.map { it.writerId })
        assertEquals("x", r.strangers.single().writerId)
    }

    @Test fun `without this device's id the person is the one most own rows name`() {
        val tree = MemTree(mutableMapOf(
            "data.json" to record(
                writer("phone", "Pixel 8", ME), writer("laptop", "desk laptop", ME),
                writer("ana-phone", "Ana's phone", ANA),
            ),
            "journal/phone.jsonl" to journal("phone", NOW - DAY),
            "journal/laptop.jsonl" to journal("laptop", NOW - DAY),
            "rooms/k/data.json" to record(writer("ana-phone", "Ana's phone", ANA)),
            "rooms/k/journal/ana-phone.jsonl" to journal("ana-phone", NOW - DAY),
        ))
        val r = DeviceRoster.of(tree, selfWriterId = null, now = NOW)
        assertEquals(setOf("phone", "laptop"), r.mine.map { it.writerId }.toSet())
        assertEquals("k", r.rooms.single().name)
    }

    @Test fun `nested rooms are their own scopes`() {
        assertEquals("", DeviceRoster.scopeOf("journal/a.jsonl"))
        assertEquals("rooms/a", DeviceRoster.scopeOf("rooms/a/journal/x.jsonl"))
        assertEquals("rooms/a/rooms/b", DeviceRoster.scopeOf("rooms/a/rooms/b/data.json"))
        assertEquals("", DeviceRoster.scopeOf("rooms/readme.txt"))
    }

    @Test fun `an empty folder is an empty roster`() {
        val r = DeviceRoster.of(MemTree(mutableMapOf()), selfWriterId = null, now = NOW)
        assertTrue(r.mine.isEmpty() && r.old.isEmpty() && r.rooms.isEmpty() && r.strangers.isEmpty())
    }
}
