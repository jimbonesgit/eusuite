package com.eumeter.keys.core

import com.eumeter.keys.core.seal.RecordKey
import com.eumeter.keys.core.seal.RecordSealDev
import com.eumeter.keys.core.seal.SealedFile
import com.eumeter.keys.core.seal.SealedFolder
import com.eumeter.keys.core.seal.SealedJournal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.random.Random

/** The sealed-record codec (docs/RECORD_SEAL.md) — built, not deployed. */
class RecordSealTest {
    @get:Rule val tmp = TemporaryFolder()

    private val e = ByteArray(32) { (it * 7).toByte() }
    private val key = RecordKey.record(e)
    private val S = SealedFile.SEGMENT

    private fun mustFail(what: String, f: () -> Unit) { try { f(); fail("$what was accepted") } catch (_: IOException) {} }
    // (a sealed file is sealed under its name since 2026-12-25, SixthReaderTest: these tests are about everything else, under one name)
    private fun SealedFile.seal(plain: ByteArray, key: RecordKey) = seal(plain, key, "data.json")
    private fun SealedFile.open(sealed: ByteArray, key: RecordKey) = open(sealed, key, "data.json")

    @Test fun keysPerScopeFromTheWords() {
        assertEquals(VaultKeys.keyIdOf(e), key.keyId)
        val room = RecordKey.room(e, "room-1")
        val sealed = SealedFile.seal("x".toByteArray(), room)
        mustFail("a room's file opened with the record key") { SealedFile.open(sealed, key) }
        assertEquals("x", String(SealedFile.open(sealed, RecordKey.room(e, "room-1"))))
        mustFail("another room's key") { SealedFile.open(sealed, RecordKey.room(e, "room-2")) }
    }

    @Test fun roundTripsAtEverySegmentEdge() {
        for (n in listOf(0, 1, S - 1, S, S + 1, 2 * S, 3 * S + 17, 1_000_000)) {
            val plain = Random(n).nextBytes(n)
            val sealed = SealedFile.seal(plain, key)
            assertTrue(SealedFile.looksSealed(sealed)); assertEquals(key.keyId, SealedFile.keyIdOf(sealed))
            assertArrayEquals("size $n", plain, SealedFile.open(sealed, key))
        }
        // two seals of the same text differ (fresh per-file key)
        assertNotEquals(SealedFile.seal("same".toByteArray(), key).toList(), SealedFile.seal("same".toByteArray(), key).toList())
    }

    @Test fun tamperingCuttingAndReorderingAreDetected() {
        val plain = Random(1).nextBytes(3 * S + 100)
        val sealed = SealedFile.seal(plain, key)
        val seg = S + 16; val h = SealedFile.HEADER
        mustFail("a flipped bit") { SealedFile.open(sealed.copyOf().also { it[h + 10] = (it[h + 10].toInt() xor 1).toByte() }, key) }
        mustFail("a flipped header bit") { SealedFile.open(sealed.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }, key) }
        mustFail("cut at a segment boundary") { SealedFile.open(sealed.copyOf(h + 3 * seg), key) }
        mustFail("cut inside a segment") { SealedFile.open(sealed.copyOf(h + seg + 100), key) }
        mustFail("an extra byte") { SealedFile.open(sealed + byteArrayOf(0), key) }
        val swapped = sealed.copyOf().also { s ->
            val a = s.copyOfRange(h, h + seg); val b = s.copyOfRange(h + seg, h + 2 * seg)
            b.copyInto(s, h); a.copyInto(s, h + seg)
        }
        mustFail("two segments swapped") { SealedFile.open(swapped, key) }
        mustFail("another phrase") { SealedFile.open(sealed, RecordKey.record(ByteArray(32) { 1 })) }
        mustFail("a plain file read as sealed") { SealedFile.open("{\"rows\":[]}".toByteArray(), key) }
    }

    @Test fun aJournalStaysAppendOnlyUnderSealing() {
        val f = SealedFolder(tmp.newFolder("rec"), key)
        f.appendRows("w1", listOf(1L to "{\"uid\":\"a\",\"v\":1}", 2L to "{\"uid\":\"b\",\"v\":1}"))
        f.appendRows("w1", listOf(3L to "{\"uid\":\"a\",\"v\":2}"))
        val r = f.readJournal("w1")
        assertEquals(listOf(1L, 2L, 3L), r.rows.map { it.first }); assertEquals(0, r.damaged)
        val file = File(f.root, "journal/w1.jsonl")
        val lines = file.readLines()
        assertTrue("header plain and marked", lines[0].contains("\"seal\":\"ER1\""))
        // (the field's name WITH its quotes: a sealed line is base64, where the three letters "uid" alone turn up by chance
        // about once in a thousand runs, and did on 2026-12-23; a quote never does)
        assertTrue("no row in the clear", lines.drop(1).none { it.contains("\"uid\"") })
        // stamps readable without a key: eusync's gaps and watermarks still work
        assertEquals(listOf(1L, 2L, 3L), lines.drop(1).map { SealedJournal.stampOf(it) })
        // a damaged line fails alone and is counted; its neighbours read
        file.writeText(lines.mapIndexed { i, l -> if (i == 2) l.dropLast(4) + "AAAA" else l }.joinToString("\n", postfix = "\n"))
        val d = f.readJournal("w1")
        assertEquals(listOf(1L, 3L), d.rows.map { it.first }); assertEquals(1, d.damaged)
        // a line moved into another writer's journal fails
        val moved = SealedJournal.open(key, "w2", lines[1])
        assertTrue(moved is SealedJournal.Line.Damaged)
        // a torn last line (interrupted append) is damaged, not glued to the next append
        file.appendText(lines[3].take(20))
        f.appendRows("w1", listOf(4L to "{\"uid\":\"c\"}"))
        assertEquals(listOf(1L, 3L, 4L), f.readJournal("w1").rows.map { it.first })
    }

    @Test fun aFolderMigratesInAndOutWithoutLoss() {
        val root = tmp.newFolder("m")
        val data = "{\"rows\":[" + (1..50_000).joinToString(",") { "{\"n\":$it}" } + "]}"
        File(root, "data.json").writeText(data)
        val f = SealedFolder(root, key)
        f.migrateIn(listOf("data.json", "missing.json"))
        assertFalse(File(root, "data.json").exists()); assertTrue(f.exists("data.json"))
        assertFalse("nothing in the clear on disk", File(root, "data.json.enc").readBytes().toString(Charsets.ISO_8859_1).contains("\"rows\""))
        assertEquals(data, f.readText("data.json"))
        f.writeText("data.json", "{\"rows\":[]}")
        assertEquals("{\"rows\":[]}", f.readText("data.json"))
        f.migrateOut(listOf("data.json"))
        assertEquals("{\"rows\":[]}", File(root, "data.json").readText()); assertFalse(f.exists("data.json"))
    }

    @Test fun theDeveloperSwitchIsOffUnlessBothAreSet() {
        val flag = File(tmp.root, "flag")
        assertFalse(RecordSealDev.enabled(flag, null))
        assertFalse(RecordSealDev.enabled(flag, "on"))
        flag.writeText("")
        assertFalse(RecordSealDev.enabled(flag, null))
        assertTrue(RecordSealDev.enabled(flag, "on"))
        assertNull(System.getProperty(RecordSealDev.PROPERTY))
    }
}
