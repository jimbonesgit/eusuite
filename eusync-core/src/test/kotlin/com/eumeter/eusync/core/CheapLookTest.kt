package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE CHEAP LOOK (docs/EUSYNC_SPEC.md §11; Jim, 2026-12-21: "most of the checks a lil ping no changes and its done").
 * A timed look asks the storage's change feed once; only a part the feed says moved has its folders looked into. The
 * feed is never simply believed: these tests are about the belts as much as about the saving.
 *
 * The storage here is a stand-in with made-up files: ids that say nothing about paths (as Drive's), a change feed
 * with a token, a count of every request, and switches for the ways a feed can let a device down.
 */
class CheapLookTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A stand-in for Google Drive: folders and files by id, and its changes feed. Every call counts as one request. */
    private class StandInDrive : ChangeFeed {
        class Node(val id: String, val name: String, val parent: String?, val dir: Boolean, var bytes: ByteArray = ByteArray(0), val by: String, var gone: Boolean = false)
        val nodes = LinkedHashMap<String, Node>()
        private val log = ArrayList<String>()
        private var n = 0
        var requests = 0
        var feedAsks = 0
        var listings = 0
        /** The feed shows nothing another install wrote (what drive.file might do). */
        var hideForeign = false
        /** The feed has not caught up: it answers as if nothing had happened since the token. */
        var feedBehind = false
        var refuseToken = false
        var failDownloads = false
        /** More changes than this in one answer: "more than is read". */
        var readAtMost = 3000
        val root = make("", null, true, "desk")

        private fun make(name: String, parent: String?, dir: Boolean, by: String): String {
            val id = "id${++n}x${(n * 7919) % 1000}"
            nodes[id] = Node(id, name, parent, dir, by = by)
            log += id
            return id
        }
        fun kids(dir: String) = nodes.values.filter { it.parent == dir && !it.gone }
        fun idOf(path: String, from: String = root): String? {
            var at = from
            for (seg in path.split('/').filter { it.isNotEmpty() }) at = kids(at).firstOrNull { it.name == seg }?.id ?: return null
            return at
        }
        /** Another device's install writes a file (folders made on the way), without a request of this device's. */
        fun put(path: String, text: String, from: String = root, by: String = "desk") {
            var at = from
            val segs = path.split('/')
            for (seg in segs.dropLast(1)) at = kids(at).firstOrNull { it.name == seg && it.dir }?.id ?: make(seg, at, true, by)
            val have = kids(at).firstOrNull { it.name == segs.last() && !it.dir }
            if (have != null) { have.bytes = text.toByteArray(); log += have.id } else nodes.getValue(make(segs.last(), at, false, by)).bytes = text.toByteArray()
        }
        fun text(path: String, from: String = root): String? = idOf(path, from)?.let { String(nodes.getValue(it).bytes) }
        fun files(from: String = root): Map<String, String> {
            val out = HashMap<String, String>()
            fun walk(dir: String, prefix: String) { for (k in kids(dir)) { val p = if (prefix.isEmpty()) k.name else "$prefix/${k.name}"; if (k.dir) walk(k.id, p) else out[p] = String(k.bytes) } }
            walk(from, "")
            return out
        }

        override fun start(): String { requests++; feedAsks++; return "t${log.size}" }
        override fun since(token: String): ChangeFeed.Since {
            requests++; feedAsks++
            if (refuseToken) { refuseToken = false; throw FeedRefused("HTTP 400 invalid page token") }
            val from = token.removePrefix("t").toInt()
            if (feedBehind) return ChangeFeed.Since(emptyList(), token, 1)
            val ids = log.subList(from, log.size).distinct()
            if (ids.size > readAtMost) return ChangeFeed.Since(emptyList(), null, 1)
            val out = ids.map { nodes.getValue(it) }.filter { !hideForeign || it.by == "phone" }.map {
                Changed(it.id, removed = it.gone, isDir = it.dir, name = it.name, parents = listOfNotNull(it.parent), sig = if (it.dir) null else Digest.md5(it.bytes))
            }
            return ChangeFeed.Since(out, "t${log.size}", 1)
        }

        /** This device's view of one folder of the storage. */
        fun at(folder: String): Endpoint = object : Endpoint {
            override val rootRef = folder
            override fun list(dirRef: String): List<Endpoint.Entry> {
                requests++; listings++
                return kids(dirRef).map { Endpoint.Entry(it.id, it.name, it.dir, if (it.dir) null else Digest.md5(it.bytes), it.bytes.size.toLong()) }
            }
            override fun sigNow(ref: String): String? { requests++; return nodes[ref]?.takeIf { !it.gone }?.let { Digest.md5(it.bytes) } }
            override fun download(ref: String): ByteArray { requests++; if (failDownloads) throw java.net.SocketTimeoutException("timeout"); return nodes.getValue(ref).bytes }
            override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
                requests++; val id = make(name, dirRef, false, "phone"); nodes.getValue(id).bytes = bytes; return id to Digest.md5(bytes)
            }
            override fun uploadUpdate(ref: String, bytes: ByteArray): String? { requests++; nodes.getValue(ref).bytes = bytes; log += ref; return Digest.md5(bytes) }
            override fun createDir(parentRef: String, name: String): String { requests++; return make(name, parentRef, true, "phone") }
            override fun delete(ref: String) { requests++; nodes[ref]?.gone = true; log += ref }
        }
    }

    private val REC = "rec"
    private val ROOM = "room"

    /** The phone: its record's mirror, eusafe's, eubooks' and another app's carry folders, and its agreements. */
    private inner class Phone(val drive: StandInDrive, val withRoom: Boolean = false) {
        val dir: File = tmp.newFolder()
        val safeDir: File = tmp.newFolder(); val booksDir: File = tmp.newFolder(); val weatherDir: File = tmp.newFolder(); val roomDir: File = tmp.newFolder()
        val kept = FileTree(tmp.newFolder())
        val rec = HashMap<String, FileState>(); val suite = HashMap<String, FileState>(); val books = HashMap<String, FileState>(); val room = HashMap<String, FileState>()
        /** The people pass's agreements for the room, and where eusafe keeps that room's collections in its carry folder. */
        val people = HashMap<String, FileState>()
        val withDir: File get() = File(safeDir, "with/${PeoplePass.tag(ROOM)}")
        private val peopleKept = FileTree(tmp.newFolder())
        val leftOut = ArrayList<String>()
        /** eusafe lets eusync carry what it shares through rooms (false: not installed, or its person said no). */
        var sharing = true
        val recordFolder = drive.idOf("record") ?: drive.run { put("record/journal/desk.jsonl", "h\n"); idOf("record")!! }
        val roomFolder = if (withRoom) drive.idOf("shared") ?: drive.run { put("shared/journal/friend.jsonl", "hello\n", by = "friend"); idOf("shared")!! } else null
        val record = drive.at(recordFolder)
        var clock = 1_000_000_000L
        var saved: String? = null
        val ran = mutableListOf<String>()
        var lastPlan: CheapLook.Plan? = null

        private fun look() = CheapLook(drive, CheapLook.Book.parse(saved, "jim"), save = { saved = it.text() }, now = { clock })
        private fun surfaces() = listOfNotNull(
            CheapLook.Surface(REC, recordFolder, true, listOf(
                CheapLook.Part(CheapLook.RECORD) { rec }, CheapLook.Part(CheapLook.VAULT) { suite.filterKeys { VaultPass.isVault(it) } },
                CheapLook.Part(CheapLook.BOOKS) { books }, CheapLook.Part(CheapLook.SUITE) { suite.filterKeys { !VaultPass.isVault(it) } },
            )),
            roomFolder?.let { CheapLook.Surface(ROOM, it, true, listOf(CheapLook.Part(CheapLook.RECORD) { room }, CheapLook.Part(CheapLook.PEOPLE, here = { sharing }) { people })) },
        )

        /** The look every 15 minutes, as the worker makes it. Returns the requests it cost. */
        fun timed(): Int {
            val before = drive.requests
            ran.clear()
            val l = look()
            val plan = l.plan(surfaces()).also { lastPlan = it }
            if (roomFolder != null) journals(l, ROOM, roomDir, drive.at(roomFolder), room, plan.look(ROOM, CheapLook.RECORD))
            if (roomFolder != null) shared(l, plan.look(ROOM, CheapLook.PEOPLE))
            journals(l, REC, dir, record, rec, plan.look(REC, CheapLook.RECORD))
            vault(l, plan.look(REC, CheapLook.VAULT))
            family(l, plan.look(REC, CheapLook.SUITE))
            library(l, plan.look(REC, CheapLook.BOOKS))
            clock += 15 * 60_000L
            return drive.requests - before
        }

        /** eumeter's question while a session runs: has another device written in the journals? */
        fun peek(): Boolean? = look().journalsMoved(surfaces().first())

        /** A sync somebody asked for: every folder looked into, the feed not asked. */
        fun asked() {
            ran.clear()
            val l = look()
            if (roomFolder != null) { journals(l, ROOM, roomDir, drive.at(roomFolder), room, true); shared(l, true) }
            journals(l, REC, dir, record, rec, true); vault(l, true); family(l, true); library(l, true)
            clock += 60_000L
        }

        private fun journals(l: CheapLook, surface: String, here: File, end: Endpoint, state: MutableMap<String, FileState>, far: Boolean) {
            val m = MirrorSync(FileTree(here), end)
            val sent = CheapLook.refs(state, m.syncOnePath(state, "journal/phone.jsonl")?.pushedPaths.orEmpty())
            if (!far) { if (sent.isNotEmpty()) l.done(surface, CheapLook.RECORD, looked = false, ok = false, sent = sent); return }
            ran += if (surface == REC) CheapLook.RECORD else "room"
            val r = m.pullRecentChanges(state, "phone")
            l.done(surface, CheapLook.RECORD, looked = r != null, ok = r != null && r.tookAll && !r.retrySoon,
                took = CheapLook.refs(state, r?.pulledPaths.orEmpty()), sent = sent, behind = r?.listingBehind?.isNotEmpty() == true, dirs = r?.dirs.orEmpty())
        }
        /** What eusafe shares with the people of the room ([PeoplePass]), gated as the worker gates it. */
        private fun shared(l: CheapLook, far: Boolean) {
            if (!sharing) return
            val eusafe = FileTree(safeDir)
            if (!far && !PeoplePass.waiting(eusafe.statAll(), ROOM, people, md5 = eusafe::md5)) return
            ran += CheapLook.PEOPLE
            leftOut.clear()
            val o = PeoplePass.run(eusafe, ROOM, peopleKept, drive.at(roomFolder!!), people, onRefused = { leftOut += it })
            l.done(ROOM, CheapLook.PEOPLE, looked = true, ok = !o.failed && leftOut.isEmpty(), took = CheapLook.refs(people, o.result?.pulledPaths.orEmpty()),
                sent = CheapLook.refs(people, o.result?.pushedPaths.orEmpty()), behind = o.result?.listingBehind?.isNotEmpty() == true, dirs = o.result?.dirs.orEmpty())
        }
        private fun vault(l: CheapLook, far: Boolean) {
            if (!far && VaultPass.waiting(FileTree(safeDir), suite) != true) return
            ran += CheapLook.VAULT
            val o = VaultPass.run(FileTree(safeDir), kept, record, suite)
            l.done(REC, CheapLook.VAULT, looked = true, ok = !o.failed, took = CheapLook.refs(suite, o.result?.pulledPaths.orEmpty()),
                sent = CheapLook.refs(suite, o.result?.pushedPaths.orEmpty()), dirs = o.result?.dirs.orEmpty())
        }
        private fun family(l: CheapLook, far: Boolean) {
            val tree = SuiteTree(mapOf("euweather" to FileTree(weatherDir), "eulock" to PeoplePass.own(FileTree(safeDir))), kept)
            if (!far && !UnderTree(MirrorSync.SUITE_DIR, tree).let { CheapLook.waiting(it.statAll(), suite, md5 = it::md5) }) return
            ran += CheapLook.SUITE
            val o = SuitePass(tree, record, leaveOut = BooksPass::leftOutOfSuite).run(suite)
            l.done(REC, CheapLook.SUITE, looked = true, ok = !o.failed, took = CheapLook.refs(suite, o.result?.pulledPaths.orEmpty()),
                sent = CheapLook.refs(suite, o.result?.pushedPaths.orEmpty()), dirs = o.result?.dirs.orEmpty())
        }
        private fun library(l: CheapLook, far: Boolean) {
            if (!far && !BooksPass.waiting(FileTree(booksDir), books)) return
            ran += CheapLook.BOOKS
            val o = BooksPass.run(FileTree(booksDir), kept, record, books)
            l.done(REC, CheapLook.BOOKS, looked = true, ok = !o.failed && !o.more, took = CheapLook.refs(books, o.pass.result?.pulledPaths.orEmpty()),
                sent = CheapLook.refs(books, o.pass.result?.pushedPaths.orEmpty()), dirs = o.pass.result?.dirs.orEmpty())
        }

        /** What of the record's folder is not on this phone as the folder has it (own journal aside). */
        fun missing(): List<String> = drive.files(recordFolder).filter { (p, text) ->
            p != "journal/phone.jsonl" && here(p).takeIf { it.isFile }?.readText() != text
        }.keys.sorted() + (roomFolder?.let { drive.files(it).filter { (p, text) -> hereInRoom(p).takeIf { f -> f.isFile }?.readText() != text }.keys.sorted().map { p -> "shared:$p" } } ?: emptyList())
        private fun hereInRoom(p: String): File = if (p.startsWith("eusuite/eulock/")) File(withDir, p.removePrefix("eusuite/eulock/")) else File(roomDir, p)
        private fun here(p: String): File = when {
            p.startsWith("eusuite/eulock/") -> File(safeDir, p.removePrefix("eusuite/eulock/"))
            p.startsWith("eusuite/eubooks/") -> File(booksDir, p.removePrefix("eusuite/eubooks/"))
            p.startsWith("eusuite/euweather/") -> File(weatherDir, p.removePrefix("eusuite/euweather/"))
            else -> File(dir, p)
        }

        /** Everything set up, looked at once, and the feed shown to work here: from now on a quiet look is cheap. */
        fun settled(): Phone {
            drive.put("record/journal/desk.jsonl", "h\n")
            drive.put("record/rooms/Gym/journal/desk.jsonl", "g\n")
            drive.put("record/eusuite/eulock/eulock.json", """{"kind":"eulock-vault","keyId":"abc"}""")
            drive.put("record/eusuite/eulock/vault/desk.eulock", "v1\n")
            drive.put("record/eusuite/eubooks/books/a.jsonl", "b1\n")
            drive.put("record/eusuite/euweather/places.json", "w1\n")
            timed()
            drive.put("record/journal/desk.jsonl", "h\none\n")
            if (roomFolder != null) drive.put("shared/journal/friend.jsonl", "hello\nagain\n", by = "friend")
            timed()
            assertEquals(emptyList<String>(), missing())
            return this
        }
    }

    @Test
    fun `a quiet look is one request, whatever is carried`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true).settled()
        repeat(5) {
            val listings = drive.listings
            assertEquals("one request: the changes feed", 1, phone.timed())
            assertEquals("no folder listed", listings, drive.listings)
            assertEquals(emptyList<String>(), phone.ran)
            assertTrue(phone.lastPlan!!.line(), phone.lastPlan!!.line().contains("nothing moved, 1 request(s) | no folder needs looking into"))
        }
    }

    @Test
    fun `what a quiet look cost before, counted - every folder listed every time`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        val before = drive.requests
        phone.asked()
        // record: root, journal/, the other device's journal asked by id, rooms/, the room, its journal/ = 6
        // vault: root, eusuite/, eulock/, vault/ = 4 . family: root, eusuite/, eulock/, vault/, eubooks/, books/, euweather/ = 7
        // books: root, eusuite/, eubooks/, books/ = 4
        assertEquals(listOf(CheapLook.RECORD, CheapLook.VAULT, CheapLook.SUITE, CheapLook.BOOKS), phone.ran)
        assertEquals(6 + 4 + 7 + 4, drive.requests - before)
    }

    @Test
    fun `while a session runs the question is one request, and answers only for another device's journals`() {
        val drive = StandInDrive()
        assertEquals("no token yet: it cannot say", null, Phone(drive).peek())
        val phone = Phone(drive).settled()
        fun ask(): Boolean? { val b = drive.requests; return phone.peek().also { assertEquals("one request", 1, drive.requests - b) } }
        assertEquals(false, ask())
        drive.put("record/eusuite/euweather/places.json", "w2\n")
        assertEquals("another app's file is not a journal", false, ask())
        drive.put("record/journal/desk.jsonl", "h\none\ntwo\n")
        assertEquals(true, ask())
        assertEquals("asked again, it says so again: nothing was settled by asking", true, ask())
        phone.asked()
        assertEquals("taken by the quick sync that followed", false, ask())
        drive.put("record/rooms/Gym/journal/desk.jsonl", "g\nset\n")
        assertEquals("a room's journal inside the record", true, ask())
        phone.timed()
        assertEquals("the timed look finds what it always found", emptyList<String>(), phone.missing())
        assertEquals(listOf(CheapLook.RECORD), phone.ran)
        drive.put("record/journal/new.jsonl", "n\n")
        assertEquals("a device's first journal", true, ask())
        java.io.File(phone.dir, "journal").mkdirs(); java.io.File(phone.dir, "journal/phone.jsonl").writeText("mine\n")
        phone.asked()
        assertEquals("what this device sent is not news", false, ask())
    }

    @Test
    fun `a change wakes only the part it is in`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true).settled()
        fun wakes(what: String, vararg parts: String) {
            phone.timed()
            assertEquals(what, parts.toList(), phone.ran)
            assertEquals(what, emptyList<String>(), phone.missing())
            assertEquals("$what: and then it is quiet again (${phone.lastPlan!!.line()})", 1, phone.timed())
            // (a sync by hand between the cases, so that the belt's own full look does not fall into the next one)
            phone.asked()
        }
        drive.put("record/journal/desk.jsonl", "h\none\ntwo\n"); wakes("the computer's journal", CheapLook.RECORD)
        drive.put("record/rooms/Gym/journal/desk.jsonl", "g\nin the room\n"); wakes("a room in the record", CheapLook.RECORD)
        drive.put("shared/journal/friend.jsonl", "hello\nagain\nand again\n", by = "friend"); wakes("a room with its own storage", "room")
        drive.put("record/eusuite/eulock/vault/desk.eulock", "v1\nv2\n"); wakes("the vault", CheapLook.VAULT)
        drive.put("record/eusuite/eubooks/books/a.jsonl", "b1\nb2\n"); wakes("a book's highlights", CheapLook.BOOKS)
        drive.put("record/eusuite/euweather/places.json", "w2\n"); wakes("another app of the family", CheapLook.SUITE)
        // NEW files, in folders the phone has seen and in folders made a moment ago
        drive.put("record/journal/tablet.jsonl", "t\n"); wakes("a device never seen before", CheapLook.RECORD)
        drive.put("record/eusuite/eubooks/files/new-book.0001", "a new book"); wakes("a new book in a new folder", CheapLook.BOOKS)
        drive.put("record/eusuite/eulock/vault/tablet.eulock", "t1\n"); wakes("a new vault file", CheapLook.VAULT)
    }

    private val CID = "0123456789abcdef0123456789abcdef"

    /**
     * WHAT EUSAFE SHARES WITH THE PEOPLE OF A ROOM (2026-12-22). Until now this pass listed the room's `eusuite/` on
     * every timed look. It is a part of the cheap look like the others: quiet is the one request, a friend's line
     * wakes this pass and no other, and what this phone's eusafe wrote goes at the next look without the feed.
     */
    @Test
    fun `shared collections in a room - quiet costs nothing more, a friend's line wakes only that pass, this phone's own goes at once`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true).settled()
        // the friend's eusafe puts a collection into the room's storage: a new folder, a new file
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 sealed-one\n", by = "friend")
        phone.timed()
        assertEquals(emptyList<String>(), phone.missing())
        assertEquals("ESK1 sealed-one\n", File(phone.withDir, "$CID/friend.eushare").readText())
        phone.asked()
        repeat(3) {
            val listings = drive.listings
            assertEquals("quiet: the one request", 1, phone.timed())
            assertEquals(listings, drive.listings)
            assertEquals(emptyList<String>(), phone.ran)
        }
        // the friend adds a line: this pass, and no other
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 sealed-one\nESK1 sealed-two\n", by = "friend")
        phone.timed()
        assertEquals(listOf(CheapLook.PEOPLE), phone.ran)
        assertEquals(emptyList<String>(), phone.missing())
        assertEquals(1, phone.timed())
        // this phone's eusafe writes its own line: sent at the next look, though the feed said nothing
        File(phone.withDir, CID).mkdirs(); File(phone.withDir, "$CID/phone.eushare").writeText("ESK1 mine\n")
        phone.timed()
        assertEquals(listOf(CheapLook.PEOPLE), phone.ran)
        assertEquals("ESK1 mine\n", drive.text("shared/eusuite/eulock/$CID/phone.eushare"))
        assertEquals("its own upload is in the feed and wakes nothing", 1, phone.timed())
        // (a sync by hand, so that the belt's own full look does not fall into what follows)
        phone.asked()
        // another room's collections, and the room's name file, are not this room's and never count as waiting
        File(phone.safeDir, "with/${PeoplePass.tag("another room")}/$CID").mkdirs()
        File(phone.safeDir, "with/${PeoplePass.tag("another room")}/$CID/phone.eushare").writeText("ESK1 elsewhere\n")
        File(phone.withDir, "room.json").writeText("""{"name":"Flat 3"}""")
        assertEquals(1, phone.timed())
        // a file whose size and time are the agreed ones does not wait; one rewritten does, whatever it holds
        assertTrue(!FileTree(phone.safeDir).let { PeoplePass.waiting(it.statAll(), "room", phone.people, md5 = it::md5) })
        File(phone.withDir, "$CID/phone.eushare").writeText("ESK1 mine\nESK1 more\n")
        assertTrue(PeoplePass.waiting(FileTree(phone.safeDir).statAll(), "room", phone.people))
        assertTrue("an eusafe that does not answer counts as waiting", PeoplePass.waiting(null, "room", phone.people))
    }

    /**
     * NOTHING WEAKER THAN BEFORE. What a room holds past what a pass brings in ([PeoplePass]'s bounds) was looked at
     * again on every look. A look that left something where it is stays owed, so it still is; and a feed that hides
     * what the friend wrote is found out at the belt, for this pass as for the others.
     */
    @Test
    fun `shared collections - what was left where it is keeps every look a full one, and a hiding feed is found out at the belt`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true).settled()
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 one\n", by = "friend")
        phone.timed(); phone.asked()
        assertEquals(1, phone.timed())
        drive.hideForeign = true
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 one\nESK1 hidden\n", by = "friend")
        var waited = 0
        while (phone.missing().isNotEmpty()) { phone.timed(); waited++; assertTrue("never past the belt", waited <= CheapLook.BELT_LOOKS) }
        phone.timed()
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 one\nESK1 hidden\nESK1 again\n", by = "friend")
        phone.timed()
        assertEquals("no longer relied on: taken at the very next look", emptyList<String>(), phone.missing())
        drive.hideForeign = false

        // more files in one collection than a pass brings in: the rest is left, said, and looked at again every time
        val drive2 = StandInDrive(); val phone2 = Phone(drive2, withRoom = true).settled()
        for (i in 0 until PeoplePass.MAX_FILES + 5) drive2.put("shared/eusuite/eulock/$CID/dev%04d.eushare".format(i), "ESK1 $i\n", by = "friend")
        phone2.timed()
        assertEquals(PeoplePass.MAX_FILES, File(phone2.withDir, CID).listFiles()!!.size)
        assertTrue(phone2.leftOut.toString(), phone2.leftOut.any { it.contains("not brought in") })
        repeat(3) {
            phone2.timed()
            assertTrue("still looked into, as before the cheap look: ${phone2.lastPlan!!.kind(ROOM, CheapLook.PEOPLE)}", CheapLook.PEOPLE in phone2.ran)
            assertTrue(phone2.lastPlan!!.kind(ROOM, CheapLook.PEOPLE).contains("still owed"))
        }
    }

    /**
     * A PART THAT CARRIES NOTHING HERE (2026-12-22). A room with its own storage on a device where eusafe shares nothing
     * through rooms: the look's line named "people" among the folders looked into on every look, though none was. It
     * says "not carried here" now, the quiet look reads as quiet, and what moved meanwhile is owed for the day eusafe
     * does share: its first look then is a full one.
     */
    @Test
    fun `a part that carries nothing here is not named among the folders looked into, and what moved meanwhile is owed`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true)
        phone.sharing = false
        phone.settled()
        repeat(3) {
            assertEquals(1, phone.timed())
            assertTrue(phone.lastPlan!!.line(), phone.lastPlan!!.line().endsWith("no folder needs looking into"))
            assertEquals(CheapLook.NOT_HERE, phone.lastPlan!!.kind(ROOM, CheapLook.PEOPLE))
        }
        // a friend's collection arrives in the room's storage: nothing is fetched here, and the line still names no folder of it
        drive.put("shared/eusuite/eulock/$CID/friend.eushare", "ESK1 sealed-one\n", by = "friend")
        phone.timed()
        assertTrue(phone.lastPlan!!.line(), !phone.lastPlan!!.line().contains("people"))
        assertEquals(emptyList<String>(), phone.ran)
        assertTrue(!File(phone.withDir, "$CID/friend.eushare").exists())
        assertEquals(1, phone.timed())
        // eusafe's person says yes: the very next look is a full one of that part, and takes it
        phone.sharing = true
        phone.timed()
        assertEquals(listOf(CheapLook.PEOPLE), phone.ran)
        assertEquals("ESK1 sealed-one\n", File(phone.withDir, "$CID/friend.eushare").readText())
        assertEquals("and quiet again", 1, phone.timed())
    }

    @Test
    fun `what the phone itself sends wakes nothing, and goes without a look`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        File(phone.dir, "journal").mkdirs(); File(phone.dir, "journal/phone.jsonl").writeText("mine\n")
        phone.timed()
        assertEquals("mine\n", drive.text("record/journal/phone.jsonl"))
        assertEquals("sent without looking into any folder for others", emptyList<String>(), phone.ran)
        assertEquals("its own upload is in the feed and wakes nothing", 1, phone.timed())
        // a vault change made on this phone goes at the next look, no feed needed
        File(phone.safeDir, "vault").mkdirs(); File(phone.safeDir, "vault/phone.eulock").writeText("p1\n")
        phone.timed()
        assertEquals(listOf(CheapLook.VAULT), phone.ran)
        assertEquals("p1\n", drive.text("record/eusuite/eulock/vault/phone.eulock"))
        assertEquals(1, phone.timed())
    }

    @Test
    fun `a feed that has shown nothing yet is not relied on`() {
        val drive = StandInDrive(); val phone = Phone(drive)
        drive.put("record/journal/desk.jsonl", "h\n")
        phone.timed()
        // nothing has ever come from another device through the feed: every look is a full one, at today's cost + 1
        repeat(3) {
            phone.timed()
            assertTrue(phone.ran.toString(), CheapLook.RECORD in phone.ran)
            assertTrue(phone.lastPlan!!.kind(REC, CheapLook.RECORD), phone.lastPlan!!.kind(REC, CheapLook.RECORD).contains("has not yet shown a change from another device"))
        }
        drive.put("record/journal/desk.jsonl", "h\none\n")
        phone.timed()
        assertEquals("shown once: relied on", 1, phone.timed())
    }

    @Test
    fun `a feed that does not show what another device wrote is found out and no longer relied on`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        assertEquals(1, phone.timed())
        drive.hideForeign = true
        drive.put("record/journal/desk.jsonl", "h\none\nhidden\n")
        var waited = 0
        while (phone.missing().isNotEmpty() || waited == 0) { phone.timed(); waited++; assertTrue("never past the belt", waited <= CheapLook.BELT_LOOKS) }
        assertEquals("the belt's full look took it", emptyList<String>(), phone.missing())
        // the next answer of the feed does not have it: from here every look is a full one
        phone.timed()
        drive.put("record/journal/desk.jsonl", "h\none\nhidden\nagain\n")
        phone.timed()
        assertEquals("taken at the very next look", emptyList<String>(), phone.missing())
        assertTrue(phone.lastPlan!!.kind(REC, CheapLook.RECORD), phone.lastPlan!!.kind(REC, CheapLook.RECORD).contains("did not show a change here"))
        // the feed works again: relied on only after it has shown three changes from another device
        drive.hideForeign = false
        for (i in 1..CheapLook.DOUBT_AFTER_MISS) {
            drive.put("record/journal/desk.jsonl", "h\none\nhidden\nagain\n$i\n")
            assertTrue("still full looks", phone.timed() > 1)
        }
        phone.timed()
        assertEquals(1, phone.timed())
    }

    @Test
    fun `a refused token, more than is read, and a feed that cannot be asked all fall back to looking`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        assertEquals(1, phone.timed())
        drive.put("record/journal/desk.jsonl", "h\none\nwhile the token was lost\n")
        drive.refuseToken = true
        phone.timed()
        assertTrue(phone.lastPlan!!.line(), phone.lastPlan!!.line().contains("REFUSED"))
        assertEquals(listOf(CheapLook.RECORD, CheapLook.VAULT, CheapLook.SUITE, CheapLook.BOOKS), phone.ran)
        assertEquals(emptyList<String>(), phone.missing())
        assertEquals("a new token, and quiet again", 1, phone.timed())

        drive.readAtMost = 2
        for (i in 1..4) drive.put("record/eusuite/eubooks/files/big.000$i", "piece $i")
        phone.timed()
        assertTrue(phone.lastPlan!!.line(), phone.lastPlan!!.line().contains("more moved than it is read for"))
        assertEquals(emptyList<String>(), phone.missing())
        drive.readAtMost = 3000
        assertEquals(1, phone.timed())

        // a book kept for another account is never used, and one that cannot be read starts again
        assertEquals(null, CheapLook.Book.parse(phone.saved, "somebody else").token)
        assertTrue(CheapLook.Book.parse(phone.saved, "jim").token != null)
        assertEquals(null, CheapLook.Book.parse("not json", "jim").token)
    }

    @Test
    fun `a look the feed asked for that fails stays owed until it has gone well`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        drive.put("record/journal/desk.jsonl", "h\none\nowed\n")
        drive.failDownloads = true
        phone.timed()
        assertEquals(listOf("journal/desk.jsonl"), phone.missing())
        // the token has moved on and the feed says nothing more about it: the look is owed all the same
        phone.timed()
        assertEquals(listOf(CheapLook.RECORD), phone.ran)
        assertTrue(phone.lastPlan!!.kind(REC, CheapLook.RECORD), phone.lastPlan!!.kind(REC, CheapLook.RECORD).contains("still owed"))
        drive.failDownloads = false
        phone.timed()
        assertEquals(emptyList<String>(), phone.missing())
        assertEquals(1, phone.timed())
    }

    @Test
    fun `the belt - a full look every eighth look at the latest, and after two hours whatever the count`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        val costs = (1..16).map { phone.timed() }
        assertEquals("seven cheap looks, then the full one", listOf(1, 1, 1, 1, 1, 1, 1), costs.take(7))
        assertTrue("the eighth looks in every folder", costs[7] > 1)
        assertEquals(listOf(1, 1, 1, 1, 1, 1, 1), costs.subList(8, 15))
        assertTrue(costs[15] > 1)
        // a phone that slept: the next look after two hours is a full one though few were counted
        phone.timed(); phone.clock += CheapLook.BELT_MS
        assertTrue(phone.timed() > 1)
        assertTrue(phone.lastPlan!!.kind(REC, CheapLook.VAULT), phone.lastPlan!!.kind(REC, CheapLook.VAULT).contains("every 8 looks or 2 hours"))
    }

    @Test
    fun `a sync somebody asked for looks in every folder and the feed is checked against what it took`() {
        val drive = StandInDrive(); val phone = Phone(drive).settled()
        drive.put("record/journal/desk.jsonl", "h\none\ntaken by a press\n")
        val asks = drive.feedAsks
        phone.asked()
        assertEquals("the feed is not asked", asks, drive.feedAsks)
        assertEquals(emptyList<String>(), phone.missing())
        // the next timed look finds that change in the feed, already taken: nothing to do, and the feed stays trusted
        assertEquals(1, phone.timed())
        assertEquals(1, phone.timed())
    }

    /**
     * SIXTY MIXED ROUNDS. Other devices write journals, room journals, vault files, books and another app's files,
     * new and old; the phone writes too; and the feed lets the phone down in every way there is a switch for. Whatever
     * happens, nothing in the folder stays untaken on the phone for longer than the belt (plus the round a failed
     * fetch costs).
     */
    @Test
    fun `sixty mixed rounds never leave something untaken past the belt`() {
        val drive = StandInDrive(); val phone = Phone(drive, withRoom = true).settled()
        val rnd = java.util.Random(20261221)
        val since = HashMap<String, Int>()
        var quietRounds = 0
        for (round in 1..60) {
            drive.hideForeign = round in 20..27
            drive.feedBehind = round in 33..34 || rnd.nextInt(12) == 0
            drive.failDownloads = round == 41 || round == 52
            if (round == 45) drive.refuseToken = true
            drive.readAtMost = if (round == 48) 0 else 3000
            var wrote = false
            repeat(rnd.nextInt(3)) {
                wrote = true
                when (rnd.nextInt(10)) {
                    0, 1 -> drive.put("record/journal/desk.jsonl", (drive.text("record/journal/desk.jsonl") ?: "") + "r$round\n")
                    2 -> drive.put("record/rooms/Gym/journal/desk.jsonl", (drive.text("record/rooms/Gym/journal/desk.jsonl") ?: "") + "r$round\n")
                    3 -> drive.put("shared/journal/friend.jsonl", (drive.text("shared/journal/friend.jsonl") ?: "") + "r$round\n", by = "friend")
                    4 -> drive.put("record/eusuite/eulock/vault/desk.eulock", (drive.text("record/eusuite/eulock/vault/desk.eulock") ?: "") + "r$round\n")
                    5 -> drive.put("record/eusuite/eubooks/books/a.jsonl", (drive.text("record/eusuite/eubooks/books/a.jsonl") ?: "") + "r$round\n")
                    6 -> drive.put("record/eusuite/eubooks/files/book$round.0001", "book of round $round")
                    7 -> drive.put("record/eusuite/euweather/places.json", "w$round\n")
                    8 -> drive.put("shared/eusuite/eulock/$CID/friend.eushare", (drive.text("shared/eusuite/eulock/$CID/friend.eushare") ?: "") + "ESK1 r$round\n", by = "friend")
                    else -> drive.put("record/journal/dev$round.jsonl", "new device $round\n")
                }
            }
            if (rnd.nextInt(5) == 0) { File(phone.dir, "journal").mkdirs(); File(phone.dir, "journal/phone.jsonl").appendText("p$round\n") }
            if (rnd.nextInt(10) == 0) phone.asked()
            val cost = phone.timed()
            if (!wrote && cost == 1) quietRounds++
            val missing = phone.missing()
            since.keys.retainAll(missing.toSet())
            for (p in missing) {
                val from = since.getOrPut(p) { round }
                assertTrue("round $round: $p untaken since round $from (${phone.lastPlan!!.line()})", round - from <= CheapLook.BELT_LOOKS + 1)
            }
            assertEquals("what the phone wrote is in the folder", File(phone.dir, "journal/phone.jsonl").takeIf { it.isFile }?.readText(), drive.text("record/journal/phone.jsonl"))
        }
        drive.hideForeign = false; drive.feedBehind = false; drive.failDownloads = false
        repeat(CheapLook.BELT_LOOKS + 1) { phone.timed() }
        assertEquals("in the end everything is here", emptyList<String>(), phone.missing())
        assertTrue("some rounds were the one small request ($quietRounds)", quietRounds > 0)
    }
}
