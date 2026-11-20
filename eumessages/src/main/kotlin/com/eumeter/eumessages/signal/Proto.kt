package com.eumeter.eumessages.signal

import java.io.ByteArrayOutputStream

/**
 * THE PROTOBUF WIRE FORMAT, as small as Signal's messages need: varints,
 * length-delimited fields and fixed64. Written here rather than taking a
 * protobuf library and Signal's .proto files (those live in Signal-Android,
 * AGPL, and are not published as an artifact): eumessages reads and writes
 * only the fields it uses, and an unknown field is skipped, never an error.
 */
class ProtoReader(private val b: ByteArray) {
    private var i = 0

    /** Every field as (number, value): Long for varint/fixed, ByteArray for length-delimited. Repeated fields come once each. */
    fun fields(): List<Pair<Int, Any>> {
        val out = ArrayList<Pair<Int, Any>>()
        while (i < b.size) {
            val tag = varint()
            val num = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> out += num to varint()
                1 -> { out += num to fixed(8); }
                2 -> { val n = varint().toInt(); require(n >= 0 && i + n <= b.size) { "bad length" }; out += num to b.copyOfRange(i, i + n); i += n }
                5 -> { out += num to fixed(4) }
                else -> throw IllegalArgumentException("unsupported wire type")
            }
        }
        return out
    }

    private fun varint(): Long {
        var shift = 0; var r = 0L
        while (true) {
            require(i < b.size) { "truncated" }
            val x = b[i++].toInt() and 0xff
            r = r or ((x and 0x7f).toLong() shl shift)
            if (x and 0x80 == 0) return r
            shift += 7
            require(shift < 64) { "varint too long" }
        }
    }

    private fun fixed(n: Int): Long {
        require(i + n <= b.size) { "truncated" }
        var r = 0L
        for (k in 0 until n) r = r or ((b[i + k].toLong() and 0xff) shl (8 * k))
        i += n
        return r
    }

    companion object {
        /** Fields grouped by number. */
        fun read(bytes: ByteArray): Map<Int, List<Any>> = ProtoReader(bytes).fields().groupBy({ it.first }, { it.second })
    }
}

/** Reading helpers over [ProtoReader.read]'s map. */
internal fun Map<Int, List<Any>>.long(n: Int): Long? = this[n]?.lastOrNull() as? Long
internal fun Map<Int, List<Any>>.bytes(n: Int): ByteArray? = this[n]?.lastOrNull() as? ByteArray
internal fun Map<Int, List<Any>>.str(n: Int): String? = bytes(n)?.toString(Charsets.UTF_8)
internal fun Map<Int, List<Any>>.bool(n: Int): Boolean = (long(n) ?: 0L) != 0L
internal fun Map<Int, List<Any>>.all(n: Int): List<ByteArray> = this[n].orEmpty().filterIsInstance<ByteArray>()
internal fun Map<Int, List<Any>>.longs(n: Int): List<Long> = this[n].orEmpty().flatMap { v ->
    // a repeated varint may come packed (one length-delimited run) or one by one
    when (v) { is Long -> listOf(v); is ByteArray -> packed(v); else -> emptyList() }
}
private fun packed(b: ByteArray): List<Long> {
    val out = ArrayList<Long>(); var i = 0
    while (i < b.size) {
        var shift = 0; var r = 0L
        while (true) { val x = b[i++].toInt() and 0xff; r = r or ((x and 0x7f).toLong() shl shift); if (x and 0x80 == 0) break; shift += 7 }
        out += r
    }
    return out
}

class ProtoWriter {
    private val o = ByteArrayOutputStream()
    private fun varint(v: Long) { var x = v; while (true) { if (x and 0x7fL.inv() == 0L) { o.write(x.toInt()); return }; o.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 } }
    fun long(n: Int, v: Long?) = apply { if (v != null) { varint((n.toLong() shl 3) or 0); varint(v) } }
    fun bool(n: Int, v: Boolean?) = apply { if (v != null) long(n, if (v) 1 else 0) }
    fun bytes(n: Int, v: ByteArray?) = apply { if (v != null) { varint((n.toLong() shl 3) or 2); varint(v.size.toLong()); o.write(v) } }
    fun str(n: Int, v: String?) = bytes(n, v?.toByteArray(Charsets.UTF_8))
    fun msg(n: Int, v: ProtoWriter?) = bytes(n, v?.toBytes())
    fun toBytes(): ByteArray = o.toByteArray()
}
