package com.eumeter.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class EuTarTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun read(bytes: ByteArray): Map<String, ByteArray> {
        val t = TarIn(bytes.inputStream())
        val out = LinkedHashMap<String, ByteArray>()
        while (true) { val e = t.next() ?: break; out[e.path] = e.data.readBytes() }
        return out
    }

    @Test fun treeRoundTripsInStableOrderWithLongPathsAndSkips() {
        val root = tmp.newFolder("rec")
        File(root, "data.json").writeText("{\"a\":1}")
        File(root, "journal").mkdirs(); File(root, "journal/w1.jsonl").writeText("one\ntwo\n")
        val deep = "rooms/" + "x".repeat(120) + "/" + "y".repeat(90) + ".md"
        File(root, deep).apply { parentFile.mkdirs(); writeText("deep") }
        val longest = "z".repeat(180) + ".txt"           // no '/' to split on: PAX path
        File(root, longest).writeText("pax")
        File(root, "eusuite/x").apply { parentFile.mkdirs(); writeText("not mine") }
        File(root, ".data.json.part").writeText("in flight")
        val big = ByteArray(300_000) { (it * 31).toByte() }
        File(root, "audio.bin").writeBytes(big)

        fun tar(): ByteArray = ByteArrayOutputStream().also { b ->
            TarOut(b).apply { EuTar.writeTree(root, this, skip = { it == "eusuite/" }); finish() }
        }.toByteArray()
        val a = tar()
        assertArrayEquals("the same folder is the same bytes", a, tar())
        val got = read(a)
        assertEquals(setOf("audio.bin", "data.json", "journal/w1.jsonl", deep, longest), got.keys)
        assertArrayEquals(big, got["audio.bin"])
        assertEquals("pax", String(got[longest]!!))
        assertEquals("deep", String(got[deep]!!))
    }

    @Test fun aCutOffStreamIsRefused() {
        val b = ByteArrayOutputStream()
        TarOut(b).apply { bytes("a.txt", ByteArray(2000) { 1 }); bytes("b.txt", "x".toByteArray()); finish() }
        val whole = b.toByteArray()
        for (cut in listOf(whole.size - 512, whole.size - 1100, 700)) {
            try { read(whole.copyOf(cut)); fail("cut at $cut was accepted") } catch (_: IOException) {}
        }
    }

    @Test fun unsafePathsAreRefused() {
        assertFalse(EuTar.safePath("../x")); assertFalse(EuTar.safePath("/etc/x")); assertFalse(EuTar.safePath("a//b"))
        assertTrue(EuTar.safePath("files/a b.json"))
    }

    @Test fun stagedRestoreSetsTheOldDataAsideAndNeverHalfApplies() {
        val files = tmp.newFolder("files"); File(files, "old.txt").writeText("old")
        val stage = tmp.newFolder("stage")
        val b = ByteArrayOutputStream()
        TarOut(b).apply { bytes("files/new.txt", "new".toByteArray()); finish() }
        // a cut-off stream stages nothing
        try { EuRestoreStage.stage(stage, setOf("files"), b.toByteArray().copyOf(600).inputStream()); fail() } catch (_: IOException) {}
        assertFalse(EuRestoreStage.pending(stage))
        // a foreign top-level folder is refused
        val foreign = ByteArrayOutputStream().also { TarOut(it).apply { bytes("etc/x", "x".toByteArray()); finish() } }
        try { EuRestoreStage.stage(stage, setOf("files"), foreign.toByteArray().inputStream()); fail() } catch (_: IOException) {}
        assertEquals(1, EuRestoreStage.stage(stage, setOf("files"), b.toByteArray().inputStream()))
        val before = EuRestoreStage.applyPending(stage, mapOf("files" to files))!!
        assertEquals("new", File(files, "new.txt").readText())
        assertFalse(File(files, "old.txt").exists())
        assertEquals("old", File(before, "files/old.txt").readText())
        assertEquals(null, EuRestoreStage.applyPending(stage, mapOf("files" to files)))
    }
}
