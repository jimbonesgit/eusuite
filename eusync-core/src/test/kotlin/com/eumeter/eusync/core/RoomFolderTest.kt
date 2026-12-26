package com.eumeter.eusync.core

import com.eumeter.eusync.core.RoomFolder.Here
import com.eumeter.eusync.core.RoomFolder.Id
import com.eumeter.eusync.core.RoomFolder.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which room a folder is, and where a joined one may go: one rule for the phone and the computer ([RoomFolder]; docs/EUSYNC_SPEC.md §18). */
class RoomFolderTest {
    private fun rec(vararg rooms: String) = """{"kind":"eumeter-room-data","rooms":[${rooms.joinToString(",")}]}""".toByteArray()
    private fun row(uid: String, name: String, more: String = "") = """{"uid":"$uid","name":"$name"$more}"""
    private fun id(vararg r: Pair<String, String>) = Id(linkedMapOf(*r))
    private val from = RoomFolder.From("http://one.example/t", "http://one.example/t")
    private fun use(p: Place) = (p as Place.Use).path; private fun make(p: Place) = (p as Place.Make).name
    private fun no(f: () -> Unit): String { val e = runCatching(f).exceptionOrNull(); assertTrue("$e", e is OtherRoomException); return e!!.message!! }

    @Test fun `a record says its own room, not the rooms inside it, not one that was deleted`() {
        assertEquals(mapOf("a" to "A"), RoomFolder.id(rec(row("a", "A")))!!.names)
        assertEquals(setOf("a"), RoomFolder.id(rec(row("b", "B", ""","parentRoomUid":"a""""), row("a", "A"), row("c", "C", ""","parentRoomUid":"b"""")))!!.uids)
        assertEquals("inside a room that is not here", setOf("b"), RoomFolder.id(rec(row("b", "B", ""","parentRoomUid":"z"""")))!!.uids)
        assertEquals(setOf("a"), RoomFolder.id(rec(row("a", "A", ""","parentRoomUid":null,"deletedAt":null"""), row("d", "D", ""","deletedAt":5""")))!!.uids)
        for (bad in listOf(null, ByteArray(0), "{".toByteArray(), """{"rooms":[{"uid":"a"}]}""".toByteArray(), rec(), rec("""{"name":"x"}"""))) assertNull(RoomFolder.id(bad))
    }

    @Test fun `a room goes to its own folder wherever that is, else to a new one, else nowhere`() {
        val t = rec(row("t", "Choir")); fun at(r: ByteArray?, n: String, here: List<Here>) = RoomFolder.place(r, n, here, from)
        assertEquals("Choir", make(at(t, "Choir", emptyList())))
        assertEquals("the record's name, not the invite's", "Choir", make(at(t, "Old name", listOf(Here("Old name", id("m" to "Old name"), false)))))
        assertEquals("Work/rooms/Sing", use(at(t, "Choir", listOf(Here("Choir x", id("m" to "x"), false), Here("Work/rooms/Sing", id("t" to "Sing"), false, home = "HTTP://One.example:80/t/")))))
        assertEquals("choir", use(at(t, "Choir", listOf(Here("choir", null, true)))))
        no { at(t, "Choir", listOf(Here("Choir", id("m" to "Choir"), false))) }; no { at(t, "Choir", listOf(Here("Choir", null, false))) }
        no { at(t, "Choir", listOf(Here("Choir", id("m" to "Choir", "t" to "Choir"), false))) }
        // the storage does not say yet: only a free name
        assertEquals("Choir", make(at(null, "Choir", emptyList()))); no { at(null, "Choir", listOf(Here("Choir", id("t" to "Choir"), false))) }
        assertEquals("the last of a path, never a path", "B", make(at(null, "A/B", emptyList())))
        for (n in listOf("..", ".", "...", " ", "")) assertEquals("room", make(at(null, n, emptyList())))
    }

    @Test fun `what is known of a room is kept as words and read back`() {
        val k = RoomFolder.Known("a", setOf("c", "b")); assertEquals(k, RoomFolder.Known.of(k.text())); assertNull(RoomFolder.Known.of(""))
        assertTrue(RoomFolder.same("Café", "CAFE\u0301 .")); assertFalse(RoomFolder.same("Café", "Cafe"))
    }

    private class Mem(val f: MutableMap<String, ByteArray> = HashMap()) : LocalTree {
        override fun files() = f.keys.toSet(); override fun read(relpath: String) = f[relpath]; override fun write(relpath: String, bytes: ByteArray) { f[relpath] = bytes }
        override fun delete(relpath: String) { f.remove(relpath) }; override fun siblingNames(relpath: String) = f.keys.toSet(); override fun stat(relpath: String) = f[relpath]?.let { "${it.size}:1" }
    }
    private class Far(var record: ByteArray?) : Endpoint {
        var lists = 0; var downs = 0; override val rootRef = ""
        override fun list(dirRef: String): List<Endpoint.Entry> { lists++; return listOfNotNull(record?.let { Endpoint.Entry("data.json", "data.json", false, Digest.md5(it)) }) }
        override fun download(ref: String): ByteArray { downs++; return record!! }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = error("sent"); override fun uploadUpdate(ref: String, bytes: ByteArray) = error("sent")
        override fun createDir(parentRef: String, name: String) = error("made"); override fun delete(ref: String) = error("deleted")
    }

    @Test fun `a pass asks the storage once, its record only when it moved, and nothing when nothing moved there`() {
        val r = rec(row("t", "Choir")); val far = Far(r); val here = Mem(hashMapOf("data.json" to r)); val state = mapOf("data.json" to FileState("data.json", Digest.md5(r), "x"))
        val k = RoomFolder.check("Choir", here, far, state, null, false)!!; assertEquals("t", k.uid); assertEquals(1, far.downs)
        assertEquals(k, RoomFolder.check("Choir", here, far, state, k, false)); assertEquals(1, far.downs); assertEquals(2, far.lists)
        assertEquals(k, RoomFolder.check("Choir", here, far, state, k, false, far = false)); assertEquals(2, far.lists)
        here.f["data.json"] = rec(row("m", "Choir")); no { RoomFolder.check("Choir", here, far, state, k, false, far = false) }
    }

    @Test fun `a row another member's storage holds stops nobody, a row only this device has does`() {
        val far = Far(rec(row("t", "Choir"), row("x", "Something"))); val here = Mem(hashMapOf("data.json" to rec(row("t", "Choir"))))
        val k = RoomFolder.check("Choir", here, far, emptyMap(), null, false)!!; assertEquals(RoomFolder.Known("t", setOf("x")), k)
        here.f["data.json"] = rec(row("t", "Choir"), row("x", "Something")); assertEquals(k, RoomFolder.check("Choir", here, far, emptyMap(), k, false))
        here.f["data.json"] = rec(row("t", "Choir"), row("m", "Mine")); assertTrue("“Mine”" in no { RoomFolder.check("Choir", here, far, emptyMap(), k, false) })
    }

    @Test fun `a record cut short is asked again and never taken for another room, unless nothing is known of it`() {
        val far = Far(rec(row("t", "Choir"))); val here = Mem(hashMapOf("data.json" to "{ half".toByteArray()))
        val e = runCatching { RoomFolder.check("Choir", here, far, emptyMap(), RoomFolder.Known("t"), false) }.exceptionOrNull(); assertTrue(e is java.io.IOException && e !is OtherRoomException)
        no { RoomFolder.check("Choir", here, far, emptyMap(), null, false) }
    }

    @Test fun `a room that eumeter writes into a numbered folder is said, and records are read only where a name says so`() {
        val read = ArrayList<String>(); val recs = mapOf("Health-5" to id("m" to "Health"), "Health-9" to id("t" to "Health"))
        fun ask(name: String, uid: String?) = RoomFolder.writtenElsewhere(name, uid, listOf("Health", "Work", "Health-5", "Health-9", "Healthy-3")) { read += it; recs[it] }
        val said = ask("Health", "t")!!; assertTrue(said, "“Health-9”" in said && "another name in eumeter" in said); assertEquals(listOf("Health-5", "Health-9"), read)
        assertNull(ask("Work", "w")); assertNull(ask("Health", "x")); assertNull(ask("Health", null))
        assertEquals("nothing had changed · said", MirrorSync.Result(0, 0, 0, 0, aside = "said").note().replace(Regex("^.* · "), "nothing had changed · "))
    }

    // ── an invite that says it is a room this device has (docs/EUSYNC_SPEC.md §19) ──
    private fun full(uid: String, name: String, notes: IntRange, more: String = "") = """{"kind":"eumeter-room-data","rooms":[${row(uid, name)}$more],"writers":[{"uid":"w"}],"notes":[${notes.joinToString(",") { """{"uid":"n$it","updatedAt":${1_800_000_000_000L + it * 86_400_000L}}""" }}]}""".toByteArray()
    private fun mine(rec: ByteArray, home: String? = null, lives: Boolean = false) = listOf(Here("Choir", RoomFolder.id(rec), false, shared = lives, home = home, record = { rec }))
    private fun asks(f: () -> Unit): String { val e = runCatching(f).exceptionOrNull(); assertTrue("$e", e is SameRoomQuestion); return e!!.message!! }

    @Test fun `a room shared here is never joined from another place, not even by a whole copy of it`() {
        val r = full("t", "Choir", 1..10); val here = mine(r, "https://home.example/choir", lives = true)
        val said = no { RoomFolder.place(r, "Choir", here, from) }; assertTrue(said, "already shares" in said && "http://one.example/t" in said && "https://home.example/choir" in said)
        no { RoomFolder.place(r, "Choir", here, from, agreed = said) }
        // the same server, not the same address: another path, another port, no lock
        for (a in listOf("https://home.example/choir2", "https://home.example:8443/choir", "http://home.example/choir", "https://home.example.evil/choir", "https://home.example/", "1AbC")) no { RoomFolder.place(r, "Choir", here, RoomFolder.From(a, a)) }
        assertEquals("Choir", use(RoomFolder.place(r, "Choir", here, RoomFolder.From("https://HOME.example:443/choir/", "x"))))
        // Drive's ids are told apart to the letter
        no { RoomFolder.place(r, "Choir", mine(r, "1AbC", true), RoomFolder.From("1Abc", "x")) }; assertEquals("Choir", use(RoomFolder.place(r, "Choir", mine(r, "1AbC", true), RoomFolder.From("1AbC", "x"))))
    }

    @Test fun `a room only kept here is asked about, and a uid without the room is not even asked about`() {
        val r = full("t", "Choir", 1..10)
        for (n in listOf(0..0, 1..4)) assertTrue("is not that room" in no { RoomFolder.place(full("t", "Choir", n), "Choir", mine(r), from) })
        // the record as it was some days ago: asked, and what is missing is said
        val q = asks { RoomFolder.place(full("t", "Choir", 1..8), "Choir", mine(r, "https://home.example/choir"), from) }
        assertTrue(q, "Of the 10 things kept here, 8 are there too" in q && "somewhere else: https://home.example/choir" in q && "http://one.example/t" in q && Regex("from \\d{4}/\\d\\d/\\d\\d to ").containsMatchIn(q))
        // the yes is to this question: another storage, another place or another answer is another question
        assertEquals("Choir", use(RoomFolder.place(full("t", "Choir", 1..8), "Choir", mine(r, "https://home.example/choir"), from, agreed = q)))
        asks { RoomFolder.place(full("t", "Choir", 1..7), "Choir", mine(r, "https://home.example/choir"), from, agreed = q) }; asks { RoomFolder.place(full("t", "Choir", 1..8), "Choir", mine(r, "https://home.example/choir"), RoomFolder.From("x", "y"), agreed = q) }
        no { RoomFolder.place(full("t", "Choir", 1..2), "Choir", mine(r, "https://home.example/choir"), from, agreed = q) }
        assertTrue("no note of where" in asks { RoomFolder.place(r, "Choir", mine(r), from) }); assertTrue("holds nothing yet" in asks { RoomFolder.place(r, "Choir", mine(rec(row("t", "Choir"))), from) })
        // a room kept here that cannot be read just now is not an empty one
        val e = runCatching { RoomFolder.place(r, "Choir", listOf(Here("Choir", id("t" to "Choir"), false)), from) }.exceptionOrNull(); assertTrue("$e", e is java.io.IOException && e !is SameRoomQuestion)
    }

    @Test fun `a storage that names a kept room beside its own, inside it, first or unreadably, is not joined`() {
        val kept = mine(full("m", "Diary", 1..3))
        for (more in listOf(row("m", "x"), row("m", "x", ""","parentRoomUid":"t""""), row("m", "x", ""","deletedAt":5"""))) {
            assertTrue("“Diary”" in no { RoomFolder.place(rec(row("t", "Band"), more), "Band", kept, from) }); assertTrue("“Diary”" in no { RoomFolder.place(rec(more, row("t", "Band")), "Band", kept, from) })
        }
        for (odd in listOf("""{"rooms":[{"uid":"m"}]}""", """{"kind":"eumeter-room-data","rooms":{"0":{"uid":"m"}}}""", "{ half")) no { RoomFolder.place(odd.toByteArray(), "Band", emptyList(), from) }
        for (nothing in listOf("", "{}", """{"rooms":[]}""")) assertEquals("Band", make(RoomFolder.place(nothing.toByteArray(), "Band", emptyList(), from)))
        // its own folder's inner rooms are in nobody's way
        val inner = listOf(Here("Band", id("t" to "Band"), false, home = from.address), Here("Band/rooms/Solo", id("s" to "Solo"), false))
        assertEquals("Band", use(RoomFolder.place(rec(row("t", "Band"), row("s", "Solo", ""","parentRoomUid":"t"""")), "Band", inner, from)))
    }

    @Test fun `a storage that turns into a kept room after the join is stopped, also between the look and the pass`() {
        val kept = RoomFolder.Kept { if ("m" in it) "Diary" else null }; val own = rec(row("t", "Band")); val far = Far(own); val here = Mem(hashMapOf("data.json" to own)); val k = RoomFolder.Known("t")
        for (bad in listOf(rec(row("t", "Band"), row("m", "x")), rec(row("m", "x", ""","parentRoomUid":"t""""), row("t", "Band")))) { far.record = bad; assertTrue("“Diary”" in no { RoomFolder.check("Band", here, far, emptyMap(), k, false, kept = kept) }) }
        // joined while the storage was still empty: then it says which room it is
        far.record = rec(row("m", "Diary")); no { RoomFolder.check("Band", Mem(), far, emptyMap(), null, false, kept = kept) }
        far.record = """{"rooms":[{"uid":"m"}]}""".toByteArray(); no { RoomFolder.check("Band", Mem(), far, emptyMap(), null, false, kept = kept) }
        assertTrue(runCatching { RoomFolder.check("Band", here, far, emptyMap(), k, false, kept = kept) }.exceptionOrNull().let { it is java.io.IOException && it !is OtherRoomException })
        // honest rooms inside it are looked at once and kept in mind
        far.record = rec(row("t", "Band"), row("s", "Solo", ""","parentRoomUid":"t"""")); val now = RoomFolder.check("Band", here, far, emptyMap(), k, false, kept = kept)!!
        assertEquals(RoomFolder.Known("t", emptySet(), setOf("s")), now); assertEquals(now, RoomFolder.Known.of(now.text())); RoomFolder.check("Band", here, far, emptyMap(), now, false, kept = { error("asked again") })
        // the second answer of a storage that lies
        val w = RoomFolder.Guarded("Band", here, kept) { now }; w.write("data.json", far.record!!); w.write("rooms/Solo/data.json", rec(row("s", "Solo"))); w.write("rooms/Solo/x.txt", "x".toByteArray()); val before = here.f.toMap()
        for (lie in listOf(rec(row("m", "Diary")), rec(row("m", "x"), row("t", "Band")), rec(row("else", "Band")), """{"rooms":[{"uid":"m"}]}""".toByteArray()))
            for (path in listOf("data.json", "data.conflict-1.json", "Data.JSON")) assertTrue(runCatching { w.write(path, lie) }.exceptionOrNull() is java.io.IOException)
        // a folder of a kept room further inside
        for (path in listOf("rooms/x/data.json", "rooms/a/rooms/b/data.json")) no { w.write(path, rec(row("m", "Diary"))) }
        assertEquals(before, here.f.toMap()); w.write("eusuite/some/data.json", """{"rooms":[1]}""".toByteArray())
    }
}
