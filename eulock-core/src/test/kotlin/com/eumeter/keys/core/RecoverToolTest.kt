package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The single-file recovery program (recovery/Recover.java), run for real with
 * `java Recover.java` exactly as the README tells a person to, against vaults
 * this core wrote. If the core's format ever drifts from what Recover.java
 * reads, this fails.
 */
class RecoverToolTest {
    @get:Rule val tmp = TemporaryFolder()

    private val tool = File("recovery/Recover.java").absoluteFile

    private data class Run(val code: Int, val out: String, val err: String)

    private fun recover(folder: File, typed: String, vararg extra: String): Run {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val p = ProcessBuilder(listOf(java, tool.path, folder.path) + extra).start()
        p.outputStream.use { it.write((typed + "\n").toByteArray()) }
        assertTrue("Recover.java timed out", p.waitFor(120, TimeUnit.SECONDS))
        return Run(p.exitValue(), p.inputStream.bufferedReader().readText(), p.errorStream.bufferedReader().readText())
    }

    private fun vault(phrase: Phrase): File {
        val sync = File(tmp.newFolder("sync"), "eulock")
        var now = 1_731_700_000_000L
        val a = VaultSession(VaultKeys.of(phrase), "phone00000000001", FileFolder(tmp.newFolder("l1")), FileFolder(sync), { now++ })
            .also { it.refresh() }
        val mail = a.save(null, EntryDraft(title = "Mail", user = "me@example.org", password = "p\"w\\1\nx",
            urls = listOf("mail.example.org"), totp = "GEZDGNBVGY3TQOJQ"))
        a.save(mail, EntryDraft(title = "Mail", user = "me@example.org", password = "second ✓"))
        val gone = a.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Old note", notes = "line one\nline two"))
        a.delete(gone)
        val b = VaultSession(VaultKeys.of(phrase), "desk000000000002", FileFolder(tmp.newFolder("l2")), FileFolder(sync), { now++ })
            .also { it.refresh() }
        b.save(null, EntryDraft(title = "Bank", user = "acct 42", password = "from the desk"))
        return sync
    }

    @Test fun printsEveryEntryFromTheFolderAlone() {
        val p = Phrase.generate()
        val r = recover(vault(p), p.words().mapIndexed { i, w -> "${i + 1}. $w" }.joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("## Mail"))
        assertTrue(r.out.contains("password: second ✓"))
        assertTrue(r.out.contains("## Bank"))
        assertTrue(r.out.contains("password: from the desk"))
        assertTrue(r.out.contains("one-time code secret") || !r.out.contains("GEZDGNBV"))
        assertTrue(r.out.contains("Deleted"))
        assertTrue(r.out.contains("line two"))
        assertFalse(r.out.contains("could not be read"))
    }

    @Test fun showsOlderVersionsOnRequest() {
        val p = Phrase.generate()
        val r = recover(vault(p), p.words().joinToString(" "), "--history")
        assertTrue(r.out, r.out.contains("older versions"))
        assertTrue(r.out.contains("p\"w\\1"))
    }

    @Test fun fixesOneSlipAgainstTheVault() {
        val p = Phrase.generate()
        val w = p.words().toMutableList(); w[13] = "?"
        val r = recover(vault(p), w.joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertTrue(r.err, r.err.contains("Fixed one slip"))
        assertTrue(r.out.contains("## Bank"))
    }

    @Test fun refusesTheWrongPhrase() {
        val r = recover(vault(Phrase.generate()), Phrase.generate().words().joinToString(" "))
        assertTrue(r.code != 0)
        assertFalse(r.out.contains("## "))
    }

    @Test fun readsALineSealedByAnIndependentImplementation() {
        val dir = File(tmp.newFolder("golden"), "vault").also { it.mkdirs() }
        File(dir, "py00000000000001.eulock").writeText(KeysSealTest.GOLDEN_LINE + "\n")
        val r = recover(dir.parentFile,
            "hamster diagram private dutch cause delay private meat slide toddler razor book happy fancy gospel tennis maple dilemma loan word shrug inflict delay length")
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("password: correct horse"))
    }
}
