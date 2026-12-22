// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import java.io.ByteArrayOutputStream

/**
 * The few pieces of the protocol-buffer wire form that the keyboard needs to speak to Mozc (docs/EUKEYBOARD.md §10):
 * numbers, texts, messages inside messages, and reading past what it does not know. Written here instead of
 * carrying the protobuf library and its compiler into HeliBoard's build: Mozc's door is one call that takes bytes
 * and gives bytes, and the keyboard reads a dozen fields of the answer. Pure Kotlin, tested on the JVM against
 * bytes made by the protocol-buffer compiler itself from Mozc's own .proto files (MozcMessagesTest).
 */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    private fun raw(value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) { out.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }
        out.write(v.toInt())
    }
    fun number(field: Int, value: Long): ProtoWriter { raw((field.toLong() shl 3)); raw(value); return this }
    fun number(field: Int, value: Int): ProtoWriter = number(field, value.toLong())
    fun flag(field: Int, value: Boolean): ProtoWriter = number(field, if (value) 1L else 0L)
    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        raw((field.toLong() shl 3) or 2); raw(value.size.toLong()); out.write(value, 0, value.size); return this
    }
    fun text(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))
    fun message(field: Int, value: ProtoWriter): ProtoWriter = bytes(field, value.toBytes())
    fun toBytes(): ByteArray = out.toByteArray()
}

/** Reads one message: [next] moves to the next field, then exactly one of the readers below takes its value. */
class ProtoReader(private val data: ByteArray, private var pos: Int = 0, private val end: Int = data.size) {
    var field = 0; private set
    private var wire = 0

    class Malformed(what: String) : Exception(what)

    private fun raw(): Long {
        var result = 0L; var shift = 0
        while (true) {
            if (pos >= end || shift > 63) throw Malformed("a number runs past the end")
            val b = data[pos++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    /** False at the end of the message (or at the end of the group this reader was made for). */
    fun next(): Boolean {
        if (pos >= end) return false
        val tag = raw()
        field = (tag ushr 3).toInt(); wire = (tag and 7).toInt()
        if (field == 0) throw Malformed("field 0")
        return true
    }
    fun number(): Long { if (wire != 0) throw Malformed("field $field is not a number"); return raw() }
    fun flag(): Boolean = number() != 0L
    private fun span(): Pair<Int, Int> {
        if (wire != 2) throw Malformed("field $field has no length")
        val n = raw()
        if (n < 0 || n > end - pos) throw Malformed("field $field runs past the end")
        val from = pos; pos += n.toInt()
        return from to pos
    }
    fun text(): String { val (a, b) = span(); return String(data, a, b - a, Charsets.UTF_8) }
    fun message(): ProtoReader { val (a, b) = span(); return ProtoReader(data, a, b) }
    /** A message taken as it is written, to hand back unread. */
    fun bytes(): ByteArray { val (a, b) = span(); return data.copyOfRange(a, b) }
    /** A "group" (the old way of nesting, which Mozc's composing text still uses): everything up to its end mark. */
    fun group(): ProtoReader {
        if (wire != 3) throw Malformed("field $field is not a group")
        val mine = field; val from = pos
        var depth = 1
        while (true) {
            val at = pos
            if (!next()) throw Malformed("a group does not end")
            when (wire) {
                3 -> depth++
                4 -> if (--depth == 0) {
                    if (field != mine) throw Malformed("a group ends as another")
                    field = mine; wire = 3
                    return ProtoReader(data, from, at)
                }
                else -> skipValue()
            }
        }
    }
    private fun skipValue() {
        when (wire) {
            0 -> raw()
            1 -> { if (end - pos < 8) throw Malformed("past the end"); pos += 8 }
            2 -> span()
            5 -> { if (end - pos < 4) throw Malformed("past the end"); pos += 4 }
            else -> throw Malformed("wire type $wire")
        }
    }
    /** Past a field the keyboard does not read. */
    fun skip() { if (wire == 3) group() else if (wire == 4) throw Malformed("a group end by itself") else skipValue() }
}
