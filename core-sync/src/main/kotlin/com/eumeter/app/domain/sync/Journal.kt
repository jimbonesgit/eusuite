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

    fun headerLine(writerId: String): String = JSONObject()
        .put("kind", KIND)
        .put("version", 1)
        .put("writerId", writerId)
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
        text.lineSequence().mapNotNull { l ->
            if (l.isBlank()) return@mapNotNull null
            val o = runCatching { JSONObject(l) }.getOrNull() ?: return@mapNotNull null
            val table = o.optString("table")
            val row = o.optJSONObject("row")
            if (table.isNotBlank() && row != null) table to row else null
        }.toList()

    /** Highest updatedAt among the journal's rows — its own watermark. */
    fun maxStamp(text: String): Long =
        parse(text).maxOfOrNull { (_, row) -> MergeCore.stampOf(row) } ?: 0L
}
