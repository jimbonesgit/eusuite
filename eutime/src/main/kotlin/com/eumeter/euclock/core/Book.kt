package com.eumeter.euclock.core

import com.eumeter.common.Csv

/**
 * AN ENDED RUN, one row (data, not summaries: the history is these rows and
 * the laps' rows, and every view is worked out from them). Times are the
 * wall clock's ms; [elapsedMs] and [pausedMs] are the watch's own reading at
 * the end ([Mark.between], so a clock change during the run is not in them).
 * [zoneMin] is the phone's offset from UTC when it started, so the run's
 * local day can be told later wherever the phone is then.
 */
data class RunRow(
    val id: String,
    val started: Long,
    val ended: Long,
    val elapsedMs: Long,
    val pausedMs: Long,
    val zoneMin: Int,
    val name: String = "",
    val tags: List<String> = emptyList(),
)

/** One lap of an ended run, one row. [at] = wall-clock ms when it was taken. */
data class LapRow(val run: String, val n: Int, val at: Long, val totalMs: Long, val splitMs: Long)

/**
 * A RUN OR A LAP GIVEN TO AN EUMETER METRIC (C2): [target] is the run's id,
 * or "<run id>#<lap n>" for a lap. [at] = 0: chosen while it ran, sent when
 * it stops (a blank [metricUid] then = "choose in eumeter's chooser"). [metricUid] is eumeter's record uid for
 * the duration metric (what its capture chooser returned), [metricName] its
 * name then, [at] when it was given. The entry itself is eumeter's.
 */
data class Assigned(
    val target: String, val metricUid: String, val metricName: String, val at: Long,
    /** A NUMBER metric's unit ("min", "s", "h"); blank for a duration metric. */
    val unit: String = "",
    /** The uid of the entry in eumeter ([EntryUid]); blank for one given before 2026-11-22, which eutime cannot name. */
    val entry: String = "",
) {
    companion object { fun lapTarget(run: String, n: Int) = "$run#$n" }
}

/**
 * A RUN CHANGED BY HAND (a mis-tap, a stopwatch left running): its length,
 * when it began, its own tags. The end follows from the beginning, the
 * length and the time it stood paused, so the row stays one that adds up.
 */
object RunEdit {
    fun apply(r: RunRow, started: Long, elapsedMs: Long, tags: List<String>): RunRow {
        val len = elapsedMs.coerceAtLeast(1000L)
        return r.copy(started = started, elapsedMs = len, ended = started + len + r.pausedMs, tags = Tags.clean(tags))
    }
}

/** Tags as eutime keeps them: trimmed, no separators inside, no blanks, no repeats (first spelling wins). */
object Tags {
    fun clean(tags: List<String>): List<String> {
        val seen = HashSet<String>()
        return tags.map { it.replace(';', ' ').replace('\n', ' ').replace('\r', ' ').trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    /** "work, reading;  run" → [work, reading, run] (commas or semicolons separate). */
    fun parse(text: String): List<String> = clean(text.split(',', ';'))

    fun join(tags: List<String>): String = tags.joinToString("; ")
}

/**
 * EVERYTHING EUTIME'S STOPWATCHES HOLD: the ones still going ([live], in
 * the order they were started) and the history ([runs], [laps]). Plain
 * values: every change returns a new book, which the store then writes.
 */
data class Book(
    val live: List<Stopwatch> = emptyList(),
    val runs: List<RunRow> = emptyList(),
    val laps: List<LapRow> = emptyList(),
    val assigned: List<Assigned> = emptyList(),
) {
    /** What [target] (a run id, or [Assigned.lapTarget]) was given to, most recent first. */
    fun assignedTo(target: String): List<Assigned> = assigned.filter { it.target == target }.sortedByDescending { it.at }

    /** Records [a]; a done one replaces the pending one (at = 0) for the same target. */
    fun assign(a: Assigned): Book =
        copy(assigned = assigned.filter { !(it.target == a.target && it.at == 0L) } + a)

    /** The metrics runs were given to before (done ones only). */
    private val done get() = assigned.filter { it.at > 0L && it.metricUid.isNotBlank() }

    /** The metrics runs were given to before, most recently used first (one per uid): the quick picks. */
    fun knownMetrics(): List<Assigned> = done.sortedByDescending { it.at }.distinctBy { it.metricUid }

    fun stopwatch(id: String): Stopwatch? = live.firstOrNull { it.id == id }
    fun run(id: String): RunRow? = runs.firstOrNull { it.id == id }
    fun lapsOf(run: String): List<LapRow> = laps.filter { it.run == run }.sortedBy { it.n }

    fun start(id: String, now: Mark): Book = copy(live = live + Stopwatch.start(id, now))

    /** [change] applied to the live stopwatch [id] (nothing when there is none). */
    fun change(id: String, change: (Stopwatch) -> Stopwatch): Book =
        copy(live = live.map { if (it.id == id) change(it) else it })

    fun pause(id: String, now: Mark) = change(id) { it.pause(now) }
    fun resume(id: String, now: Mark) = change(id) { it.resume(now) }
    fun lap(id: String, now: Mark) = change(id) { it.lap(now) }

    /**
     * Ends [id]: it leaves [live] and becomes one run row and one row per lap.
     * [zoneMin] is the offset from UTC at its start (the caller knows the zone).
     */
    fun end(id: String, now: Mark, zoneMin: Int): Book {
        val sw = stopwatch(id)?.end(now) ?: return this
        val endAt = sw.endedAt ?: now
        val row = RunRow(sw.id, sw.started.wall, endAt.wall, sw.elapsed(endAt), sw.pausedMs(endAt), zoneMin, sw.name, sw.tags)
        val lapRows = sw.laps().map { LapRow(sw.id, it.n, it.at.wall, it.totalMs, it.splitMs) }
        return copy(live = live.filter { it.id != id }, runs = runs + row, laps = laps + lapRows)
    }

    /** Names and tags a stopwatch, running or ended (whichever [id] is). */
    fun label(id: String, name: String, tags: List<String>): Book {
        val n = name.trim().replace('\n', ' ')
        val t = Tags.clean(tags)
        return copy(
            live = live.map { if (it.id == id) it.copy(name = n, tags = t) else it },
            runs = runs.map { if (it.id == id) it.copy(name = n, tags = t) else it },
        )
    }

    /** An ended run changed (its length, when it began, its own tags); its id never changes. */
    fun edit(run: String, edit: (RunRow) -> RunRow): Book = copy(runs = runs.map { if (it.id == run) edit(it).copy(id = run) else it })

    /** The run is recorded nowhere any more (taken out of eumeter, or its metric is gone). */
    fun unassign(run: String): Book = copy(assigned = assigned.filter { it.target != run })

    /** Deletes an ended run and its laps (the screen asks first). */
    fun delete(run: String): Book = copy(runs = runs.filter { it.id != run }, laps = laps.filter { it.run != run },
        assigned = assigned.filter { it.target != run && !it.target.startsWith("$run#") })

    /** Every tag used, most used first (for the tag suggestions). */
    fun knownTags(): List<String> =
        (live.flatMap { it.tags } + runs.flatMap { it.tags }).groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
}

/**
 * THE FILES, as plain CSV with a header row (eu-common's Csv), so they can be
 * read by anything and, in C2, handed on as rows:
 *
 *  - `live.csv`  `run,kind,wall,mono,boot,name,tags` — one row per thing that
 *    happened to a stopwatch still going; name and tags on its START row.
 *  - `runs.csv`  `id,started,ended,elapsed_ms,paused_ms,zone_min,name,tags`
 *  - `laps.csv`  `run,n,at,total_ms,split_ms`
 *
 * Tags are joined with "; ". Reading never throws: a row that doesn't parse
 * is skipped, and a missing file is an empty one.
 */
object BookFiles {
    val LIVE_HEADER = listOf("run", "kind", "wall", "mono", "boot", "name", "tags")
    val RUNS_HEADER = listOf("id", "started", "ended", "elapsed_ms", "paused_ms", "zone_min", "name", "tags")
    val LAPS_HEADER = listOf("run", "n", "at", "total_ms", "split_ms")

    private fun file(header: List<String>, rows: List<List<String>>) = Csv.write(listOf(header) + rows)

    private fun body(text: String?): List<List<String>> =
        if (text.isNullOrBlank()) emptyList() else Csv.parse(text, ',').drop(1)

    private fun tagsOf(s: String) = Tags.clean(s.split(';'))

    fun writeLive(live: List<Stopwatch>): String = file(LIVE_HEADER, live.flatMap { sw ->
        sw.events.mapIndexed { i, e ->
            listOf(sw.id, e.kind.name, e.at.wall.toString(), e.at.mono.toString(), e.at.boot.toString(),
                if (i == 0) sw.name else "", if (i == 0) Tags.join(sw.tags) else "")
        }
    })

    fun readLive(text: String?): List<Stopwatch> {
        val order = LinkedHashMap<String, MutableList<Event>>()
        val labels = HashMap<String, Pair<String, List<String>>>()
        for (r in body(text)) {
            if (r.size < 5) continue
            val kind = runCatching { Ev.valueOf(r[1]) }.getOrNull() ?: continue
            val at = Mark(r[2].toLongOrNull() ?: continue, r[3].toLongOrNull() ?: continue, r[4].toIntOrNull() ?: -1)
            order.getOrPut(r[0]) { ArrayList() } += Event(kind, at)
            if (kind == Ev.START) labels[r[0]] = (r.getOrElse(5) { "" }) to tagsOf(r.getOrElse(6) { "" })
        }
        return order.mapNotNull { (id, evs) ->
            if (evs.firstOrNull()?.kind != Ev.START) return@mapNotNull null
            val (name, tags) = labels[id] ?: ("" to emptyList())
            Stopwatch(id, evs, name, tags).takeIf { !it.ended }
        }
    }

    fun writeRuns(runs: List<RunRow>): String = file(RUNS_HEADER, runs.map {
        listOf(it.id, it.started.toString(), it.ended.toString(), it.elapsedMs.toString(), it.pausedMs.toString(),
            it.zoneMin.toString(), it.name, Tags.join(it.tags))
    })

    fun readRuns(text: String?): List<RunRow> = body(text).mapNotNull { r ->
        if (r.size < 6) return@mapNotNull null
        RunRow(r[0], r[1].toLongOrNull() ?: return@mapNotNull null, r[2].toLongOrNull() ?: return@mapNotNull null,
            r[3].toLongOrNull() ?: return@mapNotNull null, r[4].toLongOrNull() ?: 0L, r[5].toIntOrNull() ?: 0,
            r.getOrElse(6) { "" }, tagsOf(r.getOrElse(7) { "" }))
    }

    fun writeLaps(laps: List<LapRow>): String = file(LAPS_HEADER, laps.map {
        listOf(it.run, it.n.toString(), it.at.toString(), it.totalMs.toString(), it.splitMs.toString())
    })

    val ASSIGNED_HEADER = listOf("target", "metric_uid", "metric_name", "at", "unit", "entry")

    fun writeAssigned(rows: List<Assigned>): String = file(ASSIGNED_HEADER, rows.map {
        listOf(it.target, it.metricUid, it.metricName, it.at.toString(), it.unit, it.entry)
    })

    fun readAssigned(text: String?): List<Assigned> = body(text).mapNotNull { r ->
        if (r.size < 4) return@mapNotNull null
        val at = r[3].toLongOrNull() ?: return@mapNotNull null
        // a blank uid only on a pending one (at = 0: "choose in eumeter when it stops")
        if (r[1].isBlank() && at != 0L) return@mapNotNull null
        Assigned(r[0], r[1], r[2], at, r.getOrElse(4) { "" }, r.getOrElse(5) { "" })
    }

    fun readLaps(text: String?): List<LapRow> = body(text).mapNotNull { r ->
        if (r.size < 5) return@mapNotNull null
        LapRow(r[0], r[1].toIntOrNull() ?: return@mapNotNull null, r[2].toLongOrNull() ?: return@mapNotNull null,
            r[3].toLongOrNull() ?: return@mapNotNull null, r[4].toLongOrNull() ?: return@mapNotNull null)
    }
}

/** Watch readings as text: 0:07.3 · 12:04.8 · 1:02:03.4 (tenths kept; hours only when there are some). */
object TimeText {
    private fun f(p: String, vararg a: Any) = String.format(java.util.Locale.ROOT, p, *a)

    fun watch(ms: Long, tenths: Boolean = true): String {
        val t = ms.coerceAtLeast(0L)
        val h = t / 3_600_000
        val m = (t / 60_000) % 60
        val s = (t / 1000) % 60
        val core = if (h > 0) f("%d:%02d:%02d", h, m, s) else f("%d:%02d", m, s)
        return if (tenths) core + "." + ((t / 100) % 10) else core
    }

    /** "2h", "1h 30m", "1 h 30 min", "90 min", "45s", "1.5 h": a number and its unit, one or more times, biggest first. */
    private val UNITS = Regex("""(\d+(?:\.\d+)?)\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\s*""")

    /**
     * A typed length in seconds: a bare number is minutes ("10", "2.5");
     * "m:ss", "h:mm:ss"; or said with its units, for any length up to many
     * hours ("2h", "1h 30m", "90 min", "45s"). Null when it isn't one.
     */
    fun parseLength(text: String): Long? {
        val t = text.trim().replace(',', '.').lowercase(java.util.Locale.ROOT)
        if (t.isEmpty()) return null
        if (t.any { it.isLetter() }) {
            var at = 0; var total = 0.0; var last = 4
            while (at < t.length) {
                // "1h30": a bare number after the hours is minutes
                if (last == 3) t.substring(at).toLongOrNull()?.let { return (total + it * 60).toLong() }
                val m = UNITS.matchAt(t, at) ?: return null
                val rank = when (m.groupValues[2][0]) { 'h' -> 3; 'm' -> 2; else -> 1 }
                if (rank >= last) return null
                last = rank
                total += m.groupValues[1].toDouble() * when (rank) { 3 -> 3600; 2 -> 60; else -> 1 }
                at = m.range.last + 1
            }
            return total.toLong().takeIf { it > 0 }
        }
        if (':' in t) {
            val p = t.split(':').map { it.trim().toLongOrNull() ?: return null }
            if (p.any { it < 0 }) return null
            val s = when (p.size) { 2 -> p[0] * 60 + p[1]; 3 -> p[0] * 3600 + p[1] * 60 + p[2]; else -> return null }
            return s.takeIf { it > 0 }
        }
        return t.toDoubleOrNull()?.let { (it * 60).toLong() }?.takeIf { it > 0 }
    }

    /**
     * A spoken-style length for lists, to the second it was measured to: "1 h 02 min 03 s", "4 min 07 s", "12 s".
     * Past an hour the seconds were dropped (a lap of 1:02:03 read "1 h 02 min", and laps that differed by
     * seconds read alike: 2026-12-09).
     */
    fun length(ms: Long): String {
        val t = ms.coerceAtLeast(0L) / 1000
        val h = t / 3600; val m = (t / 60) % 60; val s = t % 60
        return when {
            h > 0 -> f("%d h %02d min %02d s", h, m, s)
            m > 0 -> f("%d min %02d s", m, s)
            else -> "$s s"
        }
    }

    /** A length someone SET (a timer's, a preset's, one being typed): the same, without the noughts at its end ("1 h 30 min", "1 h", "5 min"). */
    fun set(ms: Long): String = length(ms).removeSuffix(" 00 s").removeSuffix(" 00 min")
}
