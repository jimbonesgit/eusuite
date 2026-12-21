package com.eumeter.eubooks.core

/** A symbol in Ion data (a name from a table of names), as distinct from a string of words. */
internal data class Sym(val name: String)

/**
 * AMAZON ION, BINARY, READ (the form Kindle's KFX books are written in). Written
 * from the public specification (amazon-ion.github.io/ion-docs, "Binary
 * Encoding"); none of Amazon's code is used.
 *
 * Every value begins with one byte: its type in the upper half, its length in
 * the lower (14: the length follows as a variable number; 15: a null of that
 * type). What comes out is plain Kotlin: null, Boolean, Long, Double, String,
 * [Sym], ByteArray, List and Map (a struct, by its fields' names). Annotations
 * are passed over; a timestamp is read as null (a book's text has none).
 *
 * A file may lie about every length in it, so: no length reaches past the
 * value that holds it, nesting stops at [DEPTH], and one reading makes at most
 * [BUDGET] values. Memory is then bounded by the bytes given.
 */
internal class IonReader(private val b: ByteArray, private val symbol: (Int) -> String) {
    private var p = 0
    private var budget = BUDGET

    private fun bad(): Nothing = throw IonException()
    private fun u8(end: Int): Int { if (p >= end) bad(); return b[p++].toInt() and 0xff }

    /** Seven bits a byte, most significant first; the last byte has its top bit set. */
    private fun varUInt(end: Int): Long {
        var v = 0L
        repeat(9) { val x = u8(end); v = (v shl 7) or (x and 0x7f).toLong(); if (x and 0x80 != 0) return v }
        bad()
    }

    /** As [varUInt], with the sign in the second-highest bit of the first byte. */
    private fun varInt(end: Int): Long {
        var x = u8(end)
        val negative = x and 0x40 != 0
        var v = (x and 0x3f).toLong()
        var n = 0
        while (x and 0x80 == 0) { if (++n > 8) bad(); x = u8(end); v = (v shl 7) or (x and 0x7f).toLong() }
        return if (negative) -v else v
    }

    private fun magnitude(stop: Int): Long {
        var v = 0L
        // a number wider than a Long is no place in a book: it is held at the largest
        if (stop - p > 8) { p = stop; return Long.MAX_VALUE }
        while (p < stop) v = (v shl 8) or (b[p++].toLong() and 0xff)
        return if (v < 0) Long.MAX_VALUE else v
    }

    /** Every value at the top of the data, in order (version markers passed over). */
    fun top(): List<Any?> {
        val out = ArrayList<Any?>()
        while (p < b.size) {
            if (b.size - p >= 4 && b[p] == 0xE0.toByte() && b[p + 1] == 1.toByte() && b[p + 2] == 0.toByte() && b[p + 3] == 0xEA.toByte()) { p += 4; continue }
            val v = value(b.size, 0)
            if (v !== PAD) out += v
        }
        return out
    }

    private fun value(end: Int, depth: Int): Any? {
        if (depth > DEPTH || --budget < 0) bad()
        val td = u8(end)
        val t = td ushr 4; val l = td and 15
        if (t == 15) bad()
        if (t == 1) return when (l) { 0 -> false; 1 -> true; 15 -> null; else -> bad() }
        if (l == 15) return null
        val len = if (l == 14 || t == 13 && l == 1) varUInt(end) else l.toLong()
        if (len > end - p) bad()
        val stop = p + len.toInt()
        val v: Any? = when (t) {
            0 -> PAD
            2 -> magnitude(stop)
            3 -> -magnitude(stop)
            4 -> when (len.toInt()) {
                0 -> 0.0
                4 -> java.lang.Float.intBitsToFloat(magnitude(stop).toInt()).toDouble()
                8 -> { var x = 0L; repeat(8) { x = (x shl 8) or (b[p++].toLong() and 0xff) }; java.lang.Double.longBitsToDouble(x) }
                else -> bad()
            }
            5 -> if (len == 0L) 0.0 else {
                val exponent = varInt(stop)
                var c = 0L; var negative = false; var first = true
                if (stop - p > 8) p = stop else while (p < stop) { var x = b[p++].toInt() and 0xff; if (first) { negative = x and 0x80 != 0; x = x and 0x7f; first = false }; c = (c shl 8) or x.toLong() }
                (if (negative) -c else c) * Math.pow(10.0, exponent.coerceIn(-300, 300).toDouble())
            }
            6 -> null
            7 -> Sym(symbol(magnitude(stop).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
            8 -> String(b, p, len.toInt(), Charsets.UTF_8)
            9, 10 -> b.copyOfRange(p, stop)
            11, 12 -> { val list = ArrayList<Any?>(); while (p < stop) { val x = value(stop, depth + 1); if (x !== PAD) list += x }; list }
            13 -> {
                val map = LinkedHashMap<String, Any?>()
                while (p < stop) { val name = symbol(varUInt(stop).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()); val x = value(stop, depth + 1); if (x !== PAD) map[name] = x }
                map
            }
            else -> {                      // 14: annotations, then the value they are on
                val names = varUInt(stop)
                if (names > stop - p) bad()
                p += names.toInt()
                if (p >= stop) bad()
                value(stop, depth + 1)
            }
        }
        p = stop
        return v
    }

    companion object {
        const val DEPTH = 48
        const val BUDGET = 3_000_000
        private val PAD = Any()
        /** The names every Ion file knows, numbers 1 to 9. */
        val SYSTEM = listOf("\$ion", "\$ion_1_0", "\$ion_symbol_table", "name", "version", "imports", "symbols", "max_id", "\$ion_shared_symbol_table")
    }
}

internal class IonException : Exception("its data doesn't follow its own lengths")
