package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random

/**
 * NEVER READ AS EMPTY, AND FAILING CLOSED (docs/EUSAFE.md §14.3). A vault folder is damaged in every way a
 * disk or a sync tool damages one, and opened: it opens; every version whose line is whole is there, exactly
 * as written; what could not be read is SAID (never passed over); nothing is ever shown that was not written;
 * and a folder that is another vault's, or a newer eusafe's, is not written into by one byte.
 *
 * The folder is read here as a NEW device reads it (nothing of its own to fall back on), which is the hard
 * case: a device with its own copy has that copy as well.
 */
class DamagedInputTest {
    @get:Rule val tmp = TemporaryFolder()

    private val entropy = ByteArray(32) { (it * 5 + 1).toByte() }
    private fun keys() = VaultKeys.of(entropy)
    private val A = "aaaa000000000001"; private val B = "bbbb000000000002"; private val C = "cccc000000000003"

    private var n = 0
    private fun dir(name: String) = File(tmp.root, "$name-${n++}").also { it.mkdirs() }

    private fun open(local: File, sync: File?, device: String, k: VaultKeys = keys(), seed: Long = 5): VaultSession {
        var t = 1_800_000_000_000L + seed * 100_000
        return VaultSession(k, device, FileFolder(local), sync?.let { FileFolder(it) }, { t++ }, Hard.Seeded(seed)).also { it.refresh() }
    }

    private fun login(title: String, password: String = "pw-$title") = EntryDraft(title = title, user = "me", password = password, urls = listOf("https://$title.example.com"))

    /** A folder two devices wrote: A six entries with history, B three. */
    private fun folder(): File {
        val sync = File(dir("sync"), "eulock")
        val a = open(dir("la"), sync, A, seed = 1)
        val ids = (1..6).map { a.save(null, login("a$it")) }
        a.save(ids[0], login("a1", "a1-second")); a.save(ids[0], login("a1", "a1-third"))
        a.delete(ids[1]); a.mark(ids[2]) { it.copy(favourite = true, tags = listOf("t")) }
        val b = open(dir("lb"), sync, B, seed = 2)
        (1..3).forEach { b.save(null, login("b$it")) }
        return sync
    }

    private fun aFile(sync: File) = File(sync, "vault/$A.eulock")
    private fun copy(sync: File): File = File(dir("copy"), "eulock").also { Hard.copyTree(sync, it) }
    private fun asNew(sync: File) = open(dir("lc"), sync, C)

    /** What the vault holds when only [lines] of A's file are whole (B's file is always whole). */
    private fun expected(sync: File, lines: List<String>): VaultState =
        VaultReader.read(keys(), listOf("$A.eulock" to lines.joinToString("\n", postfix = "\n"), "$B.eulock" to File(sync, "vault/$B.eulock").readText()))

    private fun assertHolds(what: String, s: VaultSession, want: VaultState) {
        assertEquals("$what: every whole line is there, as written, and nothing else", Hard.fingerprint(want), Hard.fingerprint(s.state))
        assertTrue("$what: the other device's entries are all there", s.state.live.count { it.current.title.startsWith("b") } == 3)
    }

    @Test fun aFileCutAtAnyByteKeepsEveryWholeLineAndSaysWhatIsCut() {
        val sync = folder()
        val whole = aFile(sync).readBytes()
        val text = String(whole, Charsets.UTF_8)
        val lines = text.lines().filter { it.isNotBlank() }
        val lastTwo = whole.size - (lines.takeLast(2).sumOf { it.length + 1 })
        val cuts = ((0 until lastTwo step 5) + (lastTwo..whole.size)).toList()
        var count = 0
        for (cut in cuts) {
            val c = copy(sync)
            aFile(c).writeBytes(whole.copyOf(cut))
            val kept = String(whole.copyOf(cut), Charsets.UTF_8)
            // the lines that are whole: all that end in a break, and a last one that is complete but for its break
            // (a line that lost ALL its closing "=" signs still says all it said: base64 reads the same without them)
            fun wholeOf(piece: String) = lines.firstOrNull { it == piece || it.trimEnd('=') == piece }
            val wholeLines = kept.lines().filter { it.isNotBlank() }.mapNotNull(::wholeOf)
            // A cut line is said. The one exception the design names: a piece that is the very beginning of a whole
            // line also there (here: a few letters of the "EL1 <key id> " every line starts with) says nothing that
            // line doesn't, and is taken for the leftover of an interrupted write.
            val torn = kept.lines().any { piece -> piece.isNotBlank() && wholeOf(piece) == null && wholeLines.none { it.startsWith(piece) } }
            val s = asNew(c)
            assertHolds("cut at $cut of ${whole.size}", s, expected(sync, wholeLines))
            if (torn) assertTrue("cut at $cut: the cut line is said, found ${s.state.problems}", s.state.problems.any { "$A.eulock" in it && "damaged or cut off" in it })
            else if (cut > 0) assertEquals("cut at $cut (on a line's end, or a few letters into the next): nothing to say", emptyList<String>(), s.state.problems)
            // the file is its owner's: a reader never rewrites it, cut or not
            assertEquals("cut at $cut: the owner's file is left as found", kept, aFile(c).readText())
            val wholeLinesAsCut = kept.lines().filter { it.isNotBlank() && wholeOf(it) != null }
            // The owner itself. (1) Its own copy cut there by a crash in mid-save, the folder still holding the
            // whole lines before: it opens with those, the cut tail is cleared away (not reported for ever), and it writes on.
            val la = dir("la2"); File(la, "vault").mkdirs(); File(la, "vault/$A.eulock").writeBytes(whole.copyOf(cut))
            val c1 = copy(sync); aFile(c1).writeText(wholeLinesAsCut.dropLast(if (kept.endsWith("\n")) 0 else 1).joinToString("") { it + "\n" })
            val owner = open(la, c1, A, seed = 9)
            assertHolds("the owner, cut at $cut", owner, expected(sync, wholeLines))
            assertEquals("the owner's own cut tail is cleared away", emptyList<String>(), owner.state.problems)
            owner.save(null, login("after"))
            assertEquals(emptyList<String>(), owner.state.problems)
            // (2) Its own copy whole, the folder's copy cut there (a write into the folder that did not finish, as a
            // phone's can be): it opens whole, says nothing, and the folder's copy is whole again.
            val lw = dir("la2w"); File(lw, "vault").mkdirs(); File(lw, "vault/$A.eulock").writeBytes(whole)
            val whole2 = open(lw, c, A, seed = 10)
            assertHolds("the owner, the folder cut at $cut", whole2, expected(sync, lines))
            assertEquals(emptyList<String>(), whole2.state.problems)
            assertTrue("the folder's copy is whole again", aFile(c).readLines().containsAll(lines))
            assertEquals("and a new device reads it whole, with nothing to say", Hard.fingerprint(expected(sync, lines)) to emptyList<String>(), asNew(c).state.let { Hard.fingerprint(it) to it.problems })
            count++
        }
        Hard.say("damaged/cut", "$count cut points of a ${whole.size}-byte file")
    }

    @Test fun aZeroLengthFileIsSaidAndNeverReadAsAnEmptyVault() {
        val sync = folder()
        val c = copy(sync)
        aFile(c).writeBytes(ByteArray(0))
        val s = asNew(c)
        assertHolds("A's file empty", s, expected(sync, emptyList()))
        assertTrue("an empty vault file is said: ${s.state.problems}", s.state.problems.any { "$A.eulock" in it && "empty" in it })
        // every file empty: the vault shows nothing, and says why
        File(c, "vault/$B.eulock").writeBytes(ByteArray(0))
        val t = asNew(c)
        assertEquals(0, t.state.entries.size)
        assertEquals("both said", 2, t.state.problems.count { "empty" in it })
        // a device that holds its own copy loses nothing to an empty file in the folder, and carries what the folder lost in its own file
        val la = dir("la3"); open(la, sync, A, seed = 20)
        val b = open(dir("lb2"), sync, B, seed = 3)
        val before = Hard.fingerprint(b.state)
        aFile(sync).writeBytes(ByteArray(0))
        b.refresh()
        assertEquals("what this device held stays", before, Hard.fingerprint(b.state))
        assertEquals("the owner's file is left to its owner", 0L, aFile(sync).length())
        asNew(sync).state.let { n ->
            assertEquals("the folder alone is the whole vault again, before the owner ever comes back", before, Hard.fingerprint(n))
            assertTrue("and the empty file is still said: ${n.problems}", n.problems.any { "$A.eulock" in it && "empty" in it })
        }
        val size = File(sync, "vault/$B.eulock").length()
        b.refresh(); b.refresh()
        assertEquals("carried once, not again at every look", size, File(sync, "vault/$B.eulock").length())
        // the owner opens again: its file is whole in the folder, and nothing is said any more
        open(la, sync, A, seed = 21)
        b.refresh()
        assertEquals(emptyList<String>(), b.state.problems)
        assertEquals(before, Hard.fingerprint(asNew(sync).state))
    }

    @Test fun everyFlippedBitIsCaughtAndSaid() {
        val sync = folder()
        val whole = aFile(sync).readBytes()
        val lines = String(whole, Charsets.UTF_8).lines().filter { it.isNotBlank() }
        val all = Hard.versions(expected(sync, lines))
        var flips = 0; var silentSame = 0
        var start = 0
        for ((li, line) in lines.withIndex()) {
            if (li == 0 || li == lines.size / 2 || li == lines.size - 1) {
                val body = line.lastIndexOf(' ') + 1
                // the format tag, the key id and both spaces; the nonce; a stride through the ciphertext; the tag
                val at = ((0 until body + 16) + (body + 16 until line.length - 24 step 9) + (line.length - 24 until line.length)).distinct()
                val without = Hard.versions(expected(sync, lines.filterIndexed { i, _ -> i != li }))
                for (pos in at) for (bit in 0..7) {
                    val bytes = whole.copyOf()
                    bytes[start + pos] = (bytes[start + pos].toInt() xor (1 shl bit)).toByte()
                    val c = copy(sync)
                    aFile(c).writeBytes(bytes)
                    val s = asNew(c)
                    val got = Hard.versions(s.state)
                    val what = "line $li, character $pos, bit $bit"
                    // either the line no longer opens (its version is absent, and that is SAID), or the flip changed
                    // nothing that is read (unused bits of the last base64 group): never a version that was not written
                    if (got == all) silentSame++
                    else {
                        assertEquals("$what: only that line's version is missing, nothing is altered", without, got)
                        assertTrue("$what: the damaged line is said, found ${s.state.problems}", s.state.problems.any { "$A.eulock" in it })
                    }
                    flips++
                }
            }
            start += line.length + 1
        }
        assertTrue("almost every flip must break the line ($silentSame of $flips did not)", silentSame < flips / 50)
        Hard.say("damaged/bit flips", "$flips flips, $silentSame changed nothing that is read")
    }

    @Test fun aFileOfGarbageIsSaidAndTheRestIsKept() {
        val sync = folder()
        val lines = aFile(sync).readLines().filter { it.isNotBlank() }
        val r = Random(Hard.seed0)
        var count = 0
        repeat(40) { i ->
            val c = copy(sync)
            val junk = ByteArray(1 + r.nextInt(6000)).also { r.nextBytes(it) }
            when (i % 4) {
                0 -> aFile(c).writeBytes(junk)                                           // A's file is garbage
                1 -> File(c, "vault/zzzz.eulock").writeBytes(junk)                       // a stray file of garbage
                2 -> aFile(c).appendBytes(junk)                                          // garbage after the real lines
                else -> aFile(c).writeBytes(junk + "\n".toByteArray() + aFile(sync).readBytes())   // and before them
            }
            val s = asNew(c)
            assertHolds("garbage case $i", s, expected(sync, if (i % 4 == 0) emptyList() else lines))
            // (all-whitespace garbage would be nothing to report; 1+ random bytes practically never are)
            assertTrue("garbage case $i is said: ${s.state.problems}", s.state.problems.isNotEmpty())
            s.save(null, login("after"))
            count++
        }
        Hard.say("damaged/garbage", "$count files")
    }

    @Test(timeout = 60_000) fun aHugeLineIsRefusedInGoodTime() {
        val sync = folder()
        val lines = aFile(sync).readLines().filter { it.isNotBlank() }
        val c = copy(sync)
        aFile(c).appendText("EL1 ${keys().keyId} " + "A".repeat(6_000_000) + "\n")
        File(c, "vault/big.eulock").writeText("x".repeat(6_000_000))
        val t0 = System.currentTimeMillis()
        val s = asNew(c)
        val ms = System.currentTimeMillis() - t0
        assertHolds("a 6 MB line", s, expected(sync, lines))
        assertEquals("both said", 2, s.state.problems.size)
        assertTrue("read in good time (${ms} ms)", ms < 30_000)
        Hard.say("damaged/huge line", "two 6 MB lines read and refused in $ms ms")
    }

    @Test fun duplicateLinesAndConflictCopiesAreOneVault() {
        val sync = folder()
        val lines = aFile(sync).readLines().filter { it.isNotBlank() }
        val want = expected(sync, lines)
        val c = copy(sync)
        aFile(c).writeText((lines + lines + lines.reversed()).joinToString("\n", postfix = "\n"))
        File(c, "vault/$A (1).eulock").writeText(lines.take(4).joinToString("\r\n", postfix = "\r\n"))
        File(c, "vault/$A.sync-conflict-20261214-101010-ABCDEFG.eulock").writeText("﻿" + lines.drop(2).joinToString("\n"))
        File(c, "vault/$B (conflicted copy 2026-12-14).eulock").writeText(File(sync, "vault/$B.eulock").readText().repeat(20))
        val s = asNew(c)
        assertHolds("copies and repeats", s, want)
        assertEquals("nothing to say about a line seen twice", emptyList<String>(), s.state.problems)
        assertEquals(want.versionCount, s.state.versionCount)
    }

    @Test fun anotherPhrasesFolderIsNeverWrittenInto() {
        val sync = folder()
        val other = VaultKeys.of(ByteArray(32) { 9 })
        fun untouched(what: String, c: File, tree: Map<String, String>, s: VaultSession) {
            assertTrue("$what: seen as another vault (${s.folderStatus})", s.folderStatus is VaultSession.FolderStatus.OtherVault)
            s.save(null, login("mine"))
            runCatching { s.refresh() }
            assertEquals("$what: not one byte of the folder changed", tree, Hard.tree(c))
            assertTrue("$what: the save waits on this device, and says so", s.pending && s.state.live.size == 1)
        }
        // as it is: header and lines of the other phrase
        copy(sync).let { c -> val t = Hard.tree(c); untouched("header and lines", c, t, open(dir("lo"), c, C, other)) }
        // the header gone: the lines alone say whose it is
        copy(sync).let { c -> File(c, Layout.HEADER).delete(); val t = Hard.tree(c); untouched("no header", c, t, open(dir("lo"), c, C, other)) }
        // the header damaged (empty, or not JSON)
        for (bad in listOf("", "{", "not json at all", "{\"kind\":\"something-else\"}")) copy(sync).let { c ->
            File(c, Layout.HEADER).writeText(bad); val t = Hard.tree(c); untouched("header \"$bad\"", c, t, open(dir("lo"), c, C, other))
        }
        // and the other way: the right phrase is never taken for a stranger because the header is damaged
        for (bad in listOf("", "{", "not json at all")) copy(sync).let { c ->
            File(c, Layout.HEADER).writeText(bad)
            val s = asNew(c)
            assertTrue("header \"$bad\", our lines: ours (${s.folderStatus})", s.folderStatus is VaultSession.FolderStatus.Ok)
            assertEquals(9, s.state.entries.size)
            assertEquals("the header is put right", keys().keyId, Layout.parseHeader(File(c, Layout.HEADER).readText())?.keyId)
        }
    }

    @Test fun linesOfAnotherPhraseAmongOursAreSaidAndOursKept() {
        val sync = folder()
        val lines = aFile(sync).readLines().filter { it.isNotBlank() }
        val other = VaultKeys.of(ByteArray(32) { 9 })
        val foreign = (1..3).map { Seal.seal(other, "{\"uid\":\"x$it\",\"dev\":\"d\",\"seq\":$it,\"at\":5}".toByteArray(), Hard.Seeded(it.toLong())) }
        val c = copy(sync)
        aFile(c).appendText(foreign.joinToString("\n", postfix = "\n"))
        File(c, "vault/stranger.eulock").writeText(foreign.joinToString("\n", postfix = "\n"))
        val s = asNew(c)
        assertHolds("foreign lines among ours", s, expected(sync, lines))
        assertEquals("said for both files: ${s.state.problems}", 2, s.state.problems.count { "another phrase" in it && other.keyId in it })
        s.save(null, login("after"))
        assertTrue("their lines are still in the file, untouched", aFile(c).readLines().containsAll(foreign))
    }

    @Test fun aNewerFormatIsReadOnlyAndNothingIsWritten() {
        val sync = folder()
        val lines = aFile(sync).readLines().filter { it.isNotBlank() }
        // 1. the header names a later format
        copy(sync).let { c ->
            File(c, Layout.HEADER).writeText(Layout.header(keys().keyId, 1).replace("\"format\": 1", "\"format\": 2"))
            val tree = Hard.tree(c)
            val lc = dir("lc")
            val s = open(lc, c, C)
            assertEquals(VaultSession.FolderStatus.Newer(2), s.folderStatus)
            assertTrue(s.readOnly)
            val localBefore = Hard.tree(lc)
            for ((what, act) in listOf<Pair<String, () -> Unit>>(
                "save" to { s.save(null, login("no")) }, "delete" to { s.delete("x") }, "import" to { s.importItems(listOf(Import.Item("k", login("no"), category = "Login"))) },
                "hold" to { Made.hold(s, "https://shop.example.com", null, "made-1") },
            )) {
                try { act(); fail("$what must be refused on a newer vault") } catch (e: IllegalStateException) { assertTrue(e.message!!.contains("newer eusafe")) }
            }
            s.refresh()
            assertEquals("not one byte of the folder changed", tree, Hard.tree(c))
            assertEquals("nor of this device's copy", localBefore, Hard.tree(lc))
        }
        // 2. no header, and lines of a later format: the same (a header of ours would call it format 1)
        copy(sync).let { c ->
            File(c, Layout.HEADER).delete()
            aFile(c).writeText(lines.joinToString("\n", postfix = "\n") { it.replaceFirst("EL1 ", "EL2 ") })
            File(c, "vault/$B.eulock").delete()
            val tree = Hard.tree(c)
            val s = open(dir("lc"), c, C)
            assertEquals(VaultSession.FolderStatus.Newer(2), s.folderStatus)
            try { s.save(null, login("no")); fail("refused") } catch (_: IllegalStateException) {}
            assertEquals(tree, Hard.tree(c))
        }
        // 3. this format's header, some later-format lines among ours: ours are read, theirs said and kept in the file
        copy(sync).let { c ->
            val later = lines.take(2).map { it.replaceFirst("EL1 ", "EL7 ") }
            aFile(c).writeText((later + lines.drop(2)).joinToString("\n", postfix = "\n"))
            val s = asNew(c)
            assertHolds("two later-format lines", s, expected(sync, lines.drop(2)))
            assertTrue("said: ${s.state.problems}", s.state.problems.any { "2 lines from a newer eusafe" in it })
            s.save(null, login("after"))
            assertTrue("kept in the owner's file", aFile(c).readLines().containsAll(later))
        }
    }

    @Test fun thisDevicesOwnCopyLostIsTakenBackFromTheFolderAndNumberedOn() {
        val sync = folder()
        val la = dir("la4")
        val a = open(la, sync, A, seed = 11)
        val max = a.state.maxSeq.getValue(A)
        File(la, "vault/$A.eulock").delete()
        val again = open(la, sync, A, seed = 12)
        assertEquals("all of it is back", 9, again.state.entries.size)
        val uid = again.save(null, login("next"))
        assertEquals("numbered after what the folder held, never over it", max + 1, again.state.entry(uid)!!.current.seq)
        assertEquals(emptyList<String>(), again.state.problems)
    }

    @Test fun aFolderThatCannotBeWrittenKeepsTheChangeHereAndSaysSo() {
        val sync = folder()
        val la = dir("la5")
        val a = open(la, sync, A, seed = 13)
        // the folder's vault/ is no folder any more (a sync tool's mishap)
        File(sync, "vault").deleteRecursively(); File(sync, "vault").writeText("not a folder")
        a.refresh()
        assertTrue("said as unavailable: ${a.folderStatus}", a.folderStatus is VaultSession.FolderStatus.Unavailable)
        assertEquals("everything is still here", 9, a.state.entries.size)
        a.save(null, login("kept"))
        assertTrue(a.pending)
        assertEquals("the folder's stray file is not written over", "not a folder", File(sync, "vault").readText())
        assertEquals("and the change is in this device's copy", 10, open(la, null, A, seed = 14).state.entries.size)
    }

    /** What a version must have to be one at all; a sealed line that opens but holds less is said, never shown. */
    @Test fun linesThatOpenButAreNoVersionAreSaid() {
        val sync = folder()
        val k = keys()
        val bad = listOf("", "[]", "7", "null", "{}", "{\"uid\":\"u\"}", "{\"uid\":\"u\",\"dev\":\"d\",\"seq\":-1,\"at\":5}", "{\"uid\":\"u\",\"dev\":\"d\",\"seq\":1,\"at\":0}",
            "{\"uid\":\" \",\"dev\":\"d\",\"seq\":1,\"at\":5}", "{\"uid\":\"u\",\"dev\":\"d\",\"seq\":1,\"at\":5", "\u0000\u0001", "{\"uid\":{},\"dev\":[],\"seq\":\"x\",\"at\":\"y\"}")
        val c = copy(sync)
        File(c, "vault/odd.eulock").writeText(bad.joinToString("\n", postfix = "\n") { Seal.seal(k, it.toByteArray(), Hard.Seeded(1)) })
        val s = asNew(c)
        assertEquals(9, s.state.entries.size)
        assertTrue("said: ${s.state.problems}", s.state.problems.any { "odd.eulock" in it && "unreadable inside" in it })
        assertFalse(s.state.entries.any { it.uid.isBlank() })
    }
}
