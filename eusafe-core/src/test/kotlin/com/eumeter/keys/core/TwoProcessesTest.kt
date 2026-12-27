package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * TWO PROCESSES ON ONE VAULT AT THE SAME TIME (2026-12-26, docs/EUSAFE.md §14.54): on Jim's computer two eusafes were
 * started within a second and both stayed, both able to unlock and to save. That must not happen (eusafe-desktop's one claim),
 * and if it ever does, nothing either of them saved may be lost. Real processes here, on a made-up vault.
 */
class TwoProcessesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun writer(dir: File, sync: File, words: String, name: String, n: Int): Process =
        ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.eumeter.keys.core.TwoWriters",
            dir.path, sync.path, words, name, "$n").redirectErrorStream(true).start()

    @Test fun nothingThatTwoProcessesSaveAtOnceIsLost() {
        val phrase = Phrase.generate(); val words = phrase.words().joinToString(" ")
        val local = tmp.newFolder("local"); val sync = tmp.newFolder("sync", "eulock")
        val s = VaultSession(VaultKeys.of(phrase), "aaaa000000000001", FileFolder(local), FileFolder(sync)).also { it.refresh() }
        val both = s.save(null, EntryDraft(title = "Both edit this", password = "0"))
        val n = 150
        val ps = listOf("A", "B", "C").map { it to writer(local, sync, words, it, n) }
        val said = ps.associate { (k, p) -> k to p.inputStream.bufferedReader().readText().also { assertTrue(p.waitFor(300, TimeUnit.SECONDS)) } }
        said.forEach { (k, t) -> assertTrue("$k: $t", t.trim().endsWith("DONE")) }
        for ((where, dir) in listOf("this device's copy" to local, "the folder" to sync)) {
            val v = VaultReader.read(VaultKeys.of(phrase), FileFolder(dir).let { f -> f.vaultFiles().map { it to f.readVault(it).orEmpty() } })
            println("$where: ${v.versionCount} versions, problems ${v.problems}")
        }
        val after = VaultSession(VaultKeys.of(phrase), "aaaa000000000001", FileFolder(local), FileFolder(sync)).also { it.refresh() }
        val have = after.state.entries.map { it.current.title }.toSet()
        val missing = listOf("A", "B", "C").flatMap { k -> (1..n).map { "$k-$it" } }.filter { it !in have }
        println("entries missing: ${missing.size} ${missing.take(10)}")
        val said2 = after.state.entry(both)!!.versions.map { it.password }
        val lostEdits = listOf("A", "B", "C").flatMap { k -> (1..n / 10).map { "$k${it * 10}" } }.filter { it !in said2 }
        println("edits of one entry missing: ${lostEdits.size} ${lostEdits.take(10)}")
        assertEquals("an entry somebody saved is gone", emptyList<String>(), missing)
        assertEquals("an edit somebody saved is not even in the history", emptyList<String>(), lostEdits)
        // (two edits of one entry made on the same moment's count have one number: said, and both kept; nothing else reads as damaged)
        assertEquals("and nothing reads as damaged", emptyList<String>(), after.state.problems.filter { "numbered like another" !in it })
    }
}

/** One of the processes: saves entries of its own and now and then edits the one they share, looking at the folder in between as eusafe does. */
object TwoWriters {
    @JvmStatic fun main(a: Array<String>) {
        val s = VaultSession(VaultKeys.of(PhraseReader.read(a[2]).phrase!!), "aaaa000000000001", FileFolder(File(a[0])), FileFolder(File(a[1]))).also { it.refresh() }
        val shared = s.state.entries.first { it.current.title == "Both edit this" }.uid
        for (i in 1..a[4].toInt()) {
            s.save(null, EntryDraft(title = "${a[3]}-$i", password = "p"))
            if (i % 10 == 0) s.save(shared, EntryDraft(title = "Both edit this", password = "${a[3]}$i"))
            if (i % 25 == 0) s.refresh()
        }
        println("DONE")
    }
}
