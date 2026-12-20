package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * FILES KEPT WITH ENTRIES (docs/EUSAFE.md §14.8), through an open vault: adding, reading, taking off, putting
 * back, replacing, erasing; versions, Deleted and restore; what an older eusafe does to them; the limits; a file
 * whose bytes have not come, have come cut short, or were lost; this device's copy damaged; the sweep for what
 * no line names; the export that carries files and the imports that bring them. A "large" file here is a small
 * one in chunks of 32 bytes: the code paths are the same, the test folder is RAM.
 */
class FilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val entropy = ByteArray(32) { (it * 5 + 1).toByte() }
    private val rules = FileRules(chunk = 32, padFloor = 0, maxFile = 5000, maxTotal = 12_000, maxPerEntry = 4, localMarginMs = 60_000, folderMarginMs = 600_000)
    private var now = 1_800_000_000_000L
    private var seeds = 0L

    private inner class Dev(val id: String, val sync: File, val keys: ByteArray = entropy, val r: FileRules = rules) {
        val local = tmp.newFolder()
        var s: VaultSession = open()
        fun open(folder: File? = sync) = VaultSession(VaultKeys.of(keys), id, FileFolder(local), folder?.let { FileFolder(it) }, { now++ }, Hard.Seeded(++seeds), r).also { it.refresh(); s = it }
        fun read(ref: FileRef): ByteArray = ByteArrayOutputStream().also { s.readFile(ref, it) }.toByteArray()
        fun blob(ref: FileRef) = File(local, "files/${ref.blobName}")
        fun files(uid: String) = s.state.entry(uid)!!.files
    }

    private fun folder() = File(tmp.newFolder(), "eulock")
    private fun bytes(n: Int, seed: Long = 1) = ByteArray(n).also { Hard.rng(seed * 1000 + n).nextBytes(it) }
    private fun login(title: String) = EntryDraft(title = title, user = "anna", password = "pw-$title")
    private fun inFolder(sync: File, ref: FileRef) = File(sync, "files/${ref.blobName}")
    private fun refusal(f: () -> Unit): BlobException = try { f(); throw AssertionError("it was not refused") } catch (e: BlobException) { assertTrue(!e.message.isNullOrBlank()); e }

    @Test fun aFileIsAddedReadTakenOffPutBackReplacedAndErased() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Passport"))
        val scan = bytes(300); val codes = "recovery codes: 1111 2222\n".toByteArray()
        val f1 = a.s.addFile(uid, "/home/anna/passport scan.pdf", scan.inputStream())
        val f2 = a.s.addFile(uid, "codes.txt", codes.inputStream())
        assertEquals(listOf("passport scan.pdf", "codes.txt"), a.files(uid).map { it.name })
        assertEquals(listOf(300L, codes.size.toLong()), a.files(uid).map { it.size })
        assertEquals("application/pdf", f1.type)
        assertArrayEquals(scan, a.read(f1)); assertArrayEquals(codes, a.read(f2))
        assertEquals(VaultSession.FileHere.HERE, a.s.filesHere[f1.id])
        assertFalse(a.s.pending)
        // the entry is otherwise as it was, and each change of its files is a version of it
        assertEquals("pw-Passport", a.s.state.entry(uid)!!.current.password)
        assertEquals(3, a.s.state.entry(uid)!!.versions.size)

        // WHAT THE FOLDER SHOWS: a name that says nothing, a size that is the page's, and no byte of the file or its name
        val blob = inFolder(sync, f1)
        assertTrue(blob.isFile && Regex("[0-9a-f]{32}\\.eufile").matches(blob.name))
        assertEquals(Blob.blobSize(300, 32, 0), blob.length())
        val all = sync.walkTopDown().filter { it.isFile }.map { it.readBytes().toString(Charsets.ISO_8859_1) }.joinToString("\u0000")
        for (secret in listOf("passport", "codes.txt", "recovery codes", scan.copyOfRange(0, 12).toString(Charsets.ISO_8859_1)))
            assertFalse("\"${secret.take(8)}…\" is not readable in the folder", all.contains(secret))
        assertEquals("files/ holds the two blobs and nothing else", 2, File(sync, "files").list()!!.size)

        // another device, with the folder and the words alone
        val b = Dev("bbbbbbbbbbbbbbb2", sync)
        assertEquals(emptyList<String>(), b.s.state.problems)
        assertEquals(a.files(uid).map { it.id }, b.files(uid).map { it.id })
        assertArrayEquals(scan, b.read(b.files(uid)[0])); assertArrayEquals(codes, b.read(b.files(uid)[1]))

        // TAKEN OFF: gone from the entry, kept and restorable, its blob untouched
        b.s.removeFile(uid, f2.id)
        assertEquals(listOf(f1.id), b.files(uid).map { it.id })
        assertEquals(listOf(f2.id), b.s.state.entry(uid)!!.fileSet.removed.map { it.id })
        assertTrue(inFolder(sync, f2).isFile && b.blob(f2).isFile)
        a.s.refresh()
        assertEquals(listOf(f1.id), a.files(uid).map { it.id })
        a.s.putBackFile(uid, f2.id)
        assertEquals(setOf(f1.id, f2.id), a.files(uid).map { it.id }.toSet())
        assertArrayEquals(codes, a.read(a.files(uid).first { it.id == f2.id }))
        assertEquals("it keeps the day it was first added", f2.added, a.files(uid).first { it.id == f2.id }.added)

        // REPLACED: a new file under a new id in the same version; the old one among the taken-off
        val scan2 = bytes(700, 2)
        val f3 = a.s.replaceFile(uid, f1.id, "passport scan 2031.pdf", scan2.inputStream())
        assertEquals(setOf(f2.id, f3.id), a.files(uid).map { it.id }.toSet())
        assertEquals(listOf(f1.id), a.s.state.entry(uid)!!.fileSet.removed.map { it.id })
        assertArrayEquals(scan2, a.read(f3))
        assertArrayEquals("the replaced one still opens, from the taken-off", scan, a.read(a.s.state.entry(uid)!!.fileSet.removed.single()))

        // ERASED FOR GOOD: on both devices and in the folder, and it stays so
        b.s.refresh()
        assertTrue(b.blob(f1).isFile)
        a.s.eraseFile(uid, f1.id)
        assertFalse(a.blob(f1).exists()); assertFalse(inFolder(sync, f1).exists())
        assertEquals(listOf(f1.id), a.s.state.entry(uid)!!.fileSet.erased.map { it.first.id })
        assertEquals("its name is still said", "passport scan.pdf", a.s.state.entry(uid)!!.fileSet.erased.single().first.name)
        assertTrue(a.s.state.entry(uid)!!.fileSet.removed.isEmpty())
        b.s.refresh()
        assertFalse("the other device removes its copy when it learns of it", b.blob(f1).exists())
        assertFalse(inFolder(sync, f1).exists())
        // an older version that named it, made current again: the file does not come back
        val old = b.s.state.entry(uid)!!.versions.first { v -> v.filesStated.any { it.id == f1.id } }
        b.s.restore(old)
        assertFalse(b.files(uid).any { it.id == f1.id })
        b.s.putBackFile(uid, f1.id)
        assertFalse(b.files(uid).any { it.id == f1.id })
        assertFalse(inFolder(sync, f1).exists())
        assertEquals(emptyList<String>(), b.s.state.problems)
    }

    @Test fun versionsDeletedAndRestoreWorkForFilesAsForFields() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Licence"))
        val key = bytes(90)
        val f = a.s.addFile(uid, "licence.key", key.inputStream())
        // an ordinary edit keeps the files
        a.s.save(uid, login("Licence").copy(password = "second"))
        assertEquals(listOf(f.id), a.files(uid).map { it.id })
        a.s.mark(uid) { it.copy(favourite = true) }
        assertEquals(listOf(f.id), a.files(uid).map { it.id })
        // deleted: the entry is in Deleted with its file; restored: it has it
        a.s.delete(uid)
        assertTrue(a.s.state.entry(uid)!!.deleted)
        assertEquals(listOf(f.id), a.files(uid).map { it.id })
        assertTrue("no file is added to a deleted entry", runCatching { a.s.addFile(uid, "x", ByteArray(1).inputStream()) }.exceptionOrNull() is IllegalArgumentException)
        a.s.undelete(uid)
        assertArrayEquals(key, a.read(a.files(uid).single()))
        // the version from before the file, made current: the entry says what it said then, so no file; the file is among the taken-off
        val before = a.s.state.entry(uid)!!.versions.first()
        a.s.restore(before)
        assertEquals(emptyList<String>(), a.files(uid).map { it.id })
        assertEquals(listOf(f.id), a.s.state.entry(uid)!!.fileSet.removed.map { it.id })
        // a version that had it, made current: it is back
        a.s.restore(a.s.state.entry(uid)!!.versions.first { it.filesStated.isNotEmpty() })
        assertEquals(listOf(f.id), a.files(uid).map { it.id })
        assertArrayEquals(key, a.read(a.files(uid).single()))
        // a second device reads all of that the same
        val b = Dev("bbbbbbbbbbbbbbb2", sync)
        assertEquals(Hard.fingerprint(a.s.state), Hard.fingerprint(b.s.state))
        assertArrayEquals(key, b.read(b.files(uid).single()))
    }

    /** An eusafe from before files carries the keys it does not know into its own versions, and writes nothing in files/. */
    @Test fun anOlderEusafeKeepsAnEntrysFilesThroughItsEdits() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Mail"))
        val f1 = a.s.addFile(uid, "a.txt", bytes(40).inputStream())
        val f2 = a.s.addFile(uid, "b.txt", bytes(41).inputStream())
        a.s.removeFile(uid, f2.id)
        // the older eusafe: its next version starts from the JSON of the one before (which holds "files" and
        // "nofiles"), with its own writer, number and time, and what it edited
        fun older(dev: String, seq: Long, from: EntryVersion, change: (JSONObject) -> Unit): String {
            val o = JSONObject(from.json.toString()).put("dev", dev).put("seq", seq).put("at", from.at + 5)
            change(o)
            return Seal.seal(VaultKeys.of(entropy), o.toString().toByteArray(), Hard.Seeded(99 + seq))
        }
        val cur = a.s.state.entry(uid)!!.current
        File(sync, "vault/0000000000000old.eulock").writeText(older("0000000000000old", 1, cur) { it.put("password", "changed by the old one") } + "\n")
        a.s.refresh()
        assertEquals("changed by the old one", a.s.state.entry(uid)!!.current.password)
        assertEquals("the file is still on the entry", listOf(f1.id), a.files(uid).map { it.id })
        assertEquals("what was taken off is still taken off (the old one repeated that statement, which changes nothing)", listOf(f2.id), a.s.state.entry(uid)!!.fileSet.removed.map { it.id })
        // it edits a version from BEFORE the taking-off (it had not seen it): the taking-off still stands
        val stale = a.s.state.entry(uid)!!.versions.first { it.filesStated.size == 2 }
        File(sync, "vault/0000000000000old.eulock").appendText(older("0000000000000old", 2, a.s.state.entry(uid)!!.current) { it.put("files", stale.json.getJSONArray("files")); it.remove("nofiles") } + "\n")
        a.s.refresh()
        assertEquals(listOf(f1.id), a.files(uid).map { it.id })
        assertEquals(emptyList<String>(), a.s.state.problems)
        assertEquals(40, a.read(a.files(uid).single()).size)
        // and this eusafe's next edit names the files in full again
        a.s.save(uid, login("Mail"))
        assertEquals(listOf(f1.id), a.s.state.entry(uid)!!.current.filesStated.map { it.id })
    }

    /** What a later eusafe attached in a way this one does not read is kept, named, never opened, never dropped. */
    @Test fun aFileNamedInAWayALaterEusafeMightIsKeptAndSaid() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Later"))
        val f = a.s.addFile(uid, "now.txt", bytes(10).inputStream())
        val cur = a.s.state.entry(uid)!!.current
        val later = JSONObject().put("id", "f".repeat(32)).put("name", "from the future.bin").put("size", 9).put("v", 2).put("wrap", JSONObject().put("how", "x25519")).put("at", cur.at + 1).put("by", "00000000000later")
        val o = JSONObject(cur.json.toString()).put("dev", "00000000000later").put("seq", 1).put("at", cur.at + 1)
        o.put("files", o.getJSONArray("files").put(later).put("not an object at all"))
        File(sync, "vault/00000000000later.eulock").writeText(Seal.seal(VaultKeys.of(entropy), o.toString().toByteArray(), Hard.Seeded(5)) + "\n")
        a.s.refresh()
        val strange = a.files(uid).first { it.id == "f".repeat(32) }
        assertFalse(strange.usable)
        assertEquals(VaultSession.FileHere.UNREADABLE, a.s.filesHere[strange.id])
        assertEquals(BlobException.Problem.NOT_HERE, refusal { a.read(strange) }.problem)
        assertTrue(a.s.whyNotHere(strange).contains("newer eusafe"))
        // through an edit, a taking-off of the other file and a restore, it is carried whole, unknown keys and all
        a.s.save(uid, login("Later").copy(notes = "edited"))
        a.s.removeFile(uid, f.id)
        val kept = a.s.state.entry(uid)!!.current.json.getJSONArray("files")
        assertEquals("x25519", (0 until kept.length()).mapNotNull { kept.optJSONObject(it) }.single { it.optString("id") == "f".repeat(32) }.getJSONObject("wrap").getString("how"))
        assertTrue("what is no file object at all is carried as it stands", (0 until kept.length()).any { kept.opt(it) == "not an object at all" })
        assertEquals(emptyList<String>(), a.s.state.problems)
    }

    @Test fun theLimitsAreKeptAndSaidAndNothingIsLeftBehind() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Limits"))
        // one file over the most a file may be
        val e = refusal { a.s.addFile(uid, "big.bin", ByteArray(5001).inputStream()) }
        assertEquals(BlobException.Problem.TOO_LARGE, e.problem)
        assertTrue(e.message!!.contains("4.9 KB"))
        assertEquals(emptyList<String>(), a.files(uid).map { it.id })
        assertTrue("nothing of it is left in this device's copy", File(a.local, "files").list().isNullOrEmpty())
        // exactly the most is taken
        a.s.addFile(uid, "max.bin", ByteArray(5000).inputStream())
        a.s.addFile(uid, "max2.bin", ByteArray(5000).inputStream())
        // the vault's total: 10 000 held, 2 000 left
        val t = refusal { a.s.addFile(uid, "third.bin", ByteArray(2001).inputStream()) }
        assertEquals(BlobException.Problem.TOO_LARGE, t.problem)
        assertEquals(2, File(a.local, "files").list()!!.size)
        // a taken-off file still counts; an erased one does not
        val first = a.files(uid).first()
        a.s.removeFile(uid, first.id)
        refusal { a.s.addFile(uid, "third.bin", ByteArray(2001).inputStream()) }
        a.s.eraseFile(uid, first.id)
        a.s.addFile(uid, "third.bin", ByteArray(2001).inputStream())
        // the most files on one entry
        a.s.addFile(uid, "c", ByteArray(1).inputStream()); a.s.addFile(uid, "d", ByteArray(1).inputStream())
        assertEquals(4, a.files(uid).size)
        assertTrue(runCatching { a.s.addFile(uid, "e", ByteArray(1).inputStream()) }.exceptionOrNull()?.message!!.contains("at most 4"))
        // replacing is not one more
        a.s.replaceFile(uid, a.files(uid).last().id, "d2", ByteArray(2).inputStream())
        assertEquals(4, a.files(uid).size)
        // an empty file is a file
        val uid2 = a.s.save(null, login("Empty"))
        val empty = a.s.addFile(uid2, "empty", ByteArray(0).inputStream())
        assertEquals(0L, empty.size); assertEquals(0, a.read(empty).size)
        // a source that fails half-way: no attachment, nothing left
        val n = File(a.local, "files").list()!!.size
        val broken = object : java.io.InputStream() { var k = 0; override fun read(): Int { if (k++ > 50) throw java.io.IOException("the stick was pulled out"); return 1 } }
        assertTrue(runCatching { a.s.addFile(uid2, "torn", broken) }.exceptionOrNull() is java.io.IOException)
        assertEquals(n, File(a.local, "files").list()!!.size)
        assertEquals(1, a.files(uid2).size)
    }

    /** The line has come and the bytes have not, or not whole, or were lost: said in words, never a crash, never an empty file. */
    @Test fun aFileWhoseBytesAreNotHereIsSaidSoAndComesWhenTheyDo() {
        val syncA = folder(); val syncB = folder()
        val a = Dev("aaaaaaaaaaaaaaa1", syncA); val b = Dev("bbbbbbbbbbbbbbb2", syncB)
        val uid = a.s.save(null, login("Scan"))
        val data = bytes(500)
        val f = a.s.addFile(uid, "scan.png", data.inputStream())
        // the sync program brings the line and not yet the file
        File(syncB, "vault").mkdirs()
        File(syncA, "vault/${a.id}.eulock").copyTo(File(syncB, "vault/${a.id}.eulock"), overwrite = true)
        b.s.refresh()
        val ref = b.files(uid).single()
        assertEquals(emptyList<String>(), b.s.state.problems)
        assertEquals(VaultSession.FileHere.WAITING, b.s.filesHere[ref.id])
        val e = refusal { b.read(ref) }
        assertEquals(BlobException.Problem.NOT_HERE, e.problem)
        assertTrue(e.message!!.contains("not on this device yet"))
        // ... then half of it (the sync program is still writing): not taken, and said as that
        File(syncB, "files").mkdirs()
        val whole = inFolder(syncA, f).readBytes()
        for (cut in listOf(0, 10, 24, 24 + 60, whole.size - 1)) {
            inFolder(syncB, f).writeBytes(whole.copyOf(cut))
            inFolder(syncB, f).setLastModified(now + cut)     // (a new write is a new time, as on a real disk)
            b.s.refresh()
            assertEquals("cut to $cut", VaultSession.FileHere.INCOMPLETE, b.s.filesHere[ref.id])
            assertFalse("a cut file is never kept in this device's copy", b.blob(ref).exists())
            assertTrue(refusal { b.read(ref) }.message!!.contains("not whole"))
            assertEquals("the folder's copy is another device's to mend: left as it is", cut.toLong(), inFolder(syncB, f).length())
        }
        // ... then all of it
        inFolder(syncB, f).writeBytes(whole)
        b.s.refresh()
        assertEquals(VaultSession.FileHere.HERE, b.s.filesHere[ref.id])
        assertArrayEquals(data, b.read(ref))

        // LOST FROM THE FOLDER: whoever holds it puts it back
        inFolder(syncB, f).delete()
        b.s.refresh()
        assertArrayEquals(whole, inFolder(syncB, f).readBytes())
        // CUT SHORT IN THE FOLDER while this device holds it whole: put right
        inFolder(syncB, f).writeBytes(whole.copyOf(100))
        b.s.refresh()
        assertArrayEquals(whole, inFolder(syncB, f).readBytes())

        // THIS DEVICE'S OWN COPY DAMAGED: refused when read; mended from the folder; then it reads
        val mine = b.blob(ref).readBytes(); mine[200] = (mine[200] + 1).toByte()
        b.blob(ref).writeBytes(mine)
        val out = ByteArrayOutputStream()
        assertEquals(BlobException.Problem.DAMAGED, refusal { b.s.readFile(ref, out) }.problem)
        assertTrue(b.s.mendFile(ref))
        assertArrayEquals(data, b.read(ref))
        // damaged here and nowhere to mend it from: said, and not mended
        b.blob(ref).writeBytes(mine); inFolder(syncB, f).writeBytes(mine)
        assertEquals(BlobException.Problem.DAMAGED, refusal { b.read(ref) }.problem)
        assertFalse(b.s.mendFile(ref))

        // LOST ON THE DEVICE THAT ADDED IT, and in no folder: said as lost
        a.blob(f).delete(); inFolder(syncA, f).delete()
        a.s.refresh()
        assertEquals(VaultSession.FileHere.LOST, a.s.filesHere[f.id])
        assertTrue(refusal { a.read(f) }.message!!.contains("no longer here"))
        // a device with no folder at all
        val c = Dev("ccccccccccccccc3", syncA); c.open(folder = null)
        assertTrue(c.s.whyNotHere(c.files(uid).single()).contains("no folder is chosen"))
    }

    /** A blob of ANOTHER entry or of another vault under a file's name in the folder is never taken for it. */
    @Test fun aBlobOfAnotherEntryOrAnotherVaultInAFilesPlaceIsNotTaken() {
        val syncA = folder(); val syncB = folder(); val a = Dev("aaaaaaaaaaaaaaa1", syncA)
        val u1 = a.s.save(null, login("One")); val u2 = a.s.save(null, login("Two"))
        val f1 = a.s.addFile(u1, "one.bin", bytes(200, 1).inputStream())
        val f2 = a.s.addFile(u2, "two.bin", bytes(200, 2).inputStream())
        // another vault (other words) with a file of the same length
        val other = Dev("ddddddddddddddd4", folder(), keys = ByteArray(32) { 9 })
        val ou = other.s.save(null, login("Theirs"))
        val of = other.s.addFile(ou, "theirs.bin", bytes(200, 3).inputStream())
        File(syncB, "vault").mkdirs(); File(syncB, "files").mkdirs()
        File(syncA, "vault/${a.id}.eulock").copyTo(File(syncB, "vault/${a.id}.eulock"))
        inFolder(syncA, f2).copyTo(inFolder(syncB, f2))
        val b = Dev("bbbbbbbbbbbbbbb2", syncB)
        val ref = b.files(u1).single()
        for ((what, bytes) in listOf("another entry's" to inFolder(syncA, f2).readBytes(), "another vault's" to other.blob(of).readBytes())) {
            inFolder(syncB, f1).writeBytes(bytes); inFolder(syncB, f1).setLastModified(now++)
            b.s.refresh()
            assertEquals("$what blob under this file's name", VaultSession.FileHere.INCOMPLETE, b.s.filesHere[ref.id])
            assertFalse(b.blob(ref).exists())
            refusal { b.read(ref) }
        }
        assertArrayEquals("the other entry's file is its own", bytes(200, 2), b.read(b.files(u2).single()))
        assertEquals(emptyList<String>(), b.s.state.problems)
    }

    /** What no line names is an add that never finished: removed, but only once it is old enough to be sure of. */
    @Test fun whatNoLineNamesIsSweptAfterItsMarginAndNothingElseEverIs() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Kept"))
        val f = a.s.addFile(uid, "kept.bin", bytes(100).inputStream())
        val gone = a.s.addFile(uid, "taken off.bin", bytes(100, 2).inputStream())
        a.s.removeFile(uid, gone.id)
        val orphan = "0123456789abcdef0123456789abcdef.eufile"; val part = ".fedcba9876543210fedcba9876543210.eufile.part"
        fun plant(dir: File, name: String, age: Long) = File(dir, "files/$name").also { it.writeBytes(ByteArray(50)); it.setLastModified(now - age) }
        // young: they stay (an add may be on its way to its line)
        plant(a.local, orphan, 30_000); plant(a.local, part, 30_000)
        plant(sync, orphan, 300_000); plant(sync, part, 300_000)
        plant(sync, "holiday.jpg", 10_000_000_000L); plant(sync, "0123456789abcdef0123456789abcdef (conflicted copy).eufile", 10_000_000_000L)
        a.s.refresh()
        for (d in listOf(a.local, sync)) for (n in listOf(orphan, part)) assertTrue("$n is young in ${d.name}: it stays", File(d, "files/$n").exists())
        // old in this device's copy, still young for the folder
        plant(a.local, orphan, 61_000); plant(a.local, part, 61_000)
        a.s.refresh()
        assertFalse(File(a.local, "files/$orphan").exists()); assertFalse(File(a.local, "files/$part").exists())
        assertTrue(File(sync, "files/$orphan").exists())
        // old for the folder too
        plant(sync, orphan, 601_000); plant(sync, part, 601_000)
        a.s.refresh()
        assertFalse(File(sync, "files/$orphan").exists()); assertFalse(File(sync, "files/$part").exists())
        // what a line names is never swept, however old, on the entry or taken off; nor is what is not eusafe's
        for (r in listOf(f, gone)) { a.blob(r).setLastModified(1000); inFolder(sync, r).setLastModified(1000) }
        a.s.refresh()
        for (r in listOf(f, gone)) assertTrue(a.blob(r).isFile && inFolder(sync, r).isFile)
        assertTrue(File(sync, "files/holiday.jpg").exists())
        assertTrue(File(sync, "files/0123456789abcdef0123456789abcdef (conflicted copy).eufile").exists())
        assertEquals(100, a.read(f).size)
        // a folder that cannot say when a file was written (time 0) is never swept
        plant(sync, orphan, 0).setLastModified(0)
        a.s.refresh()
        assertTrue(File(sync, "files/$orphan").exists())
    }

    /** The folder cannot be reached: the file waits in this device's copy, said as pending, and goes when it can. */
    @Test fun aFileAddedWhileTheFolderIsAwayWaitsAndGoesLater() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Away"))
        a.open(folder = null)
        val f = a.s.addFile(uid, "later.bin", bytes(64).inputStream())
        assertTrue(a.s.pending)
        assertFalse(inFolder(sync, f).exists())
        assertEquals(64, a.read(f).size)
        a.open()
        assertFalse(a.s.pending)
        assertTrue(inFolder(sync, f).isFile)
        // a folder that holds another vault is never written, files no more than lines
        val foreign = folder(); Dev("eeeeeeeeeeeeeee5", foreign, keys = ByteArray(32) { 3 }).s.save(null, login("theirs"))
        val before = Hard.tree(foreign)
        a.open(folder = foreign)
        a.s.addFile(uid, "not there.bin", bytes(10).inputStream())
        assertEquals(before, Hard.tree(foreign))
        assertTrue(a.s.pending)
    }

    @Test fun theExportThatCarriesFilesBringsThemIntoAnotherVault() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val u1 = a.s.save(null, login("Passport")); val u2 = a.s.save(null, login("Plain"))
        val scan = bytes(900); val codes = bytes(33, 2)
        val f1 = a.s.addFile(u1, "scan.pdf", scan.inputStream()); val f2 = a.s.addFile(u1, "codes.txt", codes.inputStream())
        val off = a.s.addFile(u2, "taken off.txt", bytes(5, 3).inputStream()); a.s.removeFile(u2, off.id)
        val zip = ByteArrayOutputStream()
        val missing = Export.withFiles(a.s.state.entries, "export pass".toCharArray(), now, zip, { r -> FileFolder(a.local).openBlob(r.blobName) }, Hard.Seeded(4), Hard.LIGHT)
        assertEquals(emptyList<FileRef>(), missing)
        val text = zip.toByteArray().toString(Charsets.ISO_8859_1)
        for (secret in listOf("scan.pdf", "Passport", scan.copyOfRange(0, 12).toString(Charsets.ISO_8859_1))) assertFalse(text.contains(secret))
        // the plain sealed export names no files at all
        val plain = Export.sealed(a.s.state.entries, "export pass".toCharArray(), now, Hard.Seeded(4), Hard.LIGHT)
        assertTrue(Export.openSealed(plain, "export pass".toCharArray())!!.items.all { it.files.isEmpty() })

        // into another vault, of other words
        val b = Dev("bbbbbbbbbbbbbbb2", folder(), keys = ByteArray(32) { 8 })
        val read = Import.readAny("eusafe-export.zip") { zip.toByteArray().inputStream() } as Import.Read.Sealed
        assertNull("a wrong passphrase opens nothing", Export.openSealed(read.text, "wrong".toCharArray(), read.files))
        val batch = Export.openSealed(read.text, "export pass".toCharArray(), read.files)!!
        assertEquals(2, batch.fileCount); assertEquals(933L, batch.fileBytes)
        val r = b.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        assertEquals(listOf(2, 2, 0), listOf(r.added, r.files, r.filesLeft.size))
        assertEquals(setOf(f1.id, f2.id), b.files(u1).map { it.id }.toSet())
        assertArrayEquals(scan, b.read(b.files(u1).first { it.name == "scan.pdf" })); assertArrayEquals(codes, b.read(b.files(u1).first { it.name == "codes.txt" }))
        assertTrue("what was taken off was not exported", b.files(u2).isEmpty())
        assertTrue(inFolder(b.sync, f1).isFile)
        // the same export again: nothing new, no file twice
        val again = b.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        assertEquals(listOf(0, 0, 0), listOf(again.added, again.updated, again.files))
        assertEquals(2, File(b.local, "files").list()!!.size)
        // undone as a whole: the entries go to Deleted with their files, restorable
        b.s.undoImport(r.id!!)
        assertTrue(b.s.state.entry(u1)!!.deleted)
        b.s.undelete(u1)
        assertArrayEquals(scan, b.read(b.files(u1).first { it.name == "scan.pdf" }))

        // the inner file alone (someone unpacked the ZIP): the entries come, the files are said to be missing
        val alone = Export.openSealed(read.text, "export pass".toCharArray())!!
        assertTrue((alone.warnings - Import.PASSKEYS_LEFT).single().contains("2 attached files"))
        val c = Dev("ccccccccccccccc3", folder(), keys = ByteArray(32) { 6 })
        val rc = c.s.importItems(alone.items, from = alone.source, strangers = true, files = alone.files)
        assertEquals(2, rc.added); assertEquals(0, rc.files); assertEquals(2, rc.filesLeft.size)
        assertTrue(c.files(u1).isEmpty())

        // an export in which one file's sealed bytes are not what they were (a whole ZIP around a damaged blob): the
        // entries come, the bad file is named and not kept, the good one comes
        val bad = ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> java.util.zip.ZipInputStream(zip.toByteArray().inputStream()).use { src ->
            while (true) { val e = src.nextEntry ?: break; val b = src.readBytes(); if (e.name == "files/" + f1.blobName) b[200] = (b[200] + 1).toByte(); z.putNextEntry(java.util.zip.ZipEntry(e.name)); z.write(b); z.closeEntry() } } } }.toByteArray()
        val d = Dev("ddddddddddddddd4", folder(), keys = ByteArray(32) { 5 })
        val readBad = Import.readAny("x.zip") { bad.inputStream() } as Import.Read.Sealed
        val bb = Export.openSealed(readBad.text, "export pass".toCharArray(), readBad.files)!!
        val rd = d.s.importItems(bb.items, from = bb.source, strangers = true, files = bb.files)
        assertEquals(listOf(2, 1), listOf(rd.added, rd.files))
        assertTrue("the damaged file is named: ${rd.filesLeft}", rd.filesLeft.single().startsWith("scan.pdf: "))
        assertEquals(listOf("codes.txt"), d.files(u1).map { it.name })
        assertFalse(File(d.local, "files/${f1.blobName}").exists())
        // the ZIP itself damaged: refused whole at the look, in words
        val torn = zip.toByteArray().also { z -> val at = z.toString(Charsets.ISO_8859_1).indexOf("files/" + f1.blobName) + 200; z[at] = (z[at] + 1).toByte() }
        assertTrue(runCatching { Import.readAny("x.zip") { torn.inputStream() } }.exceptionOrNull() is IllegalArgumentException)
        // a device that lacks a file's bytes: the export says which were not written
        a.blob(f2).delete()
        val less = Export.withFiles(a.s.state.entries, "p".toCharArray(), now, ByteArrayOutputStream(), { r -> FileFolder(a.local).openBlob(r.blobName) }, Hard.Seeded(4), Hard.LIGHT)
        assertEquals(listOf("codes.txt"), less.map { it.name })
    }

    private val fixtures = File("src/test/resources/fixtures/imports").absoluteFile
    private fun expected(which: String) = JSONObject(File(fixtures, "files-expected.json").readText()).getJSONObject(which)
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun onePasswordsAttachedFilesComeWithTheirItems() {
        val big = Dev("aaaaaaaaaaaaaaa1", folder(), r = FileRules(chunk = 512, padFloor = 0))
        val batch = Import.read("x.1pux") { File(fixtures, "1password-files.1pux").inputStream() }
        assertEquals(2, batch.fileCount)
        assertTrue("the file the export does not hold is named, with its item: ${batch.warnings}", (batch.warnings - Import.PASSKEYS_LEFT).single().let { it.contains("Example Mail") && !it.contains("Passport scan") })
        val r = big.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        assertEquals(listOf(2, 2, 0), listOf(r.added, r.files, r.filesLeft.size))
        val passport = big.s.state.live.first { it.current.title == "Passport scan" }; val mail = big.s.state.live.first { it.current.title == "Example Mail" }
        val scan = passport.files.single(); val codes = mail.files.single()
        assertEquals("passport scan.bin", scan.name); assertEquals("codes — ünïcode.txt", codes.name)
        assertEquals(expected("scan").getLong("size"), scan.size); assertEquals(expected("scan").getString("sha256"), sha(big.read(scan)))
        assertEquals(expected("codes").getString("sha256"), sha(big.read(codes)))
        // the same file again: nothing twice
        val again = big.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        assertEquals(listOf(0, 0, 0), listOf(again.added, again.updated, again.files))
        assertEquals(2, File(big.local, "files").list()!!.size)
        // the first fixture's Document item brings its file too (it used to be a warning)
        val first = Import.read("x.1pux") { File(fixtures, "1password.1pux").inputStream() }
        assertEquals(1, first.fileCount); assertTrue((first.warnings - Import.PASSKEYS_LEFT).isEmpty())
        // export.data alone, without its ZIP: the files cannot come, and are named
        val bare = Import.onePuxData(JSONObject(java.util.zip.ZipInputStream(File(fixtures, "1password-files.1pux").inputStream()).use { z ->
            generateSequence { z.nextEntry }.first { it.name == "export.data" }; z.readBytes().toString(Charsets.UTF_8) }))
        assertEquals(0, bare.fileCount)
        assertTrue((bare.warnings - Import.PASSKEYS_LEFT).single().let { it.contains("Passport scan") && it.contains("Example Mail") && it.contains(".1pux") })
    }

    @Test fun keePassXmlsAttachedFilesComeWithTheirEntries() {
        val a = Dev("aaaaaaaaaaaaaaa1", folder(), r = FileRules(chunk = 512, padFloor = 0))
        val batch = Import.read("x.xml") { File(fixtures, "keepass-files.xml").inputStream() }
        assertEquals(4, batch.fileCount)
        assertTrue("the one whose bytes the file does not hold is named: ${batch.warnings}", (batch.warnings - Import.PASSKEYS_LEFT).single().contains("Example Mail"))
        val r = a.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
        assertEquals(listOf(2, 0), listOf(r.added, r.filesLeft.size))
        val passport = a.s.state.live.first { it.current.title == "Passport" }; val mail = a.s.state.live.first { it.current.title == "Example Mail" }
        assertEquals(listOf("codes.txt", "passport scan.bin"), passport.files.map { it.name }.sorted())
        assertEquals(listOf("codes.txt", "key.pub"), mail.files.map { it.name }.sorted())
        assertEquals("the gzip-compressed one is the file itself", expected("scan").getString("sha256"), sha(a.read(passport.files.first { it.name == "passport scan.bin" })))
        assertEquals(expected("codes").getString("sha256"), sha(a.read(mail.files.first { it.name == "codes.txt" })))
        assertTrue(a.read(mail.files.first { it.name == "key.pub" }).toString(Charsets.UTF_8).startsWith("ssh-ed25519 "))
        // the first fixture names a file whose bytes it does not hold: still a warning, by name
        val first = Import.read("x.xml") { File(fixtures, "keepass.xml").inputStream() }
        assertEquals(0, first.fileCount); assertTrue((first.warnings - Import.PASSKEYS_LEFT).single().contains("Example Shop"))
    }

    /** A ZIP bomb, or a gzip bomb, in an attachment's place: that file is refused, in words, read no further than a file may be; the rest comes. */
    @Test fun aBombThroughAnAttachmentIsRefused() {
        val skip = ImportFormats.skipMax
        try {
            val small = FileRules(chunk = 4096, padFloor = 0, maxFile = 1L shl 20, maxTotal = 4L shl 20)
            val data = JSONObject(java.util.zip.ZipInputStream(File(fixtures, "1password-files.1pux").inputStream()).use { z ->
                generateSequence { z.nextEntry }.first { it.name == "export.data" }; z.readBytes().toString(Charsets.UTF_8) })
            val zip = ByteArrayOutputStream().also { b -> java.util.zip.ZipOutputStream(b).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("export.data")); z.write(data.toString().toByteArray()); z.closeEntry()
                z.putNextEntry(java.util.zip.ZipEntry("files/docaaaaaaaaaaaa01__passport scan.bin")); val zeros = ByteArray(1 shl 20); repeat(200) { z.write(zeros) }; z.closeEntry()
                z.putNextEntry(java.util.zip.ZipEntry("files/docaaaaaaaaaaaa02__codes.txt")); z.write("codes".toByteArray()); z.closeEntry() } }.toByteArray()
            assertTrue("200 MB of file in ${zip.size} bytes of ZIP", zip.size < 400_000)
            val a = Dev("aaaaaaaaaaaaaaa1", folder(), r = small)
            val batch = Import.read("x.1pux") { zip.inputStream() }
            val t0 = System.nanoTime()
            val r = a.s.importItems(batch.items, from = batch.source, strangers = true, files = batch.files)
            assertEquals(2, r.added); assertEquals(1, r.files)
            assertTrue("the bomb is named and why: ${r.filesLeft}", r.filesLeft.single().let { it.startsWith("passport scan.bin: ") && it.contains("larger than") })
            assertTrue(a.s.state.live.first { it.current.title == "Passport scan" }.files.isEmpty())
            assertEquals("nothing of it is left", 1, File(a.local, "files").list()!!.size)
            assertEquals(emptyList<String>(), a.s.state.problems)
            // with less allowed to be read past, the walk stops at the bomb: the file after it is said not to have come
            ImportFormats.skipMax = 8L shl 20
            val b = Dev("bbbbbbbbbbbbbbb2", folder(), r = small)
            val batch2 = Import.read("x.1pux") { zip.inputStream() }
            val r2 = b.s.importItems(batch2.items, from = batch2.source, strangers = true, files = batch2.files)
            assertEquals(2, r2.added); assertEquals(0, r2.files); assertEquals(1, r2.filesLeft.size)
            assertTrue("the file after the bomb is said at the look: ${batch2.warnings}", (batch2.warnings - Import.PASSKEYS_LEFT).single().contains("Example Mail"))
            assertTrue((System.nanoTime() - t0) < 60_000_000_000L)
            ImportFormats.skipMax = skip

            // KeePass: a binary that unpacks to far more than a file may be
            val gz = ByteArrayOutputStream().also { g -> java.util.zip.GZIPOutputStream(g).use { o -> val zeros = ByteArray(1 shl 20); repeat(300) { o.write(zeros) } } }.toByteArray()
            val xml = """<?xml version="1.0"?><KeePassFile><Meta><Binaries><Binary ID="0" Compressed="True">${java.util.Base64.getEncoder().encodeToString(gz)}</Binary>
                <Binary ID="1">${java.util.Base64.getEncoder().encodeToString("fine".toByteArray())}</Binary><Binary ID="2" Compressed="True">bm90IGd6aXA=</Binary><Binary ID="3">not base64 !!</Binary></Binaries></Meta>
                <Root><Group><Name>g</Name><Entry><String><Key>Title</Key><Value>Bomb</Value></String><String><Key>Password</Key><Value>p</Value></String>
                <Binary><Key>bomb.bin</Key><Value Ref="0"/></Binary><Binary><Key>fine.txt</Key><Value Ref="1"/></Binary>
                <Binary><Key>not gzip.bin</Key><Value Ref="2"/></Binary><Binary><Key>not base64.bin</Key><Value Ref="3"/></Binary></Entry></Group></Root></KeePassFile>"""
            val c = Dev("ccccccccccccccc3", folder(), r = small)
            val kb = Import.read("x.xml") { xml.toByteArray().inputStream() }
            val r3 = c.s.importItems(kb.items, from = kb.source, strangers = true, files = kb.files)
            assertEquals(1, r3.added); assertEquals(1, r3.files)
            assertEquals("each one that did not come is named: ${r3.filesLeft}", setOf("bomb.bin", "not gzip.bin", "not base64.bin"), r3.filesLeft.map { it.substringBefore(": ") }.toSet())
            assertEquals(listOf("fine.txt"), c.s.state.live.single().files.map { it.name })
            assertEquals(1, File(c.local, "files").list()!!.size)
        } finally { ImportFormats.skipMax = skip }
    }

    /** Two devices each add a file to the same entry while apart: at rest the entry has BOTH (everything else in an entry is the newer version's alone). */
    @Test fun twoDevicesAddingFilesToTheSameEntryEndWithBoth() {
        val sync = folder(); val a = Dev("aaaaaaaaaaaaaaa1", sync)
        val uid = a.s.save(null, login("Identity"))
        val b = Dev("bbbbbbbbbbbbbbb2", sync)
        // apart: each with no folder
        a.open(folder = null); b.open(folder = null)
        val fa = a.s.addFile(uid, "passport.png", bytes(100, 1).inputStream())
        val fb = b.s.addFile(uid, "licence.png", bytes(100, 2).inputStream())
        b.s.save(uid, login("Identity").copy(notes = "edited on b, later"))
        // together again
        a.open(); b.open(); a.s.refresh(); b.s.refresh()
        for (d in listOf(a, b)) {
            assertEquals("${d.id} has both", setOf(fa.id, fb.id), d.files(uid).map { it.id }.toSet())
            assertEquals("edited on b, later", d.s.state.entry(uid)!!.current.notes)
            assertArrayEquals(bytes(100, 1), d.read(d.files(uid).first { it.id == fa.id })); assertArrayEquals(bytes(100, 2), d.read(d.files(uid).first { it.id == fb.id }))
        }
        assertEquals(Hard.fingerprint(a.s.state), Hard.fingerprint(b.s.state))
        // one takes a file off while the other, apart, edits the entry: the taking-off stands
        a.open(folder = null); b.open(folder = null)
        a.s.removeFile(uid, fb.id)
        b.s.save(uid, login("Identity").copy(notes = "edited again, later still"))
        a.open(); b.open(); a.s.refresh()
        for (d in listOf(a, b)) assertEquals(listOf(fa.id), d.files(uid).map { it.id })
        // one takes it off and the other, apart and later, puts... nothing: it never saw the taking-off; its plain edit does not undo it
        assertNotNull(b.s.state.entry(uid)!!.fileSet.removed.singleOrNull { it.id == fb.id })
    }
}
