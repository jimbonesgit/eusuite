package com.eumeter.eusync.core

import com.eumeter.common.CarryJournal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `eusuite/` inside the record, remote side only (docs/EUSUITE.md): the
 * record's own pass leaves it out both ways, and the suite's pass carries
 * it with its own agreements, after the record's, in the same run.
 */
class SuitePassTest {

    /** In-memory endpoint: path → bytes; refs are "mem:<path>". Folders exist once made or once holding a file. */
    private class MemEndpoint : Endpoint {
        val files = sortedMapOf<String, ByteArray>()
        val dirs = mutableSetOf<String>()
        var lists = 0
        override val rootRef = "mem:"

        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')

        override fun list(dirRef: String): List<Endpoint.Entry> {
            lists++
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seenDirs = mutableSetOf<String>()
            for (path in files.keys + dirs.map { "$it/" }) {
                if (dir.isNotEmpty() && !path.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) path else path.removePrefix("$dir/")
                if (rest.isEmpty()) continue
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seenDirs.add(name)) out += Endpoint.Entry("mem:" + (if (dir.isEmpty()) name else "$dir/$name"), name, true, null)
                } else {
                    out += Endpoint.Entry("mem:$path", name, false, Digest.md5(files.getValue(path)))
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
            val path = if (dir.isEmpty()) name else "$dir/$name"
            dirs += path
            return "mem:$path"
        }

        override fun delete(ref: String) {
            files.remove(pathOf(ref))
        }

        fun text(p: String) = files[p]?.let { String(it) }
    }

    /** Strict in-memory tree with real stats (size:counter). */
    private class MemTree : LocalTree {
        val files = sortedMapOf<String, ByteArray>()
        private val stamps = HashMap<String, Long>()
        private var clock = 0L
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]
        override fun write(relpath: String, bytes: ByteArray) { files[relpath] = bytes; stamps[relpath] = ++clock }
        override fun delete(relpath: String) { files.remove(relpath); stamps.remove(relpath) }
        override fun siblingNames(relpath: String): Set<String> {
            val dir = relpath.substringBeforeLast('/', "")
            return files.keys.filter { it.substringBeforeLast('/', "") == dir }.map { it.substringAfterLast('/') }.toSet()
        }
        override fun stat(relpath: String) = files[relpath]?.let { "${it.size}:${stamps[relpath]}" }
        override fun listDir(relpath: String): List<Pair<String, Boolean>>? {
            val prefix = if (relpath.isEmpty()) "" else "$relpath/"
            val kids = files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
            if (kids.isEmpty()) return null
            return kids.map { it.substringBefore('/') to it.contains('/') }.distinct()
        }
        fun text(p: String) = files[p]?.let { String(it) }
    }

    /** An app's carry folder over a port that can be told to stop answering. */
    private class FlakyPort(val folder: MemTree) : CarryPort {
        var silent = false
        /** Writes accepted before the app stops taking them; null = always. */
        var writesLeft: Int? = null
        override fun list(): Map<String, String>? = if (silent) null else folder.files.keys.associateWith { folder.stat(it)!! }
        override fun read(relpath: String): ByteArray? = if (silent) null else folder.read(relpath)
        override fun write(relpath: String, bytes: ByteArray): Boolean {
            if (silent) return false
            writesLeft?.let { if (it <= 0) return false; writesLeft = it - 1 }
            folder.write(relpath, bytes); return true
        }
        override fun delete(relpath: String) { if (!silent) folder.delete(relpath) }
    }

    private fun place(uid: String, name: String, at: Long, by: String) =
        CarryJournal.line(uid, at, by, JSONObject().put("name", name)) + "\n"

    private fun record(vararg files: Pair<String, String>) = MemTree().apply { files.forEach { (p, t) -> write(p, t.toByteArray()) } }

    // ── The record's pass leaves eusuite/ out, both ways ──────────────────

    @Test fun recordPassNeitherPullsNorDeletesTheSuite() {
        val remote = MemEndpoint()
        remote.files["data.json"] = "{}".toByteArray()
        remote.files["journal/w1.jsonl"] = "{\"kind\":\"header\"}\n".toByteArray()
        remote.files["eusuite/euweather/places/A.jsonl"] = place("home", "Home", 1, "A").toByteArray()
        remote.files["eusuite/README.txt"] = "the family's folder".toByteArray()
        val local = MemTree()
        // An agreement for a suite path (as if a buggy earlier build had made
        // one) must not make the record's pass delete it remotely either.
        val state = mutableMapOf(
            "eusuite/README.txt" to FileState("mem:eusuite/README.txt", Digest.md5("the family's folder".toByteArray()), "x"),
        )
        val r = MirrorSync(local, remote).sync(state)
        assertEquals(setOf("data.json", "journal/w1.jsonl"), local.files())
        assertTrue(r.pulledPaths.none { MirrorSync.isSuitePath(it) })
        assertTrue(r.deletedPaths.isEmpty())
        assertNotNull(remote.files["eusuite/euweather/places/A.jsonl"])
        assertNotNull(remote.files["eusuite/README.txt"])

        // A local eusuite/ (never written by anything, but say one appeared)
        // is not pushed by the record either.
        local.write("eusuite/stray.txt", "x".toByteArray())
        MirrorSync(local, remote).sync(state)
        assertNull(remote.files["eusuite/stray.txt"])
        // …nor by the quick lane's push, nor a named one.
        assertTrue(MirrorSync(local, remote).pushLocalChanges(state)!!.pushedPaths.isEmpty())
        assertTrue(MirrorSync(local, remote).syncOnePath(state, "eusuite/stray.txt")!!.skipped)
        assertNull(remote.files["eusuite/stray.txt"])
    }

    @Test fun suiteChangesNeverMakeTheRecordWalk() {
        val remote = MemEndpoint()
        val local = record("data.json" to "{}", "journal/w1.jsonl" to "{\"kind\":\"header\"}\n")
        val state = mutableMapOf<String, FileState>()
        val sig = MirrorSync(local, remote).sync(state).signature
        // the family's folder appears and changes under the record
        remote.files["eusuite/euweather/places/B.jsonl"] = place("work", "Work", 2, "B").toByteArray()
        val again = MirrorSync(local, remote).sync(state, priorSignature = sig)
        assertTrue("the record's skip must not see eusuite/", again.skipped)
    }

    // ── The suite's pass, composed the way the run composes it ────────────

    /** One device: its record folder, its apps' carry folders, eusync's keeping, two agreement sets. */
    private inner class Device(val name: String, apps: Map<String, MemTree>) {
        val record = record("data.json" to "{}")
        val recordState = mutableMapOf<String, FileState>()
        val suiteState = mutableMapOf<String, FileState>()
        val elsewhere = MemTree()
        val ports = apps.mapValues { FlakyPort(it.value) }.toMutableMap()

        fun suite() = SuiteTree(ports.mapValues { PortTree(it.value) as LocalTree }, elsewhere)

        /** The run: record first, then the suite (unless the record failed). */
        fun run(remote: MemEndpoint): SuitePass.Outcome {
            MirrorSync(record, remote).sync(recordState)
            return SuitePass(suite(), remote).run(suiteState)
        }
    }

    @Test fun twoDevicesCarryThroughTheRecordsRemoteWithSeparateAgreements() {
        val remote = MemEndpoint()
        val phoneWeather = MemTree().apply { write("places/phone.jsonl", place("home", "Home", 100, "phone").toByteArray()) }
        val phone = Device("phone", mapOf("euweather" to phoneWeather))
        val laptop = Device("laptop", emptyMap())   // no euweather here

        val first = phone.run(remote)
        assertFalse(first.failed)
        assertEquals(listOf("eusuite/euweather/places/phone.jsonl"), first.result!!.pushedPaths)
        assertEquals("euweather: 1 up", first.digest())

        val l1 = laptop.run(remote)
        assertEquals("euweather: 1 down", l1.digest())
        // kept aside for an app that isn't here, never in the record folder
        assertEquals(setOf("euweather/places/phone.jsonl"), laptop.elsewhere.files())
        assertTrue(laptop.record.files().none { MirrorSync.isSuitePath(it) })
        assertTrue(phone.record.files().none { MirrorSync.isSuitePath(it) })
        // two agreement sets, never mixed
        for (d in listOf(phone, laptop)) {
            assertTrue(d.recordState.keys.none { MirrorSync.isSuitePath(it) })
            assertTrue(d.suiteState.keys.filter { it != MirrorSync.ROOT_SIG_KEY }.all { MirrorSync.isSuitePath(it) })
            assertFalse(d.suiteState.containsKey("data.json"))
        }
        // nothing moves twice
        assertNull(laptop.run(remote).digest())
        assertNull(phone.run(remote).digest())

        // euweather arrives on the laptop: adopted, then it adds its own place
        val laptopWeather = MemTree()
        laptop.ports["euweather"] = FlakyPort(laptopWeather)
        val adopt = laptop.run(remote)
        assertEquals(1, adopt.adopted)
        assertTrue(laptop.elsewhere.files().isEmpty())
        laptopWeather.write("places/laptop.jsonl", place("work", "Work", 200, "laptop").toByteArray())
        assertEquals("euweather: 1 up", laptop.run(remote).digest())
        assertEquals("euweather: 1 down", phone.run(remote).digest())

        val onPhone = CarryJournal.live(phoneWeather.files.values.map { String(it) })
        val onLaptop = CarryJournal.live(laptopWeather.files.values.map { String(it) })
        assertEquals(setOf("home", "work"), onPhone.keys)
        assertEquals(onPhone.keys, onLaptop.keys)
        assertTrue(remote.files.keys.none { "conflict" in it })
        // the record is untouched by any of it
        assertTrue(remote.files.keys.filter { !MirrorSync.isSuitePath(it) }.all { it == "data.json" })
    }

    @Test fun anAppSwitchedOffOrEmptiedNeverTakesFilesOffTheRemote() {
        val remote = MemEndpoint()
        val weather = MemTree().apply { write("places/phone.jsonl", place("home", "Home", 100, "phone").toByteArray()) }
        val phone = Device("phone", mapOf("euweather" to weather))
        phone.run(remote)
        val carried = "eusuite/euweather/places/phone.jsonl"
        assertNotNull(remote.files[carried])

        // switched off: no longer a part — its files go to eusync's keeping, not away
        phone.ports.remove("euweather")
        val off = phone.run(remote)
        assertFalse(off.failed)
        assertNotNull(remote.files[carried])
        assertEquals(setOf("euweather/places/phone.jsonl"), phone.elsewhere.files())

        // back on, but reinstalled with an empty folder: handed back, not deleted
        val fresh = MemTree()
        phone.ports["euweather"] = FlakyPort(fresh)
        phone.run(remote)
        assertNotNull(remote.files[carried])
        assertEquals(setOf("places/phone.jsonl"), fresh.files())

        // the remote copy lost (someone tidied the Drive): put back, the local one kept
        remote.files.remove(carried)
        phone.run(remote)
        assertNotNull(remote.files[carried])
        assertEquals(setOf("places/phone.jsonl"), fresh.files())
    }

    @Test fun twoVersionsOfACarryFileCombineInsteadOfConflicting() {
        val remote = MemEndpoint()
        val carried = "eusuite/euweather/places/phone.jsonl"
        remote.files[carried] = place("home", "Home", 100, "phone").toByteArray()
        // first sight with different bytes (state wiped, folder re-picked)
        val weather = MemTree().apply { write("places/phone.jsonl", place("work", "Work", 200, "phone").toByteArray()) }
        val phone = Device("phone", mapOf("euweather" to weather))
        val out = phone.run(remote)
        assertEquals(0, out.result!!.conflicts)
        assertEquals(setOf("home", "work"), CarryJournal.live(listOf(weather.text("places/phone.jsonl")!!)).keys)
        assertEquals(setOf("home", "work"), CarryJournal.live(listOf(remote.text(carried)!!)).keys)
        assertTrue(weather.files().none { "conflict" in it })
    }

    /** eusafe's vault as eusync carries it (docs/EUSAFE_FORMAT.md §21): sealed lines, which eusync cannot read. */
    @Test fun eusafesSealedLineFilesCombineLineByLineAndAnErasedPieceStaysErased() {
        val remote = MemEndpoint()
        val lines = "eusuite/eulock/vault/aaaaaaaaaaaaaaaa.eulock"
        val shared = "eusuite/eulock/shared/00112233445566778899aabbccddeeff/aaaaaaaaaaaaaaaa.2.eushare"
        val piece = "eusuite/eulock/files/0123.eufile.0001"
        val other = "eusuite/eulock/files/4567.eufile.0001"
        remote.files[lines] = "EL1 k one\nEL1 k two\nEL1 k thr".toByteArray()          // the last line cut short there
        remote.files[shared] = "ESL1 c k one\n".toByteArray()
        remote.files[piece] = ByteArray(0)                                                // erased on another device
        remote.files[other] = byteArrayOf(1, 2, 3)
        // first sight with different bytes on this device (its agreements were lost, or it is new and wrote first)
        val safe = MemTree().apply {
            write("vault/aaaaaaaaaaaaaaaa.eulock", "EL1 k one\nEL1 k three\n".toByteArray())
            write("shared/00112233445566778899aabbccddeeff/aaaaaaaaaaaaaaaa.2.eushare", "ESL1 c k two\n".toByteArray())
            write("files/0123.eufile.0001", byteArrayOf(9, 9, 9))
            write("files/4567.eufile.0001", byteArrayOf(4, 5, 6))                         // two different pieces: nothing says which is right
        }
        val phone = Device("phone", mapOf("eulock" to safe))
        val out = phone.run(remote)
        assertEquals("EL1 k one\nEL1 k three\nEL1 k two\n", safe.text("vault/aaaaaaaaaaaaaaaa.eulock"))
        assertEquals(safe.text("vault/aaaaaaaaaaaaaaaa.eulock"), remote.text(lines))
        assertEquals(setOf("ESL1 c k one", "ESL1 c k two"), remote.text(shared)!!.trim().lines().toSet())
        assertEquals(remote.text(shared), safe.text("shared/00112233445566778899aabbccddeeff/aaaaaaaaaaaaaaaa.2.eushare"))
        assertEquals(0, safe.read("files/0123.eufile.0001")!!.size); assertEquals(0, remote.files.getValue(piece).size)
        // the one thing it cannot settle is kept twice, never dropped
        assertEquals(1, out.result!!.conflicts)
        // a second run moves nothing, and nothing was deleted for being absent
        val again = phone.run(remote)
        assertFalse(again.moved)
        // the app's folder emptied (reinstalled): everything comes back, the erased piece still erased
        safe.files.clear()
        phone.run(remote)
        assertEquals("EL1 k one\nEL1 k three\nEL1 k two\n", safe.text("vault/aaaaaaaaaaaaaaaa.eulock"))
        assertEquals(0, safe.read("files/0123.eufile.0001")!!.size)
    }

    @Test fun anAppThatStopsAnsweringEndsOnlyTheSuitesPassAndKeepsWhatTransferred() {
        val remote = MemEndpoint()
        remote.files["eusuite/euweather/places/a.jsonl"] = place("a", "A", 1, "a").toByteArray()
        remote.files["eusuite/euweather/places/b.jsonl"] = place("b", "B", 2, "b").toByteArray()
        val weather = MemTree()
        val phone = Device("phone", mapOf("euweather" to weather))
        phone.ports.getValue("euweather").writesLeft = 1   // takes one file, then refuses
        val saved = mutableListOf<Map<String, FileState>>()
        MirrorSync(phone.record, remote).sync(phone.recordState)
        val out = SuitePass(phone.suite(), remote, onCheckpoint = { saved += HashMap(it) }).run(phone.suiteState)
        assertTrue(out.failed)
        assertTrue(out.note().startsWith("family apps: stopped"))
        // the record's pass counted, the one file that went in is agreed
        assertEquals(setOf("data.json"), remote.files.keys.filter { !MirrorSync.isSuitePath(it) }.toSet())
        assertEquals(setOf("places/a.jsonl"), weather.files())
        assertTrue(saved.isNotEmpty())
        assertTrue("eusuite/euweather/places/a.jsonl" in saved.last())
        assertFalse("eusuite/euweather/places/b.jsonl" in saved.last())

        // silent from the start: stops before touching anything
        phone.ports.getValue("euweather").silent = true
        val silent = SuitePass(phone.suite(), remote).run(phone.suiteState)
        assertTrue(silent.failed)
        assertEquals(2, remote.files.keys.count { MirrorSync.isSuitePath(it) })

        // answering again: the rest arrives, nothing pulled twice
        phone.ports.getValue("euweather").silent = false
        phone.ports.getValue("euweather").writesLeft = null
        val next = SuitePass(phone.suite(), remote).run(phone.suiteState)
        assertFalse(next.failed)
        assertEquals(listOf("eusuite/euweather/places/b.jsonl"), next.result!!.pulledPaths)
    }

    /**
     * WHAT EUSAFE SHARES BETWEEN TWO PEOPLE THROUGH A ROOM THEY BOTH CARRY ([PeoplePass]): the sealed lines
     * eusafe put under `with/<tag>/<collection>/` go to `eusuite/eulock/` in the ROOM's storage and to the other
     * person's eusafe; the room's name file and the rest of eusafe's folder go nowhere with them; the person's
     * own record never takes `with/`.
     */
    /**
     * docs/EUSAFE.md §14.12, finding 8d: someone in the room fills its storage with files for eusafe. Until
     * 2026-12-15 every one of them came onto the other person's device. Now a pass brings in a bounded number
     * and size, leaves the rest where it is (nothing deleted), and says so.
     */
    @Test fun whatARoomBringsInForEusafeIsBounded() {
        val roomKey = "drive-folder-456"
        val tag = PeoplePass.tag(roomKey)
        val cid = "0123456789abcdef0123456789abcdef"
        val room = SizedEndpoint()
        val n = PeoplePass.MAX_FILES + 40
        for (i in 0 until n) room.files["eusuite/eulock/$cid/dev%04d.eushare".format(i)] = "ESL1 line $i\n".toByteArray()
        // one honest small file after a huge one, in another collection
        val big = "fedcba9876543210fedcba9876543210"
        room.files["eusuite/eulock/$big/a-huge.eushare"] = ByteArray((PeoplePass.MAX_FILE + 1).toInt()) { 'x'.code.toByte() }
        room.files["eusuite/eulock/$big/b-small.eushare"] = "ESL1 small\n".toByteArray()
        val ben = MemTree(); val state = mutableMapOf<String, FileState>()
        val said = ArrayList<String>()
        val out = PeoplePass.run(ben, roomKey, MemTree(), room, state, onRefused = { said += it })
        assertFalse(out.failed)
        val got = ben.files().filter { it.startsWith("with/$tag/$cid/") }
        assertEquals("no more files of one collection than the bound", PeoplePass.MAX_FILES, got.size)
        assertEquals("the small file came", "ESL1 small\n", ben.text("with/$tag/$big/b-small.eushare"))
        assertNull("the huge one did not, and was never fetched", ben.text("with/$tag/$big/a-huge.eushare"))
        assertFalse("a-huge.eushare" in room.fetched.joinToString())
        assertTrue("said in words: $said", said.size == 2 && said.all { it.contains("not brought in") && it.contains("Nothing was deleted") })
        assertEquals("nothing in the room's storage was deleted or changed", n + 2, room.files.size)
        // a second pass: the same ones again, and nothing sent back
        said.clear()
        assertFalse(PeoplePass.run(ben, roomKey, MemTree(), room, state, onRefused = { said += it }).failed)
        assertEquals(PeoplePass.MAX_FILES, ben.files().count { it.startsWith("with/$tag/$cid/") })
        assertEquals(n + 2, room.files.size)
    }

    /** A [MemEndpoint] whose listing says each file's size, as Drive's and WebDAV's do, and that notes what was fetched. */
    private class SizedEndpoint : Endpoint {
        val inner = MemEndpoint()
        val files get() = inner.files
        val fetched = ArrayList<String>()
        override val rootRef get() = inner.rootRef
        override fun list(dirRef: String) = inner.list(dirRef).map { e -> if (e.isDir) e else e.copy(size = inner.download(e.ref).size.toLong()) }
        override fun download(ref: String): ByteArray { fetched += ref; return inner.download(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = inner.uploadNew(dirRef, name, bytes)
        override fun uploadUpdate(ref: String, bytes: ByteArray) = inner.uploadUpdate(ref, bytes)
        override fun createDir(parentRef: String, name: String) = inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    @Test fun aRoomCarriesWhatEusafeSharesBetweenItsPeopleAndNothingElse() {
        val roomKey = "drive-folder-123"
        val tag = PeoplePass.tag(roomKey)
        assertEquals(24, tag.length); assertFalse(tag.contains(roomKey))
        val cid = "0123456789abcdef0123456789abcdef"
        val room = MemEndpoint()
        // the room's own files are carried by its own pass, as ever
        room.files["room.json"] = "{}".toByteArray()
        val ada = MemTree(); val ben = MemTree()
        val adaState = mutableMapOf<String, FileState>(); val benState = mutableMapOf<String, FileState>()
        PeoplePass.announce(ada, roomKey, "Flat 3"); PeoplePass.announce(ben, roomKey, "Flat 3")
        assertEquals("Flat 3", JSONObject(ada.text("with/$tag/room.json")!!).getString("name"))
        // (said again with the same name: not written again)
        val before = ada.stat("with/$tag/room.json")
        PeoplePass.announce(ada, roomKey, "Flat 3")
        assertEquals(before, ada.stat("with/$tag/room.json"))
        // Ada's eusafe: her own backups and vault, and one collection put for this room
        ada.write("backups/euweather/1.eubackup", "sealed backup".toByteArray())
        ada.write("vault/aaaa.eulock", "EL1 k line\n".toByteArray())
        ada.write("with/$tag/$cid/deva.eushare", "ESK1 key-1\nESL1 a-1\n".toByteArray())
        ada.write("with/${PeoplePass.tag("another room")}/$cid/deva.eushare", "ESK1 other-room\n".toByteArray())
        val first = PeoplePass.run(ada, roomKey, MemTree(), room, adaState)
        assertFalse(first.failed)
        assertEquals(setOf("eusuite/eulock/$cid/deva.eushare", "room.json"), room.files.keys.toSet())
        // Ben has done nothing: it is in his eusafe's folder for this room after his next pass
        assertFalse(PeoplePass.run(ben, roomKey, MemTree(), room, benState).failed)
        assertEquals("ESK1 key-1\nESL1 a-1\n", ben.text("with/$tag/$cid/deva.eushare"))
        assertEquals(setOf("with/$tag/room.json", "with/$tag/$cid/deva.eushare"), ben.files())
        // Ben answers in his own file; Ada writes on; both arrive
        ben.write("with/$tag/$cid/devb.eushare", "ESL1 b-1\n".toByteArray())
        ada.write("with/$tag/$cid/deva.eushare", "ESK1 key-1\nESL1 a-1\nESL1 a-2\n".toByteArray())
        PeoplePass.run(ben, roomKey, MemTree(), room, benState)
        PeoplePass.run(ada, roomKey, MemTree(), room, adaState)
        PeoplePass.run(ben, roomKey, MemTree(), room, benState)
        assertEquals("ESL1 b-1\n", ada.text("with/$tag/$cid/devb.eushare"))
        assertEquals("ESK1 key-1\nESL1 a-1\nESL1 a-2\n", ben.text("with/$tag/$cid/deva.eushare"))
        // the same file changed on both sides (a second device of Ada's writing through Ben's copy never happens,
        // but a file is still never lost to the other): the lines of both, each once
        ben.write("with/$tag/$cid/deva.eushare", "ESK1 key-1\nESL1 a-1\nESL1 a-2\nESL1 from-elsewhere\n".toByteArray())
        ada.write("with/$tag/$cid/deva.eushare", "ESK1 key-1\nESL1 a-1\nESL1 a-2\nESL1 a-3\n".toByteArray())
        PeoplePass.run(ada, roomKey, MemTree(), room, adaState)
        PeoplePass.run(ben, roomKey, MemTree(), room, benState)
        PeoplePass.run(ada, roomKey, MemTree(), room, adaState)
        val joined = ada.text("with/$tag/$cid/deva.eushare")!!.lines().filter { it.isNotEmpty() }
        assertEquals(setOf("ESK1 key-1", "ESL1 a-1", "ESL1 a-2", "ESL1 a-3", "ESL1 from-elsewhere"), joined.toSet())
        assertEquals(joined.size, joined.toSet().size)
        assertEquals(joined.toSet(), ben.text("with/$tag/$cid/deva.eushare")!!.lines().filter { it.isNotEmpty() }.toSet())
        // nothing else of eusafe's went to the room, and nothing in the room's storage but collection files comes in
        assertTrue(room.files.keys.none { it.contains("backups") || it.contains("vault") || it.contains("with") || it.endsWith("eulock/room.json") })
        room.files["eusuite/eulock/room.json"] = """{"name":"Planted"}""".toByteArray()
        room.files["eusuite/eulock/$cid/deeper/x.eushare"] = "ESL1 deep\n".toByteArray()
        room.files["eusuite/eulock/not-a-collection/x.eushare"] = "ESL1 odd\n".toByteArray()
        room.files["eusuite/eulock/backups/euweather/9.eubackup"] = "planted".toByteArray()
        PeoplePass.run(ada, roomKey, MemTree(), room, adaState)
        assertEquals("Flat 3", JSONObject(ada.text("with/$tag/room.json")!!).getString("name"))
        assertTrue(ada.files().none { it.contains("deeper") || it.contains("not-a-collection") || it.contains("9.eubackup") })
        assertEquals("sealed backup", ada.text("backups/euweather/1.eubackup"))
        // Ada's OWN record carries her backups and vault, and nothing kept for a room; what a record holds under with/ is not taken in
        val record = MemEndpoint()
        record.files["eusuite/eulock/with/$tag/$cid/planted.eushare"] = "ESL1 planted\n".toByteArray()
        val own = SuitePass(SuiteTree(mapOf(PeoplePass.APP to PeoplePass.own(ada)), MemTree()), record).run(mutableMapOf())
        assertFalse(own.failed)
        assertTrue(record.files.keys.contains("eusuite/eulock/backups/euweather/1.eubackup"))
        assertTrue(record.files.keys.contains("eusuite/eulock/vault/aaaa.eulock"))
        assertEquals(setOf("eusuite/eulock/with/$tag/$cid/planted.eushare"), record.files.keys.filter { it.contains("/with/") }.toSet())
        assertNull(ada.text("with/$tag/$cid/planted.eushare"))
        // the two passes keep agreements under different keys
        assertTrue(PeoplePass.stateKey(roomKey) != roomKey && PeoplePass.stateKey(roomKey) != SuitePass.stateKey(roomKey))
        // the room's own pass leaves eusuite/ alone both ways
        val mirror = MemTree()
        MirrorSync(mirror, room).sync(mutableMapOf())
        assertEquals(setOf("room.json"), mirror.files())
    }

    @Test fun aStopIsPassedOnNotSwallowed() {
        val remote = MemEndpoint()
        remote.files["eusuite/euweather/places/a.jsonl"] = place("a", "A", 1, "a").toByteArray()
        SyncInterrupt.request()
        try {
            SuitePass(SuiteTree(emptyMap(), MemTree()), remote).run(mutableMapOf())
            org.junit.Assert.fail("a Stop must stop the whole run")
        } catch (_: SyncInterruptedException) {
        } finally {
            SyncInterrupt.reset()
        }
    }
}
