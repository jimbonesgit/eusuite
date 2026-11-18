package com.eumeter.common

/**
 * USE STREAMS (docs/INTEGRATION.md §3.2): what a family app already knows
 * about how the person used it, handed to eumeter as RAW ROWS — one
 * occurrence a line; views summarise (feedback: data, not summaries).
 *
 * Every app shows its own data on its own page AND offers the same rows to
 * eumeter, the central measure tracker (Jim, 2026-11-17). eumeter keeps
 * them as SEALED DAILY FILES beside phone-use and browser-use:
 *
 *     <stream>/<writerId>/<yyyy-MM-dd>.csv
 *
 * written once when the day is over, never changed, main record only.
 *
 * New streams share one header ([HEADER]); phone-use and browser-use keep
 * theirs, which are already on disk and never rewritten. A file holds the
 * rows whose START falls on that date by THEIR OWN clock ([localDate]) —
 * phone-use's rule, safe across time zones and travel.
 */
object UseRows {
    const val HEADER = "kind,subject,start,end,tzOffsetMin,tzId,value"

    /** One occurrence. start/end epoch ms (a moment has start == end); value is the stream's own unit (1 for a count). */
    data class Row(
        val kind: String,
        val subject: String,
        val start: Long,
        val end: Long,
        val tzOffsetMin: Int?,
        val tzId: String?,
        val value: Long = 1L,
    ) {
        val localDate: String get() = localDate(start, tzOffsetMin)
    }

    fun line(r: Row): String = Csv.line(listOf(
        r.kind, r.subject, r.start.toString(), r.end.toString(),
        r.tzOffsetMin?.toString().orEmpty(), r.tzId.orEmpty(), r.value.toString(),
    ))

    /** A whole day's file: the header, then one row a line. */
    fun file(rows: List<Row>): String = buildString {
        append(HEADER).append('\n')
        rows.sortedBy { it.start }.forEach { append(line(it)).append('\n') }
    }

    fun parse(text: String): List<Row> = Csv.parse(text, ',').mapNotNull { p ->
        if (p.size < 4 || p[0] == "kind") return@mapNotNull null
        Row(
            p[0], p[1],
            p[2].toLongOrNull() ?: return@mapNotNull null,
            p[3].toLongOrNull() ?: return@mapNotNull null,
            p.getOrNull(4)?.toIntOrNull(), p.getOrNull(5)?.takeIf { it.isNotBlank() },
            p.getOrNull(6)?.toLongOrNull() ?: 1L,
        )
    }

    /** "yyyy-MM-dd" of [start] on the clock it was lived on ([tzOffsetMin] minutes east of UTC; null = UTC). */
    fun localDate(start: Long, tzOffsetMin: Int?): String {
        val days = Math.floorDiv(start + (tzOffsetMin ?: 0) * 60_000L, 86_400_000L)
        return java.time.LocalDate.ofEpochDay(days).toString()
    }

    fun fileName(date: String) = "$date.csv"
    fun dateOfFile(name: String): String? = name.removeSuffix(".csv").takeIf { DATE.matches(it) }
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

    /**
     * Which days are over and not yet sealed: every date in [rows] strictly
     * before [today] (the writer's own local date) and after [sealedThrough]
     * ("" = none sealed), with its rows. The day still running is never
     * sealed: a sealed file never changes.
     */
    fun daysToSeal(rows: List<Row>, today: String, sealedThrough: String): Map<String, List<Row>> =
        rows.groupBy { it.localDate }
            .filterKeys { it < today && it > sealedThrough }
            .toSortedMap()

    /** A stream's descriptor: its folder in the record and the metric config key that marks its metrics. */
    data class Stream(val dir: String, val configKey: String, val source: String = dir)

    /** eumessages: messages that ARRIVED, by time and app — never who, never what (its Mirror's rows). */
    val MESSAGES = Stream("messages-use", "messagesUse")
    /** euweather: what the weather was where the person was, hour by hour. */
    val WEATHER = Stream("weather-use", "weatherUse")
}
