package com.eumeter.keys.core

import com.eumeter.common.EuTar
import com.eumeter.common.TarIn
import com.eumeter.common.TarOut
import com.eumeter.keys.core.protect.BackupLayout
import com.eumeter.keys.core.protect.BackupStore
import com.eumeter.keys.core.protect.Box
import com.eumeter.keys.core.protect.Chunker
import com.eumeter.keys.core.protect.DirStore
import com.eumeter.keys.core.protect.Keep
import com.eumeter.keys.core.protect.ProtectKeys
import com.eumeter.keys.core.protect.ProtectState
import com.eumeter.keys.core.protect.Protector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random

class ProtectTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phrase = Phrase(ByteArray(32) { it.toByte() })
    private val keys = ProtectKeys.of(phrase)
    private val zone: ZoneId = ZoneOffset.UTC

    private fun bytes(n: Int, seed: Int) = Random(seed).nextBytes(n)

    @Test fun keysAreDerivedPerPurposeAndRebuiltFromTheWords() {
        val again = ProtectKeys.of(Phrase(ByteArray(32) { it.toByte() }))
        assertEquals(keys.keyId, again.keyId)
        assertEquals(VaultKeys.of(phrase).keyId, keys.keyId)
        assertEquals(keys.chunkId("x".toByteArray()), again.chunkId("x".toByteArray()))
        val other = ProtectKeys.of(Phrase(ByteArray(32) { (it + 1).toByte() }))
        assertNotEquals(keys.chunkId("x".toByteArray()), other.chunkId("x".toByteArray()))
        // the device's private copy round-trips
        assertEquals(keys.chunkId("y".toByteArray()), ProtectKeys.import(keys.export())!!.chunkId("y".toByteArray()))
        // the vault key never opens a backup file
        val sealed = Box.seal(keys, "version", "hello".toByteArray(), SecureRandom())
        assertTrue(Box.open(other, "version", sealed) is Box.Opened.Damaged)
        assertEquals("hello", String((Box.open(keys, "version", sealed) as Box.Opened.Ok).plain))
        assertTrue("bound to what it is", Box.open(keys, "chunk 00", sealed) is Box.Opened.Damaged)
    }

    @Test fun chunkingIsContentDefinedAndBounded() {
        val data = bytes(3_000_000, 1)
        fun cut(d: ByteArray): List<ByteArray> {
            val c = Chunker(d.inputStream(), keys.chunkerSeed); val out = ArrayList<ByteArray>()
            while (true) { val p = c.next() ?: break; out += p.bytes.copyOf(p.length) }
            return out
        }
        val a = cut(data)
        assertArrayEquals(data, a.fold(ByteArray(0)) { acc, b -> acc + b })
        assertTrue(a.dropLast(1).all { it.size in Chunker.MIN..Chunker.MAX })
        // insert 100 bytes near the start: almost every later piece is the same
        val edited = data.copyOfRange(0, 50_000) + bytes(100, 9) + data.copyOfRange(50_000, data.size)
        val b = cut(edited)
        val ids = a.map { keys.chunkId(it) }.toSet()
        val changed = b.count { keys.chunkId(it) !in ids }
        assertTrue("only pieces near the edit change ($changed of ${b.size})", changed <= 2)
    }

    @Test fun backupListRestoreRoundTripAcrossTwoStoresAndDedupes() {
        val s1 = DirStore(tmp.newFolder("usb")); val s2 = DirStore(tmp.newFolder("carry"))
        var now = 1_700_000_000_000L
        val p = Protector(keys, clock = { now })
        val data = bytes(2_000_000, 2)
        val o1 = p.backup("eumeter", "dev1", "Pixel", data.inputStream(), listOf(s1, s2), zone = zone)
        assertTrue(o1.allOk); assertEquals(data.size.toLong(), o1.size)
        now += 86_400_000L
        val edited = data.copyOf().also { for (i in 1_000_000 until 1_000_050) it[i] = 0 }
        val o2 = p.backup("eumeter", "dev1", "Pixel", edited.inputStream(), listOf(s1, s2), zone = zone)
        assertTrue("an unchanged day sends only the pieces around the change", o2.results.all { it.newPieces <= 2 })
        val list = p.versions(s1, "eumeter")
        assertEquals(2, list.versions.size); assertTrue(list.problems.isEmpty())
        assertEquals("Pixel", list.versions[0].deviceName)
        val out = ByteArrayOutputStream()
        p.restore(s2, list.versions[0], out); assertArrayEquals(edited, out.toByteArray())
        out.reset(); p.restore(s1, list.versions[1], out); assertArrayEquals(data, out.toByteArray())
        assertEquals(listOf("eumeter"), p.apps(s1))
        assertTrue(File(s1.root, BackupLayout.README).isFile)
    }

    @Test fun aTamperedOrMovedPieceIsDetected() {
        val dir = tmp.newFolder("b"); val s = DirStore(dir)
        val p = Protector(keys)
        val data = bytes(700_000, 3)
        p.backup("euweather", "d", "x", data.inputStream(), listOf(s), zone = zone)
        val v = p.versions(s, "euweather").versions.single()
        val chunks = File(dir, BackupLayout.chunks("euweather", "d")).listFiles()!!.sortedBy { it.name }
        // a flipped bit
        val f = chunks.first(); val orig = f.readBytes()
        f.writeBytes(orig.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() })
        try { p.restore(s, v, ByteArrayOutputStream()); fail("tampered piece accepted") } catch (e: IOException) { assertTrue(e.message!!.contains("piece")) }
        f.writeBytes(orig)
        // one piece's file put under another's name
        if (chunks.size > 1) {
            val g = chunks[1]; val gOrig = g.readBytes()
            g.writeBytes(orig)
            try { p.restore(s, v, ByteArrayOutputStream()); fail("moved piece accepted") } catch (_: IOException) {}
            g.writeBytes(gOrig)
        }
        // another phrase can't read the lists
        val other = Protector(ProtectKeys.of(Phrase(ByteArray(32) { 7 })))
        val l = other.versions(s, "euweather")
        assertTrue(l.versions.isEmpty()); assertEquals(1, l.problems.size)
        // and the intact backup still restores
        val out = ByteArrayOutputStream(); p.restore(s, v, out); assertArrayEquals(data, out.toByteArray())
    }

    @Test fun pruningKeepsDailyWeeklyMonthlyAndRemovesUnneededPieces() {
        val k = Keep(7, 4, 12)
        val start = LocalDateTime.of(2026, 1, 1, 7, 10).toInstant(ZoneOffset.UTC).toEpochMilli()
        val times = (0 until 400).map { start + it * 86_400_000L }   // one a day for 400 days
        val kept = k.kept(times, zone)
        // the newest 7 days, plus the newest of 4 weeks and of 12 months (overlaps counted once)
        assertTrue(times.takeLast(7).all { it in kept })
        assertTrue(kept.size in 12..23)
        val months = kept.map { java.time.Instant.ofEpochMilli(it).atZone(zone).let { d -> d.year * 100 + d.monthValue } }.toSet()
        assertEquals(12, months.size)
        // two a day: only the newest of each day counts
        val twice = times.takeLast(3).flatMap { listOf(it, it + 3_600_000L) }
        assertEquals(setOf(twice[1], twice[3], twice[5]), Keep(7, 0, 0).kept(twice, zone))

        // in a store: old versions go, and the pieces only they needed
        val s = DirStore(tmp.newFolder("p"))
        var now = start
        val p = Protector(keys, clock = { now })
        for (day in 0 until 10) {
            p.backup("eumessages", "d", "x", bytes(300_000, day).inputStream(), listOf(s), keep = Keep(3, 0, 0), zone = zone)
            now += 86_400_000L
        }
        val left = p.versions(s, "eumessages").versions
        assertEquals(3, left.size)
        val pieces = File(s.root, BackupLayout.chunks("eumessages", "d")).list()!!.size
        assertEquals(left.flatMap { v -> v.chunks.map { it.first } }.toSet().size, pieces)
        val out = ByteArrayOutputStream(); p.restore(s, left[2], out); assertArrayEquals(bytes(300_000, 7), out.toByteArray())
    }

    @Test fun anUnreadableListStopsPiecesBeingRemoved() {
        val s = DirStore(tmp.newFolder("q"))
        var now = 1_700_000_000_000L
        val p = Protector(keys, clock = { now })
        p.backup("a", "d", "x", bytes(200_000, 1).inputStream(), listOf(s), zone = zone)
        File(s.root, BackupLayout.versions("a", "d") + "/zzz.eum").writeBytes("EUB1 not really".toByteArray())
        now += 3 * 86_400_000L
        p.backup("a", "d", "x", bytes(200_000, 2).inputStream(), listOf(s), keep = Keep(1, 0, 0), zone = zone)
        val pieces = File(s.root, BackupLayout.chunks("a", "d")).list()!!.size
        assertTrue("the first day's pieces were kept", pieces >= 2)
    }

    @Test fun aBigStreamIsHandledPieceByPieceAndAFaultyStreamWritesNoVersion() {
        // 96 MB, made as it is read, into a store that keeps only names and sizes
        val total = 96L * 1024 * 1024
        val src = object : InputStream() {
            var left = total; val r = Random(5)
            override fun read(): Int = if (left-- > 0) r.nextInt(256) else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt(); for (i in 0 until n) b[off + i] = r.nextInt(256).toByte(); left -= n; return n
            }
        }
        val sizes = HashMap<String, Int>()
        val store = object : BackupStore {
            override val label = "count"
            override fun list(dir: String) = sizes.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/") }.filter { '/' !in it }
            override fun dirs(dir: String) = emptyList<String>()
            override fun read(path: String): ByteArray? = null
            override fun write(path: String, bytes: ByteArray) { assertTrue(bytes.size < 512 * 1024); sizes[path] = bytes.size }
            override fun delete(path: String) = sizes.remove(path) != null
        }
        val before = Runtime.getRuntime().run { totalMemory() - freeMemory() }
        val o = Protector(keys).backup("eumeter", "d", "x", src, listOf(store), zone = zone)
        assertEquals(total, o.size)
        assertTrue(o.allOk)
        assertTrue(o.pieces > total / Chunker.MAX)
        System.gc()
        val after = Runtime.getRuntime().run { totalMemory() - freeMemory() }
        assertTrue("nothing of the stream is held (${(after - before) / 1_000_000} MB)", after - before < 48L * 1024 * 1024)

        // the app's export fails half-way: no version anywhere
        val s = DirStore(tmp.newFolder("f"))
        val failing = object : InputStream() {
            var n = 0
            override fun read(): Int { if (++n > 400_000) throw IOException("export failed"); return 1 }
        }
        try { Protector(keys).backup("eumeter", "d", "x", failing, listOf(s), zone = zone); fail() } catch (_: IOException) {}
        assertTrue(Protector(keys).versions(s, "eumeter").versions.isEmpty())
    }

    @Test fun aTarOfAFolderGoesThroughWhole() {
        val root = tmp.newFolder("rec")
        File(root, "data.json").writeBytes(bytes(1_500_000, 4))
        File(root, "journal").mkdirs(); File(root, "journal/w.jsonl").writeText("a\nb\n")
        val pipeIn = java.io.PipedInputStream(1 shl 16); val pipeOut = java.io.PipedOutputStream(pipeIn)
        val t = Thread { TarOut(pipeOut).use { EuTar.writeTree(root, it); it.finish() } }.apply { start() }
        val s = DirStore(tmp.newFolder("t")); val p = Protector(keys)
        p.backup("eumeter", "d", "x", pipeIn, listOf(s), zone = zone); t.join()
        val out = ByteArrayOutputStream(); p.restore(s, p.versions(s, "eumeter").versions.single(), out)
        val tar = TarIn(out.toByteArray().inputStream()); val got = HashMap<String, ByteArray>()
        while (true) { val e = tar.next() ?: break; got[e.path] = e.data.readBytes() }
        assertArrayEquals(File(root, "data.json").readBytes(), got["data.json"])
        assertEquals("a\nb\n", String(got["journal/w.jsonl"]!!))
    }

    @Test fun stateSaysWhatIsNewAndWhatIsDue() {
        var st = ProtectState().with("eumeter") { it.copy(on = true) }
        st = st.copy(seen = setOf("eumeter"))
        assertEquals(listOf("eumessages"), st.newOnes(listOf("eumeter", "eumessages")))
        val t = LocalDateTime.of(2026, 11, 18, 7, 10).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertTrue(st.due("eumeter", t, zone))
        st = st.with("eumeter") { it.copy(lastOk = t) }
        assertFalse(st.due("eumeter", t + 3_600_000, zone))
        assertTrue(st.due("eumeter", t + 86_400_000, zone))
        assertFalse(st.due("eumessages", t, zone))
        val back = ProtectState.parse(st.copy(keep = Keep(5, 2, 6), carry = true).toJson())
        assertEquals(Keep(5, 2, 6), back.keep); assertTrue(back.carry); assertEquals(t, back.app("eumeter").lastOk)
    }
}
