package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * NEVER LOST, FOR FILES (docs/EUSAFE.md §14.8; the method is CrashSafetyTest's). Each change of an entry's files
 * is run once to learn its steps (the sealed file's temp file, its flush, its move, the folder's flush; the
 * line's append and flush; the same into the synced folder), then again and again with the "process" ended
 * before every step and after bytes of every write. After each kill the vault is opened afresh:
 *
 *  - it opens with nothing reported damaged;
 *  - the entry has the files it had BEFORE or the files it has AFTER, never anything between: a file is on the
 *    entry whole and readable, byte for byte, or not at all;
 *  - every file any line names (on an entry or taken off) is here and opens;
 *  - once the margins have passed, files/ holds exactly the sealed files that lines name: nothing an add left
 *    behind stays for ever, in this device's copy or in the folder;
 *  - the synced folder alone, on a new device, gives the same files, all of them readable;
 *  - and the next add works.
 */
class FilesCrashTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun noFaultsLeft() { SafeFile.faults = null }

    private val entropy = ByteArray(32) { (it * 11 + 5).toByte() }
    private val rules = FileRules(chunk = 4096, padFloor = 0, localMarginMs = 1000, folderMarginMs = 5000)
    private val contents = HashMap<String, ByteArray>()
    private fun bytes(name: String, n: Int) = ByteArray(n).also { Hard.rng(name.hashCode().toLong()).nextBytes(it); contents[name] = it }

    private class World(val root: File) { val local = File(root, "local"); val sync = File(root, "sync/eulock") }
    private var worlds = 0
    private fun copyOf(w: World) = World(File(tmp.root, "w${worlds++}")).also { Hard.copyTree(w.root, it.root) }

    /** The clock runs a month ahead of the disk's, so every margin has passed at the first look: what is left behind must be gone by then. */
    private fun open(w: World, seed: Long, folder: File? = w.sync, device: String = DEV, refresh: Boolean = true): VaultSession {
        var t = System.currentTimeMillis() + 40L * 86_400_000 + seed * 1000
        return VaultSession(VaultKeys.of(entropy), device, FileFolder(w.local), folder?.let { FileFolder(it) }, { t++ }, Hard.Seeded(seed), rules).also { if (refresh) it.refresh() }
    }

    private lateinit var uid: String
    private lateinit var kept: FileRef
    private lateinit var takenOff: FileRef

    /** An entry with a file on it and one taken off, another device's entry with a file; both copies in step. With [files] false: no file anywhere yet. */
    private fun base(files: Boolean = true): World {
        val w = World(tmp.newFolder())
        val a = open(w, 1)
        uid = a.save(null, EntryDraft(title = "Passport", user = "anna", password = "pw"))
        if (files) {
            kept = a.addFile(uid, "kept.bin", bytes("kept.bin", 5000).inputStream())
            takenOff = a.addFile(uid, "taken off.bin", bytes("taken off.bin", 300).inputStream())
            a.removeFile(uid, takenOff.id)
            val other = World(tmp.newFolder())
            val b = VaultSession(VaultKeys.of(entropy), OTHER, FileFolder(other.local), FileFolder(w.sync), { System.currentTimeMillis() + 41L * 86_400_000 }, Hard.Seeded(2), rules).also { it.refresh() }
            val bu = b.save(null, EntryDraft(title = "Desk"))
            b.addFile(bu, "desk.bin", bytes("desk.bin", 100).inputStream())
            a.refresh()
        }
        assertTrue(a.state.problems.isEmpty() && !a.pending)
        return w
    }

    /** What the vault says of files, as one text: per entry its files on it, taken off and erased, by name. */
    private fun said(s: VaultState): String = s.entries.sortedBy { it.uid }.joinToString("\n") { h ->
        h.current.title + ": on " + h.files.map { it.name }.sorted() + ", off " + h.fileSet.removed.map { it.name }.sorted() + ", erased " + h.fileSet.erased.map { it.first.name }.sorted()
    }

    private fun allThere(at: String, s: VaultSession) {
        for (h in s.state.entries) for (r in h.fileSet.kept) {
            assertEquals("$at: ${r.name} is here", VaultSession.FileHere.HERE, s.filesHere[r.id])
            val out = ByteArrayOutputStream()
            try { s.readFile(r, out) } catch (e: Exception) { throw AssertionError("$at: ${r.name} does not open: ${e.message}", e) }
            assertArrayEquals("$at: ${r.name} is the file that was added, whole", contents.getValue(r.name), out.toByteArray())
        }
    }

    private fun onlyNamed(at: String, dir: File, s: VaultSession) {
        val named = s.state.entries.flatMap { h -> h.fileSet.kept.map { it.blobName } }.toSortedSet()
        assertEquals("$at: files/ of ${dir.parentFile.name} holds the named sealed files and nothing else", named, File(dir, "files").list().orEmpty().toSortedSet())
    }

    private var trials = 0

    private fun everyCrash(name: String, base: World, folder: Boolean = true, stride: Int = 37, whole: Boolean = true, change: (VaultSession) -> Unit) {
        fun session(w: World) = open(w, 77, if (folder) w.sync else null)
        val ref = copyOf(base)
        val before = session(ref)
        val old = said(before.state)
        val probe = Hard.Crash()
        SafeFile.faults = probe
        try { change(before) } finally { SafeFile.faults = null }
        val new = said(open(ref, 78, if (folder) ref.sync else null).state)
        assertTrue("$name: the change changes something ($old)", old != new)
        var here = 0; var asOld = 0; var asNew = 0
        for ((k, step) in probe.steps.withIndex()) {
            val cuts = if (step.name == "write") listOf(-1) + Hard.cuts(step.bytes, false, stride) else listOf(-1)
            for (cut in cuts) {
                val w = copyOf(base)
                val s = session(w)
                val crash = Hard.Crash(k, cut)
                SafeFile.faults = crash
                try { change(s) } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
                assertTrue("$name: step $k (${step.name} ${step.file.name}) was reached", crash.dead)
                val at = "$name, killed at step $k (${step.name} ${step.file.name})" + if (cut >= 0) " after $cut of ${step.bytes} bytes" else ""
                // 1. this device's own copy, alone
                val alone = open(w, 90, null)
                assertEquals("$at: nothing reported damaged", emptyList<String>(), alone.state.problems)
                val now = said(alone.state)
                assertTrue("$at: the files are as before or as after, not\n$now\n(before)\n$old\n(after)\n$new", now == old || now == new ||
                    (!whole && new.lines().containsAll(now.lines()) && now.lines().containsAll(old.lines())))
                if (now == new) asNew++ else asOld++
                allThere(at, alone)
                onlyNamed(at, w.local, alone)
                if (folder) {
                    // 2. with the folder: the same, and the folder brought up to it
                    val with = open(w, 91)
                    assertEquals("$at: with the folder, the same", now, said(with.state))
                    assertEquals(emptyList<String>(), with.state.problems)
                    assertTrue("$at: nothing left pending", !with.pending)
                    allThere(at, with)
                    onlyNamed(at, w.local, with); onlyNamed(at, w.sync, with)
                    // 3. the folder alone, on a new device
                    val fresh = World(File(tmp.root, "n${worlds++}")).also { it.local.mkdirs() }
                    val n = open(fresh, 92, w.sync, device = NEW)
                    assertEquals("$at: a new device with the folder alone", now, said(n.state))
                    allThere("$at, on a new device", n)
                    fresh.root.deleteRecursively()
                }
                // 4. and it goes on working
                val next = open(w, 93, if (folder) w.sync else null)
                val f = next.addFile(uid, "next.bin", bytes("next.bin", 77).inputStream())
                assertArrayEquals(contents.getValue("next.bin"), ByteArrayOutputStream().also { next.readFile(f, it) }.toByteArray())
                here++; trials++
                w.root.deleteRecursively()
            }
        }
        assertTrue("$name: some kills left it as before ($asOld) and some as after ($asNew)", asOld > 0 && asNew > 0)
        Hard.say("crash/files: $name", "${probe.steps.size} steps, $here kills ($asOld left it as before, $asNew as after)")
    }

    @Test fun addingAFile() = everyCrash("add", base()) { it.addFile(uid, "new.bin", bytes("new.bin", 9000).inputStream()) }

    @Test fun addingTheFirstFileOfAVault() = everyCrash("first file", base(files = false)) { it.addFile(uid, "new.bin", bytes("new.bin", 600).inputStream()) }

    @Test fun addingAFileWithNoFolder() = everyCrash("add, no folder", base(), folder = false) { it.addFile(uid, "new.bin", bytes("new.bin", 600).inputStream()) }

    /** Longer than the write buffer: the sealed file reaches the disk in several writes. */
    @Test fun addingAFileOfSeveralWrites() = everyCrash("add 150 KB", base(), stride = 9973) { it.addFile(uid, "large.bin", bytes("large.bin", 150_000).inputStream()) }

    @Test fun takingAFileOff() = everyCrash("take off", base()) { it.removeFile(uid, kept.id) }

    @Test fun puttingAFileBack() = everyCrash("put back", base()) { it.putBackFile(uid, takenOff.id) }

    @Test fun replacingAFile() = everyCrash("replace", base()) { it.replaceFile(uid, kept.id, "new.bin", bytes("new.bin", 700).inputStream()) }

    /** Erasing: as before (the file kept and whole) or as after (erased, and its sealed bytes in neither copy once looked at). */
    @Test fun erasingAFile() = everyCrash("erase", base()) { it.eraseFile(uid, takenOff.id) }

    @Test fun bringingInAnExportWithFiles() {
        val fixture = File("src/test/resources/fixtures/imports/keepass-files.xml").absoluteFile
        val batch = Import.read("x.xml") { fixture.inputStream() }
        // (what the fixture's files hold, by name, for the reading back)
        val probe = open(World(tmp.newFolder()), 5, null)
        probe.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        for (h in probe.state.entries) for (r in h.files) contents[r.name] = ByteArrayOutputStream().also { probe.readFile(r, it) }.toByteArray()
        // (an import is many entries: a stop in the middle of its lines leaves the first of them, each whole with its files,
        // and bringing the same file in again completes it: CrashSafetyTest)
        everyCrash("import with files", base(), stride = 211, whole = false) { it.importItems(batch.items, from = batch.source, strangers = true, files = batch.files) }
    }

    @After fun say() { if (trials > 0) Hard.say("crash/files", "$trials kills in this test") }

    companion object {
        const val DEV = "aaaaaaaaaaaaaaa1"; const val OTHER = "bbbbbbbbbbbbbbb2"; const val NEW = "ccccccccccccccc3"
    }
}
