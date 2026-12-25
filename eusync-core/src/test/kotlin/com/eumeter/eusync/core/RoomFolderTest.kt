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
        val t = id("t" to "Choir")
        assertEquals("Choir", make(RoomFolder.place(t, "Choir", emptyList())))
        assertEquals("the record's name, not the invite's", "Choir", make(RoomFolder.place(t, "Old name", listOf(Here("Old name", id("m" to "Old name"), false)))))
        assertEquals("Work/rooms/Sing", use(RoomFolder.place(t, "Choir", listOf(Here("Choir x", id("m" to "x"), false), Here("Work/rooms/Sing", id("t" to "Sing"), false)))))
        assertEquals("choir", use(RoomFolder.place(t, "Choir", listOf(Here("choir", null, true)))))
        no { RoomFolder.place(t, "Choir", listOf(Here("Choir", id("m" to "Choir"), false))) }; no { RoomFolder.place(t, "Choir", listOf(Here("Choir", null, false))) }
        no { RoomFolder.place(t, "Choir", listOf(Here("Choir", id("m" to "Choir", "t" to "Choir"), false))) }
        // the storage does not say yet: only a free name
        assertEquals("Choir", make(RoomFolder.place(null, "Choir", emptyList()))); no { RoomFolder.place(null, "Choir", listOf(Here("Choir", id("t" to "Choir"), false))) }
        assertEquals("the last of a path, never a path", "B", make(RoomFolder.place(null, "A/B", emptyList())))
        for (n in listOf("..", ".", "...", " ", "")) assertEquals("room", make(RoomFolder.place(null, n, emptyList())))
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
}
