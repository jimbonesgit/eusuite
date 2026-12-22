package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE VAULT AS EUSYNC CARRIES IT (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §21): the same vault in a folder where no
 * file is over 256 KiB. eusync is stood in for by [carry], which does what its carry mode does to two folders:
 * what one lacks it is given, two copies of a line file become every line of both, a changed piece replaces the
 * older one, and NOTHING IS EVER DELETED for being absent.
 */
class CarryFolderTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val entropy = ByteArray(32) { (it + 9).toByte() }
    private fun open(dev: String, carry: File, rules: FileRules = FileRules()) =
        VaultSession(VaultKeys.of(entropy), dev, FileFolder(tmp.newFolder()), CarryFolder(carry), { now += 3; now }, Hard.Seeded(dev.hashCode().toLong()), rules).also { it.refresh() }

    /** One run of the carrier between two carry folders (and so, in effect, through the storage between them). */
    private fun carry(a: File, b: File) {
        val names = (a.walkTopDown().filter { it.isFile }.map { it.relativeTo(a).path } + b.walkTopDown().filter { it.isFile }.map { it.relativeTo(b).path }).toSortedSet()
        for (n in names) {
            if (File(n).name.startsWith(".")) continue
            val fa = File(a, n); val fb = File(b, n)
            when {
                !fa.exists() -> { fb.copyTo(fa) }
                !fb.exists() -> { fa.copyTo(fb) }
                fa.readBytes().contentEquals(fb.readBytes()) -> {}
                n.endsWith(".eulock") || n.endsWith(".eushare") -> {
                    val both = (fa.readLines() + fb.readLines()).filter { it.isNotBlank() }.distinct().joinToString("\n", postfix = "\n")
                    fa.writeText(both); fb.writeText(both)
                }
                else -> if (fa.lastModified() >= fb.lastModified()) fa.copyTo(fb, overwrite = true) else fb.copyTo(fa, overwrite = true)
            }
        }
    }

    @Test fun lineFilesGoOnInNumberedFilesAndOnlyTheLastGrows() {
        val dir = tmp.newFolder()
        val d = LineDir(dir, ".eulock", max = 1000)
        val r = Hard.rng(1)
        val want = ArrayList<String>()
        fun line() = "EL1 k " + String(CharArray(20 + r.nextInt(300)) { 'a' + r.nextInt(26) })
        val closed = HashMap<String, String>()
        repeat(200) { i ->
            if (r.nextInt(5) == 0) { val more = List(1 + r.nextInt(4)) { line() }; want += more; d.write("dev.eulock", want.joinToString("\n", postfix = "\n")) }
            else { val more = List(1 + r.nextInt(3)) { line() }; want += more; d.append("dev.eulock", more) }
            assertEquals(want.joinToString("\n", postfix = "\n"), d.read("dev.eulock"))
            val files = dir.listFiles()!!.sortedBy { it.name }
            for (f in files) assertTrue("${f.name} is ${f.length()}", f.length() <= 1000)
            // a file that had a successor never changes again
            for ((name, text) in closed) assertEquals("$name is as it was closed", text, File(dir, name).readText())
            val byN = files.sortedBy { Regex("dev\\.([0-9]+)\\.eulock").matchEntire(it.name)?.groupValues?.get(1)?.toInt() ?: 1 }
            for (f in byN.dropLast(1)) closed.putIfAbsent(f.name, f.readText())
        }
        assertEquals(listOf("dev.eulock"), d.names())
        assertTrue(dir.listFiles()!!.size > 20)
        // a line longer than a file has one to itself, whole
        val long = "EL1 k " + "x".repeat(5000)
        d.append("dev.eulock", listOf(long)); d.append("dev.eulock", listOf("EL1 k after"))
        assertTrue(d.read("dev.eulock")!!.endsWith("$long\nEL1 k after\n"))
        // the plain folder's reader sees every one of them as a file of lines: the same set
        val plain = dir.listFiles()!!.flatMap { it.readLines() }.filter { it.isNotBlank() }.toSet()
        assertEquals((want + long + "EL1 k after").toSet(), plain)
        // another device's file, a conflict copy and a dot-file are their own
        d.write("other.eulock", "EL1 k one\n"); File(dir, "dev (conflict).eulock").writeText("EL1 k c\n"); File(dir, ".dev.eulock.part").writeText("junk")
        assertEquals(listOf("dev (conflict).eulock", "dev.eulock", "other.eulock"), d.names())
        d.delete("other.eulock")
        assertNull(d.read("other.eulock")); assertFalse("other.eulock" in d.names())
    }

    @Test fun aVaultWithFilesAndACollectionGoesBetweenTwoDevicesThroughTheCarrier() {
        val ca = tmp.newFolder("carry-a"); val cb = tmp.newFolder("carry-b")
        val a = open("a".repeat(16), ca)
        val login = a.save(null, EntryDraft(title = "mail", user = "me", password = "pw"))
        // enough versions that the device's lines pass 256 KiB
        val big = "n".repeat(40_000)
        repeat(9) { a.save(login, EntryDraft(title = "mail", user = "me", password = "pw$it", notes = big)) }
        val bytes = ByteArray(700_000) { (it * 31).toByte() }
        val ref = a.addFile(login, "scan.bin", bytes.inputStream())
        val cid = a.createShare("Ours")
        val shared = a.moveToShare(a.save(null, EntryDraft(title = "door", password = "1234")), cid)
        // nothing in the carry folder is over the size, and it is all there
        val files = ca.walkTopDown().filter { it.isFile }.toList()
        assertTrue(files.all { it.length() <= CarryFolder.PIECE })
        assertTrue(files.count { it.name.contains(".eulock") && it.parentFile.name == "vault" } >= 2)
        assertEquals(listOf("0001", "0002", "0003"), File(ca, "files").list()!!.sorted().map { it.substringAfterLast('.') })
        assertTrue(File(ca, "shared/$cid").list()!!.isNotEmpty())
        assertFalse(a.pending)
        // the second device has nothing but what the carrier brings
        carry(ca, cb)
        val b = open("b".repeat(16), cb)
        assertEquals(Hard.fingerprint(a.state), Hard.fingerprint(b.state))
        assertEquals("1234", b.state.entry(shared)!!.current.password)
        val out = java.io.ByteArrayOutputStream(); b.readFile(b.state.entry(login)!!.files.single(), out)
        assertTrue(out.toByteArray().contentEquals(bytes))
        assertTrue(b.state.problems.isEmpty())
        // both write; the carrier runs; both read the same, with every line of both
        b.save(login, EntryDraft(title = "mail", user = "me", password = "from-b")); a.save(shared, EntryDraft(title = "door", password = "5678"))
        repeat(2) { carry(ca, cb); a.refresh(); b.refresh() }
        assertEquals(Hard.fingerprint(a.state), Hard.fingerprint(b.state))
        assertEquals("from-b", a.state.entry(login)!!.current.password); assertEquals("5678", b.state.entry(shared)!!.current.password)
        // Recover.java's way of reading a folder (every file with .eulock in its name) reads the carry folder too
        val plain = VaultReader.read(VaultKeys.of(entropy), FileFolder(ca).vaultFiles().map { it to FileFolder(ca).readVault(it).orEmpty() })
        assertEquals(a.state.entries.filter { it.share == null }.map { it.uid to it.versions.size }, plain.entries.map { it.uid to it.versions.size })
        // a piece that has not come yet: the file is "not here yet", the entry opens, and it comes when the piece does
        val cc = tmp.newFolder("carry-c"); carry(ca, cc)
        val held = File(cc, "files").listFiles()!!.first { it.name.endsWith(".0002") }.let { f -> f.readBytes().also { _ -> f.delete() } }
        val c = open("c".repeat(16), cc)
        assertEquals(VaultSession.FileHere.INCOMPLETE, c.filesHere[ref.id])
        assertTrue(runCatching { c.readFile(c.state.entry(login)!!.files.single(), java.io.ByteArrayOutputStream()) }.exceptionOrNull() is BlobException)
        File(cc, "files/${ref.blobName}.0002").writeBytes(held); c.refresh()
        assertEquals(VaultSession.FileHere.HERE, c.filesHere[ref.id])
        // erased for good: the pieces are emptied, the carrier brings the emptiness, nobody puts the file back
        a.eraseFile(login, ref.id)
        assertTrue(File(ca, "files").listFiles()!!.all { it.length() == 0L })
        repeat(2) { carry(ca, cb); a.refresh(); b.refresh() }
        assertTrue(File(cb, "files").listFiles()!!.all { it.length() == 0L })
        assertTrue(b.state.entry(login)!!.files.isEmpty()); assertTrue(a.filesHere.isEmpty() && b.filesHere.isEmpty())
        assertTrue(a.state.problems.isEmpty() && b.state.problems.isEmpty())
    }

    @Test fun theSameVaultInACarryFolderAndInAPlainOne() {
        val n = Hard.seeds("CarryFolderTest.same", 3_000, 15) { seed ->
            val r = Hard.rng(seed)
            val plainDir = tmp.newFolder(); val carryDir = tmp.newFolder()
            var t = 1_800_000_000_000L
            fun session(folder: VaultFolder) = VaultSession(VaultKeys.of(entropy), "d".repeat(16), FileFolder(tmp.newFolder()), folder, { t += 5; t }, Hard.Seeded(seed)).also { it.refresh() }
            val results = listOf<VaultFolder>(FileFolder(plainDir), CarryFolder(carryDir)).map { f ->
                t = 1_800_000_000_000L
                val rr = Hard.rng(seed); val s = session(f); val uids = ArrayList<String>()
                repeat(30) {
                    when (rr.nextInt(5)) {
                        0, 1 -> uids += s.save(null, EntryDraft(title = "e${uids.size}", password = "p", notes = "x".repeat(rr.nextInt(30_000))))
                        2 -> uids.getOrNull(rr.nextInt(uids.size + 1))?.let { s.save(it, EntryDraft(title = "edited", password = "q${rr.nextInt(99)}")) }
                        3 -> uids.getOrNull(rr.nextInt(uids.size + 1))?.let { u -> if (s.state.entry(u)!!.deleted) s.undelete(u) else s.delete(u) }
                        else -> s.refresh()
                    }
                }
                // a new device with the folder alone
                Hard.fingerprint(session(f).state) to Hard.fingerprint(s.state)
            }
            assertEquals(results[0].second, results[1].second)
            assertEquals("the carry folder alone is the whole vault", results[1].second, results[1].first)
            assertTrue(carryDir.walkTopDown().filter { it.isFile }.all { it.length() <= CarryFolder.PIECE })
            r.nextInt()
        }
        assertTrue(n >= 15)
    }

    /** Travel on a device that shares through a room (docs/EUSAFE.md §14.30): `with/` goes whole, and nothing else does. */
    @Test fun whatIsSharedThroughRoomsIsRemovedWholeAndNothingElse() {
        val root = tmp.newFolder()
        assertTrue("nothing there: nothing left", CarryFolder.dropRooms(root))
        assertFalse("and no folder is made for it", File(root, "with").exists())
        val room = File(root, "with/" + "ab".repeat(12)).apply { mkdirs() }
        File(root, "with/.on").writeText("")
        File(room, "room.json").writeText("{\"name\":\"Flat 3\"}")
        File(room, "c".repeat(32)).mkdirs(); File(room, "c".repeat(32) + "/" + "d".repeat(16) + ".eushare").writeText("ES1 made-up\n")
        File(root, "backups").mkdirs(); File(root, "backups/one.eubak").writeText("sealed")
        File(root, "vault").mkdirs(); File(root, "vault/" + "d".repeat(16) + ".eulock").writeText("EL1 made-up\n")
        assertTrue(CarryFolder.dropRooms(root))
        assertFalse(File(root, "with").exists())
        assertEquals("the backups and the vault are not its to remove", setOf("backups", "vault"), root.list()!!.toSet())
        // and the vault's own sweep still leaves the backups, with or without a rooms folder
        assertTrue(CarryFolder.dropVault(root))
        assertEquals(setOf("backups"), root.list()!!.toSet())
    }
}
