package com.eumeter.keys.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * THE OTHER MANAGERS' FILES, DAMAGED AND HOSTILE (docs/EUSAFE.md §14.6). A file a person picks may be cut short
 * by a full disk, be something else under the same ending, or be made to hurt. Whatever it is: it is read whole
 * or refused in words (an IllegalArgumentException with a sentence), in bounded time and memory, and what was
 * read can be saved into a vault that then reports nothing wrong.
 */
class ImportHardTest {
    @get:Rule val tmp = TemporaryFolder()
    private val skipMax = ImportFormats.skipMax
    @After fun putBack() { ImportFormats.skipMax = skipMax }

    private val dir = File("src/test/resources/fixtures/imports").absoluteFile
    private fun bytes(name: String) = File(dir, name).readBytes()
    private val structured = listOf("1password.1pux", "protonpass.zip", "dashlane.zip", "bitwarden.json", "protonpass.json", "keepass.xml")
    private val csvs = listOf("1password.csv", "bitwarden.csv", "protonpass.csv", "keepassxc.csv", "chrome.csv", "edge.csv", "firefox.csv", "safari.csv", "lastpass.csv", "nordpass.csv", "dashlane-credentials.csv")

    /** Read, or the words of the refusal. Anything but a refusal in words (an error, another exception, a blank message) fails here; so does taking too long. */
    private fun read(b: ByteArray, what: () -> String = { "" }): Result<Import.Batch> {
        val t0 = System.nanoTime()
        val got = try { Result.success(Import.read("export") { b.inputStream() }) }
        catch (e: IllegalArgumentException) { assertFalse("${what()}: a refusal has words", e.message.isNullOrBlank()); Result.failure(e) }
        catch (t: Throwable) { throw AssertionError("${what()}: neither read nor refused in words but ${t.javaClass.name}: ${t.message}", t) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("${what()}: took $ms ms", ms < 30_000)
        return got
    }
    private fun shape(b: Import.Batch) = b.items.map { listOf(it.sourceKey, it.draft, it.deleted, it.history, it.marks, it.created, it.changed) }
    private fun zip(files: List<Pair<String, ByteArray>>, level: Int = 9): ByteArray = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
        z.setLevel(level); for ((n, c) in files) { z.putNextEntry(ZipEntry(n)); z.write(c); z.closeEntry() } } }.toByteArray()

    private var saved = 0
    private fun canBeSaved(b: Import.Batch, seed: Long) {
        var now = 1_800_000_000_000L
        val s = VaultSession(VaultKeys.of(ByteArray(32) { 9 }), "dev0000000000001", FileFolder(File(tmp.root, "v${saved++}").also { it.mkdirs() }), null, { now++ }, Hard.Seeded(seed)).also { it.refresh() }
        s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(emptyList<String>(), s.state.problems)
        val before = Hard.fingerprint(s.state)
        val again = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals("the same file again adds nothing and changes nothing", listOf(0, 0), listOf(again.added, again.updated))
        assertEquals(before, Hard.fingerprint(s.state))
    }

    /** A ZIP, a JSON file or an XML file cut anywhere is refused, never taken as a smaller whole. */
    @Test fun aStructuredExportCutShortIsRefusedNeverHalfRead() {
        var cuts = 0
        for (name in structured) {
            val whole = bytes(name); val all = shape(read(whole).getOrThrow())
            for (n in Hard.cuts(whole.size, every = false, stride = 7)) {
                val got = read(whole.copyOf(n)) { "$name cut at $n of ${whole.size}" }
                cuts++
                // the only prefix that is still the whole thing is one that lost nothing but white space at the end
                if (got.isSuccess) assertTrue("$name cut at $n of ${whole.size} was read: only as the whole", shape(got.getOrThrow()) == all && String(whole, n, whole.size - n).isBlank())
            }
        }
        Hard.say("imports/cut structured files", "$cuts cuts of ${structured.size} files, each refused in words")
    }

    /**
     * A CSV has no end to miss: cut between two rows it is a shorter list, and nothing in the file says so. What
     * holds: no cut breaks the reader, and every row before the cut arrives as it would have. (The limit is said
     * in §14.6; the look before the yes shows the count.)
     */
    @Test fun aCsvCutAnywhereIsReadAsFarAsItGoes() {
        var cuts = 0
        for (name in csvs) {
            val whole = bytes(name); val all = shape(read(whole).getOrThrow())
            for (n in Hard.cuts(whole.size, every = false, stride = 5)) {
                val got = read(whole.copyOf(n)) { "$name cut at $n" }; cuts++
                val some = got.getOrNull() ?: continue
                // (one more can be: NordPass's last row only names a folder and is passed over; cut before its "folder" it reads as an item)
                assertTrue("$name cut at $n: no more than the whole", some.items.size <= all.size + 1)
                // all but the last row read are rows of the whole file (the last may be the one the cut went through)
                assertTrue("$name cut at $n: the rows before the cut are the file's", all.containsAll(shape(some).dropLast(1)) || name == "nordpass.csv" && all.containsAll(shape(some).dropLast(2)))
            }
        }
        Hard.say("imports/cut CSV files", "$cuts cuts of ${csvs.size} files, none broke the reader")
    }

    @Test fun xmlMadeToHurtIsRefused() {
        val entry = "<Entry><UUID>AAAAAAAAAAAAAAAAAAAAAA==</UUID><String><Key>Title</Key><Value>T</Value></String><String><Key>Password</Key><Value>&lol;</Value></String></Entry>"
        fun file(head: String, body: String = entry) = "<?xml version=\"1.0\" encoding=\"utf-8\"?>$head<KeePassFile><Root><Group><Name>R</Name>$body</Group></Root></KeePassFile>"
        // the billion laughs, and a file read from the disk by an entity: no DOCTYPE is ever followed
        val laughs = "<!DOCTYPE lolz [<!ENTITY lol \"lol\"><!ENTITY lol2 \"&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;\"><!ENTITY lol3 \"&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;\">]>"
        for (head in listOf(laughs, "<!DOCTYPE x [<!ENTITY lol SYSTEM \"file:///etc/hostname\">]>", "<!DOCTYPE x SYSTEM \"http://127.0.0.1:9/x.dtd\">")) {
            val got = read(file(head).toByteArray())
            assertTrue("a DOCTYPE is refused: ${got.exceptionOrNull()?.message}", got.exceptionOrNull()?.message?.contains("document type") == true)
        }
        assertTrue("an entity nobody declared is refused or left as written", read(file("").toByteArray()).let { it.isFailure || it.getOrThrow().items.single().draft.password == "&lol;" })
        // nested past any stack
        val deep = file("", "<Group>".repeat(200_000) + entry.replace("&lol;", "p") + "</Group>".repeat(200_000))
        assertTrue(read(deep.toByteArray()).exceptionOrNull()?.message?.contains("nested") == true)
        // wide, not deep: 20 000 groups side by side are simply read
        val wide = file("", (1..20_000).joinToString("") { "<Group><Name>g$it</Name>" + entry.replace("&lol;", "p$it").replace("AAAAAAAAAAAAAAAAAAAAAA==", "id$it") + "</Group>" })
        assertEquals(20_000, read(wide.toByteArray()).getOrThrow().items.size)
        // not XML at all behind a "<"
        for (junk in listOf("<", "<<<<", "<KeePassFile>", "<KeePassFile><Root></KeePassFile>", "<html><body>Sign in</body></html>", "<KeePassFile><Root><Group><Entry><String><Key>Title</Key></Entry></Group></Root></KeePassFile>"))
            assertTrue("\"$junk\" is refused", read(junk.toByteArray()).isFailure)
    }

    @Test fun jsonOfTheWrongShapeIsRefusedOrReadForWhatItHolds() {
        val refused = listOf("{", "[", "{}", "[]", "[1,2,3]", "{\"items\":5}", "{\"items\":{}}", "{\"encrypted\":false}", "{\"vaults\":[]}", "null", "{\"items\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}",
            "{\"encrypted\":false,\"items\":" + "{\"a\":".repeat(100_000) + "1" + "}".repeat(100_000) + "}")
        for (j in refused) assertTrue("${j.take(40)} is refused", read(j.toByteArray()).isFailure)
        // every value the wrong type: nothing is taken for a secret that is not text, and nothing breaks
        val odd = """{"encrypted":false,"folders":[7,{"id":3,"name":[1]},null],"items":[null,5,"x",[],{"type":"1","name":{"a":1},"login":[1,2],"fields":{"x":1},"passwordHistory":"no","favorite":"yes","folderId":{},"notes":12,"revisionDate":[]},
            {"type":1,"name":"Kept","login":{"username":5,"password":true,"uris":[null,3,{"uri":7},{"uri":"https://kept.example.org"}],"totp":{}},"fields":[null,4,{"name":null,"value":null,"type":"x"}],"passwordHistory":[null,{"password":3,"lastUsedDate":"never"}],"collectionIds":"x","deletedDate":5}]}"""
        val b = read(odd.toByteArray()).getOrThrow()
        assertTrue(b.items.any { it.draft.title == "Kept" && "https://kept.example.org" in it.draft.urls })
        canBeSaved(b, 1)
        val proton = """{"encrypted":false,"version":7,"vaults":{"a":5,"b":{"name":3,"items":[null,7,{"data":5},{"itemId":4,"data":{"type":9,"metadata":"x","content":[]}},{"itemId":"i","state":"x","data":{"type":"login","metadata":{"name":"Kept","note":4},"content":{"itemEmail":1,"password":"pw","urls":"no","passkeys":[1]},"extraFields":[null,{"fieldName":1,"type":"totp","data":"x"}]}}]}}}"""
        val p = read(proton.toByteArray()).getOrThrow()
        assertEquals("pw", p.items.single { it.draft.title == "Kept" }.draft.password); canBeSaved(p, 2)
        val pux = """{"accounts":[5,{"vaults":[null,{"attrs":3,"items":[4,{"uuid":7,"categoryUuid":5,"overview":"x","details":[]},{"uuid":"u","categoryUuid":"001","state":7,"overview":{"title":"Kept","urls":[1,{"url":3}],"tags":"t"},"details":{"loginFields":[null,{"designation":"password","value":"pw"}],"sections":[3,{"fields":[null,{"title":4,"value":{"concealed":5}},{"value":"x"}]}],"passwordHistory":[7,{"value":4,"time":"x"}]}}]}]}]}"""
        val o = read(pux.toByteArray()).getOrThrow()
        assertEquals("pw", o.items.single { it.draft.title == "Kept" }.draft.password); canBeSaved(o, 3)
    }

    /** One value of several megabytes, 60 000 rows, 300 columns: read, and what is read can be kept. */
    @Test(timeout = 300_000) fun hugeFieldsAndLongFilesAreRead() {
        val big = "x".repeat(6 * 1024 * 1024)
        val csv = read("name,url,username,password,note\nBig,https://big.example.org,me,$big,n\n".toByteArray()).getOrThrow()
        assertEquals(big.length, csv.items.single().draft.password.length)
        val json = read("""{"encrypted":false,"items":[{"type":1,"name":"Big","notes":"$big","login":{"username":"me","password":"pw"}}]}""".toByteArray()).getOrThrow()
        assertEquals(big.length, json.items.single().draft.notes.length)
        val xml = read("<KeePassFile><Root><Group><Name>R</Name><Entry><UUID>AQ==</UUID><String><Key>Title</Key><Value>Big</Value></String><String><Key>Notes</Key><Value>$big</Value></String></Entry></Group></Root></KeePassFile>".toByteArray()).getOrThrow()
        assertEquals(big.length, xml.items.single().draft.notes.length)
        canBeSaved(Import.Batch(csv.source, listOf(csv.items.single().let { Import.Item(it.sourceKey, it.draft.copy(password = "y".repeat(300_000)), category = it.category) }), emptyList(), emptyList()), 4)
        val many = read(("name,url,username,password\n" + (1..60_000).joinToString("\n") { "Site $it,https://s$it.example.org,user$it,pw-$it" }).toByteArray()).getOrThrow()
        assertEquals(60_000, many.items.size); assertEquals(60_000, many.items.map { it.sourceKey }.toSet().size)
        val wideHead = (1..300).joinToString(",") { "col$it" }
        val wide = read("name,url,username,password,$wideHead\nWide,https://w.example.org,me,pw,${(1..300).joinToString(",") { "v$it" }}\n".toByteArray()).getOrThrow()
        assertEquals("every column a person's file has is kept", 300, wide.items.single().draft.fields.size)
        canBeSaved(wide, 5)
        // over the bound: said, not tried
        val over = java.io.SequenceInputStream(java.util.Collections.enumeration(List(66) { ByteArray(1 shl 20) { 'a'.code.toByte() }.inputStream() }))
        val e = runCatching { Import.read("x.csv") { over } }.exceptionOrNull()
        assertTrue("${e?.message}", e is IllegalArgumentException && e.message!!.contains("too large"))
    }

    /** ZIPs made to unpack without end, in each of the places a ZIP of ours has. */
    @Test(timeout = 300_000) fun zipBombsAreRefusedOrReadPast() {
        val pux = java.util.zip.ZipInputStream(bytes("1password.1pux").inputStream()).use { z -> generateSequence { z.nextEntry }.first { it.name == "export.data" }; z.readBytes() }
        val zeros = ByteArray(1 shl 20)
        fun bomb(name: String, mb: Int, before: List<Pair<String, ByteArray>> = emptyList(), after: List<Pair<String, ByteArray>> = emptyList()): ByteArray = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
            for ((n, c) in before) { z.putNextEntry(ZipEntry(n)); z.write(c); z.closeEntry() }
            z.putNextEntry(ZipEntry(name)); repeat(mb) { z.write(zeros) }; z.closeEntry()
            for ((n, c) in after) { z.putNextEntry(ZipEntry(n)); z.write(c); z.closeEntry() } } }.toByteArray()
        val whole = shape(read(bytes("1password.1pux")).getOrThrow())

        // the export itself, and each of its sisters, unpacking past the bound
        for (name in listOf("export.data", "Proton Pass/data.json", "credentials.csv"))
            assertTrue("$name of 96 MB is refused", read(bomb(name, 96)).exceptionOrNull()?.message?.contains("too large") == true)
        assertTrue("two that are each under the bound and together over it", read(zip(listOf("credentials.csv" to ByteArray(40 shl 20) { 'a'.code.toByte() }, "securenotes.csv" to ByteArray(40 shl 20) { 'a'.code.toByte() }))).isFailure)

        // attached files are read past, never kept: a large one costs time, not memory, and past the limit reading stops
        ImportFormats.skipMax = 8L shl 20
        assertEquals("a 4 MB attachment is read past", whole, shape(read(bomb("files/a/photo.jpg", 4, before = listOf("export.data" to pux))).getOrThrow()))
        assertEquals("an attachment without end AFTER the export: the export is in hand and whole", whole, shape(read(bomb("files/a/photo.jpg", 64, before = listOf("export.data" to pux))).getOrThrow()))
        assertTrue("the same BEFORE the export: refused, the export was never reached",
            read(bomb("files/a/photo.jpg", 64, after = listOf("export.data" to pux))).exceptionOrNull()?.message?.contains("too large") == true)
        assertTrue("a ZIP of CSVs with such a file between them: refused, a later CSV may be missing",
            read(bomb("other.bin", 64, before = listOf("credentials.csv" to bytes("dashlane-credentials.csv")))).isFailure)
        ImportFormats.skipMax = skipMax

        // 100 001 files; a ZIP inside a ZIP; no export inside; names that climb out of the folder
        assertTrue(read(zip((0..100_000).map { "f$it" to ByteArray(0) } + ("export.data" to pux), level = 1)).exceptionOrNull()?.message?.contains("too many") == true)
        assertTrue("a ZIP in a ZIP is not opened", read(zip(listOf("inner.zip" to bytes("1password.1pux")))).isFailure)
        assertTrue(read(zip(listOf("readme.txt" to "hello".toByteArray()))).exceptionOrNull()?.message?.contains("holds no export") == true)
        assertEquals("nothing is ever written to a path a ZIP names", whole, shape(read(zip(listOf("../../../../tmp/eusafe-evil" to "x".toByteArray(), "export.data" to pux, "/etc/passwd" to "x".toByteArray()))).getOrThrow()))
        assertFalse(File("/tmp/eusafe-evil").exists())
        // an empty ZIP, and ZIP's first bytes with nothing after
        assertTrue(read(zip(emptyList())).isFailure); assertTrue(read(byteArrayOf(0x50, 0x4b, 3, 4)).isFailure)
    }

    private fun mutate(r: Random, b: ByteArray): ByteArray {
        val out = b.copyOf()
        if (out.isEmpty()) return out
        return when (r.nextInt(5)) {
            0 -> { repeat(1 + r.nextInt(6)) { out[r.nextInt(out.size)] = r.nextInt(256).toByte() }; out }
            1 -> { val at = r.nextInt(out.size); val n = r.nextInt(minOf(200, out.size - at) + 1); out.copyOfRange(0, at) + out.copyOfRange(at + n, out.size) }                 // a span gone
            2 -> { val at = r.nextInt(out.size); val n = r.nextInt(minOf(200, out.size - at) + 1); out.copyOfRange(0, at + n) + out.copyOfRange(at, out.size) }                // a span twice
            3 -> { val at = r.nextInt(out.size); out.copyOfRange(0, at) + listOf("\"", "\n", ",", "{", "}", "[", "]", "<", ">", "&", "\u0000", "﻿", "</Entry>", "<Entry>", "null", "\"\"", "\r")[r.nextInt(17)].toByteArray() + out.copyOfRange(at, out.size) }
            else -> { val a = r.nextInt(out.size); val c = r.nextInt(out.size); val lo = minOf(a, c); val hi = maxOf(a, c); out.copyOfRange(0, lo) + out.copyOfRange(hi, out.size) + out.copyOfRange(lo, hi) }   // the middle moved to the end
        }
    }

    @Test fun everyFixtureDamagedAtRandomIsRefusedOrReadAndCanBeKept() {
        val all = (structured + csvs + listOf("1password.1pux")).map { it to bytes(it) }
        val pux = java.util.zip.ZipInputStream(bytes("1password.1pux").inputStream()).use { z -> generateSequence { z.nextEntry }.first { it.name == "export.data" }; z.readBytes() }
        val protonData = bytes("protonpass.json")
        var took = 0; var refused = 0
        val n = Hard.seeds("imports/damaged fixtures", 10_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            val (name, whole) = all[r.nextInt(all.size)]
            var b = when (r.nextInt(8)) {
                0 -> zip(listOf("export.data" to mutate(r, pux)))                              // a sound ZIP around a damaged export
                1 -> zip(listOf("Proton Pass/data.json" to mutate(r, protonData)))
                2 -> zip(listOf("credentials.csv" to mutate(r, bytes("dashlane-credentials.csv")), "securenotes.csv" to mutate(r, bytes("chrome.csv"))))
                else -> mutate(r, whole)
            }
            if (r.nextInt(4) == 0) b = mutate(r, b)
            val got = read(b) { "$name, ${b.size} bytes" }
            val batch = got.getOrNull()
            if (batch == null) refused++ else { took++; canBeSaved(batch, seed) }
        }
        assertTrue("some are read ($took) and some refused ($refused)", took > n / 20 && refused > n / 20)
        Hard.say("imports/damaged fixtures", "$took read and saved twice, $refused refused in words")
    }

    /** What is refused says why, and where there is a way round it says that. */
    @Test fun theFilesNotReadSayWhyAndWhatToDo() {
        fun words(b: ByteArray) = read(b).exceptionOrNull()?.message ?: "it was read"
        val kdbx = byteArrayOf(0x03, 0xd9.toByte(), 0xa2.toByte(), 0x9a.toByte(), 0x67, 0xfb.toByte(), 0x4b, 0xb5.toByte(), 0, 0, 4, 0) + ByteArray(200)
        words(kdbx).let { assertTrue(it, it.contains("KeePass") && it.contains("XML") && it.contains("CSV")) }
        words(bytes("bitwarden-password-protected.json")).let { assertTrue(it, it.contains("Bitwarden") && it.contains("password") && it.contains(".json")) }
        words(bytes("bitwarden-account-encrypted.json")).let { assertTrue(it, it.contains("Bitwarden") && it.contains("account")) }
        words("-----BEGIN PGP MESSAGE-----\n\nwcBMA\n-----END PGP MESSAGE-----\n".toByteArray()).let { assertTrue(it, it.contains("PGP") || it.contains("encrypted")) }
        words("""{"encrypted":true,"version":"1.21","vaults":"wcBMA..."}""".toByteArray()).let { assertTrue(it, it.contains("Proton") && it.contains("encrypted")) }
        words(ByteArray(0)).let { assertTrue(it, it.isNotBlank() && it != "it was read") }
        words("   \n \n".toByteArray()).let { assertTrue(it, it != "it was read") }
        words(ByteArray(4000) { (it * 31).toByte() }).let { assertTrue(it, it.isNotBlank()) }
    }
}
