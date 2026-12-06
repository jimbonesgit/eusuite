package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * A SEARCH NARROWED BY KIND AND BY DATE (docs/FILES_ROADMAP.md §9.3, GNOME's
 * "What" and "When"): the chips under the search field. Plain, so it is
 * tested without a screen: what a kind takes, what a span of days is, and
 * whether a thing passes. The walk itself is the search's own
 * ([NameSearch.run]); this is only its `only`.
 *
 * Nothing chosen narrows nothing: an untouched search finds what it always
 * found.
 */
object SearchNarrow {
    /** What kind of thing, in the order the chips stand. */
    enum class Kind(val label: String) {
        PICTURES("Pictures"), DOCUMENTS("Documents"), AUDIO("Audio"), VIDEO("Video"), FOLDERS("Folders");

        fun takes(i: Item): Boolean = if (this == FOLDERS) i.isDir else !i.isDir && when (FileKinds.of(i.name, i.mime)) {
            FileKind.IMAGE -> this == PICTURES
            FileKind.AUDIO -> this == AUDIO
            FileKind.VIDEO -> this == VIDEO
            // what is read as a document: written pages, sheets, slides, PDFs, plain and marked-up text, tables
            FileKind.DOCUMENT, FileKind.PDF, FileKind.SLIDES, FileKind.SPREADSHEET, FileKind.TEXT, FileKind.MARKDOWN, FileKind.TABLE -> this == DOCUMENTS
            else -> false
        }
    }

    /** Changed when: since the start of the day, week, month or year, or between two days the person names. */
    enum class Span(val label: String) { TODAY("Today"), WEEK("This week"), MONTH("This month"), YEAR("This year"), CUSTOM("Dates…") }

    /**
     * What is chosen. [kinds] empty = any kind (several = any of them).
     * [span] null = any time; [from] / [to] are the two days of [Span.CUSTOM],
     * both included, either left open.
     */
    data class Choice(val kinds: Set<Kind> = emptySet(), val span: Span? = null, val from: LocalDate? = null, val to: LocalDate? = null) {
        /** Does it narrow anything? A custom span with no day typed yet does not. */
        val on: Boolean get() = kinds.isNotEmpty() || (span != null && (span != Span.CUSTOM || from != null || to != null))

        fun toggled(k: Kind): Choice = copy(kinds = if (k in kinds) kinds - k else kinds + k)
        /** One span at a time; the one that is on, tapped again, goes off. */
        fun toggled(s: Span): Choice = if (span == s) copy(span = null) else copy(span = s)
    }

    /**
     * The instants [c]'s span covers: from (included) up to (not included);
     * null = an open end. Null for no span at all. [weekStart]: the first
     * day of the person's week (the device's own).
     */
    fun range(c: Choice, now: Long, zone: ZoneId, weekStart: DayOfWeek = DayOfWeek.MONDAY): Pair<Long?, Long?>? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        return when (c.span) {
            null -> null
            Span.TODAY -> startOf(today) to null
            Span.WEEK -> startOf(today.with(TemporalAdjusters.previousOrSame(weekStart))) to null
            Span.MONTH -> startOf(today.withDayOfMonth(1)) to null
            Span.YEAR -> startOf(today.withDayOfYear(1)) to null
            Span.CUSTOM -> {
                // typed the wrong way round: read as the same two days
                val (a, b) = if (c.from != null && c.to != null && c.to.isBefore(c.from)) c.to to c.from else c.from to c.to
                if (a == null && b == null) null else a?.let(::startOf) to b?.let { startOf(it.plusDays(1)) }
            }
        }
    }

    /** Does [i] pass [c]? A thing with no known time (0) passes no span. */
    fun matches(i: Item, c: Choice, now: Long, zone: ZoneId, weekStart: DayOfWeek = DayOfWeek.MONDAY): Boolean =
        matches(i, c.kinds, range(c, now, zone, weekStart))

    /** As above with the span already worked out (once for a whole walk). */
    fun matches(i: Item, kinds: Set<Kind>, range: Pair<Long?, Long?>?): Boolean {
        if (kinds.isNotEmpty() && kinds.none { it.takes(i) }) return false
        if (range == null) return true
        if (i.modified <= 0L) return false
        return (range.first == null || i.modified >= range.first!!) && (range.second == null || i.modified < range.second!!)
    }

    /** A day as typed: 2026-12-06, or 6.12.2026 / 6/12/2026 (day first). Null when it isn't one. */
    fun parseDay(text: String): LocalDate? {
        val t = text.trim()
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").find(t)?.let { m ->
            return runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
        }
        Regex("""^(\d{1,2})[./](\d{1,2})[./](\d{4})$""").find(t)?.let { m ->
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
        }
        return null
    }

    /** What the search field's hint and the empty result say of the choice: "pictures and video, this week". */
    fun words(c: Choice): String {
        val what = c.kinds.sortedBy { it.ordinal }.map { it.label.lowercase() }.let { l ->
            when (l.size) { 0 -> ""; 1 -> l[0]; else -> l.dropLast(1).joinToString(", ") + " and " + l.last() }
        }
        val whenWords = when (c.span) {
            null -> ""
            Span.CUSTOM -> when {
                c.from != null && c.to != null -> "from ${minOf(c.from, c.to)} to ${maxOf(c.from, c.to)}"
                c.from != null -> "since ${c.from}"
                c.to != null -> "up to ${c.to}"
                else -> ""
            }
            else -> c.span.label.lowercase()
        }
        return listOf(what, whenWords).filter { it.isNotEmpty() }.joinToString(", ")
    }
}
