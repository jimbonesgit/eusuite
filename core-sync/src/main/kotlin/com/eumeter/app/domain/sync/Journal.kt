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
    fun headerLine(writerId: String, since: Long = 0L, sealed: Boolean = false): String = JSONObject()
        .put("kind", KIND)
        .put("version", 1)
        .put("writerId", writerId)
        .apply { if (since > 0) put("since", since) }
        .apply { if (sealed) put("sealed", true) }
        .toString()

    // ── SEGMENTS (Jim, 2026-10-28: "just add new ones and have small
    // chunks that get through easily") ──────────────────────────────────
    //
    // The live journal journal/<writer>.jsonl is rewritten and re-uploaded
    // whole on every push, so it must stay small. Over budget, its rows
    // are SEALED into a segment beside it — journal/<writer>.<stamp>.jsonl,
    // never rewritten, uploaded once — and the live file restarts at that
    // watermark. Peers read every journal file in the folder, so a segment
    // is delivered exactly as the live file was. A segment leaves the
    // folder only once a snapshot that holds its rows is confirmed carried
    // ([rollKeepAfter]); the old roll archived rows locally instead and
    // replaced the folder copy, which is how a day's rows vanished on
    // 2026-10-27. The dot separates the stamp: writer ids contain dashes.

    fun segmentName(writerId: String, maxStamp: Long) = "$writerId.$maxStamp.jsonl"

    /** The writer a journal file belongs to — live or segment. */
    fun writerOf(fileName: String): String = fileName.removeSuffix(".jsonl").substringBefore('.')

    /** A segment's watermark, or null when [fileName] is not a segment of [writerId]. */
    fun segmentStamp(fileName: String, writerId: String): Long? {
        if (!fileName.startsWith("$writerId.") || !fileName.endsWith(".jsonl")) return null
        return fileName.removeSuffix(".jsonl").removePrefix("$writerId.").toLongOrNull()
    }

    fun isSegmentName(fileName: String): Boolean =
        fileName.endsWith(".jsonl") && fileName.removeSuffix(".jsonl").substringAfter('.', "").toLongOrNull() != null

    /** True for the header of a sealed segment. */
    fun isSealedHeader(line: String): Boolean =
        line.contains("\"sealed\"") && runCatching { JSONObject(line) }.getOrNull()
            ?.let { it.optString("kind") == KIND && it.optBoolean("sealed") } == true

    /**
     * Seals [liveText]: (segment text, new live text). The segment keeps
     * every row and the live file's `since`, marked sealed; the live file
     * restarts as a bare header whose `since` is the segment's newest
     * stamp, so the watermark rule is unchanged. Null when there are no
     * rows to seal.
     */
    fun seal(liveText: String, writerId: String): Pair<String, String>? {
        val rows = liveText.lineSequence().filter { parseLine(it) != null }.joinToString("\n")
        if (rows.isBlank()) return null
        val segment = headerLine(writerId, since = sinceOfText(liveText), sealed = true) + "\n" + rows + "\n"
        val live = headerLine(writerId, since = maxStamp(liveText)) + "\n"
        return segment to live
    }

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

    /** The header's `since` watermark — 0 when [line] is not a header or carries none. */
    fun sinceOf(line: String): Long {
        if (!line.contains("\"since\"")) return 0L
        val o = runCatching { JSONObject(line) }.getOrNull() ?: return 0L
        return if (o.optString("kind") == KIND) o.optLong("since") else 0L
    }

    /** The journal's `since` (its header is the first line); 0 when none. */
    fun sinceOfText(text: String): Long =
        text.lineSequence().firstOrNull { it.isNotBlank() }?.let(::sinceOf) ?: 0L

    /**
     * WHAT A ROLL MAY ARCHIVE — the stamp at or before which rows may leave
     * the live journal (see [splitForRoll]).
     *
     * A rolled row reaches a peer only through data.json, and data.json
     * reaches a peer only once eusync has carried it. "eusync carried the
     * journal" said nothing about that: on 2026-10-27 the phone archived
     * every row the desktop had not yet pulled (a day's note versions, the
     * layout, six new metrics), replaced the folder's journal with the
     * compacted one, and the snapshot that was meant to cover them was
     * cut off mid-upload and left for the night walk. The desktop's next
     * pull got a journal with a hole in it, and nothing on either side
     * said so.
     *
     * So: nothing is archived until a snapshot WRITTEN AFTER those rows
     * has been confirmed carried ([carriedSnapshotStartedAt]: when the
     * pass that wrote it read the database), and never past eusync's last
     * successful carry either. Local-only use (no carry ever) rolls
     * everything, as before: the device's own data.json holds every row.
     */
    fun rollKeepAfter(lastCarryOkAt: Long, carriedSnapshotStartedAt: Long, marginMs: Long): Long = when {
        lastCarryOkAt <= 0L -> Long.MAX_VALUE
        carriedSnapshotStartedAt <= 0L -> 0L
        else -> minOf(lastCarryOkAt, carriedSnapshotStartedAt) - marginMs
    }

    /**
     * Splits a journal for a ROLL: rows stamped at or before [keepAfter]
     * go to the archive, rows after it stay in the live file. A roll must
     * never throw away a row a peer has not received yet — the rolled
     * archive is not synced, and data.json only travels on a full walk.
     * Returns (archived text, kept rows) — kept rows without a header.
     */
    fun splitForRoll(text: String, keepAfter: Long): Pair<String, String> {
        val archived = StringBuilder()
        val kept = StringBuilder()
        for (l in text.lineSequence()) {
            if (l.isBlank()) continue
            val row = parseLine(l)
            if (row != null && MergeCore.stampOf(row.second) > keepAfter) kept.append(l).append('\n')
            else archived.append(l).append('\n')
        }
        return archived.toString() to kept.toString()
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
