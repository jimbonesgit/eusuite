package com.eumeter.eusync.core

import com.eumeter.common.CarryDoor
import com.eumeter.common.CarryLent
import com.eumeter.common.EuApps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * NOTHING THE STORAGE HOLDS MAKES A DEVICE READ OR WRITE A FILE OUTSIDE THE FOLDER BEING CARRIED (docs/EUSYNC_SPEC.md §17).
 * Whoever can write the record's storage put one file `eusuite/eulock/.lent` there, a list that says where bytes are, and
 * eusync uploaded any file of the account whose length could be guessed (docs/EUSAFE.md §2, the seventh read's finding 1).
 * That probe is [aListPutIntoTheStorageSendsNothingOfTheAccount]. All files made up; the storage is a folder.
 */
class FromOutsideTest {
    @get:Rule val tmp = TemporaryFolder()
    private val hash = "0123456789abcdef0123456789abcdef"
    private val key = "-----BEGIN MADE-UP PRIVATE KEY-----\nnothing of anybody's\n".toByteArray()

    /** A folder as the storage, and beside it whatever names a storage may claim: [say]. */
    private class Storage(val root: File) : Endpoint {
        private val said = HashMap<String, MutableList<Endpoint.Entry>>(); private val bytes = HashMap<String, ByteArray>()
        val fetched = ArrayList<String>()
        fun say(dir: String, name: String, b: ByteArray) { val ref = "said:${bytes.size}"; bytes[ref] = b; said.getOrPut(dir) { ArrayList() } += Endpoint.Entry(ref, name, false, Digest.md5(b), b.size.toLong()) }
        fun put(path: String, b: ByteArray) { File(root, path).apply { parentFile.mkdirs() }.writeBytes(b) }
        fun text(path: String) = File(root, path).takeIf { it.isFile }?.readText()
        fun everything() = root.walkTopDown().filter { it.isFile }.map { it.readBytes() }.toList()
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes()), it.length()) } + said[dirRef].orEmpty()
        override fun download(ref: String): ByteArray { fetched += ref; return bytes[ref] ?: f(ref).readBytes() }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }

    /** The list as an attacker writes it: 200 guesses at the length of one file outside the carry folder. */
    private fun guesses(secret: File) = (0..200).joinToString("") { n -> "files/%032x\t%d\t0\t%s\n".format(n, (secret.length() - 100 + n).coerceAtLeast(0), secret.path) }.toByteArray()
    private fun carriesTheKey(s: Storage) = s.everything().any { String(it, Charsets.ISO_8859_1).contains("nothing of anybody's") && !String(it).startsWith("files/") }

    @Test fun aListPutIntoTheStorageSendsNothingOfTheAccount() {
        val secret = File(tmp.newFolder("ssh"), "id_ed25519").apply { writeBytes(key) }
        val s = Storage(tmp.newFolder("storage")); s.put("eusuite/eulock/.lent", guesses(secret)); s.put("eusuite/eulock/vault/phone.eulock", "line\n".toByteArray())
        val carry = tmp.newFolder("carry"); File(carry, "vault").mkdirs(); File(carry, "vault/desk.eulock").writeText("mine\n")
        val kept = FileTree(tmp.newFolder("kept")); val state = HashMap<String, FileState>()
        repeat(3) { assertNull(VaultPass.run(CarryFolderTree(carry), kept, s, state).error) }
        assertFalse("the key of the account is not in the storage", carriesTheKey(s))
        assertFalse("the list is not on this device", File(carry, ".lent").exists())
        assertFalse("nor waiting in eusync's own folder", File(tmp.root, "kept/eulock/.lent").exists())
        assertTrue("and it was never fetched", s.fetched.none { it.endsWith(".lent") })
        assertEquals("the vault itself went on both ways", "line\n", File(carry, "vault/phone.eulock").readText()); assertEquals("mine\n", s.text("eusuite/eulock/vault/desk.eulock"))
        assertEquals("the storage's own file is left where it is", 201, s.text("eusuite/eulock/.lent")!!.lines().size - 1)
    }

    @Test fun theSameForEveryAppWithACarryFolderAndForOneThatIsNotHere() {
        val secret = File(tmp.newFolder("ssh"), "id_ed25519").apply { writeBytes(key) }
        val s = Storage(tmp.newFolder("storage")); val parts = HashMap<String, LocalTree>(); val dirs = HashMap<String, File>()
        for (app in EuApps.ALL.filter { it != EuApps.EUSYNC }) {
            s.put("eusuite/${app.carryName}/.lent", guesses(secret)); s.put("eusuite/${app.carryName}/.want", guesses(secret)); s.put("eusuite/${app.carryName}/words/a.jsonl", "{}\n".toByteArray())
            // half of them are not on this device
            if (parts.size < 8) { val d = tmp.newFolder("carry-${app.name}"); dirs[app.carryName] = d; parts[app.carryName] = CarryFolderTree(d, CarryLent.From.onComputer(app, tmp.root)) }
        }
        val keptDir = tmp.newFolder("kept"); val state = HashMap<String, FileState>()
        val whole = SuitePass(SuiteTree(parts, FileTree(keptDir)), s)
        repeat(3) { assertNull(whole.run(state).error) }
        assertFalse(carriesTheKey(s))
        assertEquals(emptyList<String>(), (dirs.values + keptDir).flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.startsWith(".") }.map { it.path } })
        for ((app, d) in dirs) assertTrue(app, File(d, "words/a.jsonl").isFile)
        // and a pass of their own, as eubooks and eureferences have
        val books = tmp.newFolder("books"); val refs = tmp.newFolder("refs")
        assertFalse(BooksPass.run(CarryFolderTree(books, CarryLent.From.Folder(tmp.newFolder("library"))), FileTree(keptDir), s, HashMap()).failed)
        assertFalse(RefsPass.run(CarryFolderTree(refs, CarryLent.From.Pdfs), emptyMap(), FileTree(keptDir), s, HashMap()).failed)
        assertFalse(File(books, ".lent").exists()); assertFalse(File(refs, ".lent").exists()); assertFalse(File(refs, ".want").exists()); assertFalse(carriesTheKey(s))
    }

    /** A device that took the list with an older eusync: it goes as the folder is opened, and nothing it names is read before that either. */
    @Test fun aListAlreadyHereIsRemovedAndNothingItNamesLeaves() {
        val secret = File(tmp.newFolder("ssh"), "id_ed25519").apply { writeBytes(key) }
        val s = Storage(tmp.newFolder("storage")); val carry = tmp.newFolder("carry"); File(carry, ".lent").writeBytes(guesses(secret))
        val keptDir = tmp.newFolder("kept"); File(keptDir, "euweather").mkdirs(); File(keptDir, "euweather/.lent").writeBytes(guesses(secret))
        val tree = CarryFolderTree(carry); assertEquals(201, tree.mended); assertFalse(File(carry, ".lent").exists()); assertTrue("the file it named is as it was", secret.readBytes().contentEquals(key))
        assertEquals(0, CarryFolderTree(carry).mended)
        // put back while eusync runs (an app's folder is not eusync's to guard): still nothing is read by it
        File(carry, ".lent").writeBytes(guesses(secret))
        val weather = tmp.newFolder("weather")
        val o = SuitePass(SuiteTree(mapOf("eulock" to tree, "euweather" to CarryFolderTree(weather)), FileTree(keptDir)), s).run(HashMap()); assertNull(o.error)
        assertEquals(emptySet<String>(), tree.files()); assertNull(tree.read("files/%032x.00000".format(100))); assertNull(tree.read(".lent")); assertFalse(carriesTheKey(s))
        assertFalse("what an older eusync kept for the app is not handed to it", File(weather, ".lent").exists()); assertFalse(File(keptDir, "euweather/.lent").exists())
    }

    /** eubooks' own list, with lines beside its own that lead out of the library: by another folder, by `..`, by a link. */
    @Test fun aLentFileIsInsideTheAppsLibraryAndIsAskedAgainWhenRead() {
        val lib = tmp.newFolder("library"); val book = File(lib, "x.pdf").apply { writeBytes(ByteArray(900_000) { (it % 251).toByte() }) }
        val ssh = tmp.newFolder("ssh"); val secret = File(ssh, "id_ed25519").apply { writeBytes(key) }
        java.nio.file.Files.createSymbolicLink(File(lib, "link.pdf").toPath(), secret.toPath()); java.nio.file.Files.createSymbolicLink(File(lib, "sub").toPath(), ssh.toPath())
        val beside = File(tmp.newFolder("library-x"), "id").apply { writeBytes(key) }
        val carry = tmp.newFolder("carry"); val from = CarryLent.From.Folder(lib)
        val bad = listOf(secret.path, "${lib.path}/../ssh/id_ed25519", "${lib.path}/link.pdf", "${lib.path}/sub/id_ed25519", beside.path, "/etc/hostname")
        File(carry, ".lent").writeText("files/$hash\t${book.length()}\t0\t${book.path}\n" + bad.withIndex().joinToString("") { (n, p) -> "files/%032x\t${File(p).length()}\t0\t$p\n".format(n + 1) })
        for (n in bad.indices) assertNull(bad[n], CarryLent.bytes(carry, "files/%032x.00000".format(n + 1), from))
        val tree = CarryFolderTree(carry, from); assertEquals(bad.size, tree.mended)
        assertEquals("the honest line stands", setOf("files/$hash.00000", "files/$hash.00001"), tree.files())
        assertArrayEquals(book.readBytes(), tree.read("files/$hash.00000")!! + tree.read("files/$hash.00001")!!)
        // the app's own write does not put one down either
        CarryLent.write(carry, listOf(CarryLent.Lent("files/$hash", book.length(), book), CarryLent.Lent("files/" + "1".repeat(32), secret.length(), secret)), from)
        assertEquals(listOf(book.path), CarryLent.read(carry).map { it.file.path })
        // swapped for a link after the list was read: asked again at the read
        book.delete(); File(ssh, "long").writeBytes(ByteArray(900_000)); java.nio.file.Files.createSymbolicLink(book.toPath(), File(ssh, "long").toPath())
        assertNull(tree.read("files/$hash.00000"))
    }

    /** eureferences lends from wherever the person's PDFs are: only a PDF, and only one whose content is what its pieces are called by. */
    @Test fun aLinkedPdfIsReadOnlyWhenItsContentIsWhatTheListSays() {
        val papers = tmp.newFolder("papers"); val pdf = File(papers, "a.pdf").apply { writeBytes("%PDF-1.7\nmade up".toByteArray() + ByteArray(600_000)) }
        val name = java.security.MessageDigest.getInstance("SHA-256").digest(pdf.readBytes()).take(16).joinToString("") { "%02x".format(it) }
        val secret = File(tmp.newFolder("ssh"), "id.pdf").apply { writeBytes(key) }; val statement = File(papers, "bank.pdf").apply { writeBytes("%PDF-1.4\nsomeone's".toByteArray()) }
        val carry = tmp.newFolder("carry"); val from = CarryLent.From.onComputer(EuApps.EUREFERENCES, tmp.root)
        File(carry, ".lent").writeText("files/$name\t${pdf.length()}\t0\t${pdf.path}\nfiles/${"1".repeat(32)}\t${secret.length()}\t0\t${secret.path}\nfiles/${"2".repeat(32)}\t${statement.length()}\t0\t${statement.path}\n")
        val tree = CarryFolderTree(carry, from); assertEquals("what is no PDF goes", 1, tree.mended)
        assertArrayEquals(pdf.readBytes(), tree.read("files/$name.00000")!! + tree.read("files/$name.00001")!!)
        assertNull("a PDF whose content is not what it is called by is not read out", tree.read("files/${"2".repeat(32)}.00000"))
        val s = Storage(tmp.newFolder("storage")); assertFalse(RefsPass.run(tree, emptyMap(), FileTree(tmp.newFolder("kept")), s, HashMap()).failed)
        assertEquals(setOf("$name.00000", "$name.00001"), File(s.root, "eusuite/eureferences/files").list()!!.toSet())
    }

    /** Names that are paths, or that this system cannot hold: none lands outside, none ends the pass, and the honest file beside them comes. */
    @Test fun noNameOfTheStorageLeavesTheFolder() {
        val top = tmp.newFolder("device"); val carry = File(top, "carry").apply { mkdirs() }; File(top, "carry-x").mkdirs(); File(top, "kept-x").mkdirs()
        val names = listOf("../carry-x/f", "../../f", "/etc/f", "..", ".", "a/../../f", "a//f", "..\\f", "x\\..\\f", ".hidden", "sub/.lent", ".x/f", "f.part", "x.part/f", "tab\tf", "line\nf", "nul\u0000f", "n".repeat(300), "\uFF0E\uFF0E/../f")
        for (app in listOf("eulock", "euweather")) {
            val s = Storage(tmp.newFolder("storage-$app")); s.put("eusuite/$app/words/ok.jsonl", "{}\n".toByteArray())
            for (n in names) s.say("eusuite/$app", n, "x".toByteArray())
            for (n in listOf("../kept-x/f", "..", "eulock.left", "eulock.left/x", "a.b/f", "../f", "beside")) s.say("eusuite", n, "x".toByteArray())
            val kept = File(top, "kept").apply { mkdirs() }; val state = HashMap<String, FileState>()
            repeat(2) { val o = SuitePass(SuiteTree(mapOf("eulock" to CarryFolderTree(carry)), FileTree(kept)), s).run(state); assertNull("${o.error}", o.error) }
            assertTrue(File(if (app == "eulock") carry else File(kept, app), "words/ok.jsonl").isFile)
            assertEquals("only the honest file was fetched", listOf("eusuite/$app/words/ok.jsonl"), s.fetched.distinct())
        }
        assertEquals(setOf("carry/words/ok.jsonl", "kept/euweather/words/ok.jsonl"), top.walkTopDown().filter { it.isFile }.map { it.relativeTo(top).path }.toSet())
        assertFalse("the mark that this device does not carry the vault is not the storage's to set", VaultPass.left(FileTree(File(top, "kept"))))
    }

    @Test fun norInTheRecordItself() {
        val top = tmp.newFolder("device"); val record = File(top, "record").apply { mkdirs() }; File(top, "record-x").mkdirs()
        val s = Storage(tmp.newFolder("storage")); s.put("data.json", "{}".toByteArray()); s.put("home/note.md", "a".toByteArray())
        for (n in listOf("../record-x/f", "../f", "/f", "..", "nul\u0000f")) { s.say("", n, "x".toByteArray()); s.say("home", n, "x".toByteArray()) }
        val state = HashMap<String, FileState>(); MirrorSync(FileTree(record), s).sync(state)
        assertEquals(setOf("record/data.json", "record/home/note.md"), top.walkTopDown().filter { it.isFile }.map { it.relativeTo(top).path }.toSet())
        assertEquals(2, s.fetched.size)
        // the tree itself, whoever asks it: a folder beside the root whose name begins with the root's is not inside it
        assertTrue(runCatching { FileTree(record).write("../record-x/f", key) }.isFailure); File(top, "record-x/f").writeBytes(key)
        assertNull(FileTree(record).read("../record-x/f")); assertNull(FileTree(record).stat("../record-x/f")); assertNull(FileTree(record).md5("../record-x/f"))
    }

    /** The storage's vault header names a key, and eusync names a file by it when it keeps a header aside: a word, never a path. */
    @Test fun aVaultHeadersKeyIsNoPath() {
        val top = tmp.newFolder("device"); val carry = File(top, "carry").apply { mkdirs() }; val kept = File(top, "kept").apply { mkdirs() }; File(top, "kept-x").mkdirs()
        File(carry, "eulock.json").writeText("""{"keyId":"/../../../kept-x/f"}"""); File(kept, "eulock").mkdirs(); File(kept, "eulock/eulock.json").writeText("""{"keyId":"abc"}""")
        assertEquals(1, SuiteTree(mapOf("eulock" to CarryFolderTree(carry)), FileTree(kept)).adopt())
        assertEquals(setOf("carry/eulock.json", "kept/eulock/eulock.json.kept-unknown"), top.walkTopDown().filter { it.isFile }.map { it.relativeTo(top).path }.toSet())
    }

    /** The phone: the door of an app is given nothing by such a name, and an app's door from before this rule is not asked for what a list points at. */
    @Test fun aPhonesDoorIsNeverHandedAList() {
        val secret = File(tmp.newFolder("private"), "prefs.xml").apply { writeBytes(key) }
        val root = tmp.newFolder("carry"); val door = CarryDoor(root, on = true); val asked = ArrayList<String>()
        val port = object : CarryPort {
            override fun list(): Map<String, String>? = door.list()?.let { CarryDoor.parse(it.files, it.lent) }
            override fun read(relpath: String): ByteArray? = door.read(relpath)
            override fun write(relpath: String, bytes: ByteArray): Boolean { asked += relpath; return door.write(relpath, bytes) }
            override fun delete(relpath: String) { door.delete(relpath) }
        }
        val s = Storage(tmp.newFolder("storage")); s.put("eusuite/eulock/.lent", guesses(secret)); s.put("eusuite/eulock/vault/desk.eulock", "l\n".toByteArray())
        val state = HashMap<String, FileState>(); repeat(3) { assertNull(VaultPass.run(PortTree(port), FileTree(tmp.root.resolve("kept").apply { mkdirs() }), s, state).error) }
        assertEquals(listOf("vault/desk.eulock"), asked); assertFalse(carriesTheKey(s)); assertTrue(runCatching { PortTree(port).write(".lent", key) }.isFailure)
        // one that an older version let in: the door removes it, and does not read by it
        File(root, ".lent").writeBytes(guesses(secret)); assertNull(door.read("files/%032x.00000".format(100))); assertNull(door.list()!!.lent); assertFalse(File(root, ".lent").exists())
    }
}
