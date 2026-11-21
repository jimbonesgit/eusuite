package com.eumeter.euclock.core

import com.eumeter.common.ClockUse
import com.eumeter.common.UseRows

/**
 * EUCLOCK'S ROWS, in the family's shared use shape (eu-common [ClockUse]):
 * the data page reads them, and — only while "Let eumeter record these" is
 * on — eumeter is offered the very same rows (`use` on euclock's door). One
 * set of rows, one summary, two places it is shown: the Mirror principle.
 *
 * Runs and laps come from the [Book]; the own engine's timer runs and alarm
 * rings (only where euclock rings alone) are kept as [UseRows.Row]s in
 * `files/clock/own-events.csv` as they happen ([OwnEvents]).
 */
object ClockRows {
    /** One run and its laps as rows, each NAMED (the stopwatch's name: Jim, 2026-11-21 — the thing travels with the time). */
    fun ofRun(r: RunRow, laps: List<LapRow>): List<UseRows.Row> {
        val tags = ClockUse.tagsSubject(r.tags)
        val name = r.name.ifBlank { "Stopwatch" }
        return listOf(UseRows.Row(ClockUse.RUN, tags, r.started, r.ended, r.zoneMin, null, r.elapsedMs / 1000, name)) +
            laps.sortedBy { it.n }.map { l ->
                UseRows.Row(ClockUse.LAP, tags, (l.at - l.splitMs).coerceAtLeast(r.started), l.at, r.zoneMin, null, l.splitMs / 1000, "$name · lap ${l.n}")
            }
    }

    fun fromBook(book: Book): List<UseRows.Row> = book.runs.flatMap { ofRun(it, book.lapsOf(it.id)) }

    /**
     * Every run euclock still holds: the kept history ([book], Earlier runs and
     * "Keep every run") and each stopwatch's last run ([watches]) — one row per
     * run however many places hold it.
     */
    fun all(book: Book, own: List<UseRows.Row>, watches: WatchBook? = null): List<UseRows.Row> {
        val kept = book.runs.map { it.id }.toHashSet()
        val lasts = watches?.watches.orEmpty().mapNotNull { w -> w.last?.takeIf { it.id !in kept }?.let { ofRun(it, w.lastLaps) } }.flatten()
        return (fromBook(book) + lasts + own).sortedBy { it.start }
    }

    fun inWindow(rows: List<UseRows.Row>, from: Long, to: Long) = rows.filter { it.start in from until to }
}

/** The own engine's events as rows: a file of [UseRows] lines, appended. */
object OwnEvents {
    fun parse(text: String?): List<UseRows.Row> = if (text.isNullOrBlank()) emptyList() else UseRows.parse(text)
    fun write(rows: List<UseRows.Row>): String = UseRows.file(rows)
}
