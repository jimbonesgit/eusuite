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
    fun fromBook(book: Book): List<UseRows.Row> {
        val out = ArrayList<UseRows.Row>()
        for (r in book.runs) {
            val tags = ClockUse.tagsSubject(r.tags)
            out += UseRows.Row(ClockUse.RUN, tags, r.started, r.ended, r.zoneMin, null, r.elapsedMs / 1000)
            for (l in book.lapsOf(r.id)) {
                out += UseRows.Row(ClockUse.LAP, tags, (l.at - l.splitMs).coerceAtLeast(r.started), l.at, r.zoneMin, null, l.splitMs / 1000)
            }
        }
        return out
    }

    fun all(book: Book, own: List<UseRows.Row>): List<UseRows.Row> = (fromBook(book) + own).sortedBy { it.start }

    fun inWindow(rows: List<UseRows.Row>, from: Long, to: Long) = rows.filter { it.start in from until to }
}

/** The own engine's events as rows: a file of [UseRows] lines, appended. */
object OwnEvents {
    fun parse(text: String?): List<UseRows.Row> = if (text.isNullOrBlank()) emptyList() else UseRows.parse(text)
    fun write(rows: List<UseRows.Row>): String = UseRows.file(rows)
}
