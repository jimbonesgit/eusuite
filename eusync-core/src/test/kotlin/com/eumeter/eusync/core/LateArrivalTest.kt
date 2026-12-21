package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A CHANGE THAT IS IN THE FOLDER IS TAKEN, OR THE RUN SAYS WHY NOT (Jim, 2026-12-21: "for more than an hour
 * something I registered on desktop did not reach phone ... with both doing quick syncs regularly").
 *
 * The rule every run is held to: after a run that says it is in step, nothing that was in the folder when the run
 * looked is still untaken here. A run that could not take something, or could not look, is not a quiet run: its
 * result names what waits ([MirrorSync.Result.untaken], [MirrorSync.Result.lookFailed]), its words are never
 * "nothing had changed here or in the folder", and it asks to be run again soon ([MirrorSync.Result.retrySoon]).
 * docs/EUSYNC_LATE_ARRIVAL_2026-12-21.md.
 */
class LateArrivalTest {
    private val quiet = "nothing had changed here or in the folder"

    /** The folder, with switches for the ways a look can go wrong. */
    private class Folder : Endpoint {
        val inner = PersistedFastPathTest.MemEndpointForPersist()
        var failDownloads = false
        var unlistable: String? = null
        /** A listing that answers from an index that is behind: the signatures as they were when it was frozen. */
        var frozen: Map<String, String?>? = null
        var asksOfAFile = 0
        fun freezeListing() { frozen = inner.files.mapValues { Digest.md5(it.value) }.mapKeys { "mem:" + it.key } }
        override val rootRef get() = inner.rootRef
        override fun list(dirRef: String): List<Endpoint.Entry> {
            if (unlistable != null && dirRef.removePrefix("mem:") == unlistable) throw java.io.IOException("503")
            val now = inner.list(dirRef)
            val old = frozen ?: return now
            return now.filter { it.isDir || it.ref in old }.map { if (it.isDir) it else it.copy(sig = old[it.ref]) }
        }
        override fun sigNow(ref: String): String? { asksOfAFile++; return inner.files[ref.removePrefix("mem:")]?.let { Digest.md5(it) } }
        override fun download(ref: String): ByteArray {
            if (failDownloads) throw java.net.SocketTimeoutException("timeout")
            return inner.download(ref)
        }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = inner.uploadNew(dirRef, name, bytes)
        override fun uploadUpdate(ref: String, bytes: ByteArray) = inner.uploadUpdate(ref, bytes)
        override fun createDir(parentRef: String, name: String) = inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    private fun phone(): File = Files.createTempDirectory("late-arrival").toFile()
    private fun pull(dir: File, folder: Folder, state: MutableMap<String, FileState>) =
        MirrorSync(FileTree(dir), folder).pullRecentChanges(state, "phone")

    @Test
    fun `the computer sends, the phone looks three times and cannot fetch it - no run says nothing changed, and the next good look takes it`() {
        val dir = phone(); val folder = Folder(); val state = mutableMapOf<String, FileState>()
        try {
            folder.inner.files["journal/desk.jsonl"] = "one\n".toByteArray()
            assertTrue(pull(dir, folder, state)!!.tookAll)
            // the computer registers something and uploads it
            folder.inner.files["journal/desk.jsonl"] = "one\ntwo\n".toByteArray()
            folder.failDownloads = true
            repeat(3) {
                val r = pull(dir, folder, state)!!
                assertEquals(0, r.pulled)
                assertEquals("it names what waits", 1, r.untaken.size)
                assertTrue(r.untaken.single().startsWith("journal/desk.jsonl: could not be downloaded"))
                assertTrue("looked, and did not take everything", r.looked && !r.tookAll)
                assertTrue("asks to be run again soon", r.retrySoon)
                assertNotEquals(quiet, r.note())
                assertTrue(r.note(), r.note().contains("1 in the folder not taken yet"))
                assertEquals("what is here is untouched", "one\n", File(dir, "journal/desk.jsonl").readText())
            }
            folder.failDownloads = false
            val r = pull(dir, folder, state)!!
            assertEquals(1, r.pulled); assertTrue(r.tookAll); assertFalse(r.retrySoon)
            assertEquals("one\ntwo\n", File(dir, "journal/desk.jsonl").readText())
            assertEquals(quiet, pull(dir, folder, state)!!.note())
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `a room's journal folder that cannot be listed is said, not passed over`() {
        val dir = phone(); val folder = Folder(); val state = mutableMapOf<String, FileState>()
        try {
            folder.inner.files["journal/desk.jsonl"] = "a\n".toByteArray()
            folder.inner.files["rooms/Gym/journal/desk.jsonl"] = "in the room\n".toByteArray()
            folder.unlistable = "rooms/Gym/journal"
            val r = pull(dir, folder, state)!!
            assertEquals("the record's own journal still came", listOf("journal/desk.jsonl"), r.pulledPaths)
            assertEquals(listOf("rooms/Gym/journal: the folder could not be listed"), r.untaken)
            assertTrue(r.retrySoon); assertFalse(r.tookAll)
            folder.unlistable = null
            val again = pull(dir, folder, state)!!
            assertEquals(listOf("rooms/Gym/journal/desk.jsonl"), again.pulledPaths); assertTrue(again.tookAll)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `the record's journal folder that cannot be listed is no result at all`() {
        val dir = phone(); val folder = Folder()
        try {
            folder.inner.files["journal/desk.jsonl"] = "a\n".toByteArray()
            folder.unlistable = "journal"
            // null: the caller must say the look failed (SyncNote.summarise lookFailed), never a quiet run
            assertNull(pull(dir, folder, mutableMapOf()))
            val said = SyncNote.summarise(0, 0, 0, 0, skipped = true, lookFailed = true)
            assertNotEquals(quiet, said); assertTrue(said, said.startsWith("could not look in the folder"))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `a journal that moved here too is named as waiting for the full check, without asking again every minute`() {
        val dir = phone(); val folder = Folder(); val state = mutableMapOf<String, FileState>()
        try {
            folder.inner.files["journal/desk.jsonl"] = "one\n".toByteArray()
            pull(dir, folder, state)
            File(dir, "journal/desk.jsonl").writeText("one\nmine\n")
            folder.inner.files["journal/desk.jsonl"] = "one\ntheirs\n".toByteArray()
            val r = pull(dir, folder, state)!!
            assertEquals(0, r.pulled); assertEquals(1, r.untaken.size); assertFalse(r.tookAll)
            assertFalse("only the walk settles this one", r.retrySoon)
            assertEquals("never written over", "one\nmine\n", File(dir, "journal/desk.jsonl").readText())
        } finally { dir.deleteRecursively() }
    }

    /**
     * THE INVARIANT, over a long exchange: whatever the computer does to its journals (appends, a roll that seals a
     * segment and starts the live file short again, a second device), and however often the fetch fails in between,
     * every look that says it took all leaves this device holding exactly what the folder held for other writers.
     */
    @Test
    fun `after every look that took all, nothing in the folder is missing here`() {
        val dir = phone(); val folder = Folder(); val state = mutableMapOf<String, FileState>()
        val rnd = java.util.Random(20261221)
        try {
            var live = "h\n"; var sealed = 0
            for (round in 1..60) {
                when (rnd.nextInt(5)) {
                    0, 1, 2 -> live += "row $round\n"
                    3 -> { folder.inner.files["journal/desk.${1000 + sealed++}.jsonl"] = live.toByteArray(); live = "h\n" }
                    4 -> folder.inner.files["journal/tablet.jsonl"] = "t $round\n".toByteArray()
                }
                folder.inner.files["journal/desk.jsonl"] = live.toByteArray()
                // this phone's own journal is in the folder too, and is never taken over itself
                folder.inner.files["journal/phone.jsonl"] = "mine as the folder has it\n".toByteArray()
                folder.failDownloads = rnd.nextInt(3) == 0
                val r = pull(dir, folder, state)!!
                val foreign = folder.inner.files.filterKeys { it.startsWith("journal/") && !it.startsWith("journal/phone") }
                val missing = foreign.filter { (p, bytes) -> File(dir, p).takeIf { it.isFile }?.readBytes()?.contentEquals(bytes) != true }.keys
                if (r.tookAll) assertTrue("round $round said it took all, missing $missing", missing.isEmpty())
                else {
                    assertTrue("round $round left $missing and named ${r.untaken}", r.untaken.map { it.substringBefore(':') }.containsAll(missing))
                    assertNotEquals(quiet, r.note())
                }
                assertFalse(File(dir, "journal/phone.jsonl").exists())
            }
            folder.failDownloads = false
            assertTrue(pull(dir, folder, state)!!.tookAll)
            assertEquals(quiet, pull(dir, folder, state)!!.note())
        } finally { dir.deleteRecursively() }
    }

    /**
     * The reading of 2026-12-21 that could not be ruled out: the phone looked, several times, and the folder's
     * listing had not caught up with the computer's upload. The look no longer rests on the listing alone.
     */
    @Test
    fun `a listing that is behind the file does not hide what the computer sent`() {
        val dir = phone(); val folder = Folder(); val state = mutableMapOf<String, FileState>()
        try {
            folder.inner.files["journal/desk.jsonl"] = "one\n".toByteArray()
            folder.inner.files["journal/desk.1000.jsonl"] = "sealed\n".toByteArray()
            assertEquals(2, pull(dir, folder, state)!!.pulled)
            folder.freezeListing()
            folder.inner.files["journal/desk.jsonl"] = "one\ntwo\n".toByteArray()
            folder.asksOfAFile = 0
            val r = pull(dir, folder, state)!!
            assertEquals("taken although the listing said unchanged", listOf("journal/desk.jsonl"), r.pulledPaths)
            assertEquals(listOf("journal/desk.jsonl"), r.listingBehind)
            assertEquals("one\ntwo\n", File(dir, "journal/desk.jsonl").readText())
            assertEquals("the live journal is asked about, a sealed segment never", 1, folder.asksOfAFile)
            assertTrue(SyncNote.runLine("timed pass quick", "record", r, 1000).contains("THE FOLDER'S LISTING WAS BEHIND for journal/desk.jsonl"))
            // while the listing stays behind nothing is taken twice
            assertEquals(0, pull(dir, folder, state)!!.pulled); assertEquals(0, pull(dir, folder, state)!!.pulled)
            assertEquals("one\ntwo\n", File(dir, "journal/desk.jsonl").readText())
            folder.frozen = null
            assertEquals(quiet, pull(dir, folder, state)!!.note())
            // a record with many devices: a handful of asks at most
            for (i in 1..9) folder.inner.files["journal/dev$i.jsonl"] = "x\n".toByteArray()
            pull(dir, folder, state); folder.asksOfAFile = 0; pull(dir, folder, state)
            assertEquals(MirrorSync.SIG_NOW_MAX, folder.asksOfAFile)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `a history row keeps the words that say more than its counts`() {
        fun shown(note: String, pulled: Int = 0, pushed: Int = 0, ok: Boolean = true) = SyncNote.shown(note, ok, true, pulled, pushed, 0, 0, skipped = true)
        assertEquals(quiet, shown(quiet))
        // until 2026-12-21 each of these three was shown as "nothing had changed here or in the folder"
        assertEquals("waiting for the network \u2014 the phone has no network connection; nothing carried", shown("waiting for the network \u2014 the phone has no network connection; nothing carried"))
        assertEquals("could not look in the folder for other devices' changes, trying again soon", shown("could not look in the folder for other devices' changes, trying again soon"))
        assertEquals("no look in the folder for 1 h 52 min before this one", shown(SyncNote.gapNote(112 * 60_000L)))
        assertEquals("1 up, 1 in the folder not taken yet", shown("1 up, 1 in the folder not taken yet", pushed = 1))
        assertEquals("the counts win over other words", "2 down", shown("pulled 2 files", pulled = 2))
        assertEquals("no look in the folder for 40 min before this one", SyncNote.gapNote(40 * 60_000L))
    }

    @Test
    fun `the three times are said apart, and a run is one plain line`() {
        val now = 10 * 3_600_000L
        assertEquals(
            "Looked in the folder 4 min ago \u00b7 took something 2 h ago \u00b7 sent something just now",
            SyncNote.stampsLine(now - 4 * 60_000L, now - 2 * 3_600_000L, now - 5_000L, now),
        )
        assertEquals("Sent something 3 min ago", SyncNote.stampsLine(0L, 0L, now - 3 * 60_000L, now))
        assertEquals("", SyncNote.stampsLine(0L, 0L, 0L, now))
        val line = SyncNote.runLine(
            "timed pass quick", "record",
            MirrorSync.Result(0, 1, 0, 0, pushedPaths = listOf("journal/phone.jsonl"), looked = true,
                untaken = listOf("journal/desk.jsonl: could not be downloaded (timeout)"), retrySoon = true, listRequests = 4),
            8_200L,
        )
        assertEquals(
            "timed pass quick | record | looked in the folder | took 0 | sent 1 (journal/phone.jsonl) | " +
                "NOT TAKEN: journal/desk.jsonl: could not be downloaded (timeout) | 4 listings, 8.2 s | 1 up, 1 in the folder not taken yet",
            line,
        )
    }
}
