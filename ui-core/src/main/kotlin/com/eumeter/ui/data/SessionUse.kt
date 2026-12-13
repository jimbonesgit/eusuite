package com.eumeter.ui.data

/**
 * WHAT HAPPENED ON THE DEVICE DURING A SESSION (docs/INTEGRATION.md §3.5;
 * James, 2026-11-16: "very valuable for a session to be able to know about
 * phone usage during that session … these don't necessarily need to be
 * stored there but can get access to").
 *
 * A WINDOW: computed when the session is shown, from the streams that keep
 * the rows (phone-use, messages-use). Nothing is written into the room.
 * Stretches are clipped to the session's span; an app counted only for the
 * part of its stretch inside it.
 *
 * ONLY WHILE THE SESSION RAN (2026-12-08). A session's length leaves its
 * pauses out, and these figures covered the whole span, pauses and all, so
 * "30m · paused 40m" stood beside "screen on 55m". A paused stretch whose
 * times are known ([Window.paused]) is now left out of every figure and of
 * the rows behind it, by one rule ([running], [ran]). What the record keeps
 * of FINISHED pauses is only their total, not when they were, so that time
 * cannot be taken out: it is carried as [Summary.pausedInside] and the line
 * says the figures include it. A pause in progress has its start, and is
 * left out exactly.
 */
object SessionUse {
    /** One stretch or moment: kind ("screen", "app", "unlock", "arrival"), subject (a package, or ""), start..end ms. */
    data class Event(val kind: String, val subject: String, val start: Long, val end: Long)

    data class Summary(
        val screenMs: Long,
        val unlocks: Int,
        /** Apps in front, longest first: (package, ms inside the span). */
        val apps: List<Pair<String, Long>>,
        /** Messages that arrived, by app; null when no messages stream answered. */
        val messages: Map<String, Int>?,
        /** What the figures above were counted from, kept so each can show its rows ([behind]); null when not kept. */
        val window: Window? = null,
        /** Paused time the figures still cover, because the record does not say when it was (0 = none: they cover only the running time). */
        val pausedInside: Long = 0L,
    ) {
        val isEmpty: Boolean get() = screenMs == 0L && unlocks == 0 && apps.isEmpty() && messages.isNullOrEmpty()
        val messageCount: Int get() = messages?.values?.sum() ?: 0
    }

    /** The part of [e] inside the session while it ran: inside the span, less what falls in a known pause. */
    private fun running(e: Event, w: Window): Long {
        val a = maxOf(e.start, w.from); val b = minOf(e.end, w.to)
        if (b <= a) return 0L
        return (b - a - w.pauses.sumOf { (p, q) -> (minOf(b, q) - maxOf(a, p)).coerceAtLeast(0L) }).coerceAtLeast(0L)
    }

    /** Whether the moment [at] is inside the session while it ran: from its start up to, not including, its end, and in no known pause. */
    private fun ran(at: Long, w: Window): Boolean = at in w.from until w.to && w.pauses.none { (p, q) -> at in p until q }

    /** The pauses whose times are known: the finished ones as stored ([stored], core-sync SessionPauses) and the one in progress, to [to]. */
    fun pausedSpans(stored: String?, pauseStartedAt: Long?, to: Long): List<Pair<Long, Long>> =
        com.eumeter.app.domain.sync.SessionPauses.parse(stored) + listOfNotNull(pauseStartedAt?.let { it to to })

    /** What of the paused total the stored times do not account for: all of it for a session from before pauses kept their times. */
    fun pausedUnplaced(accumMs: Long, stored: String?): Long =
        com.eumeter.app.domain.sync.SessionPauses.unplaced(accumMs, com.eumeter.app.domain.sync.SessionPauses.parse(stored))

    /**
     * [paused]: the pauses whose times are known, as (start, end); [pausedUnplaced]:
     * paused time known only as a total (see the note at the top).
     */
    fun summarise(
        events: List<Event>, from: Long, to: Long, messages: List<Event>?,
        paused: List<Pair<Long, Long>> = emptyList(), pausedUnplaced: Long = 0L,
    ): Summary {
        val w = Window(events, from, to, messages, paused, pausedUnplaced.coerceAtLeast(0L))
        val screen = events.filter { it.kind == "screen" }.sumOf { running(it, w) }
        val unlocks = events.count { it.kind == "unlock" && ran(it.start, w) }
        val apps = events.filter { it.kind == "app" }
            .groupBy { it.subject }
            .mapValues { (_, l) -> l.sumOf { running(it, w) } }
            .filterValues { it >= 1_000L }
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
        val msgs = messages?.filter { ran(it.start, w) }?.groupingBy { it.subject }?.eachCount()
        return Summary(screen, unlocks, apps, msgs, w, pausedInside = w.pausedUnplaced)
    }

    // ── The rows behind each figure of the line (James, 2026-12-07; the pattern of DataBehind.kt) ──

    /** Everything [summarise] read: the phone's events, the session's span, the message arrivals (null = no stream answered). */
    data class Window(
        val events: List<Event>, val from: Long, val to: Long, val messages: List<Event>?,
        /** Pauses whose times are known, as (start, end): left out of every figure. */
        val paused: List<Pair<Long, Long>> = emptyList(),
        /** Paused time known only as a total: it cannot be left out, and the figures say they include it. */
        val pausedUnplaced: Long = 0L,
    ) {
        /** The known pauses, cut to the span. */
        val pauses: List<Pair<Long, Long>> = paused.map { (p, q) -> maxOf(p, from) to minOf(q, to) }.filter { (p, q) -> q > p }
    }

    enum class FigureKind { SCREEN, UNLOCKS, MESSAGES, APP, MESSAGES_FROM }

    /** What was tapped on the line. [subject] is the app's package for APP and MESSAGES_FROM. */
    data class Figure(val kind: FigureKind, val subject: String = "")

    /** A length to the second, for rows and totals (the line itself shows whole minutes). */
    fun span(ms: Long): String {
        val s = ms / 1000
        return when {
            s >= 3600 -> "%dh %02dm".format(s / 3600, s % 3600 / 60)
            s >= 60 -> if (s % 60 == 0L) "${s / 60}m" else "%dm %02ds".format(s / 60, s % 60)
            else -> "${s}s"
        }
    }

    private fun n(count: Int, one: String, many: String = one + "s") = if (count == 1) "1 $one" else "$count $many"

    /**
     * The rows behind [figure], chosen by the very rule [summarise] counted it
     * by, newest first. Each row is written as an entry so the family's one
     * page (DataBehindPage) shows it: its moment is the stretch's start, its
     * value is what it was ([label] names an app), and what the figure took
     * from it (the part inside the session) is said beside it. [timeText]
     * writes a moment where a stretch reaches outside the session.
     */
    fun behind(figure: Figure, w: Window, label: (String) -> String, timeText: (Long) -> String): DataBehind {
        fun row(e: Event, what: String, extra: String?) =
            BehindRow(com.eumeter.ui.model.PanelEntry(metricId = 0L, timestamp = e.start, valueText = what), extra = extra)
        /** A stretch's part inside the span, in words; says so when it reaches outside. */
        fun inside(e: Event): String {
            val part = running(e, w)
            val outside = e.start < w.from || e.end > w.to || part < e.end - e.start
            return if (!outside) span(part)
            else "${span(part)} inside the session, of a stretch from ${timeText(e.start)} to ${timeText(e.end)} (${span(e.end - e.start)})"
        }
        fun flat(title: String, how: String, tally: String, rows: List<BehindRow>, value: Double) =
            DataBehind(title, how, tally, if (rows.isEmpty()) emptyList() else listOf(BehindGroup("", "", null, null, null, rows)), value)
        // What the session's pauses do to the figure, said with it: left out where their times are known, counted where only their total is.
        val pauseRule = (if (w.pauses.isNotEmpty()) " A stretch of the session that was paused is left out." else "") +
            (if (w.pausedUnplaced > 0) " The session was also paused for ${span(w.pausedUnplaced)}; the record keeps that total and not when it was, so that time is counted here too." else "")
        val clipRule = "A stretch that began before the session or ran on after it counts only for the part inside.$pauseRule"
        return when (figure.kind) {
            FigureKind.SCREEN -> {
                val mine = w.events.filter { it.kind == "screen" && running(it, w) > 0 }.sortedByDescending { it.start }
                val total = mine.sumOf { running(it, w) }
                flat("Screen on",
                    "Every stretch the phone's screen was on during the session, added up. $clipRule The line shows whole minutes; the rows are to the second.",
                    "${n(mine.size, "stretch", "stretches")} · total ${span(total)}", mine.map { row(it, "Screen on", inside(it)) }, total.toDouble())
            }
            FigureKind.UNLOCKS -> {
                val mine = w.events.filter { it.kind == "unlock" && ran(it.start, w) }.sortedByDescending { it.start }
                flat("Unlocks",
                    "Each time the phone was unlocked from the session's start up to, not including, its end. Each row is one unlock.$pauseRule",
                    n(mine.size, "unlock"), mine.map { row(it, "Unlocked", null) }, mine.size.toDouble())
            }
            FigureKind.APP -> {
                val mine = w.events.filter { it.kind == "app" && it.subject == figure.subject && running(it, w) > 0 }.sortedByDescending { it.start }
                val total = mine.sumOf { running(it, w) }
                flat(label(figure.subject),
                    "Every stretch this app was in front during the session, added up. $clipRule An app is listed once its stretches come to a second or more.",
                    "${n(mine.size, "stretch", "stretches")} · total ${span(total)}", mine.map { row(it, label(it.subject), inside(it)) }, total.toDouble())
            }
            FigureKind.MESSAGES, FigureKind.MESSAGES_FROM -> {
                val one = figure.kind == FigureKind.MESSAGES_FROM
                val mine = w.messages.orEmpty().filter { ran(it.start, w) && (!one || it.subject == figure.subject) }
                    .sortedByDescending { it.start }
                val how = "Each message that arrived from the session's start up to, not including, its end, as eumessages kept its arrival: " +
                    "the app and the moment, never who it was from or what it said. Each row is one arrival.$pauseRule"
                if (one) flat("Messages · ${label(figure.subject)}", how, n(mine.size, "message"), mine.map { row(it, label(it.subject), null) }, mine.size.toDouble())
                else {
                    // by app, most first: the order the line's own list has
                    val groups = mine.groupBy { it.subject }.entries.sortedByDescending { it.value.size }
                    DataBehind("Messages arrived", how, "${n(mine.size, "message")} · ${n(groups.size, "app")}",
                        groups.map { (pkg, es) -> BehindGroup(if (groups.size > 1) label(pkg) else "", n(es.size, "message"), es.size.toDouble(), null, null,
                            es.map { row(it, label(it.subject), null) }) },
                        mine.size.toDouble())
                }
            }
        }
    }
}
