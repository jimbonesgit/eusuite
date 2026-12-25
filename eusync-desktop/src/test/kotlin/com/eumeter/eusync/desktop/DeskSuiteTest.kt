package com.eumeter.eusync.desktop

import com.eumeter.common.EuApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The computer's suite: plain carry folders, picked up when they exist (temp dirs only). */
class DeskSuiteTest {

    @Test fun foldersThatExistArePartsAndTheRestWaitsInEusyncsKeeping() {
        val data = Files.createTempDirectory("desksuite").toFile()
        try {
            val weather = DeskSuite.carryDir(data, EuApps.EUWEATHER).apply { mkdirs() }
            File(weather, "places").mkdirs()
            File(weather, "places/laptop.jsonl").writeText("{}\n")
            File(weather, "places/.laptop.jsonl.part").writeText("half")   // a write in flight
            val suite = DeskSuite.tree(data)
            assertEquals(setOf("euweather/places/laptop.jsonl"), suite.files())

            // an app with no folder here: its files go to eusync's keeping, never a folder of its own.
            // (eusafe was eulock: what is carried stays under eusuite/eulock, the app's own folder is eusafe's)
            assertEquals(File(data, "eusafe/carry"), DeskSuite.carryDir(data, EuApps.EUSAFE))
            suite.write("eulock/vault/phone.eulock", byteArrayOf(1, 2))
            assertTrue(File(DeskSuite.elsewhereDir(data), "eulock/vault/phone.eulock").isFile)
            assertFalse(DeskSuite.carryDir(data, EuApps.EUSAFE).exists())

            // the app makes its folder: the next run hands the file over
            DeskSuite.carryDir(data, EuApps.EUSAFE).mkdirs()
            assertEquals(1, DeskSuite.tree(data).adopt())
            assertTrue(File(DeskSuite.carryDir(data, EuApps.EUSAFE), "vault/phone.eulock").isFile)

            // what eusafe shares with people: nothing of it is eusync's to read or write until eusafe says the person agreed
            val safe = DeskSuite.carryDir(data, EuApps.EUSAFE)
            File(safe, "with/aaaaaaaaaaaaaaaaaaaaaaaa").mkdirs()
            assertEquals(null, DeskSuite.eusafe(data))
            File(safe, "with/.on").writeText("")
            val tree = DeskSuite.eusafe(data)!!
            assertFalse("the mark itself is never carried", tree.files().any { it.endsWith(".on") })
            File(safe, "with/aaaaaaaaaaaaaaaaaaaaaaaa/x.txt").writeText("x")
            assertTrue("the record's pass never takes with/", DeskSuite.tree(data).files().none { it.contains("/with/") })
            File(safe, "with/.on").delete()
            assertEquals(null, DeskSuite.eusafe(data))

            // eumeter and eusync are never parts
            assertFalse(DeskSuite.APPS.any { it == EuApps.EUMETER || it == EuApps.EUSYNC })
        } finally {
            data.deleteRecursively()
        }
    }

    /** A list of lent files is an app's own word, and only eubooks and eureferences lend (docs/EUSYNC_SPEC.md §17): one that an older eusync let into eusafe's folder goes, and is said. */
    @Test fun aListNotTheAppsOwnGoesAsTheFolderIsOpened() {
        val data = Files.createTempDirectory("desksuite").toFile(); val said = ArrayList<String>(); val was = DeskSuite.onMended
        try {
            DeskSuite.onMended = { app, n -> said += "${app.name} $n" }
            val secret = File(data, "id_ed25519").apply { writeText("made up") }; val line = "files/${"1".repeat(32)}\t7\t0\t${secret.path}\n"
            for (app in listOf(EuApps.EUSAFE, EuApps.EUBOOKS, EuApps.EUREFERENCES, EuApps.EUWEATHER)) File(DeskSuite.carryDir(data, app).apply { mkdirs() }, ".lent").writeText(line)
            val trees = listOf(DeskSuite.vault(data)!!, DeskSuite.books(data)!!, DeskSuite.references(data)!!, DeskSuite.tree(data))
            for (t in trees) { assertEquals(emptySet<String>(), t.files()); assertEquals(null, t.read("files/${"1".repeat(32)}.00000")) }
            assertEquals(listOf("eusafe 1", "eubooks 1", "euweather 1"), said)
            assertFalse(File(DeskSuite.carryDir(data, EuApps.EUSAFE), ".lent").exists()); assertEquals("made up", secret.readText())
        } finally { DeskSuite.onMended = was; data.deleteRecursively() }
    }
}
