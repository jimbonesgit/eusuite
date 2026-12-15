package com.eumeter.keys.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * ONE SEALED FILE (docs/EUSAFE_FORMAT.md §15), held to the page: it comes back as it went in at every length;
 * its size is the page's; the page's test vector is this code's bytes; and whatever is done to it afterwards (cut
 * anywhere, any bit flipped, pieces moved, dropped, doubled, another file's or another vault's blob put in its
 * place, an entry that says something else of it) it is REFUSED, in words, never opened as something else.
 */
class BlobTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun sha(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
    private fun content(n: Int, seed: Long = 1) = ByteArray(n).also { Hard.rng(seed + n).nextBytes(it) }

    private class Made(val ref: FileRef, val blob: ByteArray, val plain: ByteArray)

    private fun make(plain: ByteArray, chunk: Int = 16, floor: Long = 0, seed: Long = 7, id: String? = null, key: ByteArray? = null): Made {
        val r = Hard.Seeded(seed)
        val fid = id ?: hex(ByteArray(16).also(r::nextBytes))
        val k = key ?: ByteArray(32).also(r::nextBytes)
        val out = ByteArrayOutputStream()
        val w = Blob.write(fid, k, ByteArrayInputStream(plain), out, r, chunk, floor)
        return Made(FileRef.make(fid, "f.bin", w.size, "", w.sha256, k, 1), out.toByteArray(), plain)
    }

    private fun open(ref: FileRef, blob: ByteArray): ByteArray = ByteArrayOutputStream().also { Blob.read(ref, ByteArrayInputStream(blob), it) }.toByteArray()

    /** The blob is refused: a [BlobException] with words, whatever [blob] is. Returns which refusal. */
    private fun refused(what: String, ref: FileRef, blob: ByteArray): BlobException.Problem {
        try {
            val got = open(ref, blob)
            throw AssertionError("$what: opened, as ${got.size} bytes")
        } catch (e: BlobException) {
            assertTrue("$what: a refusal has words", !e.message.isNullOrBlank())
            return e.problem
        } catch (t: Throwable) {
            if (t is AssertionError) throw t
            throw AssertionError("$what: neither opened nor refused in words but ${t.javaClass.name}: ${t.message}", t)
        }
    }

    @Test fun aFileOfEveryLengthComesBackAsItWasAndItsBlobIsAsLongAsThePageSays() {
        var n = 0
        for (chunk in listOf(1, 7, 16)) for (floor in listOf(0L, 40L)) for (len in 0..(3 * chunk + 3)) {
            val m = make(content(len), chunk, floor, seed = len.toLong())
            assertEquals("length $len in chunks of $chunk: its length is recorded", len.toLong(), m.ref.size)
            assertEquals(sha(m.plain), m.ref.sha256)
            assertEquals("length $len, chunk $chunk, floor $floor: the blob's size", Blob.blobSize(len.toLong(), chunk, floor), m.blob.size.toLong())
            assertArrayEquals("length $len, chunk $chunk, floor $floor", m.plain, open(m.ref, m.blob)); n++
        }
        // the sizes that are written for real: one chunk, the edges of a chunk, several
        for (len in listOf(0, 1, 4095, 4096, 4097, 65535, 65536, 65537, 200_000)) {
            val m = make(content(len), Blob.CHUNK, Blob.PAD_FLOOR)
            assertEquals(Blob.blobSize(len.toLong()), m.blob.size.toLong())
            assertArrayEquals(m.plain, open(m.ref, m.blob)); n++
        }
        Hard.say("blob/every length", "$n files sealed and opened")
    }

    @Test fun theLengthAFileIsPaddedToIsThePages() {
        for ((n, p) in listOf(0L to 4096L, 1L to 4096L, 4096L to 4096L, 4097L to 4352L, 5000L to 5120L, 65536L to 65536L, 65537L to 67584L,
            100_000L to 100_352L, 1_000_000L to 1_015_808L, 1_048_577L to 1_081_344L, 104_857_600L to 104_857_600L, 100_000_000L to 100_663_296L))
            assertEquals("padded($n)", p, Blob.padded(n))
        var worst = 0.0
        val r = Hard.rng(3)
        var last = 0L
        for (i in 0 until 200_000) {
            val n = if (i < 70_000) i.toLong() else (r.nextLong() and 0x7fffffffL)
            val p = Blob.padded(n)
            assertTrue("padded($n) = $p is not less than it", p >= n && p >= Blob.PAD_FLOOR)
            if (n >= Blob.PAD_FLOOR) worst = maxOf(worst, (p - n).toDouble() / n)
            if (i < 70_000) { assertTrue("it never goes down ($n)", p >= last); last = p }
        }
        assertTrue("at most 12 % is added ($worst)", worst < 0.12)
        assertEquals("without a floor nothing small is padded", 5L, Blob.padded(5, 0))
    }

    /** docs/EUSAFE_FORMAT.md §15's vector: these bytes are on the page, and Python made the same from the page (fixtures/with-files). */
    @Test fun thePagesVector() {
        val key = unhex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        val id = "a0a1a2a3a4a5a6a7a8a9aaabacadaeaf"
        val nonces = object : SecureRandom() { var n = 0; override fun nextBytes(b: ByteArray) { for (i in b.indices) b[i] = n.toByte(); n++ } }
        val plain = "eusafe keeps files sealed.".toByteArray()
        val out = ByteArrayOutputStream()
        val w = Blob.write(id, key, ByteArrayInputStream(plain), out, nonces, chunk = 16, padFloor = 0)
        assertEquals(26L, w.size)
        assertEquals("79a030943e6cce8d8660a45e9621df70ab212fd8a1fccf0a52586bea143469e4", w.sha256)
        assertEquals(VECTOR, hex(out.toByteArray()))
        val ref = FileRef.make(id, "note.txt", 26, "text/plain", w.sha256, key, 1)
        assertArrayEquals(plain, open(ref, unhex(VECTOR)))
    }

    private fun pieces(m: Made, chunk: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>(); var at = Blob.HEADER
        while (at < m.blob.size) { val n = minOf(chunk + 28, m.blob.size - at); out += m.blob.copyOfRange(at, at + n); at += n }
        return out
    }
    private fun join(m: Made, ps: List<ByteArray>) = m.blob.copyOfRange(0, Blob.HEADER) + ps.fold(ByteArray(0)) { a, b -> a + b }

    @Test fun aDamagedBlobIsRefusedWhateverWasDoneToIt() {
        val chunk = 16
        // 70 bytes: padded to 72, so four full pieces and a last one of 8
        val m = make(content(70), chunk)
        assertArrayEquals(m.plain, open(m.ref, m.blob))
        val ps = pieces(m, chunk)
        assertEquals(5, ps.size)
        var n = 0
        // cut at every length: every edge of every piece, and inside
        for (len in 0 until m.blob.size) {
            val p = refused("cut to $len of ${m.blob.size}", m.ref, m.blob.copyOf(len)); n++
            assertTrue("cut to $len: $p", p == BlobException.Problem.DAMAGED || p == BlobException.Problem.NOT_A_BLOB)
        }
        // every bit of it flipped
        for (i in m.blob.indices) for (bit in 0 until 8) {
            val b = m.blob.copyOf(); b[i] = (b[i].toInt() xor (1 shl bit)).toByte()
            refused("bit $bit of byte $i flipped", m.ref, b); n++
        }
        // pieces swapped, each with each
        for (i in ps.indices) for (j in i + 1 until ps.size) {
            val q = ps.toMutableList(); q[i] = ps[j]; q[j] = ps[i]
            assertEquals("pieces $i and $j swapped", BlobException.Problem.DAMAGED, refused("swap $i $j", m.ref, join(m, q))); n++
        }
        // a piece dropped (the last among them), a piece twice, a piece moved to the end
        for (i in ps.indices) {
            assertEquals("piece $i dropped", BlobException.Problem.DAMAGED, refused("drop $i", m.ref, join(m, ps.filterIndexed { k, _ -> k != i }))); n++
            assertEquals("piece $i twice", BlobException.Problem.DAMAGED, refused("double $i", m.ref, join(m, ps.take(i + 1) + ps.drop(i)))); n++
            assertEquals("piece $i again at the end", BlobException.Problem.DAMAGED, refused("append $i", m.ref, join(m, ps + listOf(ps[i])))); n++
        }
        // bytes after the end; nothing but the header; nothing at all; something else entirely
        for (extra in listOf(1, 12, 28, 44)) { assertEquals(BlobException.Problem.DAMAGED, refused("$extra bytes after the end", m.ref, m.blob + ByteArray(extra))); n++ }
        assertEquals(BlobException.Problem.DAMAGED, refused("the header alone", m.ref, m.blob.copyOf(Blob.HEADER)))
        assertEquals(BlobException.Problem.NOT_A_BLOB, refused("empty", m.ref, ByteArray(0)))
        assertEquals(BlobException.Problem.NOT_A_BLOB, refused("a picture", m.ref, "\u0089PNG\r\n and so on, for longer than a header is".toByteArray()))
        assertEquals(BlobException.Problem.NEWER, refused("a later format", m.ref, "EUF2".toByteArray() + m.blob.copyOfRange(4, m.blob.size)))
        // the chunk length in the header changed (to one that divides the same bytes otherwise)
        for (c in listOf(8, 15, 17, 32, 1, 1 shl 20, 0, -1, (1 shl 20) + 1)) {
            val b = m.blob.copyOf(); java.nio.ByteBuffer.wrap(b, 20, 4).putInt(c)
            assertEquals("chunk length said to be $c", BlobException.Problem.DAMAGED, refused("chunk $c", m.ref, b)); n++
        }

        // ANOTHER FILE'S BLOB IN ITS PLACE: of the same vault (another id, another key) ...
        val other = make(content(70, seed = 2), chunk, seed = 8)
        assertEquals(BlobException.Problem.ANOTHER_FILE, refused("another file's blob", m.ref, other.blob))
        // ... with this file's id written over its header (its pieces are still the other's)
        assertEquals(BlobException.Problem.DAMAGED, refused("another file's blob under this id", m.ref, m.blob.copyOf(Blob.HEADER) + other.blob.copyOfRange(Blob.HEADER, other.blob.size)))
        // ... the SAME id and the same content under another key (what another vault, or a forger, could make)
        val forged = make(m.plain, chunk, seed = 9, id = m.ref.id)
        assertEquals(BlobException.Problem.DAMAGED, refused("the same id under another key", m.ref, forged.blob))
        // ... this file's first pieces and the other's last
        val otherPs = pieces(other, chunk)
        assertEquals(BlobException.Problem.DAMAGED, refused("spliced", m.ref, join(m, ps.take(3) + otherPs.drop(3))))
        // one piece of the same file sealed again as another piece's number cannot be made without the key: the
        // nearest thing, its own piece in another place, is the swap above.

        // THE RIGHT BLOB, AND AN ENTRY THAT SAYS OTHERWISE of its length or its sum
        fun said(size: Long = m.ref.size, sha: String = m.ref.sha256) = FileRef.make(m.ref.id, "f", size, "", sha, m.ref.key()!!, 1)
        assertEquals(BlobException.Problem.NOT_AS_SAID, refused("said to be longer", said(size = 71), m.blob))
        assertEquals(BlobException.Problem.NOT_AS_SAID, refused("said to be longer than its padding", said(size = 500), m.blob))
        assertEquals(BlobException.Problem.NOT_AS_SAID, refused("said to be shorter", said(size = 69), m.blob))
        assertEquals(BlobException.Problem.NOT_AS_SAID, refused("another sum", said(sha = sha(ByteArray(1))), m.blob))
        // a line that names it in a way this eusafe does not read
        assertEquals(BlobException.Problem.NEWER, refused("no usable key", FileRef(org.json.JSONObject(m.ref.json.toString()).put("key", "AAAA")), m.blob))
        assertEquals(BlobException.Problem.NEWER, refused("a later way of naming", FileRef(org.json.JSONObject(m.ref.json.toString()).put("v", 2)), m.blob))
        Hard.say("blob/damaged", "$n damaged blobs, each refused")
    }

    /** Anything at all in a blob's place: refused in words or, when it happens to be the blob untouched, opened as the file. Never another error, never for long. */
    @Test fun fuzzOfTheBlobReader() {
        val made = (0 until 6).map { make(content(listOf(0, 1, 16, 17, 70, 400)[it], seed = 40L + it), chunk = listOf(16, 16, 16, 5, 16, 64)[it], floor = if (it == 5) 128 else 0, seed = 50L + it) }
        var refusals = 0; var opened = 0
        val n = Hard.seeds("blob/fuzz", 4_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            val m = made[r.nextInt(made.size)]
            var b = m.blob.copyOf()
            repeat(1 + r.nextInt(3)) {
                when (r.nextInt(9)) {
                    0 -> b = b.copyOf(r.nextInt(b.size + 1))
                    1 -> if (b.isNotEmpty()) b[r.nextInt(b.size)] = r.nextInt(256).toByte()
                    2 -> b = b + ByteArray(r.nextInt(80)).also(r::nextBytes)
                    3 -> { val o = made[r.nextInt(made.size)].blob; val at = r.nextInt(b.size + 1); b = b.copyOf(at) + o.copyOfRange(minOf(at, o.size), o.size) }
                    4 -> if (b.size > 30) { val i = r.nextInt(b.size - 1); val j = minOf(b.size, i + 1 + r.nextInt(60)); val at = r.nextInt(b.size - (j - i) + 1); val cut = b.copyOfRange(i, j); val rest = b.copyOf(i) + b.copyOfRange(j, b.size); b = rest.copyOf(at) + cut + rest.copyOfRange(at, rest.size) }
                    5 -> b = ByteArray(r.nextInt(200)).also(r::nextBytes)
                    6 -> b = "EUF1".toByteArray() + unhex(m.ref.id) + ByteArray(4 + r.nextInt(120)).also(r::nextBytes)
                    7 -> if (b.size >= 24) java.nio.ByteBuffer.wrap(b, 20, 4).putInt(listOf(0, 1, 16, -5, 1 shl 20, Int.MAX_VALUE, r.nextInt())[r.nextInt(7)])
                    else -> {}
                }
            }
            val t0 = System.nanoTime()
            if (b.contentEquals(m.blob)) { assertArrayEquals(m.plain, open(m.ref, b)); opened++ }
            else { refused("seed $seed", m.ref, b); refusals++ }
            assertTrue("it does not take long", System.nanoTime() - t0 < 5_000_000_000L)
        }
        assertTrue(refusals > n / 2)
        Hard.say("blob/fuzz", "$refusals refused in words, $opened untouched and opened")
    }

    @Test fun aFileOverItsLimitIsRefusedWhileItIsRead() {
        val key = ByteArray(32) { 1 }
        for ((len, max) in listOf(101 to 100L, 100 to 99L, 17 to 16L, 1 to 0L)) {
            val e = try { Blob.write("0".repeat(32), key, ByteArrayInputStream(ByteArray(len)), ByteArrayOutputStream(), Hard.Seeded(1), 16, 0, max); null } catch (x: BlobException) { x }
            assertEquals("$len bytes where $max may be", BlobException.Problem.TOO_LARGE, e?.problem)
        }
        for ((len, max) in listOf(100 to 100L, 16 to 16L, 0 to 0L))
            assertEquals(len.toLong(), Blob.write("0".repeat(32), key, ByteArrayInputStream(ByteArray(len)), ByteArrayOutputStream(), Hard.Seeded(1), 16, 0, max).size)
        // an endless source is stopped at the limit, not read on
        var read = 0L
        val endless = object : java.io.InputStream() { override fun read(): Int { read++; return 0 }; override fun read(b: ByteArray, off: Int, len: Int): Int { read += len; return len } }
        val e = try { Blob.write("0".repeat(32), key, endless, ByteArrayOutputStream(), Hard.Seeded(1), 4096, 0, 100_000); null } catch (x: BlobException) { x }
        assertEquals(BlobException.Problem.TOO_LARGE, e?.problem)
        assertTrue("it read $read bytes of the endless file", read < 120_000)
    }

    @Test fun namesAndSizesAsTheyAreKeptAndSaid() {
        assertEquals("scan.pdf", FileRef.cleanName("/home/anna/Documents/scan.pdf"))
        assertEquals("scan.pdf", FileRef.cleanName("C:\\Users\\anna\\scan.pdf"))
        assertEquals("file", FileRef.cleanName("../.."))
        assertEquals("file", FileRef.cleanName("  \u0000\n "))
        assertEquals("a b.txt", FileRef.cleanName("a\u0000 b\n.txt"))
        assertTrue(FileRef.cleanName("x".repeat(500) + ".pdf").let { it.length == 200 && it.endsWith(".pdf") })
        assertEquals("application/pdf", FileRef.typeOf("Scan.PDF"))
        assertEquals("", FileRef.typeOf("id_ed25519"))
        assertEquals(listOf("0 bytes", "1 byte", "1023 bytes", "1 KB", "1.5 KB", "100 KB", "1 MB", "12.3 MB", "1 GB"),
            listOf(0L, 1L, 1023L, 1024L, 1536L, 102_400L, 1_048_576L, 12_897_485L, 1_073_741_824L).map(FileRef::sizeWords))
        assertTrue(FileRef.isId("0123456789abcdef0123456789abcdef"))
        for (bad in listOf("", "0123456789ABCDEF0123456789ABCDEF", "../../../../etc/passwd0000000000", "0123456789abcdef0123456789abcde", "0123456789abcdef0123456789abcdef0"))
            assertTrue("\"$bad\" is no file id", !FileRef.isId(bad))
        assertEquals(null, FileRef.idOf("../x.eufile")); assertEquals(null, FileRef.idOf("0123456789abcdef0123456789abcdef (conflicted copy).eufile"))
        // what is printed of a file never holds its key
        val ref = FileRef.make("0123456789abcdef0123456789abcdef", "secret name.pdf", 1, "", "0".repeat(64), ByteArray(32) { 7 }, 1)
        assertTrue(!ref.toString().contains("secret") && !ref.toString().contains(java.util.Base64.getEncoder().encodeToString(ByteArray(32) { 7 })))
    }

    companion object {
        /** Made from docs/EUSAFE_FORMAT.md §15 alone by Python's "cryptography" (not by this code), and printed on that page. */
        const val VECTOR = "45554631a0a1a2a3a4a5a6a7a8a9aaabacadaeaf00000010" +
            "0000000000000000000000006bc9c6bfd349a3d66dcdd946384af8f58feb65d154db94506c7b3dd5889c39c0" +
            "01010101010101010101010112b0c5460de40403b07a49e21ccb77918f5d6db89b24c9bdc82b"
    }
}
