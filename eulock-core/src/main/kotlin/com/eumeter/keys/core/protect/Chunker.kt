package com.eumeter.keys.core.protect

import java.io.InputStream

/**
 * CUTS A STREAM INTO PIECES BY ITS CONTENT (a gear rolling hash, as FastCDC
 * does), so an unchanged run of a file is cut the same way next time even
 * when bytes were added or removed before it — and only the pieces around a
 * change are new. A fixed-size cut would shift every piece after an insert.
 *
 * Sizes: at least [MIN], about [AVG] on average, at most [MAX]. MAX stays
 * well under what eusync carries in one file (EuCarry.MAX_BYTES, 512 KB)
 * even after sealing, so every piece travels as one carry file.
 *
 * Memory: one piece at a time ([MAX] bytes), whatever the stream's size.
 */
class Chunker(private val input: InputStream, seed: Long, private val min: Int = MIN, avg: Int = AVG, private val max: Int = MAX) {
    private val gear = LongArray(256).also { t ->
        var x = seed
        for (i in t.indices) { x += -0x61c8864680b583ebL; var z = x; z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L; t[i] = z xor (z ushr 31) }
    }
    private val mask: Long = (Integer.highestOneBit(avg).toLong() - 1) shl (64 - Integer.numberOfTrailingZeros(Integer.highestOneBit(avg)))
    private val buf = ByteArray(max)
    private val pending = ByteArray(64 * 1024)
    private var pendingLen = 0
    private var pendingPos = 0
    private var eof = false

    /** The next piece (a view into an internal buffer, valid until the next call): bytes, length; null at the end. */
    fun next(): Piece? {
        var n = 0
        var h = 0L
        while (n < max) {
            if (pendingPos == pendingLen) {
                if (eof) break
                val r = input.read(pending, 0, pending.size)
                if (r < 0) { eof = true; break }
                pendingLen = r; pendingPos = 0
                continue
            }
            val b = pending[pendingPos++]
            buf[n++] = b
            h = (h shl 1) + gear[b.toInt() and 0xff]
            if (n >= min && (h and mask) == 0L) break
        }
        return if (n == 0) null else Piece(buf, n)
    }

    class Piece(val bytes: ByteArray, val length: Int)

    companion object {
        const val MIN = 32 * 1024
        const val AVG = 128 * 1024
        const val MAX = 256 * 1024
    }
}
