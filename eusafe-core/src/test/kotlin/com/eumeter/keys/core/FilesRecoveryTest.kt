package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * FILES, WITH THE WORDS AND THE FOLDER ALONE (docs/EUSAFE.md §14.8): the recovery program (recovery/Recover.java,
 * compiled on an empty class path, [Hard.Recover]) names the files kept with entries and, asked with --files,
 * writes them out, the same bytes eusafe gives. And the other way round: a vault with files written by another
 * implementation of the written format (fixtures/with-files, make_files_fixture.py, Python) is read by eusafe
 * and by the recovery program as the page says it must be.
 */
class FilesRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phrase = Phrase(ByteArray(32) { (it * 13 + 7).toByte() })
    private val words get() = phrase.words().joinToString(" ")
    private val rules = FileRules(chunk = 64, padFloor = 0)
    private var now = 1_800_000_000_000L

    private fun session(folder: File, device: String, seed: Long) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(tmp.newFolder()), FileFolder(folder), { now++ }, Hard.Seeded(seed), rules).also { it.refresh() }

    private fun bytes(n: Int, seed: Long = 1) = ByteArray(n).also { Hard.rng(seed * 1000 + n).nextBytes(it) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun written(dir: File): Map<String, ByteArray> = dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readBytes() }

    @Test fun theRecoveryProgramNamesTheFilesAndWritesThemOutAsTheyWere() {
        val sync = File(tmp.newFolder(), "eulock")
        val a = session(sync, "phone00000000001", 1)
        val passport = a.save(null, EntryDraft(title = "Passport", user = "", password = ""))
        val server = a.save(null, EntryDraft(title = "Server: a/b", user = "root", password = "pw"))
        val scan = bytes(1000); val codes = "codes — ünïcode ✓\n".toByteArray(); val empty = ByteArray(0); val key = bytes(200, 2); val old = bytes(70, 3); val twin = bytes(90, 4)
        a.addFile(passport, "scan.png", scan.inputStream())
        a.addFile(passport, "codes.txt", codes.inputStream())
        a.addFile(passport, "nothing in it", empty.inputStream())
        // two files of one name, and a name no disk should be handed as it is
        a.addFile(server, "key", key.inputStream())
        a.addFile(server, "key", twin.inputStream())
        val evil = a.addFile(server, "..\\..\\up:and*away?.txt", bytes(10, 5).inputStream())
        val off = a.addFile(server, "old.txt", old.inputStream())
        val gone = a.addFile(server, "erased.txt", bytes(40, 6).inputStream())
        a.removeFile(server, off.id)
        a.eraseFile(server, gone.id)
        val b = session(sync, "desk000000000002", 2)
        val late = b.addFile(passport, "from the desk.bin", bytes(130, 7).inputStream())
        a.refresh()
        assertEquals(emptyList<String>(), a.state.problems)
        val before = Hard.tree(sync)

        // asked for nothing more, it names them and writes nothing
        val r = Hard.Recover.run(sync, words)
        Hard.Recover.agrees("a vault with files", a.state, r)
        assertEquals("the recovery program changes nothing in the folder", before, Hard.tree(sync))
        val p = Hard.Recover.blocks(r.out).entries.first { it.key.startsWith("Passport") }.value
        for (n in listOf("scan.png (1000 bytes", "codes.txt (", "nothing in it (0 bytes", "from the desk.bin (130 bytes")) assertTrue("$n in\n$p", p.contains(n))
        assertTrue(p, p.contains("in the folder") && !p.contains("NOT"))
        val s = Hard.Recover.blocks(r.out).entries.first { it.key.startsWith("Server") }.value
        assertTrue(s, s.contains("files taken off this entry (still kept):") && s.contains("old.txt (70 bytes"))
        assertTrue(s, s.contains("file erased for good (only its name is left): erased.txt"))
        assertTrue(r.out, r.out.contains("=== Files kept with entries ===") && r.out.contains("--files"))
        assertFalse("no key of a file is printed", a.state.entries.flatMap { it.fileSet.kept }.any { k -> r.out.contains(k.json.optString("key")) })

        // asked to write them: the same bytes, under each entry's title, the taken-off ones apart
        val out = File(tmp.newFolder(), "out")
        val w = Hard.Recover.run(sync, words, "--files", out.path)
        assertEquals(w.err, 0, w.code)
        assertEquals("the recovery program changes nothing in the folder", before, Hard.tree(sync))
        val got = written(out)
        assertArrayEquals(scan, got["Passport/scan.png"]); assertArrayEquals(codes, got["Passport/codes.txt"]); assertArrayEquals(empty, got["Passport/nothing in it"])
        assertArrayEquals(bytes(130, 7), got["Passport/${late.name}"])
        assertArrayEquals(key, got["Server_ a_b/key"]); assertArrayEquals(twin, got["Server_ a_b/key (2)"])
        assertArrayEquals(old, got["Server_ a_b/taken off/old.txt"])
        assertArrayEquals(bytes(10, 5), got["Server_ a_b/${evil.name.map { c -> if (c in "/\\:*?\"<>|") '_' else c }.joinToString("").trimStart('.')}"])
        assertEquals("nothing else is written, nothing outside the folder asked for, no half-written file", 8, got.size)
        assertFalse(got.keys.any { it.contains("erased") || it.endsWith(".part") })
        assertTrue(w.out, w.out.contains("8 written, UNENCRYPTED"))
        // and they are the bytes eusafe itself gives
        for (h in a.state.entries) for (f in h.fileSet.kept) assertTrue(got.values.any { it.contentEquals(ByteArrayOutputStream().also { o -> a.readFile(f, o) }.toByteArray()) })
    }

    @Test fun aFileThatIsNotThereOrNotWholeIsSaidAndNeverWritten() {
        val sync = File(tmp.newFolder(), "eulock")
        val a = session(sync, "phone00000000001", 1)
        val uid = a.save(null, EntryDraft(title = "Papers", user = "", password = ""))
        val good = a.addFile(uid, "good.bin", bytes(300).inputStream())
        val missing = a.addFile(uid, "missing.bin", bytes(301).inputStream())
        val cut = a.addFile(uid, "cut.bin", bytes(302).inputStream())
        val flipped = a.addFile(uid, "flipped.bin", bytes(303).inputStream())
        val swapped = a.addFile(uid, "swapped.bin", bytes(304).inputStream())
        val foreign = a.addFile(uid, "foreign.bin", bytes(305).inputStream())
        fun blob(f: FileRef) = File(sync, "files/${f.blobName}")
        assertTrue(listOf(good, missing, cut, flipped, swapped, foreign).all { blob(it).isFile })
        blob(missing).delete()
        blob(cut).let { it.writeBytes(it.readBytes().copyOf(it.length().toInt() - 92)) }           // one whole chunk short
        blob(flipped).let { f -> f.writeBytes(f.readBytes().also { it[100] = (it[100].toInt() xor 1).toByte() }) }
        blob(swapped).writeBytes(blob(good).readBytes())                                           // another file's sealed bytes under this name
        blob(foreign).writeText("not a sealed file at all, only something a sync tool left under the name\n")

        val out = File(tmp.newFolder(), "out")
        val w = Hard.Recover.run(sync, words, "--files", out.path)
        assertEquals(w.err, 0, w.code)
        val got = written(out)
        assertEquals("only the whole file is written:\n${w.out}", setOf("Papers/good.bin"), got.keys)
        assertArrayEquals(bytes(300), got["Papers/good.bin"])
        val lines = w.out.lines().filter { it.trimStart().startsWith("- ") }.associateBy { it.trim().removePrefix("- ").substringBefore(" (") }
        assertTrue(lines.getValue("good.bin"), lines.getValue("good.bin").contains("written to"))
        assertTrue(lines.getValue("missing.bin"), lines.getValue("missing.bin").contains("NOT in this folder"))
        for (n in listOf("cut.bin", "flipped.bin", "swapped.bin", "foreign.bin")) assertTrue(lines.getValue(n), lines.getValue(n).contains("NOT WRITTEN: "))
        assertTrue(w.out, w.out.contains("6 named by entries; 1 of them not in this folder's files/; 4 there but damaged or cut off."))
        assertTrue(w.out, w.out.contains("1 written, UNENCRYPTED"))
    }

    // ---- the fixture another implementation wrote ---------------------------------------------------------

    private val fixture = File("src/test/resources/fixtures/with-files").absoluteFile
    private val expected by lazy { JSONObject(File(fixture, "expected.json").readText()) }
    private fun JSONArray.said() = (0 until length()).map { getJSONArray(it).let { a -> Triple(a.getString(0), a.getLong(1), a.getString(2)) } }

    @Test fun whatAnotherImplementationWroteIsReadByEusafe() {
        val folder = File(tmp.newFolder(), "eulock").also { Hard.copyTree(File(fixture, "eulock"), it) }
        val before = Hard.tree(folder)
        val keys = VaultKeys.of(PhraseReader.read(expected.getString("words")).phrase!!)
        var t = 1_900_000_000_000L
        val s = VaultSession(keys, "new0000000000009", FileFolder(tmp.newFolder()), FileFolder(folder), { t++ }, Hard.Seeded(3)).also { it.refresh() }
        assertEquals(emptyList<String>(), s.state.problems)
        val want = expected.getJSONArray("entries")
        for (i in 0 until want.length()) {
            val w = want.getJSONObject(i); val h = s.state.entry(w.getString("uid"))!!; val fs = h.fileSet
            val title = w.getString("title")
            assertEquals("$title: its files", w.getJSONArray("files").said(), fs.present.map { Triple(it.name, it.size, it.sha256) })
            assertEquals("$title: taken off", w.getJSONArray("filesOff").said(), fs.removed.map { Triple(it.name, it.size, it.sha256) })
            assertEquals("$title: erased", w.getJSONArray("filesErased").let { a -> (0 until a.length()).map { a.getString(it) } }, fs.erased.map { it.first.name })
            for (f in fs.present + fs.removed) {
                if (!f.usable) {
                    assertEquals("$title: ${f.name}", VaultSession.FileHere.UNREADABLE, s.filesHere[f.id])
                    assertTrue(s.whyNotHere(f).contains("newer eusafe"))
                    continue
                }
                assertEquals("$title: ${f.name} has come", VaultSession.FileHere.HERE, s.filesHere[f.id])
                val got = ByteArrayOutputStream().also { s.readFile(f, it) }.toByteArray()
                assertEquals("$title: ${f.name}", f.size, got.size.toLong()); assertEquals("$title: ${f.name}", f.sha256, sha(got))
            }
        }
        // the sizes the page's arithmetic gives are the sizes the other implementation wrote
        val sizes = expected.getJSONObject("blobSizes")
        for (id in sizes.keySet()) {
            val f = s.state.entries.flatMap { it.fileSet.kept }.first { it.id == id }
            val chunk = File(folder, "files/$id.eufile").readBytes().let { ((it[20].toInt() and 255) shl 24) or ((it[21].toInt() and 255) shl 16) or ((it[22].toInt() and 255) shl 8) or (it[23].toInt() and 255) }
            assertEquals(f.name, sizes.getLong(id), Blob.blobSize(f.size, chunk, Blob.PAD_FLOOR))
        }
        // opening it changed no byte that was there, and the file erased for good was not conjured back
        val after = Hard.tree(folder)
        for ((path, b) in before) if (path != "README.txt") assertEquals("$path is as it was", b, after[path])
        assertEquals(before.keys.filter { it.startsWith("files/") }.toSet(), after.keys.filter { it.startsWith("files/") }.toSet())
    }

    @Test fun whatAnotherImplementationWroteIsWrittenOutByTheRecoveryProgram() {
        val folder = File(tmp.newFolder(), "eulock").also { Hard.copyTree(File(fixture, "eulock"), it) }
        val out = File(tmp.newFolder(), "out")
        val w = Hard.Recover.run(folder, expected.getString("words"), "--files", out.path)
        assertEquals(w.err, 0, w.code)
        val got = written(out)
        val want = expected.getJSONArray("entries")
        var n = 0
        for (i in 0 until want.length()) {
            val e = want.getJSONObject(i); val title = e.getString("title")
            for ((sub, list) in listOf("" to "files", "taken off/" to "filesOff")) for ((name, size, hash) in e.getJSONArray(list).said()) {
                if (hash.isEmpty()) { assertFalse("a file attached a later way is not written", got.containsKey("$title/$sub$name")); continue }
                // (the program is started with no locale at all: a name it cannot spell there is written with _)
                val b = got["$title/$sub$name"] ?: got["$title/$sub${name.map { c -> if (c.code < 127) c else '_' }.joinToString("")}"] ?: throw AssertionError("$title/$sub$name was not written:\n${w.out}")
                assertEquals(size, b.size.toLong()); assertEquals("$title/$sub$name", hash, sha(b)); n++
            }
        }
        assertEquals(w.out, n, got.size); assertEquals(4, n)
        assertTrue(w.out, w.out.contains("shared with someone.bin (9 bytes") && w.out.contains("NOT in this folder (its sealed file eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee.eufile is missing"))
        assertTrue(w.out, w.out.contains("file erased for good (only its name is left): erased.bin"))
        assertFalse("an entry from before files existed says nothing of files", Hard.Recover.blocks(w.out).entries.first { it.key.startsWith("Old login") }.value.contains("files:"))
    }
}
