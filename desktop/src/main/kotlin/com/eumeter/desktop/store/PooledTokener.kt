package com.eumeter.desktop.store

import org.json.JSONTokener
import java.io.Reader

/**
 * A JSON reader that gives every repeated name ONE String (docs/MEMORY_2026-12.md).
 *
 * org.json makes a new String for every key it reads, so a record of 80,000
 * rows carried a million copies of "uid", "updatedAt", "writerId"… — about a
 * third of the record's whole heap, held for as long as the record is. Keys,
 * and short values that repeat (a metric's uid on each of its entries, the
 * writer id, the time zone, the type names), are pooled for the length of one
 * parse; the pool is dropped with the tokener. The parsed objects are the
 * same objects with the same contents; only duplicate Strings are shared,
 * which is safe because a String never changes.
 */
internal class PooledTokener(reader: Reader) : JSONTokener(reader) {
    private val pool = HashMap<String, String>(4096)
    private var readingValue = false

    // A value is read through nextValue; a key is read directly (JSONObject
    // calls nextSimpleValue), so the flag tells the two apart.
    override fun nextValue(): Any {
        val c = nextClean()
        if (c != 0.toChar()) back()
        if (c != '"' && c != '\'') return super.nextValue()
        readingValue = true
        try {
            return super.nextValue()
        } finally {
            readingValue = false
        }
    }

    override fun nextString(quote: Char): String {
        val s = super.nextString(quote)
        // Long values (note text, configs) are rarely repeated; keep them out.
        if (readingValue && s.length > MAX_POOLED_VALUE) return s
        return pool.putIfAbsent(s, s) ?: s
    }

    private companion object {
        /** Covers uids (32) and writer ids (36). */
        const val MAX_POOLED_VALUE = 40
    }
}
