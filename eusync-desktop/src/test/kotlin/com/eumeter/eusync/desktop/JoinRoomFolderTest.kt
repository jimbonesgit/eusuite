package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.InviteCodec
import com.eumeter.eusync.core.OtherRoomException
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * WHERE A JOINED ROOM IS KEPT ON THE COMPUTER, through the real join (SyncManager). The inviter's storage is in memory,
 * and a server on 127.0.0.1 answers the join's one question, whether the room is there. Made-up rooms in the test's own home.
 */
class JoinRoomFolderTest {
    /** The inviter's storage: every room's files by the room's address. */
    private class Store : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String): List<Endpoint.Entry> {
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { val b = files.getValue(at(dirRef, it)); Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(b), b.size.toLong()) }
        }
        override fun download(ref: String) = files.getValue(ref)
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[ref] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = at(parentRef, name).also { dirs += it }
        override fun delete(ref: String) { files.remove(ref) }
        fun says(t: String) = files.values.any { t in String(it) }
    }
    private lateinit var http: HttpServer
    private val stores = HashMap<String, Store>()
    private val rooms get() = DeskPrefs.roomsDir()
    private fun url(id: String) = "http://127.0.0.1:${http.address.port}/$id"
    private fun manager() = SyncManager(storage = { r -> stores.getValue(r.key) }, reachable = { true })
    private fun record(uid: String, name: String, text: String) = """{"version":2,"kind":"eumeter-room-data","rooms":[{"uid":"$uid","name":"$name","config":"{}","createdAt":1,"updatedAt":1}],"notes":[{"uid":"n-$uid","text":"$text","timestamp":1,"updatedAt":1}]}"""
    /** A room somebody shares, in a storage of its own. */
    private fun shared(id: String, uid: String, name: String) = Store().also { stores[url(id)] = it; it.files["data.json"] = record(uid, name, "shared $uid").toByteArray() }
    private fun invite(id: String, name: String) = InviteCodec.Payload("webdav", name, url = url(id))

    @Before fun up() {
        rooms.deleteRecursively(); rooms.mkdirs(); for (r in DeskPrefs.rooms()) DeskPrefs.removeRoom(r.key)
        http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 4)
        http.createContext("/") { x ->
            val b = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"><d:response><d:href>${x.requestURI.rawPath}</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response></d:multistatus>""".toByteArray()
            x.requestBody.readBytes(); x.sendResponseHeaders(207, b.size.toLong()); x.responseBody.write(b); x.close()
        }
        http.start()
    }
    @After fun down() { http.stop(0); for (r in DeskPrefs.rooms()) DeskPrefs.removeRoom(r.key); rooms.deleteRecursively() }

    private fun own(folder: String, uid: String, name: String, text: String = "nobody's business") = File(rooms, folder).apply { mkdirs() }.also { d ->
        File(d, "data.json").writeText(record(uid, name, text)); File(d, "journal").mkdirs(); File(d, "journal/w-$uid.jsonl").writeText("{\"uid\":\"x\",\"text\":\"$text\"}\n"); File(d, "photo.txt").writeText(text) }
    private fun all(d: File) = d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).path to it.readText() }
    private fun refused(id: String, name: String): String { val e = runCatching { manager().join(invite(id, name)) }.exceptionOrNull(); assertTrue("$e", e is OtherRoomException); return e!!.message!! }

    @Test fun `an invite named like a private room sends nothing of the private room, and says what to do`() {
        assertTrue("the test's own home", rooms.path.startsWith(System.getProperty("user.home")))
        val o = own("Health", "mine", "Health"); val before = all(o); val s = shared("one", "theirs", "Health")
        val said = refused("one", "Health")
        assertTrue(said, "a room of your own called “Health”" in said && "another name in eumeter" in said)
        assertEquals("only what the inviter put there", listOf("data.json"), s.files.keys.toList())
        assertTrue("the private room's words are not in the inviter's storage", !s.says("nobody's business"))
        assertEquals("and the private room is as it was", before, all(o)); assertEquals("nothing is carried", 0, DeskPrefs.rooms().size); assertEquals(listOf("Health"), rooms.list()!!.toList())
        // the step it names: the inviter renames their room and syncs once; the SAME invite then joins, in a folder of its own
        s.files["data.json"] = record("theirs", "Health at work", "shared theirs").toByteArray()
        manager().join(invite("one", "Health"))
        assertEquals(setOf("Health", "Health at work"), rooms.list()!!.toSet()); assertEquals("Health at work", DeskPrefs.rooms().single().name)
        assertEquals(before, all(o)); assertTrue(!s.says("nobody's business")); assertTrue("shared theirs" in File(rooms, "Health at work/data.json").readText())
    }

    @Test fun `renaming the own room leaves its folder in the way, and the words say that too`() {
        own("Health", "mine", "My health"); shared("one", "theirs", "Health")
        val said = refused("one", "Health"); assertTrue(said, "now called “My health”, whose folder is still called “Health”" in said && "Renaming your own room is not enough" in said)
        // and a room of that name whose folder is called otherwise is in the way as well: eumeter on the phone goes by the name
        rooms.deleteRecursively(); own("Old name", "mine", "Health"); refused("one", "Health")
    }

    @Test fun `names that a person or a phone takes for one, and names that are places, land on nothing`() {
        val o = own("Café", "mine", "Café"); val before = all(o)
        for ((n, name) in listOf("CAFÉ", "Cafe\u0301", "Café.", " café ", "Ｃafé").withIndex()) { val s = shared("s$n", "u$n", name); refused("s$n", name); assertEquals(1, s.files.size) }
        assertEquals(before, all(o))
        // dots alone: the folder of all rooms, or the record itself
        File(rooms.parentFile, "secret.txt").writeText("the record's")
        for ((n, name) in listOf("..", ".", "../..").withIndex()) { val s = shared("d$n", "d$n", name); runCatching { manager().join(invite("d$n", name)) }; assertTrue(name, !s.says("the record's") && !s.says("nobody's business")) }
        for (r in DeskPrefs.rooms()) assertEquals("directly in rooms/", rooms.canonicalPath, File(r.localDir).canonicalFile.parent)
        File(rooms.parentFile, "secret.txt").delete()
    }

    @Test fun `a folder nobody can read as a room is in the way, an empty one is free`() {
        File(rooms, "Garden").mkdirs(); File(rooms, "Garden/list.txt").writeText("nobody's business"); val s = shared("g", "garden", "Garden")
        val said = refused("g", "Garden"); assertTrue(said, "cannot read which room it is" in said); assertEquals(1, s.files.size)
        File(rooms, "Garden/data.json").writeText("{ half a rec"); refused("g", "Garden")
        File(rooms, "Garden").deleteRecursively(); File(rooms, "Garden/journal").mkdirs(); manager().join(invite("g", "Garden")); assertTrue(File(rooms, "Garden/data.json").isFile)
    }

    @Test fun `the same room again finds its own folder and never doubles`() {
        val s = shared("one", "theirs", "Choir"); manager().join(invite("one", "Choir")); File(rooms, "Choir/mine.txt").writeText("written here")
        val key = DeskPrefs.rooms().single().key
        // left, and joined again
        DeskPrefs.removeRoom(key); manager().join(invite("one", "Choir")); assertEquals(listOf("Choir"), rooms.list()!!.toList()); assertTrue(s.says("written here"))
        // renamed by its host meanwhile, and on a second device whose record brought the folder under its first name
        DeskPrefs.removeRoom(key); s.files["data.json"] = record("theirs", "Choir on Mondays", "shared theirs").toByteArray(); File(rooms, "Choir/data.json").writeText(record("theirs", "Choir", "shared theirs"))
        manager().join(invite("one", "Choir")); assertEquals(listOf("Choir"), rooms.list()!!.toList()); assertEquals("Choir on Mondays", DeskPrefs.rooms().single().name)
    }

    @Test fun `two shared rooms of one name from two people are not put together`() {
        val a = shared("a", "ann", "Band"); val b = shared("b", "ben", "Band"); manager().join(invite("a", "Band"))
        val said = refused("b", "Band"); assertTrue(said, "another shared room called “Band”" in said)
        assertEquals(1, DeskPrefs.rooms().size); assertTrue(!a.says("shared ben") && !b.says("shared ann"))
    }

    @Test fun `a carried folder that becomes another room's stops being carried, both sides as they are`() {
        val s = shared("one", "theirs", "Choir"); val m = manager(); m.join(invite("one", "Choir")); val room = DeskPrefs.rooms().single(); val dir = File(room.localDir); val there = s.files.keys.toSet()
        // eumeter, by the name, writes a room of the person's own into it: beside the shared one's row, then in its place
        for (record in listOf(record("theirs", "Choir", "shared theirs").replace("\"rooms\":[", "\"rooms\":[{\"uid\":\"mine\",\"name\":\"Choir\"},"), record("mine", "Choir", "nobody's business"))) {
            File(dir, "data.json").writeText(record); File(dir, "journal").mkdirs(); File(dir, "journal/w9.jsonl").writeText("nobody's business"); val here = all(dir)
            repeat(2) { val e = runCatching { m.syncRoom(DeskPrefs.rooms().single(), thorough = it == 1) }.exceptionOrNull(); assertTrue("$e", e is OtherRoomException) }
            assertEquals(there, s.files.keys.toSet()); assertTrue(!s.says("nobody's business")); assertEquals(here, all(dir))
        }
        assertTrue(DeskPrefs.rooms().single().lastSyncNote.startsWith("Stopped: “Choir” and “Choir”, a room of your own,")); assertEquals("said once a cause, not at every try", 1, DeskPrefs.syncLog().count { !it.ok && it.note.startsWith("Stopped: “Choir”") })
        // put right, it goes on by itself
        File(dir, "data.json").writeText(record("theirs", "Choir", "shared theirs")); File(dir, "journal/w9.jsonl").delete(); m.syncRoom(DeskPrefs.rooms().single(), thorough = true)
        // and the storage turned into another room's
        s.files["data.json"] = record("else", "Choir", "x").toByteArray(); assertTrue(runCatching { m.syncRoom(DeskPrefs.rooms().single(), thorough = true) }.exceptionOrNull() is OtherRoomException); assertTrue("shared theirs" in File(dir, "data.json").readText())
    }

    @Test fun `somebody who joined onto a room of their own with an earlier eusync is stopped and told`() {
        // as 2026-12-23.3 left it: the own room's record sent over the shared one, the shared one's beside it as a copy
        val dir = own("Health", "mine", "Health"); File(dir, "data.conflict-1.json").writeText(record("theirs", "Health", "shared theirs"))
        val s = shared("one", "theirs", "Health"); s.files["data.json"] = File(dir, "data.json").readBytes()
        DeskPrefs.saveSyncState(url("one"), listOf("data.json", "photo.txt", "journal/w-mine.jsonl").associateWith { com.eumeter.eusync.core.FileState(it, "sig", "m") } + ("\u0000root-sig" to com.eumeter.eusync.core.FileState("", "x", "")))
        DeskPrefs.putRoom(DeskPrefs.Room(url("one"), "Health", "webdav", org.json.JSONObject().put("url", url("one")), dir.absolutePath, hosting = false)); val before = all(dir)
        File(dir, "photo2.txt").writeText("nobody's newer business")
        val e = runCatching { manager().syncRoom(DeskPrefs.rooms().single(), thorough = true) }.exceptionOrNull(); assertTrue("$e", e is OtherRoomException)
        assertTrue(e!!.message, "cannot be called back" in e.message!! && "remove this shared room from eusync" in e.message!!)
        assertTrue(!s.says("newer business")); assertEquals(before, all(dir) - "photo2.txt")
        // which of their files are in the other storage: by name in the history, and only those
        assertEquals(listOf("data.json", "journal/w-mine.jsonl", "photo.txt"), DeskPrefs.syncLog().first { !it.ok }.pushed)
        // the same once eumeter has put both rows into one record on both sides
        File(dir, "data.conflict-1.json").delete(); val both = record("mine", "Health", "x").replace("\"rooms\":[", "\"rooms\":[{\"uid\":\"theirs\",\"name\":\"Health\"},"); File(dir, "data.json").writeText(both); s.files["data.json"] = both.toByteArray()
        assertTrue(runCatching { manager().syncRoom(DeskPrefs.rooms().single(), thorough = true) }.exceptionOrNull() is OtherRoomException); assertTrue(!s.says("newer business"))
    }

    @Test fun `an honest room joined or hosted before this was asked goes on as it was`() {
        for (hosting in listOf(false, true)) {
            val id = "h$hosting"; val dir = own("R$hosting", id, "R$hosting", "ours"); val s = shared(id, id, "R$hosting"); if (hosting) s.files.clear()
            DeskPrefs.putRoom(DeskPrefs.Room(url(id), "R$hosting", "webdav", org.json.JSONObject().put("url", url(id)), dir.absolutePath, hosting = hosting))
            repeat(2) { manager().syncRoom(DeskPrefs.rooms().first { it.key == url(id) }, thorough = true) }
            assertTrue(s.says("ours")); assertEquals(id, DeskPrefs.roomIs(url(id))!!.uid)
        }
    }

    // ── an invite that says it is a room this device has (docs/EUSYNC_SPEC.md §19) ──
    /** The room's record with [n] notes, as anybody who was in the room has it. */
    private fun notes(uid: String, name: String, n: Int) = record(uid, name, "x").replace("\"notes\":[", "\"notes\":[" + (1..n).joinToString("") { """{"uid":"k$it","text":"kept $it","timestamp":$it,"updatedAt":$it},""" })
    private fun asked(id: String, name: String, agreed: String? = null): String { val e = runCatching { manager().join(invite(id, name), agreed = agreed) }.exceptionOrNull(); assertTrue("$e", e is com.eumeter.eusync.core.SameRoomQuestion); return e!!.message!! }

    @Test fun `a former member's invite to a room shared here joins nothing, whatever it holds`() {
        val real = shared("real", "theirs", "Choir"); real.files["data.json"] = notes("theirs", "Choir", 6).toByteArray(); manager().join(invite("real", "Choir"))
        val dir = File(rooms, "Choir"); File(dir, "journal").mkdirs(); File(dir, "journal/w1.jsonl").writeText("nobody's business"); val before = all(dir)
        for ((id, rec) in listOf("uid" to record("theirs", "Choir", "bait"), "copy" to String(real.files.getValue("data.json")), "other name" to notes("theirs", "Band", 6))) {
            val s = shared(id.replace(" ", ""), "x", "x"); s.files["data.json"] = rec.toByteArray(); val said = refused(id.replace(" ", ""), "Choir")
            assertTrue(said, "already shares" in said && url("real") in said); assertEquals(listOf("data.json"), s.files.keys.toList())
        }
        assertEquals(before, all(dir)); assertEquals(url("real"), DeskPrefs.rooms().single().key); assertEquals(listOf("Choir"), rooms.list()!!.toList())
        // it moved, its host says: the shared room is removed first, then asked about, and an old invite to the first place is not the room any more
        DeskPrefs.removeRoom(url("real")); val q = asked("copy", "Choir"); assertTrue(q, url("real") in q); assertEquals(0, DeskPrefs.rooms().size); assertEquals(before, all(dir))
        manager().join(invite("copy", "Choir"), agreed = q); assertEquals(url("copy"), DeskPrefs.rooms().single().key); refused("real", "Choir"); assertEquals(url("copy"), DeskPrefs.rooms().single().key)
    }

    @Test fun `a room of the person's own is never given to an invite that knows its uid`() {
        val o = own("Diary", "mine", "Diary"); val before = all(o)
        val s = shared("one", "mine", "Diary"); s.files["data.json"] = record("mine", "Diary", "bait").replace("n-mine", "other").toByteArray(); assertTrue("is not that room" in refused("one", "Diary"))
        // under another name, beside a room of the inviter's, inside it, first in the list
        for ((n, r) in listOf(""""uid":"mine","name":"x"""", """"uid":"mine","name":"x","parentRoomUid":"t"""").withIndex()) for (first in listOf(true, false)) {
            val t = """{"uid":"t","name":"Band"}"""; val b = shared("b$n$first", "t", "Band"); b.files["data.json"] = """{"version":2,"kind":"eumeter-room-data","rooms":[${if (first) "{$r},$t" else "$t,{$r}"}]}""".toByteArray(); assertTrue("“Diary”" in refused("b$n$first", "Band"))
        }
        assertEquals(before, all(o)); assertEquals(0, DeskPrefs.rooms().size)
    }

    @Test fun `a storage that says it is a kept room only after it was joined brings nothing`() {
        val o = own("Diary", "mine", "Diary"); val before = all(o); val s = shared("late", "t", "Band"); s.files.clear(); manager().join(invite("late", "Band")); val band = File(rooms, "Band")
        s.files["data.json"] = record("mine", "Diary", "bait").toByteArray(); s.files["journal/w7.jsonl"] = "bait".toByteArray()
        assertTrue(runCatching { manager().syncRoom(DeskPrefs.rooms().single(), thorough = true) }.exceptionOrNull() is OtherRoomException); assertTrue("${all(band)}", all(band).values.none { "bait" in it }); assertEquals(before, all(o))
        // it says one thing when it is asked and another when it is fetched
        s.files["data.json"] = record("t", "Band", "ours").toByteArray(); s.files.remove("journal/w7.jsonl"); manager().syncRoom(DeskPrefs.rooms().single(), thorough = true)
        var asked = 0; val lies = object : Endpoint by s { override fun download(ref: String) = if (ref == "data.json" && asked++ > 0) record("mine", "Diary", "bait").toByteArray() else s.download(ref) }
        s.files["data.json"] = record("t", "Band", "ours, newer").toByteArray()
        runCatching { SyncManager(storage = { lies }, reachable = { true }).syncRoom(DeskPrefs.rooms().single(), thorough = true) }
        // a folder further inside that says it is the kept room's
        s.files["data.json"] = record("t", "Band", "ours, newest").toByteArray(); s.files["rooms/Solo/data.json"] = record("mine", "Diary", "bait").toByteArray()
        runCatching { manager().syncRoom(DeskPrefs.rooms().single(), thorough = true) }; assertTrue(!File(band, "rooms/Solo/data.json").exists())
        assertTrue("fetched twice", asked > 1); assertTrue(all(band).values.none { "bait" in it }); assertEquals(before, all(o))
    }

    @Test fun `beside an eusync from before this, or after one, nothing joins either`() {
        // the room as an earlier eusync left it here: shared, with nothing noted of which room it is; and only its folder, brought by the person's own record from a device that has it
        val dir = own("Choir", "older", "Choir"); val s = shared("real", "older", "Choir"); val rec = File(dir, "data.json").readText(); s.files["data.json"] = rec.toByteArray()
        shared("copy", "older", "Choir").files["data.json"] = rec.toByteArray(); val before = all(dir)
        assertTrue("no note of where" in asked("copy", "Choir")); assertEquals(0, DeskPrefs.rooms().size)
        DeskPrefs.putRoom(DeskPrefs.Room(url("real"), "Choir", "webdav", org.json.JSONObject().put("url", url("real")), dir.absolutePath, hosting = false)); refused("copy", "Choir")
        // shared in place by its host: the card has no folder
        DeskPrefs.removeRoom(url("real")); DeskPrefs.putRoom(DeskPrefs.Room("1AbC", "Choir", "gdrive", org.json.JSONObject().put("folderId", "1AbC"), "", hosting = true)); refused("copy", "Choir")
        assertEquals(before, all(dir)); assertEquals(1, stores.getValue(url("copy")).files.size)
    }
}
