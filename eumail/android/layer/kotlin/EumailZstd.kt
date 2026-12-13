package com.fsck.k9.ui.messageview

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): unpacks a Zstandard file
 * (RFC 8878), for the translator's language files. Mozilla serves them packed this way, and the phone has
 * nothing of its own that unpacks them (Android's SDK has no zstd; the mail engine on the desktop uses its
 * own). Plain Kotlin, no Android types: eumail/android/tests/translate_test.sh checks it against the `zstd`
 * program's own output.
 *
 * What it does: frames one after another, skippable frames, raw / repeated / packed blocks, Huffman and
 * FSE tables (given, predefined, repeated), repeat offsets, the content checksum (XXH64) when the frame has
 * one. What it refuses, saying so: a frame that needs a dictionary, a window larger than [maxWindow].
 * Memory: at most twice the frame's window plus one block (the whole content when that is smaller).
 */
object EumailZstd {
    class Damaged(message: String) : IOException(message)

    const val MAX_WINDOW = 256L * 1024 * 1024
    private const val BLOCK_MAX = 128 * 1024
    private const val MAGIC = 0xFD2FB528L

    /** True when a file starting with these four bytes is Zstandard. */
    fun isZstd(head: ByteArray): Boolean =
        head.size >= 4 && (head[0].toInt() and 0xFF) == 0x28 && (head[1].toInt() and 0xFF) == 0xB5 &&
            (head[2].toInt() and 0xFF) == 0x2F && (head[3].toInt() and 0xFF) == 0xFD

    /** Unpacks all of [input] into [out]; returns the number of bytes written. Closes neither. */
    fun decompress(input: InputStream, out: OutputStream, maxWindow: Long = MAX_WINDOW): Long {
        val src = Source(input)
        var total = 0L
        var frames = 0
        while (true) {
            val first = src.readOrEnd()
            if (first < 0) break
            val magic = first.toLong() or (src.u8().toLong() shl 8) or (src.u8().toLong() shl 16) or (src.u8().toLong() shl 24)
            if (magic and 0xFFFFFFF0L == 0x184D2A50L) { // a skippable frame: its length, then that many bytes of no meaning
                src.skip(src.u32())
                continue
            }
            if (magic != MAGIC) throw Damaged("not a Zstandard file")
            total += Frame(src, out, maxWindow).run()
            frames++
        }
        if (frames == 0) throw Damaged("not a Zstandard file")
        return total
    }

    // ── reading the packed file ──────────────────────────────────────────────────────────────────────
    private class Source(private val input: InputStream) {
        private val one = ByteArray(1)
        fun readOrEnd(): Int {
            val n = input.read(one, 0, 1)
            return if (n <= 0) -1 else one[0].toInt() and 0xFF
        }
        fun u8(): Int {
            val v = readOrEnd()
            if (v < 0) throw Damaged("the file ends too early")
            return v
        }
        fun u16(): Int = u8() or (u8() shl 8)
        fun u32(): Long = u8().toLong() or (u8().toLong() shl 8) or (u8().toLong() shl 16) or (u8().toLong() shl 24)
        fun u64(): Long = u32() or (u32() shl 32)
        fun full(into: ByteArray, off: Int, len: Int) {
            var got = 0
            while (got < len) {
                val n = input.read(into, off + got, len - got)
                if (n <= 0) throw Damaged("the file ends too early")
                got += n
            }
        }
        fun skip(count: Long) {
            val scratch = ByteArray(8192)
            var left = count
            while (left > 0) {
                val n = minOf(left, scratch.size.toLong()).toInt()
                full(scratch, 0, n)
                left -= n
            }
        }
    }

    /** A stream of bits read from its end towards its start (Huffman and FSE streams). */
    private class Back(private val d: ByteArray, private val start: Int, len: Int) {
        private var acc = 0L
        private var cnt: Int
        private var at: Int // the next byte to take is d[at - 1]

        init {
            if (len <= 0) throw Damaged("an empty bit stream")
            val last = d[start + len - 1].toInt() and 0xFF
            if (last == 0) throw Damaged("a bit stream without its end mark")
            cnt = 31 - Integer.numberOfLeadingZeros(last)
            acc = (last and ((1 shl cnt) - 1)).toLong()
            at = start + len - 1
        }

        /** Bits not yet read; below zero once more was asked than the stream held (those bits read as 0). */
        fun remaining(): Int = cnt + 8 * (at - start)

        fun read(n: Int): Int {
            if (n == 0) return 0
            if (cnt < n) {
                while (cnt <= 56 && at > start) {
                    at--
                    acc = (acc shl 8) or (d[at].toLong() and 0xFF)
                    cnt += 8
                }
            }
            val mask = (1L shl n) - 1
            if (cnt >= n) {
                cnt -= n
                return ((acc ushr cnt) and mask).toInt()
            }
            // past the start: what is left, then zeros
            val v = if (cnt > 0) ((acc and ((1L shl cnt) - 1)) shl (n - cnt)) and mask else 0L
            cnt -= n
            acc = 0L
            return v.toInt()
        }
    }

    /** A stream of bits read forwards (an FSE table's description). */
    private class Fwd(private val d: ByteArray, private val start: Int, private val end: Int) {
        var bit = 0
        fun read(n: Int): Int {
            var v = 0
            for (i in 0 until n) {
                val p = start + (bit ushr 3)
                if (p >= end) throw Damaged("a table's description ends too early")
                v = v or (((d[p].toInt() ushr (bit and 7)) and 1) shl i)
                bit++
            }
            return v
        }
        fun bytesUsed(): Int = (bit + 7) ushr 3
    }

    // ── FSE ──────────────────────────────────────────────────────────────────────────────────────────
    private class Fse(val log: Int, val symbol: ByteArray, val bits: ByteArray, val next: IntArray)

    private fun fseBuild(freq: IntArray, count: Int, log: Int): Fse {
        val size = 1 shl log
        val symbol = ByteArray(size)
        val bits = ByteArray(size)
        val next = IntArray(size)
        val desc = IntArray(count)
        var high = size
        for (s in 0 until count) {
            if (freq[s] == -1) {
                high--
                symbol[high] = s.toByte()
                desc[s] = 1
            }
        }
        val step = (size shr 1) + (size shr 3) + 3
        val mask = size - 1
        var pos = 0
        for (s in 0 until count) {
            if (freq[s] <= 0) continue
            desc[s] = freq[s]
            for (i in 0 until freq[s]) {
                symbol[pos] = s.toByte()
                do { pos = (pos + step) and mask } while (pos >= high)
            }
        }
        if (pos != 0) throw Damaged("a table that does not add up")
        for (i in 0 until size) {
            val s = symbol[i].toInt() and 0xFF
            val state = desc[s]++
            val nb = log - (31 - Integer.numberOfLeadingZeros(state))
            bits[i] = nb.toByte()
            next[i] = (state shl nb) - size
        }
        return Fse(log, symbol, bits, next)
    }

    private fun fseRle(sym: Int): Fse = Fse(0, byteArrayOf(sym.toByte()), byteArrayOf(0), intArrayOf(0))

    /** Reads an FSE table's description at d[start, end); returns the table and how many bytes it took. */
    private fun fseRead(d: ByteArray, start: Int, end: Int, maxLog: Int, maxSymbols: Int): Pair<Fse, Int> {
        val r = Fwd(d, start, end)
        val log = r.read(4) + 5
        if (log > maxLog) throw Damaged("a table finer than allowed")
        var remaining = 1 shl log
        val freq = IntArray(maxSymbols)
        var s = 0
        while (remaining > 0) {
            if (s >= maxSymbols) throw Damaged("a table with too many symbols")
            val nb = (31 - Integer.numberOfLeadingZeros(remaining + 1)) + 1
            var v = r.read(nb)
            val lower = (1 shl (nb - 1)) - 1
            val threshold = (1 shl nb) - 1 - (remaining + 1)
            if ((v and lower) < threshold) {
                r.bit--
                v = v and lower
            } else if (v > lower) {
                v -= threshold
            }
            val p = v - 1
            remaining -= if (p < 0) -p else p
            freq[s++] = p
            if (p == 0) {
                var repeat = r.read(2)
                while (true) {
                    for (i in 0 until repeat) {
                        if (s >= maxSymbols) throw Damaged("a table with too many symbols")
                        freq[s++] = 0
                    }
                    if (repeat == 3) repeat = r.read(2) else break
                }
            }
        }
        if (remaining < 0) throw Damaged("a table that does not add up")
        return fseBuild(freq, s, log) to r.bytesUsed()
    }

    private val LL_DEFAULT = intArrayOf(4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1)
    private val ML_DEFAULT = intArrayOf(
        1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1,
    )
    private val OF_DEFAULT = intArrayOf(1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1)
    private val LL_BASE = intArrayOf(
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 24, 28, 32, 40,
        48, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536,
    )
    private val LL_BITS = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3,
        4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
    )
    private val ML_BASE = intArrayOf(
        3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34,
        35, 37, 39, 41, 43, 47, 51, 59, 67, 83, 99, 131, 259, 515, 1027, 2051, 4099, 8195, 16387, 32771, 65539,
    )
    private val ML_BITS = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
    )
    private val LL_PRE by lazy { fseBuild(LL_DEFAULT, LL_DEFAULT.size, 6) }
    private val ML_PRE by lazy { fseBuild(ML_DEFAULT, ML_DEFAULT.size, 6) }
    private val OF_PRE by lazy { fseBuild(OF_DEFAULT, OF_DEFAULT.size, 5) }

    // ── Huffman ──────────────────────────────────────────────────────────────────────────────────────
    private class Huf(val maxBits: Int, val symbol: ByteArray, val bits: ByteArray)

    /** Reads a Huffman tree's description at d[start, end); returns the table and how many bytes it took. */
    private fun hufRead(d: ByteArray, start: Int, end: Int): Pair<Huf, Int> {
        if (start >= end) throw Damaged("a literals table that is missing")
        val header = d[start].toInt() and 0xFF
        val weights = IntArray(256)
        var n: Int
        val used: Int
        if (header >= 128) {
            n = header - 127
            val bytes = (n + 1) / 2
            if (start + 1 + bytes > end) throw Damaged("a literals table that ends too early")
            for (i in 0 until n) {
                val b = d[start + 1 + i / 2].toInt() and 0xFF
                weights[i] = if (i % 2 == 0) b ushr 4 else b and 15
            }
            used = 1 + bytes
        } else {
            if (start + 1 + header > end) throw Damaged("a literals table that ends too early")
            val (table, took) = fseRead(d, start + 1, start + 1 + header, 6, 256)
            val r = Back(d, start + 1 + took, header - took)
            var s1 = r.read(table.log)
            var s2 = r.read(table.log)
            n = 0
            while (true) {
                if (n > 253) throw Damaged("a literals table with too many weights")
                weights[n++] = table.symbol[s1].toInt() and 0xFF
                s1 = table.next[s1] + r.read(table.bits[s1].toInt())
                if (r.remaining() < 0) {
                    weights[n++] = table.symbol[s2].toInt() and 0xFF
                    break
                }
                weights[n++] = table.symbol[s2].toInt() and 0xFF
                s2 = table.next[s2] + r.read(table.bits[s2].toInt())
                if (r.remaining() < 0) {
                    weights[n++] = table.symbol[s1].toInt() and 0xFF
                    break
                }
            }
            used = 1 + header
        }
        // the last weight is the one that completes a power of two
        var sum = 0
        for (i in 0 until n) {
            if (weights[i] > 12) throw Damaged("a literals table with a weight too large")
            if (weights[i] > 0) sum += 1 shl (weights[i] - 1)
        }
        if (sum == 0) throw Damaged("a literals table without weights")
        val maxBits = (31 - Integer.numberOfLeadingZeros(sum)) + 1
        val left = (1 shl maxBits) - sum
        if (left and (left - 1) != 0) throw Damaged("a literals table that does not add up")
        weights[n++] = (31 - Integer.numberOfLeadingZeros(left)) + 1
        if (maxBits > 11) throw Damaged("a literals table deeper than allowed")
        val size = 1 shl maxBits
        val symbol = ByteArray(size)
        val bits = ByteArray(size)
        val rankCount = IntArray(maxBits + 2)
        val length = IntArray(n)
        for (i in 0 until n) {
            length[i] = if (weights[i] > 0) maxBits + 1 - weights[i] else 0
            rankCount[length[i]]++
        }
        val rankAt = IntArray(maxBits + 2)
        rankAt[maxBits] = 0
        for (i in maxBits downTo 1) {
            rankAt[i - 1] = rankAt[i] + rankCount[i] * (1 shl (maxBits - i))
            java.util.Arrays.fill(bits, rankAt[i], rankAt[i - 1], i.toByte())
        }
        if (rankAt[0] != size) throw Damaged("a literals table that does not add up")
        for (i in 0 until n) {
            if (length[i] == 0) continue
            val code = rankAt[length[i]]
            val len = 1 shl (maxBits - length[i])
            java.util.Arrays.fill(symbol, code, code + len, i.toByte())
            rankAt[length[i]] += len
        }
        return Huf(maxBits, symbol, bits) to used
    }

    private fun hufStream(h: Huf, d: ByteArray, start: Int, len: Int, out: ByteArray, outAt: Int, count: Int) {
        val r = Back(d, start, len)
        val mask = (1 shl h.maxBits) - 1
        var state = r.read(h.maxBits)
        var o = outAt
        val end = outAt + count
        while (o < end) {
            if (r.remaining() <= -h.maxBits) throw Damaged("literals that end too early")
            out[o++] = h.symbol[state]
            val nb = h.bits[state].toInt()
            state = ((state shl nb) and mask) or r.read(nb)
        }
        if (r.remaining() != -h.maxBits) throw Damaged("literals that do not end where they should")
    }

    // ── a frame ──────────────────────────────────────────────────────────────────────────────────────
    private class Frame(private val src: Source, private val out: OutputStream, maxWindow: Long) {
        private val window: Int
        private val contentSize: Long
        private val checksum: Boolean
        private val buf: ByteArray
        private val whole: Boolean // buf holds the whole content: nothing is ever moved
        private var pos = 0      // where the next byte goes in buf
        private var flushed = 0  // buf[flushed, pos) is not written out yet
        private var written = 0L // bytes of this frame produced so far (written out or not)
        private val block = ByteArray(BLOCK_MAX)
        private val literals = ByteArray(BLOCK_MAX)
        private var huf: Huf? = null
        private var ll: Fse? = null
        private var of: Fse? = null
        private var ml: Fse? = null
        private val rep = intArrayOf(1, 4, 8)
        private val hash = Xxh64()

        init {
            val descriptor = src.u8()
            val fcsFlag = descriptor ushr 6
            val single = descriptor and 0x20 != 0
            if (descriptor and 0x08 != 0) throw Damaged("a frame of a kind this cannot read")
            checksum = descriptor and 0x04 != 0
            val dictFlag = descriptor and 3
            var windowSize = 0L
            if (!single) {
                val w = src.u8()
                val base = 1L shl (10 + (w ushr 3))
                windowSize = base + (base / 8) * (w and 7)
            }
            var dict = 0L
            when (dictFlag) {
                1 -> dict = src.u8().toLong()
                2 -> dict = src.u16().toLong()
                3 -> dict = src.u32()
            }
            if (dict != 0L) throw Damaged("a file that needs a dictionary")
            contentSize = when {
                fcsFlag == 0 && single -> src.u8().toLong()
                fcsFlag == 0 -> -1L
                fcsFlag == 1 -> src.u16().toLong() + 256
                fcsFlag == 2 -> src.u32()
                else -> src.u64()
            }
            if (single) windowSize = contentSize
            if (contentSize < -1 || windowSize < 0 || windowSize > maxWindow) throw Damaged("a file whose window is too large to unpack here")
            window = maxOf(windowSize, 1L).toInt()
            val rolling = 2L * window + BLOCK_MAX
            whole = contentSize in 0..rolling
            val need = if (whole) contentSize else rolling
            buf = ByteArray(maxOf(need, BLOCK_MAX.toLong()).toInt())
        }

        fun run(): Long {
            while (true) {
                val h = src.u8() or (src.u8() shl 8) or (src.u8() shl 16)
                val last = h and 1 != 0
                val type = (h ushr 1) and 3
                val size = h ushr 3
                room()
                when (type) {
                    0 -> {
                        if (size > BLOCK_MAX || pos + size > buf.size) throw Damaged("a block too large")
                        src.full(buf, pos, size)
                        pos += size
                    }
                    1 -> {
                        if (size > BLOCK_MAX || pos + size > buf.size) throw Damaged("a block too large")
                        java.util.Arrays.fill(buf, pos, pos + size, src.u8().toByte())
                        pos += size
                    }
                    2 -> {
                        if (size > BLOCK_MAX) throw Damaged("a block too large")
                        src.full(block, 0, size)
                        val before = pos
                        packed(size)
                        if (pos - before > BLOCK_MAX) throw Damaged("a block that unpacks too large")
                    }
                    else -> throw Damaged("a block of a kind that does not exist")
                }
                if (last) break
            }
            flush()
            if (contentSize >= 0 && written != contentSize) throw Damaged("content of another length than the file says")
            if (checksum) {
                val want = src.u32()
                if (hash.digest() and 0xFFFFFFFFL != want) throw Damaged("content that does not match the file's own checksum")
            }
            return written
        }

        /** Room for one more block: what is not needed as history is written out and the history moved down. */
        private fun room() {
            if (whole || pos + BLOCK_MAX <= buf.size) return
            flush()
            val keep = minOf(window, pos)
            System.arraycopy(buf, pos - keep, buf, 0, keep)
            pos = keep
            flushed = keep
        }

        private fun flush() {
            if (pos > flushed) {
                out.write(buf, flushed, pos - flushed)
                hash.update(buf, flushed, pos - flushed)
                written += pos - flushed
                flushed = pos
            }
        }

        private fun packed(size: Int) {
            if (size < 1) throw Damaged("an empty block")
            // ── literals ──
            val b0 = block[0].toInt() and 0xFF
            val kind = b0 and 3
            val format = (b0 ushr 2) and 3
            var at: Int
            val litSize: Int
            if (kind == 0 || kind == 1) {
                when (format) {
                    0, 2 -> { litSize = b0 ushr 3; at = 1 }
                    1 -> { need(size, 2); litSize = (b0 ushr 4) or ((block[1].toInt() and 0xFF) shl 4); at = 2 }
                    else -> {
                        need(size, 3)
                        litSize = (b0 ushr 4) or ((block[1].toInt() and 0xFF) shl 4) or ((block[2].toInt() and 0xFF) shl 12)
                        at = 3
                    }
                }
                if (litSize > BLOCK_MAX) throw Damaged("literals too long")
                if (kind == 0) {
                    need(size, at + litSize)
                    System.arraycopy(block, at, literals, 0, litSize)
                    at += litSize
                } else {
                    need(size, at + 1)
                    java.util.Arrays.fill(literals, 0, litSize, block[at])
                    at += 1
                }
            } else {
                val headerBytes = if (format == 0 || format == 1) 3 else format + 2
                need(size, headerBytes)
                var h = 0L
                for (i in 0 until headerBytes) h = h or ((block[i].toLong() and 0xFF) shl (8 * i))
                val n = when (format) { 0, 1 -> 10; 2 -> 14; else -> 18 }
                litSize = ((h ushr 4) and ((1L shl n) - 1)).toInt()
                val packedSize = ((h ushr (4 + n)) and ((1L shl n) - 1)).toInt()
                val streams = if (format == 0) 1 else 4
                if (litSize > BLOCK_MAX) throw Damaged("literals too long")
                at = headerBytes
                need(size, at + packedSize)
                val end = at + packedSize
                var p = at
                if (kind == 2) {
                    val (table, took) = hufRead(block, p, end)
                    huf = table
                    p += took
                }
                val table = huf ?: throw Damaged("literals that reuse a table that was never given")
                if (streams == 1) {
                    hufStream(table, block, p, end - p, literals, 0, litSize)
                } else {
                    if (end - p < 6) throw Damaged("literals that end too early")
                    val s1 = (block[p].toInt() and 0xFF) or ((block[p + 1].toInt() and 0xFF) shl 8)
                    val s2 = (block[p + 2].toInt() and 0xFF) or ((block[p + 3].toInt() and 0xFF) shl 8)
                    val s3 = (block[p + 4].toInt() and 0xFF) or ((block[p + 5].toInt() and 0xFF) shl 8)
                    p += 6
                    val s4 = end - p - s1 - s2 - s3
                    if (s4 < 1 || s1 < 1 || s2 < 1 || s3 < 1) throw Damaged("literals split wrongly")
                    val each = (litSize + 3) / 4
                    if (each * 3 > litSize) throw Damaged("literals split wrongly")
                    hufStream(table, block, p, s1, literals, 0, each)
                    hufStream(table, block, p + s1, s2, literals, each, each)
                    hufStream(table, block, p + s1 + s2, s3, literals, 2 * each, each)
                    hufStream(table, block, p + s1 + s2 + s3, s4, literals, 3 * each, litSize - 3 * each)
                }
                at = end
            }

            // ── sequences ──
            need(size, at + 1)
            var count = block[at++].toInt() and 0xFF
            if (count == 0) {
                if (at != size) throw Damaged("a block with bytes left over")
                copyLiterals(0, litSize)
                return
            }
            if (count == 255) {
                need(size, at + 2)
                count = (block[at].toInt() and 0xFF) + ((block[at + 1].toInt() and 0xFF) shl 8) + 0x7F00
                at += 2
            } else if (count >= 128) {
                need(size, at + 1)
                count = ((count - 128) shl 8) + (block[at++].toInt() and 0xFF)
            }
            need(size, at + 1)
            val modes = block[at++].toInt() and 0xFF
            if (modes and 3 != 0) throw Damaged("a block of a kind this cannot read")
            fun table(mode: Int, pre: Fse, maxLog: Int, maxSymbols: Int, old: Fse?): Fse = when (mode) {
                0 -> pre
                1 -> { need(size, at + 1); fseRle(block[at++].toInt() and 0xFF) }
                2 -> { val (t, took) = fseRead(block, at, size, maxLog, maxSymbols); at += took; t }
                else -> old ?: throw Damaged("sequences that reuse a table that was never given")
            }
            val llT = table(modes ushr 6, LL_PRE, 9, 36, ll)
            val ofT = table((modes ushr 4) and 3, OF_PRE, 8, 32, of)
            val mlT = table((modes ushr 2) and 3, ML_PRE, 9, 53, ml)
            ll = llT; of = ofT; ml = mlT
            if (at >= size) throw Damaged("sequences that are missing")
            val r = Back(block, at, size - at)
            var llS = r.read(llT.log)
            var ofS = r.read(ofT.log)
            var mlS = r.read(mlT.log)
            var litAt = 0
            for (i in 0 until count) {
                val ofCode = ofT.symbol[ofS].toInt() and 0xFF
                val mlCode = mlT.symbol[mlS].toInt() and 0xFF
                val llCode = llT.symbol[llS].toInt() and 0xFF
                if (ofCode > 31 || mlCode > 52 || llCode > 35) throw Damaged("a sequence that cannot be")
                val ofValue = (1L shl ofCode) + (r.read(ofCode).toLong() and 0xFFFFFFFFL)
                val matchLen = ML_BASE[mlCode] + r.read(ML_BITS[mlCode])
                val litLen = LL_BASE[llCode] + r.read(LL_BITS[llCode])
                val offset: Long
                if (ofValue > 3) {
                    offset = ofValue - 3
                    rep[2] = rep[1]; rep[1] = rep[0]; rep[0] = offset.toInt()
                    if (offset > Int.MAX_VALUE) throw Damaged("a match from too far back")
                } else {
                    var idx = ofValue.toInt() - 1
                    if (litLen == 0) idx++
                    if (idx == 0) {
                        offset = rep[0].toLong()
                    } else {
                        val v = if (idx == 3) rep[0] - 1 else rep[idx]
                        if (v <= 0) throw Damaged("a match from nowhere")
                        if (idx > 1) rep[2] = rep[1]
                        rep[1] = rep[0]
                        rep[0] = v
                        offset = v.toLong()
                    }
                }
                if (i + 1 < count) {
                    llS = llT.next[llS] + r.read(llT.bits[llS].toInt())
                    mlS = mlT.next[mlS] + r.read(mlT.bits[mlS].toInt())
                    ofS = ofT.next[ofS] + r.read(ofT.bits[ofS].toInt())
                }
                if (r.remaining() < 0) throw Damaged("sequences that end too early")
                if (litAt + litLen > litSize) throw Damaged("a sequence that wants more literals than there are")
                copyLiterals(litAt, litLen)
                litAt += litLen
                val off = offset.toInt()
                if (off > pos) throw Damaged("a match from before the start")
                if (pos + matchLen > buf.size) throw Damaged("a block that unpacks too large")
                var from = pos - off
                if (off >= matchLen) {
                    System.arraycopy(buf, from, buf, pos, matchLen)
                    pos += matchLen
                } else {
                    for (k in 0 until matchLen) buf[pos++] = buf[from++]
                }
            }
            if (r.remaining() != 0) throw Damaged("sequences that do not end where they should")
            copyLiterals(litAt, litSize - litAt)
        }

        private fun copyLiterals(from: Int, len: Int) {
            if (len == 0) return
            if (pos + len > buf.size) throw Damaged("a block that unpacks too large")
            System.arraycopy(literals, from, buf, pos, len)
            pos += len
        }

        private fun need(size: Int, upTo: Int) {
            if (upTo > size) throw Damaged("a block that ends too early")
        }
    }

    /** XXH64 (seed 0), the checksum a Zstandard frame may carry. */
    private class Xxh64 {
        private val p1 = -7046029288634856825L // 0x9E3779B185EBCA87
        private val p2 = -4417276706812531889L // 0xC2B2AE3D27D4EB4F
        private val p3 = 1609587929392839161L  // 0x165667B19E3779F9
        private val p4 = -8796714831421723037L // 0x85EBCA77C2B2AE63
        private val p5 = 2870177450012600261L  // 0x27D4EB2F165667C5
        private var v1 = p1 + p2
        private var v2 = p2
        private var v3 = 0L
        private var v4 = -p1
        private var total = 0L
        private val mem = ByteArray(32)
        private var memSize = 0

        private fun le64(d: ByteArray, o: Int): Long {
            var v = 0L
            for (i in 7 downTo 0) v = (v shl 8) or (d[o + i].toLong() and 0xFF)
            return v
        }
        private fun le32(d: ByteArray, o: Int): Long {
            var v = 0L
            for (i in 3 downTo 0) v = (v shl 8) or (d[o + i].toLong() and 0xFF)
            return v
        }
        private fun round(acc: Long, input: Long): Long = java.lang.Long.rotateLeft(acc + input * p2, 31) * p1
        private fun merge(h: Long, v: Long): Long = (h xor round(0, v)) * p1 + p4

        fun update(d: ByteArray, off: Int, len: Int) {
            var o = off
            var left = len
            total += len
            if (memSize + left < 32) {
                System.arraycopy(d, o, mem, memSize, left)
                memSize += left
                return
            }
            if (memSize > 0) {
                val fill = 32 - memSize
                System.arraycopy(d, o, mem, memSize, fill)
                v1 = round(v1, le64(mem, 0)); v2 = round(v2, le64(mem, 8)); v3 = round(v3, le64(mem, 16)); v4 = round(v4, le64(mem, 24))
                o += fill; left -= fill; memSize = 0
            }
            while (left >= 32) {
                v1 = round(v1, le64(d, o)); v2 = round(v2, le64(d, o + 8)); v3 = round(v3, le64(d, o + 16)); v4 = round(v4, le64(d, o + 24))
                o += 32; left -= 32
            }
            if (left > 0) {
                System.arraycopy(d, o, mem, 0, left)
                memSize = left
            }
        }

        fun digest(): Long {
            var h = if (total >= 32) {
                var x = java.lang.Long.rotateLeft(v1, 1) + java.lang.Long.rotateLeft(v2, 7) +
                    java.lang.Long.rotateLeft(v3, 12) + java.lang.Long.rotateLeft(v4, 18)
                x = merge(x, v1); x = merge(x, v2); x = merge(x, v3); merge(x, v4)
            } else {
                p5
            }
            h += total
            var o = 0
            while (o + 8 <= memSize) {
                h = h xor round(0, le64(mem, o))
                h = java.lang.Long.rotateLeft(h, 27) * p1 + p4
                o += 8
            }
            if (o + 4 <= memSize) {
                h = h xor (le32(mem, o) * p1)
                h = java.lang.Long.rotateLeft(h, 23) * p2 + p3
                o += 4
            }
            while (o < memSize) {
                h = h xor ((mem[o].toLong() and 0xFF) * p5)
                h = java.lang.Long.rotateLeft(h, 11) * p1
                o++
            }
            h = h xor (h ushr 33); h *= p2
            h = h xor (h ushr 29); h *= p3
            return h xor (h ushr 32)
        }
    }
}
