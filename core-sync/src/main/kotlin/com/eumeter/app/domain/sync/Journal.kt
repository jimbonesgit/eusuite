package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * Per-writer journal files (SYNC_ENGINE_SPEC.md §5) — the transport half of
 * bidirectional sync. `journal/<writerId>.jsonl`: line 1 a header, then one
 * JSON object per changed row, appended in stamp order. ONLY its own writer
 * ever writes a journal file, so same-file write races are structurally
 * impossible.
 *
 * There is no separate op field: a line carries the row's FULL state
 * (including tombstones — deletedAt is just a field), and LWW by updatedAt
 * resolves everything. The per-writer sequence IS updatedAt: SyncStamp.now()
 * is strictly monotonic per writer, so "which entries does the snapshot
 * include" is a single watermark number per writer (`journalWatermarks` in
 * data.json).
 *
 * Pure Kotlin — same portability constraint as [MergeCore].
 */
object Journal {

    const val DIR_NAME = "journal"
    const val ARCHIVE_DIR_NAME = "archive"
    const val KIND = "eumeter-journal"

    fun fileNameFor(writerId: String) = "$writerId.jsonl"

    /**
     * [since] carries the watermark across a ROLL. A rolled journal restarts
     * as a bare header; without it the watermark read back as 0 and the next
     * pass re-journaled EVERY row this writer ever made — with their old
     * stamps, so eusync's history named weeks-untouched rooms and metrics as
     * edited (2026-09-26), and the oversized journal rolled again, on every
     * pass, filling journal/archive/ with ~1.3 GB of repeats.
     */
    fun headerLine(writerId: String, since: Long = 0L): String = JSONObject()
        .put("kind", KIND)
        .put("version", 1)
        .put("writerId", writerId)
        .apply { if (since > 0) put("since", since) }
        .toString()

    fun line(table: String, row: JSONObject): String = JSONObject()
        .put("table", table)
        .put("row", row)
        .toString()

    /**
     * Parses journal text into (table, row) pairs. Forgiving by design:
     * blank/corrupt lines and the header are skipped — a truncated tail
     * (interrupted upload) costs only the broken line, and every surviving
     * row still applies idempotently.
     */
    fun parse(text: String): List<Pair<String, JSONObject>> =
        text.lineSequence().mapNotNull(::parseLine).toList()

    /** One journal line → (table, row); null for the header, blanks and
     *  corrupt lines. Lets a reader stream a file line by line instead of
     *  holding its whole text and every parsed row at once. */
    fun parseLine(l: String): Pair<String, JSONObject>? {
        if (l.isBlank()) return null
        val o = runCatching { JSONObject(l) }.getOrNull() ?: return null
        val table = o.optString("table")
        val row = o.optJSONObject("row")
        return if (table.isNotBlank() && row != null) table to row else null
    }

    /** Highest updatedAt among the journal's rows — its own watermark.
     *  Streamed: never materialises the parsed journal. */
    fun maxStamp(text: String): Long {
        var max = 0L
        for (l in text.lineSequence()) {
            val row = parseLine(l)
            if (row != null) {
                max = maxOf(max, MergeCore.stampOf(row.second))
            } else if (l.contains("\"since\"")) {
                val since = runCatching { JSONObject(l).optLong("since") }.getOrDefault(0L)
                max = maxOf(max, since)
            }
        }
        return max
    }
}
