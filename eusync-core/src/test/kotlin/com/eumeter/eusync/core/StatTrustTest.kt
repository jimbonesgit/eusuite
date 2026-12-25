package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * SAME SIZE, SAME TIME IS NOT ALWAYS "UNCHANGED" ([StatTrust], 2026-12-23).
 *
 * Found by a run of eusafe's tests: eusync brought a file, eusafe wrote another of the same length over it in the
 * same millisecond, and eusync, comparing size and time, never sent it. The rule under test: a recorded size and
 * time is believed only when the file's time is safely older than the moment eusync looked; otherwise the file is
 * read once more, and believed from then on.
 *
 * Made-up files in temp folders; the "storage" is a map in memory. The clock is the test's, so that "the same
 * millisecond" and "a minute later" are exact.
 */
class StatTrustTest {

    private lateinit var top: File
    private lateinit var dir: File
    private val mem = PersistedFastPathTest.MemEndpointForPersist()
    private var uploads = 0
    private var downloads = 0
    private val remote = object : Endpoint by mem {
        override fun list(dirRef: String) = mem.list(dirRef).also { lists++ }
        override fun download(ref: String) = mem.download(ref).also { downloads++ }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = mem.uploadNew(dirRef, name, bytes).also { uploads++ }
        override fun uploadUpdate(ref: String, bytes: ByteArray) = mem.uploadUpdate(ref, bytes).also { uploads++ }
    }
    private var state = mutableMapOf<String, FileState>()
    private var clock = 0L
    /** Files loaded whole ([LocalTree.read]) and files hashed as a stream ([LocalTree.md5]). */
    private val reads = mutableListOf<String>()
    private val hashes = mutableListOf<String>()
    private val opened get() = reads + hashes
    private fun quiet() { reads.clear(); hashes.clear() }
    private var lists = 0

    @Before fun setUp() { top = Files.createTempDirectory("eusync-stat-trust").toFile(); dir = File(top, "record").apply { mkdirs() } }
    @After fun tearDown() { top.deleteRecursively() }

    /** A time with milliseconds in it: a clock that keeps them. */
    private val t = 1_780_000_000_123L
    /** A time on a whole pair of seconds: what FAT keeps, and what a phone's storage may hand out. */
    private val coarse = 1_780_000_000_000L

    private fun tree(d: File = dir): LocalTree {
        val inner = FileTree(d)
        return object : LocalTree by inner {
            override fun read(relpath: String): ByteArray? { reads += relpath; return inner.read(relpath) }
            override fun md5(relpath: String): String? { hashes += relpath; return inner.md5(relpath) }
            // (by-delegation would take the interface's own statAll, which is the same thing: one stat per file)
            override fun statAll(): Map<String, String>? = inner.statAll()
        }
    }
    private fun mirror(d: File = dir) = MirrorSync(tree(d), remote, now = { clock })
    private fun put(name: String, text: String, time: Long, d: File = dir) {
        val f = File(d, name); f.parentFile.mkdirs(); f.writeText(text)
        assertTrue(f.setLastModified(time))
        assumeTrue("this folder's storage does not keep a file's time as it is set", f.lastModified() == time)
    }
    private fun far(name: String) = mem.files[name]?.let { String(it) }

    // ── A rewrite of the same length, in the same tick as the look ────────────────────────────────────────────

    @Test fun `the same length in the same millisecond after a look is still sent - the ordinary run`() {
        put("note.txt", "first", t)
        clock = t + 5
        assertEquals(1, mirror().pushLocalChanges(state)!!.pushed)
        put("note.txt", "SECND", t)
        clock = t + 60_000
        val r = mirror().pushLocalChanges(state)!!
        assertEquals("the second text is sent", "SECND", far("note.txt"))
        assertEquals(listOf("note.txt"), r.pushedPaths)
    }

    @Test fun `the same length in the same millisecond after a look is still sent - the walk`() {
        put("note.txt", "first", t)
        clock = t + 5
        mirror().sync(state)
        put("note.txt", "SECND", t)
        clock = t + 60_000
        val r = mirror().sync(state)
        assertEquals("SECND", far("note.txt"))
        assertEquals(0, r.conflicts)
    }

    @Test fun `the same length in the same millisecond is not skipped by the whole-run signature`() {
        put("note.txt", "first", t)
        clock = t + 5
        val sig = mirror().sync(state).signature
        put("note.txt", "SECND", t)
        clock = t + 60_000
        val r = mirror().sync(state, priorSignature = sig)
        assertFalse("size and time are as they were, and still the run is not skipped", r.skipped)
        assertEquals("SECND", far("note.txt"))
    }

    @Test fun `the same length in the same millisecond is still sent - one named file, and the desktop's question`() {
        put("background.jpg", "first", t)
        clock = t + 5
        assertEquals(1, mirror().syncOnePath(state, "background.jpg")!!.pushed)
        put("background.jpg", "SECND", t)
        clock = t + 60_000
        // what eusync-desktop's quick pass asks before it calls syncOnePath at all
        assertFalse(StatTrust.trusted(state["background.jpg"], tree().stat("background.jpg"), clock, "background.jpg"))
        assertEquals(1, mirror().syncOnePath(state, "background.jpg")!!.pushed)
        assertEquals("SECND", far("background.jpg"))
    }

    // ── What eusync wrote itself ──────────────────────────────────────────────────────────────────────────────

    @Test fun `a file rewritten in the tick eusync brought it is sent - the ordinary run, the walk and the quick pull`() {
        for (how in listOf("ordinary", "walk", "signature")) {
            state = mutableMapOf(); mem.files.clear(); dir.deleteRecursively(); dir.mkdirs()
            mem.files["hand-over.txt"] = "theirs".toByteArray()
            clock = System.currentTimeMillis()
            val first = mirror().sync(state)
            assertEquals(how, 1, first.pulled)
            val brought = File(dir, "hand-over.txt").lastModified()
            put("hand-over.txt", "MINE!!", brought)
            clock = brought + 60_000
            when (how) {
                "ordinary" -> mirror().pushLocalChanges(state)
                "walk" -> mirror().sync(state)
                else -> mirror().sync(state, priorSignature = first.signature)
            }
            assertEquals("$how: what the app wrote over what eusync brought is sent", "MINE!!", far("hand-over.txt"))
        }
        // the quick pull (another device's journal), then the same answer written over it
        state = mutableMapOf(); mem.files.clear(); dir.deleteRecursively(); dir.mkdirs()
        mem.files["journal/other.jsonl"] = "{\"a\":1}\n".toByteArray()
        clock = System.currentTimeMillis()
        assertEquals(1, mirror().pullRecentChanges(state, "me")!!.pulled)
        val brought = File(dir, "journal/other.jsonl").lastModified()
        put("journal/other.jsonl", "{\"a\":2}\n", brought)
        clock = brought + 60_000
        mirror().pushLocalChanges(state)
        assertEquals("{\"a\":2}\n", far("journal/other.jsonl"))
    }

    // ── Storage that keeps whole seconds, or pairs of them ────────────────────────────────────────────────────

    @Test fun `with times kept to two seconds a rewrite a second and a half after the look is still sent`() {
        put("note.txt", "first", coarse)
        clock = coarse + 400
        assertEquals(1, mirror().pushLocalChanges(state)!!.pushed)
        // written again at coarse + 1900: on such storage its time is still `coarse`
        put("note.txt", "SECND", coarse)
        clock = coarse + 60_000
        mirror().pushLocalChanges(state)
        assertEquals("SECND", far("note.txt"))
    }

    @Test fun `with times kept to two seconds a look made within the same pair of seconds is not believed, a later one is`() {
        put("note.txt", "first", coarse)
        clock = coarse + 1_500
        mirror().pushLocalChanges(state)
        assertFalse("1.5 s after a time on a whole second: not believed", StatTrust.trusted(state["note.txt"], tree().stat("note.txt"), coarse + 60_000, "note.txt"))
        clock = coarse + 60_000
        quiet()
        mirror().pushLocalChanges(state)
        assertEquals("read once more", listOf("note.txt"), opened)
        assertTrue("and believed after it", StatTrust.trusted(state["note.txt"], tree().stat("note.txt"), coarse + 120_000, "note.txt"))
        // the same 1.5 s after a time that has milliseconds in it is enough
        put("fine.txt", "first", t)
        clock = t + 1_500
        mirror().pushLocalChanges(state)
        assertTrue(StatTrust.trusted(state["fine.txt"], tree().stat("fine.txt"), t + 60_000, "fine.txt"))
    }

    // ── The cost: read once, then never; nothing sent that did not change ─────────────────────────────────────

    @Test fun `an unchanged file is read at most once more, then believed, and never sent again`() {
        put("a.txt", "one", t); put("notes/b.txt", "two", t)
        clock = t + 5
        mirror().pushLocalChanges(state)
        assertEquals(2, uploads)
        // looked at within the files' own tick: the next look hashes them, once
        clock = t + 60_000; quiet()
        val second = mirror().pushLocalChanges(state)!!
        assertEquals(setOf("a.txt", "notes/b.txt"), opened.toSet()); assertEquals(2, opened.size)
        assertEquals(0, second.pushed); assertEquals(2, uploads)
        // and from then on no look opens them: the ordinary run, the walk, the walk's skip
        clock = t + 120_000; quiet()
        mirror().pushLocalChanges(state)
        val walk = mirror().sync(state)
        val skip = mirror().sync(state, priorSignature = walk.signature)
        assertTrue(skip.skipped)
        assertEquals(emptyList<String>(), opened)
        assertEquals("nothing was sent again", 2, uploads); assertEquals(0, downloads)
        assertEquals(0, walk.pushed + walk.pulled + walk.conflicts + walk.deleted)
    }

    @Test fun `a file older than the look by more than a tick is believed at once`() {
        put("a.txt", "one", t)
        clock = t + 60_000
        mirror().pushLocalChanges(state)
        clock = t + 120_000; quiet()
        mirror().pushLocalChanges(state); mirror().sync(state)
        assertEquals(emptyList<String>(), opened)
        assertEquals(1, uploads)
    }

    @Test fun `agreements from before the rule are read once, sent never, then believed`() {
        put("a.txt", "one", t); put("b.txt", "two", t)
        clock = t + 60_000
        mirror().pushLocalChanges(state)
        // as an older eusync saved them: no moment of the look
        state = state.mapValuesTo(mutableMapOf()) { (_, v) -> FileState(v.ref, v.remoteSig, v.localMd5, v.localStat, statAt = StatTrust.BEFORE) }
        clock = t + 120_000; quiet()
        val r = mirror().pushLocalChanges(state)!!
        assertEquals(2, opened.size); assertEquals(0, r.pushed); assertEquals(2, uploads)
        clock = t + 180_000; quiet()
        mirror().pushLocalChanges(state); mirror().sync(state)
        assertEquals(emptyList<String>(), opened); assertEquals(2, uploads); assertEquals(0, downloads)
        // the same through the walk alone
        state = state.mapValuesTo(mutableMapOf()) { (_, v) -> FileState(v.ref, v.remoteSig, v.localMd5, v.localStat, statAt = StatTrust.BEFORE) }
        clock = t + 240_000; quiet()
        mirror().sync(state)
        assertEquals(2, opened.size)
        clock = t + 300_000; quiet()
        mirror().sync(state)
        assertEquals(emptyList<String>(), opened); assertEquals(2, uploads); assertEquals(0, downloads)
    }

    @Test fun `what eusync brought is read once more and never sent back - two devices, nothing goes round`() {
        val other = File(top, "other").apply { mkdirs() }
        val otherState = mutableMapOf<String, FileState>()
        put("a.txt", "one", t)
        clock = t + 5
        mirror().sync(state)
        clock = System.currentTimeMillis()
        assertEquals(1, MirrorSync(tree(other), remote, now = { clock }).sync(otherState).pulled)
        assertEquals(1, uploads); assertEquals(1, downloads)
        val readsPerRound = mutableListOf<Int>()
        repeat(4) {
            clock += 60_000; quiet()
            for ((d, s) in listOf(dir to state, other to otherState)) {
                val m = MirrorSync(tree(d), remote, now = { clock })
                val p = m.pushLocalChanges(s)!!
                val w = m.sync(s)
                assertEquals(0, p.pushed + w.pushed + w.pulled + w.conflicts + w.deleted)
            }
            readsPerRound += opened.size
        }
        assertEquals("one upload and one download, ever", 1 to 1, uploads to downloads)
        assertEquals("each side hashes its copy once, in the first round only", listOf(2, 0, 0, 0), readsPerRound)
        assertEquals("one", File(other, "a.txt").readText())
    }

    // ── A time that is no time, a time ahead, a clock set back ────────────────────────────────────────────────

    @Test fun `a time ahead of the clock is believed while it stays ahead, and a clock set back is not believed`() {
        val known = FileState("r", "s", "m", "5:${t + 3_600_000}", statAt = t)
        assertTrue("an hour ahead: a write now could not carry it", StatTrust.trusted(known, known.localStat, t + 10, "a.txt"))
        assertFalse("the clock has reached it", StatTrust.trusted(known, known.localStat, t + 3_600_000, "a.txt"))
        assertFalse("and passed it: read once more", StatTrust.trusted(known, known.localStat, t + 7_200_000, "a.txt"))
        assertTrue(StatTrust.trusted(known.copy(statAt = t + 7_200_000), known.localStat, t + 7_200_001, "a.txt"))
        val old = FileState("r", "s", "m", "5:$t", statAt = t + 60_000)
        assertTrue(StatTrust.trusted(old, old.localStat, t + 60_000, "a.txt"))
        assertFalse("the clock went back behind the look", StatTrust.trusted(old, old.localStat, t + 50_000, "a.txt"))
        assertTrue("a piece of a lent file has no time: as before", StatTrust.trusted(FileState("r", "s", "m", "5:0"), "5:0", t, "a.txt"))
        assertFalse("another size", StatTrust.trusted(old, "6:$t", t + 60_000, "a.txt"))
        assertFalse("no agreement", StatTrust.trusted(null, "5:$t", t + 60_000, "a.txt"))
    }

    // ── "Does something wait here?" (the cheap look, and what eusafe is told) ─────────────────────────────────

    @Test fun `the question whether something waits hashes a file it cannot believe, and says yes when it was rewritten`() {
        put("eusuite/euweather/places.json", "first", t)
        clock = t + 5
        val carried = MirrorSync(tree(), remote, scope = MirrorSync.SUITE_DIR, carry = true, now = { clock })
        carried.sync(state)
        val look = tree()
        fun waits(at: Long, read: Boolean = true) =
            if (read) CheapLook.waiting(look.statAll(), state, now = at, md5 = look::md5) else CheapLook.waiting(look.statAll(), state, now = at)
        quiet()
        assertFalse("sent: nothing waits", waits(t + 60_000))
        assertEquals("known by reading it, the look having been inside the file's own tick", 1, opened.size)
        assertTrue("asked without a way to read: counts as waiting, and its pass runs", waits(t + 60_000, read = false))
        // rewritten, same length, same millisecond: it waits
        put("eusuite/euweather/places.json", "SECND", t)
        assertTrue(waits(t + 60_000))
        clock = t + 60_000
        carried.sync(state)
        assertEquals("SECND", far("eusuite/euweather/places.json"))
        // looked at a minute after its time: believed, and the question opens nothing
        quiet()
        assertFalse(waits(t + 120_000))
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `after a family pass what it brought is believed where its tick has passed`() {
        val app = File(top, "euweather").apply { mkdirs() }
        val kept = FileTree(File(top, "kept").apply { mkdirs() })
        mem.files["eusuite/euweather/places.json"] = "theirs".toByteArray()
        // (the family pass's clock runs ten seconds ahead of the files it writes: their tick has passed when it ends)
        val pass = { SuitePass(SuiteTree(mapOf("euweather" to FileTree(app)), kept), remote, now = { System.currentTimeMillis() + 10_000 }).run(state) }
        assertEquals(1, pass().result!!.pulled)
        val suite = UnderTree(MirrorSync.SUITE_DIR, SuiteTree(mapOf("euweather" to tree(app)), kept))
        quiet()
        assertFalse(CheapLook.waiting(suite.statAll(), state, now = System.currentTimeMillis() + 20_000, md5 = suite::md5))
        assertEquals("the pass looked once more itself: the question opens nothing", emptyList<String>(), opened)
        // and another pass moves nothing
        val again = pass()
        assertEquals(0, again.result!!.pulled + again.result!!.pushed); assertEquals(0, uploads); assertEquals(1, downloads)
    }

    /** What eusafe's hand-over did, at eusync's level: the app writes its answer over the file the moment it lands. */
    @Test fun `an app that answers in the very tick a family pass brought its file is heard`() {
        val app = File(top, "euweather").apply { mkdirs() }
        val kept = FileTree(File(top, "kept").apply { mkdirs() })
        mem.files["eusuite/euweather/places.json"] = "theirs".toByteArray()
        val inner = FileTree(app)
        val answering = object : LocalTree by inner {
            override fun statAll(): Map<String, String>? = inner.statAll()
            override fun write(relpath: String, bytes: ByteArray) {
                inner.write(relpath, bytes)
                val f = File(app, relpath); val time = f.lastModified()
                f.writeText("MINE!!"); f.setLastModified(time)
            }
        }
        val pass = { SuitePass(SuiteTree(mapOf("euweather" to answering as LocalTree), kept), remote).run(state) }
        assertEquals(1, pass().result!!.pulled)
        assertEquals("theirs", far("eusuite/euweather/places.json"))
        val suite = UnderTree(MirrorSync.SUITE_DIR, SuiteTree(mapOf("euweather" to tree(app)), kept))
        assertTrue("same size, same time, and it waits", CheapLook.waiting(suite.statAll(), state, md5 = suite::md5))
        val next = pass()
        assertEquals(listOf("eusuite/euweather/places.json"), next.result!!.pushedPaths)
        assertEquals("MINE!!", far("eusuite/euweather/places.json"))
        assertEquals(0, next.result!!.conflicts)
    }

    // ── Memory: compared by a streamed hash against the agreed hash, never loaded ─────────────────────────────

    @Test fun `a stream is hashed sixty-four kilobytes at a time, whatever its length`() {
        val length = 300L * 1024 * 1024
        var given = 0L; var most = 0
        val made = object : java.io.InputStream() {
            override fun read(): Int = throw AssertionError("one byte at a time")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (given >= length) return -1
                most = maxOf(most, len, b.size)
                val n = minOf(len.toLong(), length - given).toInt()
                java.util.Arrays.fill(b, off, off + n, (given / 4096 % 251).toByte())
                given += n
                return n
            }
        }
        Digest.md5(made)
        assertEquals(length, given)
        assertTrue("never asked for more than its buffer: $most", most <= Digest.BUFFER)
        val sample = ByteArray(200_000) { (it % 251).toByte() }
        assertEquals(Digest.md5(sample), Digest.md5(sample.inputStream()))
    }

    @Test fun `a large file that cannot be believed yet is hashed as a stream and never loaded - every path`() {
        val big = File(dir, "audio/long.wav").apply { parentFile.mkdirs() }
        big.outputStream().use { o -> val block = ByteArray(1 shl 20) { (it % 253).toByte() }; repeat(24) { o.write(block) } }
        assertTrue(big.setLastModified(t)); assumeTrue(big.lastModified() == t)
        clock = t + 5
        val first = mirror().sync(state)
        assertEquals(1, first.pushed)
        for (how in listOf("ordinary", "walk", "signature", "question")) {
            // back to "looked at inside its own tick", for each path in turn
            state["audio/long.wav"] = state.getValue("audio/long.wav").copy(statAt = t + 5)
            clock = t + 60_000; quiet()
            when (how) {
                "ordinary" -> mirror().pushLocalChanges(state)
                "walk" -> mirror().sync(state)
                "signature" -> assertTrue(mirror().sync(state, priorSignature = first.signature).skipped)
                else -> tree().let { assertFalse(CheapLook.waiting(it.statAll(), state, now = clock, md5 = it::md5)) }
            }
            assertEquals("$how: hashed once", listOf("audio/long.wav"), hashes)
            assertEquals("$how: never loaded", emptyList<String>(), reads)
        }
        assertEquals("and never sent again", 1, uploads)
    }

    // ── The first look after the update ──────────────────────────────────────────────────────────────────────

    /** A file of [size] bytes that takes no room and no time to make. */
    private fun hollow(f: File, size: Long) { f.parentFile.mkdirs(); java.io.RandomAccessFile(f, "rw").use { it.setLength(size) }; f.setLastModified(t) }

    /** A record of a realistic shape, with agreements as an older eusync saved them (no moment of the look). */
    private fun oldRecord(): Int {
        hollow(File(dir, "data.json"), 12L * 1024 * 1024)
        repeat(300) { File(dir, "journal").mkdirs(); File(dir, "journal/w%03d.jsonl".format(it)).apply { writeBytes(ByteArray(40_000) { 'j'.code.toByte() }); setLastModified(t) } }
        repeat(50) { hollow(File(dir, "audio/r%02d.m4a".format(it)), 800_000) }
        repeat(20) { hollow(File(dir, "pictures/p%02d.jpg".format(it)), 300_000) }
        repeat(300) { File(dir, "cabinets/Notes").mkdirs(); File(dir, "cabinets/Notes/n%03d.md".format(it)).apply { writeText("a note $it"); setLastModified(t) } }
        repeat(500) { File(dir, "settings").mkdirs(); File(dir, "settings/s%03d.json".format(it)).apply { writeText("{\"n\":$it,\"pad\":\"" + "x".repeat(2000) + "\"}"); setLastModified(t) } }
        val inner = FileTree(dir)
        for ((p, stat) in inner.statAll()!!) {
            // the agreed hash is the true one only where the file is to be read: anything else, read, would not match
            val md5 = if (p.startsWith("settings/")) inner.md5(p)!! else "never-read"
            state[p] = FileState("mem:$p", "sig", md5, stat, statAt = StatTrust.BEFORE)
        }
        return state.size
    }

    @Test fun `the first look after the update reads the small files that are rewritten in place, and nothing else`() {
        assertEquals(1171, oldRecord())
        clock = t + 30L * 24 * 3_600_000
        val started = System.nanoTime()
        val r = mirror().pushLocalChanges(state)!!
        val ms = (System.nanoTime() - started) / 1_000_000
        println("first look after the update: 1171 files (12 MB record, 300 journals, 70 recordings and pictures, 300 notes, 500 small files) in $ms ms; " +
            "${hashes.size} files hashed (${hashes.sumOf { File(dir, it).length() } / 1024} KB), ${reads.size} loaded, $lists listings, $uploads uploads")
        assertEquals("the 500 small files, each hashed once", 500, hashes.size)
        assertTrue(hashes.all { it.startsWith("settings/") })
        assertEquals("nothing loaded whole", emptyList<String>(), reads)
        assertEquals("nothing sent, nothing asked of the storage", 0 to 0, uploads to lists)
        assertEquals(0, r.pushed + r.declined)
        // and the next look opens nothing at all
        clock += 60_000; quiet()
        mirror().pushLocalChanges(state)
        assertEquals(emptyList<String>(), opened)
        // a small file that was rewritten to the same length in the tick of an old look, before the update: found now
        val missed = File(dir, "settings/s007.json"); val time = missed.lastModified(); val text = missed.readText()
        state["settings/s007.json"] = state.getValue("settings/s007.json").copy(statAt = StatTrust.BEFORE)
        mem.files["settings/s007.json"] = text.toByteArray(); state["settings/s007.json"] = state.getValue("settings/s007.json").copy(remoteSig = Digest.md5(text.toByteArray()))
        missed.writeText(text.replace("\"n\":7", "\"n\":9")); missed.setLastModified(time)
        clock += 60_000
        assertEquals(listOf("settings/s007.json"), mirror().pushLocalChanges(state)!!.pushedPaths)
    }

    @Test fun `the first look after the update, ended in the middle, does not start over`() {
        oldRecord()
        clock = t + 30L * 24 * 3_600_000
        var saved: Map<String, FileState> = HashMap(state)
        val inner = FileTree(dir); var asked = 0
        val dying = object : LocalTree by inner {
            override fun statAll(): Map<String, String>? = inner.statAll()
            override fun md5(relpath: String): String? { if (++asked > 350) throw IllegalStateException("the worker was ended"); return inner.md5(relpath) }
        }
        val ended = runCatching { MirrorSync(dying, remote, onCheckpoint = { saved = HashMap(it) }, now = { clock }).pushLocalChanges(state) }
        assertTrue(ended.isFailure)
        // what was saved on the way is all the next worker has
        state = HashMap(saved)
        clock += 60_000; quiet()
        mirror().pushLocalChanges(state)
        assertTrue("it went on from what was saved: ${hashes.size} of 500 left", hashes.size in 150..300)
        clock += 60_000; quiet()
        mirror().pushLocalChanges(state)
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `two gigabytes of lent books and PDFs cost the first look nothing`() {
        val carry = File(top, "eubooks-carry").apply { mkdirs() }
        val library = File(top, "library")
        val lent = (0 until 4).map { n -> File(library, "book$n.pdf").also { hollow(it, 512L * 1024 * 1024) }.let { com.eumeter.common.CarryLent.Lent("files/" + "%032x".format(n + 1), it.length(), it) } }
        com.eumeter.common.CarryLent.write(carry, lent, com.eumeter.common.CarryLent.From.Folder(library))
        File(carry, "books").mkdirs(); File(carry, "books/a.jsonl").apply { writeText("{\"id\":\"book0\"}\n"); setLastModified(t) }
        val inner = CarryFolderTree(carry, com.eumeter.common.CarryLent.From.Folder(library))
        val counting = object : LocalTree by inner {
            override fun statAll(): Map<String, String>? = inner.statAll()
            override fun read(relpath: String): ByteArray? { reads += relpath; return inner.read(relpath) }
            override fun md5(relpath: String): String? { hashes += relpath; return inner.md5(relpath) }
        }
        val books = HashMap<String, FileState>()
        for ((p, stat) in inner.statAll()!!) books["${BooksPass.DIR}/$p"] = FileState("mem:$p", "sig", "never-read", stat, statAt = StatTrust.BEFORE)
        assertTrue("two gigabytes in pieces", books.size > 4000)
        assertFalse(BooksPass.waiting(counting, books))
        assertEquals("no piece and no journal is opened", emptyList<String>(), opened)
    }

    // ── Storage that keeps whole seconds: the question still reads nothing after a pass ───────────────────────

    @Test fun `on storage that keeps whole seconds a pass waits the tick out, and the cheap look then reads no byte`() {
        val app = File(top, "euweather").apply { mkdirs() }
        val kept = FileTree(File(top, "kept").apply { mkdirs() })
        val large = ByteArray(3 shl 20) { (it % 249).toByte() }
        mem.files["eusuite/euweather/radar.bin"] = large
        val inner = FileTree(app)
        // every time this storage hands out is on a pair of whole seconds
        val seconds = object : LocalTree by inner {
            override fun statAll(): Map<String, String>? = inner.statAll()
            override fun write(relpath: String, bytes: ByteArray) {
                inner.write(relpath, bytes)
                File(app, relpath).let { it.setLastModified(it.lastModified() / 2000 * 2000) }
            }
        }
        val started = System.currentTimeMillis()
        val o = SuitePass(SuiteTree(mapOf("euweather" to seconds as LocalTree), kept), remote).run(state)
        assertEquals(1, o.result!!.pulled)
        assertTrue("the tick was waited out", System.currentTimeMillis() - started >= 1_000)
        val suite = UnderTree(MirrorSync.SUITE_DIR, SuiteTree(mapOf("euweather" to tree(app)), kept))
        quiet()
        repeat(3) { assertFalse(CheapLook.waiting(suite.statAll(), state, md5 = suite::md5)) }
        assertEquals("the question opened nothing, three times over", emptyList<String>(), opened)
        // a quiet pass after it waits for nothing and opens nothing
        quiet(); val again = System.currentTimeMillis()
        val quietPass = SuitePass(SuiteTree(mapOf("euweather" to tree(app)), kept), remote).run(state)
        assertEquals(0, quietPass.result!!.pulled + quietPass.result!!.pushed)
        assertEquals(emptyList<String>(), opened)
        assertTrue("and does not wait", System.currentTimeMillis() - again < 1_000)
    }
}
