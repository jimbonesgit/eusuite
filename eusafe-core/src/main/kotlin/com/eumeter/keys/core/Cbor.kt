package com.eumeter.keys.core

import java.io.ByteArrayOutputStream

/**
 * CBOR (RFC 8949), only as much of it as a passkey needs (docs/EUSAFE.md
 * §14.10): whole numbers, byte strings, text, arrays and maps, written the
 * ONE way CTAP2 calls canonical, and read back only when written that way.
 *
 * WRITTEN: every number and length in its shortest form; lengths always
 * said (nothing "indefinite"); a map's keys in CTAP2's order, which is the
 * order of their own encoded bytes, shorter first. No tags, no floats, no
 * "simple values" but true and false.
 *
 * READ ([read]): the same, strictly. Anything else is refused as
 * [CborException]: a number not in its shortest form, an indefinite length,
 * a tag, a float, null or undefined, a map whose keys are out of order or
 * repeat, text that is not UTF-8, nesting deeper than [MAX_DEPTH], more
 * items than [MAX_ITEMS], bytes left over. What it gives: Long (both signs,
 * within 64 bits signed), ByteArray, String, Boolean, List, and [Pairs] for
 * a map (in the order read, which is the canonical one).
 */
object Cbor {
    class CborException(message: String) : Exception(message)

    /** A map: keys (Long or String) with their values, in canonical order. */
    class Pairs(val list: List<Pair<Any, Any>>) {
        operator fun get(key: Any): Any? = list.firstOrNull { it.first == key }?.second
    }

    const val MAX_DEPTH = 16
    const val MAX_ITEMS = 10_000

    // ---- writing --------------------------------------------------------------------

    /**
     * [value]: Long or Int, ByteArray, String, Boolean, a List of these, or a Map whose keys are Long, Int or
     * String. A map is written in canonical order whatever order it is given in.
     */
    fun write(value: Any): ByteArray = ByteArrayOutputStream().also { put(it, value, 0) }.toByteArray()

    private fun head(out: ByteArrayOutputStream, major: Int, n: Long) {
        val m = major shl 5
        when {
            n < 0 -> throw CborException("a length or number that does not fit")
            n < 24 -> out.write(m or n.toInt())
            n < 0x100 -> { out.write(m or 24); out.write(n.toInt()) }
            n < 0x10000 -> { out.write(m or 25); out.write((n shr 8).toInt()); out.write(n.toInt()) }
            n < 0x1_0000_0000L -> { out.write(m or 26); for (s in 24 downTo 0 step 8) out.write((n shr s).toInt()) }
            else -> { out.write(m or 27); for (s in 56 downTo 0 step 8) out.write((n shr s).toInt()) }
        }
    }

    private fun put(out: ByteArrayOutputStream, v: Any, depth: Int) {
        if (depth > MAX_DEPTH) throw CborException("nested too deep")
        when (v) {
            is Int -> put(out, v.toLong(), depth)
            is Long -> if (v >= 0) head(out, 0, v) else head(out, 1, -(v + 1))
            is ByteArray -> { head(out, 2, v.size.toLong()); out.write(v) }
            is String -> { val b = v.toByteArray(Charsets.UTF_8); head(out, 3, b.size.toLong()); out.write(b) }
            is Boolean -> out.write(if (v) 0xF5 else 0xF4)
            is List<*> -> { head(out, 4, v.size.toLong()); for (x in v) put(out, x ?: throw CborException("null in a list"), depth + 1) }
            is Map<*, *> -> {
                val pairs = v.entries.map { (k, x) ->
                    if (k !is Long && k !is Int && k !is String) throw CborException("a map key that is neither a number nor text")
                    write(k) to (x ?: throw CborException("null in a map"))
                }.sortedWith { a, b -> compareKeys(a.first, b.first) }
                for (i in 1 until pairs.size) if (pairs[i - 1].first.contentEquals(pairs[i].first)) throw CborException("a map key twice")
                head(out, 5, pairs.size.toLong())
                for ((k, x) in pairs) { out.write(k); put(out, x, depth + 1) }
            }
            is Pairs -> put(out, v.list.toMap(), depth)
            else -> throw CborException("eusafe does not write a ${v.javaClass.simpleName} as CBOR")
        }
    }

    /** CTAP2's order of map keys: the shorter encoding first, then byte by byte. */
    private fun compareKeys(a: ByteArray, b: ByteArray): Int {
        if (a.size != b.size) return a.size.compareTo(b.size)
        for (i in a.indices) { val c = (a[i].toInt() and 0xFF).compareTo(b[i].toInt() and 0xFF); if (c != 0) return c }
        return 0
    }

    // ---- reading --------------------------------------------------------------------

    /** The one item [bytes] is, whole; [CborException] for anything this page does not call canonical. */
    fun read(bytes: ByteArray): Any {
        val r = Reader(bytes)
        val v = r.item(0)
        if (r.at != bytes.size) throw CborException("bytes after the end")
        return v
    }

    /** The first item of [bytes] and how many bytes it took (a credential's public key is followed by more). */
    fun readFirst(bytes: ByteArray, from: Int = 0): Pair<Any, Int> {
        val r = Reader(bytes, from)
        val v = r.item(0)
        return v to (r.at - from)
    }

    private class Reader(val b: ByteArray, var at: Int = 0) {
        var items = 0

        fun byte(): Int { if (at >= b.size) throw CborException("cut short"); return b[at++].toInt() and 0xFF }

        /** The number after a head byte, refused unless written in its shortest form. */
        fun number(info: Int): Long = when {
            info < 24 -> info.toLong()
            info == 24 -> byte().toLong().also { if (it < 24) throw CborException("a number not in its shortest form") }
            info == 25 -> ((byte().toLong() shl 8) or byte().toLong()).also { if (it < 0x100) throw CborException("a number not in its shortest form") }
            info == 26 -> { var n = 0L; repeat(4) { n = (n shl 8) or byte().toLong() }; if (n < 0x10000) throw CborException("a number not in its shortest form"); n }
            info == 27 -> {
                var n = 0L; repeat(8) { n = (n shl 8) or byte().toLong() }
                // (above 2^63 - 1 it does not fit a signed 64-bit number: nothing of a passkey is that large)
                if (n < 0) throw CborException("a number too large")
                if (n < 0x1_0000_0000L) throw CborException("a number not in its shortest form")
                n
            }
            info == 31 -> throw CborException("an indefinite length")
            else -> throw CborException("a head byte that means nothing")
        }

        fun length(info: Int): Int {
            val n = number(info)
            if (n > b.size - at) throw CborException("a length longer than what is left")
            return n.toInt()
        }

        fun item(depth: Int): Any {
            if (depth > MAX_DEPTH) throw CborException("nested too deep")
            if (++items > MAX_ITEMS) throw CborException("too many items")
            val start = at
            val h = byte()
            val major = h shr 5; val info = h and 0x1F
            return when (major) {
                0 -> number(info)
                1 -> -1 - number(info)
                2 -> { val n = length(info); b.copyOfRange(at, at + n).also { at += n } }
                3 -> {
                    val n = length(info)
                    val dec = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    try { dec.decode(java.nio.ByteBuffer.wrap(b, at, n)).toString().also { at += n } }
                    catch (e: java.nio.charset.CharacterCodingException) { throw CborException("text that is not UTF-8") }
                }
                4 -> { val n = length(info); ArrayList<Any>(minOf(n, 64)).also { l -> repeat(n) { l += item(depth + 1) } } }
                5 -> {
                    val n = length(info)
                    val out = ArrayList<Pair<Any, Any>>(minOf(n, 64))
                    var last: ByteArray? = null
                    repeat(n) {
                        val ks = at
                        val k = item(depth + 1)
                        if (k !is Long && k !is String) throw CborException("a map key that is neither a number nor text")
                        val enc = b.copyOfRange(ks, at)
                        if (last != null && compareKeys(last!!, enc) >= 0) throw CborException("map keys out of order or twice")
                        last = enc
                        out += k to item(depth + 1)
                    }
                    Pairs(out)
                }
                6 -> throw CborException("a tag")
                else -> when (info) {
                    20 -> false
                    21 -> true
                    else -> { at = start; throw CborException("a value eusafe does not read (null, undefined, a float or a simple value)") }
                }
            }
        }
    }
}
