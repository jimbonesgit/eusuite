package com.eumeter.euclock.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * A STOPWATCH'S TIE TO AN EUMETER METRIC (docs/EUCLOCK.md §8): the metric's
 * record uid and its name when it was chosen. Set at any time — while it
 * runs, paused, at 0 — and kept: every run of the stopwatch becomes an entry
 * there when it is reset, until the tie is changed or removed.
 */
data class Tie(val metricUid: String, val metricName: String)

/** A finished run on its way to eumeter: sent as soon as eumeter answers, then gone from here (the record is eumeter's). */
data class Outgoing(val watch: String, val run: RunRow, val laps: List<LapRow>, val tie: Tie)

/**
 * ONE STOPWATCH YOU KEEP (Jim, 2026-11-21: "let stopwatches persist over
 * time like timers can, so you can record the same thing multiple times, or
 * a general one you assign to later"). "Reading" lives on the grid and is
 * started, paused, resumed and reset again and again; [GENERAL] is the one
 * unnamed stopwatch that is always there.
 *
 *  - [run]: the run in progress (running or paused), or null when it reads 0.
 *  - [last]: the run that ended last, with its laps — kept for every
 *    stopwatch, so a reset never throws a run away. [lastInto] = the metric
 *    it was recorded into ("" = not recorded).
 *  - [tie]: where every run goes (null = nowhere: the last run waits here to
 *    be recorded by hand, or not).
 */
data class Watch(
    val id: String,
    val name: String = "",
    val tags: List<String> = emptyList(),
    val tie: Tie? = null,
    val run: Stopwatch? = null,
    val last: RunRow? = null,
    val lastLaps: List<LapRow> = emptyList(),
    val lastInto: String = "",
    val created: Long = 0L,
) {
    val general: Boolean get() = id == GENERAL
    val running: Boolean get() = run?.running == true
    val paused: Boolean get() = run?.paused == true
    fun elapsed(now: Mark): Long = run?.elapsed(now) ?: 0L

    /** What it is called in a line: its name, or "Stopwatch" for the general one. */
    val title: String get() = name.ifBlank { "Stopwatch" }

    companion object {
        /** The general stopwatch's id: "start now, decide later". */
        const val GENERAL = "general"
    }
}

/**
 * EVERY STOPWATCH EUCLOCK KEEPS, and the finished runs waiting for eumeter
 * ([outbox]). Plain values: every change returns a new book, which the store
 * writes at once. The general stopwatch is always first ([of]).
 */
data class WatchBook(val watches: List<Watch> = listOf(Watch(Watch.GENERAL)), val outbox: List<Outgoing> = emptyList()) {

    fun watch(id: String): Watch? = watches.firstOrNull { it.id == id }
    /** Runs of [id] still on their way to eumeter. */
    fun waiting(id: String): List<Outgoing> = outbox.filter { it.watch == id }
    val anyRunning: Boolean get() = watches.any { it.running }
    val live: List<Watch> get() = watches.filter { it.run != null }

    private fun change(id: String, f: (Watch) -> Watch): WatchBook = copy(watches = watches.map { if (it.id == id) f(it) else it })

    /** A new stopwatch called [name], at 0, at the end of the grid. */
    fun add(id: String, name: String, now: Long, tags: List<String> = emptyList()): WatchBook =
        copy(watches = watches + Watch(id, clean(name), Tags.clean(tags), created = now))

    fun rename(id: String, name: String, tags: List<String>): WatchBook =
        change(id) { if (it.general) it.copy(tags = Tags.clean(tags)) else it.copy(name = clean(name).ifBlank { it.name }, tags = Tags.clean(tags)) }

    /** Gone from the grid (never the general one). Its runs already on their way to eumeter still go. */
    fun remove(id: String): WatchBook = if (id == Watch.GENERAL) this else copy(watches = watches.filter { it.id != id })

    /** Start at 0 ([runId] names the new run), or carry on from a pause. */
    fun start(id: String, runId: String, now: Mark): WatchBook = change(id) { w ->
        when {
            w.run == null -> w.copy(run = Stopwatch.start(runId, now))
            w.paused -> w.copy(run = w.run.resume(now))
            else -> w
        }
    }

    fun pause(id: String, now: Mark) = change(id) { w -> w.copy(run = w.run?.pause(now)) }
    fun resume(id: String, now: Mark) = change(id) { w -> w.copy(run = w.run?.resume(now)) }
    fun lap(id: String, now: Mark) = change(id) { w -> w.copy(run = w.run?.lap(now)) }

    /**
     * RESET (the old Stop): the run ends and the stopwatch reads 0 again; the
     * stopwatch stays. The run becomes [Watch.last] (with its laps) and, when
     * the stopwatch is tied, joins the [outbox] for eumeter. A run under a
     * second is no run (a doubled tap): it just goes. Returns the new book and
     * the run that ended (null when there was none), for a kept history.
     */
    fun reset(id: String, now: Mark, zoneMin: Int): Pair<WatchBook, Pair<RunRow, List<LapRow>>?> {
        val w = watch(id) ?: return this to null
        val sw = w.run?.end(now) ?: return this to null
        val endAt = sw.endedAt ?: now
        val elapsed = sw.elapsed(endAt)
        val cleared = change(id) { it.copy(run = null) }
        if (elapsed < 1000) return cleared to null
        val row = RunRow(sw.id, sw.started.wall, endAt.wall, elapsed, sw.pausedMs(endAt), zoneMin, w.name, w.tags)
        val laps = sw.laps().map { LapRow(sw.id, it.n, it.at.wall, it.totalMs, it.splitMs) }
        val next = cleared.change(id) { it.copy(last = row, lastLaps = laps, lastInto = "") }
        val out = if (w.tie != null) next.copy(outbox = next.outbox + Outgoing(id, row, laps, w.tie)) else next
        // the general stopwatch is "start now, decide later": a metric chosen for it is for that one run
        return (if (w.general) out.tie(id, null) else out) to (row to laps)
    }

    /**
     * Tied to [tie] for good (null: untied). A run in progress goes there when
     * it is reset. On the general stopwatch it is for the run in progress only.
     */
    fun tie(id: String, tie: Tie?): WatchBook = change(id) { it.copy(tie = tie) }

    /**
     * "Record this run into…": the stopwatch's last run, once, into [tie]
     * (the general stopwatch's way, and any untied one's). Nothing when it
     * was recorded already or is on its way.
     */
    fun recordLast(id: String, tie: Tie): WatchBook {
        val w = watch(id) ?: return this
        val last = w.last ?: return this
        if (w.lastInto.isNotBlank() || outbox.any { it.run.id == last.id }) return this
        return copy(outbox = outbox + Outgoing(id, last, w.lastLaps, tie))
    }

    /** An earlier run (the kept history) into [tie], once. */
    fun recordRun(run: RunRow, laps: List<LapRow>, tie: Tie): WatchBook =
        if (outbox.any { it.run.id == run.id }) this else copy(outbox = outbox + Outgoing("", run, laps, tie))

    /** eumeter took run [runId]: off the outbox, and the stopwatch's last run says where it went. */
    fun sent(runId: String, metricName: String): WatchBook = copy(
        outbox = outbox.filter { it.run.id != runId },
        watches = watches.map { w -> if (w.last?.id == runId) w.copy(lastInto = metricName) else w },
    )

    /**
     * eumeter no longer has the metric (archived, deleted): the run comes off
     * the outbox — the stopwatch keeps it as its last run when it still is,
     * to record elsewhere — and every stopwatch tied there is untied.
     */
    fun metricGone(o: Outgoing): WatchBook = copy(
        outbox = outbox.filter { it.run.id != o.run.id },
        watches = watches.map { w -> if (w.tie?.metricUid == o.tie.metricUid) w.copy(tie = null) else w },
    )

    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("watches", JSONArray().apply { watches.forEach { put(WatchJson.watch(it)) } })
        put("outbox", JSONArray().apply { outbox.forEach { put(WatchJson.outgoing(it)) } })
    }.toString()

    companion object {
        private fun clean(name: String) = name.trim().replace('\n', ' ').replace('\r', ' ').take(80)

        /** [watches] with the general stopwatch first (made when missing, one only). */
        fun of(watches: List<Watch>, outbox: List<Outgoing> = emptyList()): WatchBook {
            val general = watches.firstOrNull { it.general } ?: Watch(Watch.GENERAL)
            return WatchBook(listOf(general) + watches.filter { !it.general }.distinctBy { it.id }, outbox)
        }

        /** The file read back; an empty book when there is none or it doesn't parse (never a throw). */
        fun parse(text: String?): WatchBook? {
            if (text.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(text)
                val ws = o.optJSONArray("watches") ?: JSONArray()
                val ob = o.optJSONArray("outbox") ?: JSONArray()
                of((0 until ws.length()).mapNotNull { ws.optJSONObject(it)?.let(WatchJson::watch) },
                    (0 until ob.length()).mapNotNull { ob.optJSONObject(it)?.let(WatchJson::outgoing) })
            }.getOrNull()
        }
    }
}

/** The JSON of the book's parts (watches.json); every reader skips what doesn't parse. */
internal object WatchJson {
    fun tie(t: Tie) = JSONObject().put("uid", t.metricUid).put("name", t.metricName)
    fun tie(o: JSONObject?): Tie? = o?.optString("uid")?.takeIf { it.isNotBlank() }?.let { Tie(it, o.optString("name")) }

    fun run(r: RunRow) = JSONObject().put("id", r.id).put("started", r.started).put("ended", r.ended).put("elapsed", r.elapsedMs)
        .put("paused", r.pausedMs).put("zone", r.zoneMin).put("name", r.name).put("tags", JSONArray(r.tags))
    fun run(o: JSONObject?): RunRow? {
        o ?: return null
        val id = o.optString("id").ifBlank { return null }
        return RunRow(id, o.optLong("started"), o.optLong("ended"), o.optLong("elapsed"),
            o.optLong("paused"), o.optInt("zone"), o.optString("name"), strings(o.optJSONArray("tags")))
    }

    fun laps(l: List<LapRow>) = JSONArray().apply { l.forEach { put(JSONArray().put(it.n).put(it.at).put(it.totalMs).put(it.splitMs)) } }
    fun laps(a: JSONArray?, run: String): List<LapRow> = a?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            val x = arr.optJSONArray(i) ?: return@mapNotNull null
            if (x.length() < 4) null else LapRow(run, x.optInt(0), x.optLong(1), x.optLong(2), x.optLong(3))
        }
    }.orEmpty()

    fun events(sw: Stopwatch) = JSONObject().put("id", sw.id).put("events", JSONArray().apply {
        sw.events.forEach { put(JSONArray().put(it.kind.name).put(it.at.wall).put(it.at.mono).put(it.at.boot)) }
    })
    fun events(o: JSONObject?, name: String, tags: List<String>): Stopwatch? {
        val it = o ?: return null
        val id = it.optString("id").ifBlank { return null }
        val a = it.optJSONArray("events") ?: return null
        val evs = (0 until a.length()).mapNotNull { i ->
            val x = a.optJSONArray(i) ?: return@mapNotNull null
            val kind = runCatching { Ev.valueOf(x.optString(0)) }.getOrNull() ?: return@mapNotNull null
            Event(kind, Mark(x.optLong(1), x.optLong(2), x.optInt(3, -1)))
        }
        return if (evs.firstOrNull()?.kind != Ev.START) null else Stopwatch(id, evs, name, tags).takeIf { s -> !s.ended }
    }

    fun watch(w: Watch) = JSONObject().apply {
        put("id", w.id); put("name", w.name)
        if (w.tags.isNotEmpty()) put("tags", JSONArray(w.tags))
        w.tie?.let { put("tie", tie(it)) }
        w.run?.let { put("run", events(it)) }
        w.last?.let { put("last", run(it)); put("lastLaps", laps(w.lastLaps)) }
        if (w.lastInto.isNotBlank()) put("lastInto", w.lastInto)
        put("created", w.created)
    }
    fun watch(o: JSONObject): Watch? {
        val id = o.optString("id").ifBlank { return null }
        val name = o.optString("name"); val tags = strings(o.optJSONArray("tags"))
        val last = run(o.optJSONObject("last"))
        return Watch(id, name, tags, tie(o.optJSONObject("tie")), events(o.optJSONObject("run"), "", emptyList()), last,
            last?.let { laps(o.optJSONArray("lastLaps"), it.id) }.orEmpty(), o.optString("lastInto"), o.optLong("created"))
    }

    fun outgoing(g: Outgoing) = JSONObject().put("watch", g.watch).put("run", run(g.run)).put("laps", laps(g.laps)).put("tie", tie(g.tie))
    fun outgoing(o: JSONObject): Outgoing? {
        val r = run(o.optJSONObject("run")) ?: return null
        val t = tie(o.optJSONObject("tie")) ?: return null
        return Outgoing(o.optString("watch"), r, laps(o.optJSONArray("laps"), r.id), t)
    }

    private fun strings(a: JSONArray?): List<String> = a?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
}

/**
 * WHAT EUMETER IS GIVEN FOR ONE RUN (docs/EUCLOCK.md §8): a duration entry
 * whose note says what it was — the stopwatch's name, when it ran, how long
 * it was paused, its laps and tags ("Reading · 18:02–18:47 · 2 laps 21:30,
 * 23:12 · evening"). Never a bare number: the thing travels with the time.
 */
object EntryNote {
    const val MAX = 300

    fun secs(r: RunRow): Long = ((r.elapsedMs + 500) / 1000).coerceAtLeast(1L)

    fun of(r: RunRow, laps: List<LapRow>): String {
        val zone = java.time.ZoneOffset.ofTotalSeconds((r.zoneMin * 60).coerceIn(-18 * 3600, 18 * 3600))
        val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        fun t(ms: Long) = java.time.Instant.ofEpochMilli(ms).atOffset(zone).format(hm)
        val parts = ArrayList<String>()
        parts += r.name.ifBlank { "Stopwatch" }
        parts += "${t(r.started)}–${t(r.ended)}"
        if (r.pausedMs >= 60_000) parts += "paused ${TimeText.length(r.pausedMs)}"
        if (laps.isNotEmpty()) parts += "${laps.size} ${if (laps.size == 1) "lap" else "laps"} " +
            laps.sortedBy { it.n }.joinToString(", ") { TimeText.watch(it.splitMs, tenths = false) }
        if (r.tags.isNotEmpty()) parts += r.tags.joinToString(", ")
        val s = parts.joinToString(" · ")
        return if (s.length <= MAX) s else s.take(MAX - 1) + "…"
    }
}

/**
 * THE OLD BOOK, BECOME STOPWATCHES (the redesign of 2026-11-21; tested in
 * WatchMigrationTest). Nothing is lost:
 *
 *  - each stopwatch still going keeps its run (running or paused, its laps):
 *    the first unnamed one becomes the general stopwatch, any other unnamed
 *    one "Stopwatch 2", "Stopwatch 3"… by the order they were started;
 *  - a metric chosen for it while it ran becomes its tie;
 *  - every NAME used in the history becomes a stopwatch you keep, its most
 *    recent run as its last run (and the general one takes the last unnamed
 *    run), tied to the metric its most recent given run went to;
 *  - a run "waiting" for its metric goes to the outbox, sent the next time
 *    eumeter answers;
 *  - the runs and laps themselves stay in their files, as Earlier runs.
 */
object WatchMigration {
    fun from(old: Book, newId: () -> String, now: Long): WatchBook {
        val watches = LinkedHashMap<String, Watch>()   // by id, in grid order
        var general = Watch(Watch.GENERAL, created = now)
        var generalTaken = false
        val byName = HashMap<String, String>()         // lower-cased name → watch id
        old.live.forEachIndexed { i, labelled ->
            val sw = labelled.copy(name = "", tags = emptyList())   // the name and tags are the stopwatch's now (Watch)
            val pending = old.assignedTo(labelled.id).firstOrNull { it.at == 0L && it.metricUid.isNotBlank() }
            val tie = pending?.let { Tie(it.metricUid, it.metricName) }
            if (labelled.name.isBlank() && !generalTaken) {
                generalTaken = true
                general = general.copy(run = sw, tags = labelled.tags, tie = tie)
            } else {
                val name = labelled.name.ifBlank { "Stopwatch ${i + 1}" }
                val id = newId()
                watches[id] = Watch(id, name, labelled.tags, tie, sw, created = now)
                byName.putIfAbsent(name.lowercase(), id)
            }
        }
        val done = old.assigned.filter { it.at > 0L && it.metricUid.isNotBlank() }
        val newestFirst = old.runs.sortedByDescending { it.ended }
        for ((key, runs) in newestFirst.groupBy { it.name.trim().lowercase() }) {
            val latest = runs.first()
            val givenLatest = done.filter { it.target == latest.id }.maxByOrNull { it.at }
            val tieFrom = runs.firstNotNullOfOrNull { r -> done.filter { it.target == r.id }.maxByOrNull { it.at } }
            fun fill(w: Watch) = w.copy(
                last = w.last ?: latest, lastLaps = if (w.last == null) old.lapsOf(latest.id) else w.lastLaps,
                lastInto = if (w.last == null) givenLatest?.metricName.orEmpty() else w.lastInto,
                tie = w.tie ?: if (key.isEmpty()) w.tie else tieFrom?.let { Tie(it.metricUid, it.metricName) },
            )
            if (key.isEmpty()) { general = fill(general); continue }
            val id = byName[key]
            if (id != null) watches[id] = fill(watches.getValue(id))
            else {
                val nid = newId()
                watches[nid] = fill(Watch(nid, latest.name.trim(), latest.tags, created = now))
                byName[key] = nid
            }
        }
        // runs left waiting for the metric picked while they ran: on their way now
        val outbox = ArrayList<Outgoing>()
        for (a in old.assigned.filter { it.at == 0L && it.metricUid.isNotBlank() && '#' !in it.target }) {
            val r = old.run(a.target) ?: continue
            val wid = if (r.name.isBlank()) Watch.GENERAL else byName[r.name.trim().lowercase()] ?: Watch.GENERAL
            outbox += Outgoing(wid, r, old.lapsOf(r.id), Tie(a.metricUid, a.metricName))
        }
        return WatchBook.of(listOf(general) + watches.values, outbox)
    }
}
