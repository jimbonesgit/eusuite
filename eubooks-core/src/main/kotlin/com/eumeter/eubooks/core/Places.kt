package com.eumeter.eubooks.core

import org.json.JSONObject

/**
 * One device's reading places (`places/<device>.jsonl`): a line each time a
 * page is turned. The NEWEST line of a book is where the device is, by the
 * time written in it and not by where the line stands in the file: eusync
 * combines two versions of a `.jsonl` by their lines, and what comes back
 * from that is in no promised order.
 */
object Places {
    private fun parse(line: String): JSONObject? =
        if (line.isBlank()) null else runCatching { JSONObject(line) }.getOrNull()

    /** The newest line for [book]; of two written in the same moment, the later in the file. */
    fun newest(lines: List<String>, book: String): JSONObject? {
        var best: JSONObject? = null
        for (l in lines) {
            if (!l.contains(book)) continue
            val o = parse(l)?.takeIf { it.optString("book") == book } ?: continue
            if (best == null || o.optLong("at") >= best.optLong("at")) best = o
        }
        return best
    }

    /** Every book's newest line, in one reading of the file. */
    fun newestOfEach(lines: List<String>): Map<String, JSONObject> {
        val best = HashMap<String, JSONObject>()
        for (l in lines) {
            val o = parse(l) ?: continue
            val book = o.optString("book")
            if (book.isEmpty()) continue
            val had = best[book]
            if (had == null || o.optLong("at") >= had.optLong("at")) best[book] = o
        }
        return best
    }

    /**
     * The file made small again: each book's newest line and nothing else,
     * oldest first (so a reader that takes the last line, as eubooks did, is
     * still right). Lines that cannot be read are kept as they are, first.
     */
    fun compact(lines: List<String>): List<String> {
        val unread = mutableListOf<String>()
        val newest = LinkedHashMap<String, Pair<Long, String>>()
        for (l in lines) {
            if (l.isBlank()) continue
            val o = parse(l)
            val book = o?.optString("book").orEmpty()
            if (o == null || book.isEmpty()) { unread += l; continue }
            val at = o.optLong("at")
            val had = newest[book]
            if (had == null || at >= had.first) newest[book] = at to l
        }
        return unread + newest.values.sortedBy { it.first }.map { it.second }
    }

    /** Above this many lines the device's own file is compacted when eubooks starts. */
    const val COMPACT_OVER_LINES = 2_000
}
