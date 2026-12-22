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

    /**
     * The header of a file whose rows say WHAT THEY REFER TO (Jim,
     * 2026-11-21: "why would anyone ever want time data without the thing it
     * refers to"): [HEADER] + `label` — a stopwatch's or timer's name, an
     * alarm's label. Written only when a row has one, so the streams that
     * have none (messages-use, weather-use) keep their files as they were.
     */
    const val HEADER_LABELLED = "$HEADER,label"

    /** One occurrence. start/end epoch ms (a moment has start == end); value is the stream's own unit (1 for a count). */
    data class Row(
        val kind: String,
        val subject: String,
        val start: Long,
        val end: Long,
        val tzOffsetMin: Int?,
        val tzId: String?,
        val value: Long = 1L,
        /** What the row refers to, in the person's own words ("Reading", "Pasta", "Take pills"); "" = nothing named. */
        val label: String = "",
    ) {
        val localDate: String get() = localDate(start, tzOffsetMin)
    }

    fun line(r: Row, labelled: Boolean = r.label.isNotEmpty()): String = Csv.line(listOf(
        r.kind, r.subject, r.start.toString(), r.end.toString(),
        r.tzOffsetMin?.toString().orEmpty(), r.tzId.orEmpty(), r.value.toString(),
    ) + if (labelled) listOf(r.label) else emptyList())

    /** A whole day's file: the header, then one row a line ([HEADER_LABELLED] when any row names its thing). */
    fun file(rows: List<Row>): String = buildString {
        val labelled = rows.any { it.label.isNotEmpty() }
        append(if (labelled) HEADER_LABELLED else HEADER).append('\n')
        rows.sortedBy { it.start }.forEach { append(line(it, labelled)).append('\n') }
    }

    fun parse(text: String): List<Row> = Csv.parse(text, ',').mapNotNull { p ->
        if (p.size < 4 || p[0] == "kind") return@mapNotNull null
        Row(
            p[0], p[1],
            p[2].toLongOrNull() ?: return@mapNotNull null,
            p[3].toLongOrNull() ?: return@mapNotNull null,
            p.getOrNull(4)?.toIntOrNull(), p.getOrNull(5)?.takeIf { it.isNotBlank() },
            p.getOrNull(6)?.toLongOrNull() ?: 1L,
            p.getOrNull(7).orEmpty(),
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
    /** eutime: one row per stopwatch run and per lap (and, only where eutime rings alone, per own timer and alarm ring), each with the name of what it was — [ClockUse]. */
    val CLOCK = Stream("clock-use", "clockUse")

    /**
     * Which of a stream's rows a metric stands for. messages-use: "arrivals"
     * (all) or "app:<pkg>"; weather-use: the kind ("temp", "rain"…).
     */
    fun matches(stream: Stream, key: String, r: Row): Boolean = when (stream.dir) {
        WEATHER.dir -> r.kind == key
        CLOCK.dir -> r.kind == key
        else -> !key.startsWith("app:") || r.subject == key.removePrefix("app:")
    }

    /**
     * ONE MESSAGE HEARD ON TWO DEVICES IS ONE MESSAGE (Jim, 2026-12-22). eumessages records an arrival on the
     * phone and on the computer alike, each into its own writer's files; a message that reached both is two raw
     * rows, a little apart (each device's own clock, and a program's page that tells the time only to the
     * minute). The rows all stay, in every file, as they were written: this is how a VIEW counts them.
     *
     * Two rows are the same arrival when they come from DIFFERENT writers, name the same program (and kind), and
     * lie within [SAME_ARRIVAL_MS] of each other; a row answers for one row of another writer, never two, so two
     * messages in one minute heard on both devices are two. Within one writer nothing is folded: a device that
     * heard two heard two.
     *
     * It is a function of the SET of rows alone: writers are taken in the order of their ids and each one's rows
     * in the order of their times, so every device that holds the same files arrives at the same answer, whatever
     * order the files reached it in. The row that stands for a message is the one of the first writer that heard it.
     */
    const val SAME_ARRIVAL_MS = 90_000L

    /** [byWriter] (a writer's id → its rows) as a view counts them: messages-use folded as above, every other stream as it is. */
    fun folded(stream: Stream, byWriter: Map<String, List<Row>>): List<Row> {
        val writers = byWriter.toSortedMap()
        if (stream.dir != MESSAGES.dir) return writers.values.flatten()
        val kept = HashMap<Pair<String, String>, ArrayList<Row>>()      // (kind, program) → what stands, by time
        for (rows in writers.values) {
            // one writer's own rows: the same moment twice is the same row (a day asked for twice), nothing more
            val own = rows.distinctBy { Triple(it.kind, it.subject, it.start) }.groupBy { it.kind to it.subject }
            for ((key, mine) in own) {
                val have = kept.getOrPut(key) { ArrayList() }
                val fresh = ArrayList<Row>()
                var i = 0
                for (r in mine.sortedBy { it.start }) {
                    while (i < have.size && have[i].start < r.start - SAME_ARRIVAL_MS) i++
                    // the earliest one standing that is near enough answers for it, and for no other row of this writer
                    if (i < have.size && have[i].start <= r.start + SAME_ARRIVAL_MS) i++ else fresh += r
                }
                if (fresh.isNotEmpty()) { have += fresh; have.sortBy { it.start } }
            }
        }
        return kept.values.flatten().sortedWith(compareBy({ it.start }, { it.subject }, { it.kind }))
    }

    /** A row's value in the metric's own unit: weather's are scaled whole numbers (tenths), null = a plain count. */
    fun numeric(stream: Stream, r: Row): Double? = when (stream.dir) {
        WEATHER.dir -> r.value.toDouble() / (WeatherKind.of(r.kind)?.scale ?: 1)
        // clock-use: seconds, as eumeter's duration metrics keep them (a count for snoozes and rings)
        CLOCK.dir -> if (ClockUse.isDuration(r.kind)) r.value.toDouble() else null
        else -> null
    }
}

/**
 * WEATHER-USE's quantities (euweather writes them, eumeter reads them): one
 * row per passed hour per kind, subject "here", the value a whole number
 * of 1/[scale] of [unit]. Instant kinds sit at the hour (start == end);
 * rain covers the hour ending there.
 */
enum class WeatherKind(val id: String, val label: String, val unit: String, val scale: Int, val accumulate: Boolean) {
    TEMP("temp", "Temperature", "°C", 10, false),
    FEELS("feels", "Feels like", "°C", 10, false),
    RAIN("rain", "Rain", "mm", 10, true),
    CLOUD("cloud", "Cloud cover", "%", 1, false),
    WIND("wind", "Wind", "km/h", 10, false),
    PRESSURE("pressure", "Pressure", "hPa", 10, false),
    HUMIDITY("humidity", "Humidity", "%", 1, false),
    ;

    companion object {
        fun of(id: String): WeatherKind? = entries.firstOrNull { it.id == id }
    }
}
