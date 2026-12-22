package com.eumeter.keys.core

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * THE 24 WORDS SPLIT AMONG TRUSTED PEOPLE (docs/EUSAFE.md §14.28; Jim, 2026-12-21). The 32 bytes the words stand
 * for are cut into [n] pieces so that any [k] of them rebuild the words and fewer say nothing about them at all
 * (Shamir's scheme, one polynomial of degree k−1 per byte over GF(256), the constant term the byte itself, every
 * other coefficient fresh from the system's random source). No server, no asking, no waiting: what stands in for
 * those is that k people must put their pieces together.
 *
 * A PIECE is 40 bytes, written as 30 of the same words the recovery phrase uses:
 *
 *   byte 0      k in the high four bits, n in the low four (2 ≤ k ≤ n ≤ 15)
 *   byte 1      which piece this is (1..n): the point the polynomials were worked out at
 *   bytes 2–3   the set: random, the same on every piece made together, so pieces of two sets are never mixed
 *   bytes 4–35  the 32 values
 *   bytes 36–37 a check of the WHOLE: the first two bytes of HKDF(the 32 secret bytes, "eusafe-pieces check v1").
 *               The same on every piece. It tells a rebuild that the pieces fitted; to someone with fewer than k
 *               it is 16 bits of a one-way value of a 256-bit secret, which is nothing to search with.
 *   bytes 38–39 a check of THIS piece: the first two bytes of sha256("eusafe-piece v1" ‖ bytes 0–37), so a
 *               mistyped word is caught on its own piece, by name, before anything is combined.
 *
 * 40 bytes are 320 bits; 30 words hold 330: the last ten are zero, and a piece where they are not is refused.
 *
 * Pieces cannot be taken back: they stand for the words for as long as the words do. New pieces do not cancel
 * old ones (only a new vault with new words does).
 */
object Pieces {
    const val WORDS = 30
    private const val BYTES = 40
    private val CHECK_INFO = "eusafe-pieces check v1".toByteArray(Charsets.US_ASCII)
    private val CHECK_SALT = "eulock/v1".toByteArray(Charsets.US_ASCII)
    private val PIECE_LABEL = "eusafe-piece v1".toByteArray(Charsets.US_ASCII)

    /** One piece, as read or made. [toString] never prints its words. */
    class Piece internal constructor(internal val bytes: ByteArray) {
        val k: Int get() = (bytes[0].toInt() and 0xf0) ushr 4
        val n: Int get() = bytes[0].toInt() and 0x0f
        val x: Int get() = bytes[1].toInt() and 0xff
        internal val set: Int get() = ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
        internal val whole: Int get() = ((bytes[36].toInt() and 0xff) shl 8) or (bytes[37].toInt() and 0xff)
        /** "Piece 2 of 5. Any 3 rebuild the words." */
        val says: String get() = "Piece $x of $n. Any $k rebuild the words."
        fun words(): List<String> {
            val out = ArrayList<String>(WORDS)
            var acc = 0L; var bits = 0; var i = 0
            while (out.size < WORDS) {
                while (bits < 11) { acc = (acc shl 8) or (if (i < BYTES) (bytes[i].toLong() and 0xff) else 0L); i++; bits += 8 }
                out += Bip39.words[((acc ushr (bits - 11)) and 0x7ff).toInt()]
                bits -= 11; acc = acc and ((1L shl bits) - 1)
            }
            return out
        }
        fun wipe() = bytes.fill(0)
        override fun toString(): String = "Piece($x of $n)"
    }

    sealed interface Read {
        class Ok(val piece: Piece) : Read
        /** Why not, as the rest of a sentence. */
        class No(val why: String) : Read
    }

    /** A piece from its typed words (as the recovery words are read: any case, any separators, four letters are enough). */
    fun read(text: String): Read {
        val tokens = PhraseReader.tokens(text)
        if (tokens.isEmpty()) return Read.No("nothing is typed yet")
        if (tokens.size != WORDS) return Read.No("a piece is $WORDS words, and this is ${tokens.size}")
        val idx = IntArray(WORDS)
        for ((i, t) in tokens.withIndex()) idx[i] = PhraseReader.resolve(t) ?: return Read.No("word ${i + 1} (\u201c${t.take(12)}\u201d) is not one of the words")
        val all = ByteArray(BYTES + 2)
        var acc = 0L; var bits = 0; var o = 0
        for (v in idx) {
            acc = (acc shl 11) or v.toLong(); bits += 11
            while (bits >= 8) { all[o++] = ((acc ushr (bits - 8)) and 0xff).toByte(); bits -= 8; acc = acc and ((1L shl bits) - 1) }
        }
        // 330 bits: 41 whole bytes and two bits left over; everything after the 40th byte must be zero
        if (all[BYTES].toInt() != 0 || acc != 0L) return Read.No("a word is wrong somewhere: check them against the paper")
        val b = all.copyOf(BYTES); all.fill(0)
        val p = Piece(b)
        val sum = pieceCheck(b)
        if (sum[0] != b[38] || sum[1] != b[39]) return Read.No("a word is wrong somewhere: check them against the paper")
        if (p.k < 2 || p.n < p.k || p.x !in 1..p.n) return Read.No("this is not a piece eusafe made")
        return Read.Ok(p)
    }

    private fun pieceCheck(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { update(PIECE_LABEL); update(b, 0, 38); digest() }
    private fun wholeCheck(entropy: ByteArray): ByteArray = Hkdf.derive(entropy, CHECK_SALT, CHECK_INFO, 2)

    /** [n] pieces of [entropy] (the words' 32 bytes; not kept, not wiped here), any [k] of which rebuild it. */
    fun split(entropy: ByteArray, k: Int, n: Int, random: SecureRandom = SecureRandom()): List<Piece> {
        require(entropy.size == Phrase.ENTROPY_BYTES) { "the words are 32 bytes" }
        require(k in 2..15 && n in k..15) { "between 2 and 15 pieces, and at least 2 to rebuild" }
        val set = ByteArray(2).also { random.nextBytes(it) }
        val whole = wholeCheck(entropy)
        val ys = Array(n) { ByteArray(32) }
        val coef = ByteArray(k)
        try {
            for (i in 0 until 32) {
                random.nextBytes(coef)
                coef[0] = entropy[i]
                for (x in 1..n) {
                    // Horner, from the highest coefficient down
                    var y = 0
                    for (j in k - 1 downTo 0) y = mul(y, x) xor (coef[j].toInt() and 0xff)
                    ys[x - 1][i] = y.toByte()
                }
            }
        } finally { coef.fill(0) }
        return (1..n).map { x ->
            val b = ByteArray(BYTES)
            b[0] = ((k shl 4) or n).toByte(); b[1] = x.toByte(); b[2] = set[0]; b[3] = set[1]
            System.arraycopy(ys[x - 1], 0, b, 4, 32); ys[x - 1].fill(0)
            b[36] = whole[0]; b[37] = whole[1]
            val sum = pieceCheck(b); b[38] = sum[0]; b[39] = sum[1]
            Piece(b)
        }
    }

    sealed interface Joined {
        /** The words' 32 bytes: the caller wipes them. */
        class Ok(val entropy: ByteArray) : Joined
        class No(val why: String) : Joined
    }

    /** The 32 bytes from [pieces], or why not, as a sentence. More than k pieces are fine: the first k that differ are used. */
    fun join(pieces: List<Piece>): Joined {
        if (pieces.isEmpty()) return Joined.No("No piece yet.")
        val first = pieces[0]
        if (pieces.any { it.set != first.set || it.k != first.k || it.n != first.n || it.whole != first.whole })
            return Joined.No("These pieces are not all from the same set: they were made at different times, or for different vaults. Use pieces that were made together.")
        val use = pieces.distinctBy { it.x }
        if (use.size < first.k) return Joined.No("${first.k} different pieces are needed, and ${use.size} ${if (use.size == 1) "is" else "are"} here" +
            (if (use.size < pieces.size) " (the same piece twice counts once)" else "") + ".")
        val pts = use.take(first.k)
        val out = ByteArray(32)
        for (i in 0 until 32) {
            var acc = 0
            for (a in pts) {
                // Lagrange at 0: the product over the others of x_b / (x_a + x_b)   (in GF(256), minus is plus)
                var num = 1; var den = 1
                for (b in pts) if (b !== a) { num = mul(num, b.x); den = mul(den, a.x xor b.x) }
                acc = acc xor mul(a.bytes[4 + i].toInt() and 0xff, mul(num, inv(den)))
            }
            out[i] = acc.toByte()
        }
        val whole = wholeCheck(out)
        if (whole[0] != first.bytes[36] || whole[1] != first.bytes[37]) { out.fill(0); return Joined.No("These pieces do not fit together: one of them is not what it was when it was made.") }
        return Joined.Ok(out)
    }

    /** GF(256) with the polynomial x⁸+x⁴+x³+x+1 (AES's): the same number of steps whatever the values. */
    private fun mul(a: Int, b: Int): Int {
        var x = a; var y = b; var r = 0
        repeat(8) {
            r = r xor (x and -(y and 1))
            y = y ushr 1
            x = (x shl 1) xor (0x11b and -((x ushr 7) and 1))
        }
        return r and 0xff
    }
    /** a⁻¹ = a²⁵⁴ (a is never 0 here: the points differ). */
    private fun inv(a: Int): Int { var r = 1; repeat(254) { r = mul(r, a) }; return r }
}
