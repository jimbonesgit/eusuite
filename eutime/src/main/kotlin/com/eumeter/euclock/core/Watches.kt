package com.eumeter.euclock.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * A STOPWATCH'S LINK TO ONE OF THE PERSON'S EUMETER METRICS (docs/EUTIME.md
 * §8): the metric's record uid, its name when it was chosen, and — for a
 * NUMBER metric — what one of its numbers is ([unit]: "min", "s" or "h";
 * blank for a duration metric, which takes the length itself). Set at any
 * time, CHANGED at any time, REMOVED at any time. It never makes a metric.
 */
data class Tie(val metricUid: String, val metricName: String, val unit: String = "") {
    /** "Reading" · "Minutes read (minutes)". */
    val words: String get() = if (unit.isBlank()) metricName else "$metricName (${unitWords(unit)})"

    companion object {
        fun unitWords(unit: String): String = when (unit) { "s" -> "seconds"; "h" -> "hours"; else -> "minutes" }
    }
}

/** A finished run on its way to eumeter: sent as soon as eumeter answers, then gone from here (the record is eumeter's). */
data class Outgoing(val watch: String, val run: RunRow, val laps: List<LapRow>, val tie: Tie) {
    /** The uid of the entry this run is in [tie]'s metric: the same run sent again changes that entry, never adds one. */
    val entryUid: String get() = EntryUid.of(run.id, tie.metricUid)
}

/** The eumeter entry a run became (eu-common FamilyCapture.entryUid, as eutime). */
object EntryUid {
    fun of(runId: String, metricUid: String): String = com.eumeter.common.FamilyCapture.entryUid(com.eumeter.common.EuApps.EUTIME.name, runId, metricUid)
}

/**
 * ONE STOPWATCH YOU KEEP (Jim, 2026-11-21: "let stopwatches persist over
 * time like timers can, so you can record the same thing multiple times, or
 * a general one you assign to later"). "Reading" lives on the grid and is
 * started, paused, resumed and reset again and again; [GENERAL] is the one
 * unnamed stopwatch that is always there.
 *
 *  - [run]: the run in progress (running or paused), or null when it reads 0.
 *  - [last]: the run that ended last, with its laps — kept for every
 *    stopwatch, so a reset never throws a run away; it can be changed (its
 *    length, when it began, its own tags), recorded, moved to another metric,
 *    taken out of eumeter again, or deleted.
 *  - [lastTie]: the metric the last run is recorded in (null = not
 *    recorded), and [lastEntry] the uid of its entry there ("" for a run
 *    recorded before 2026-11-22, whose entry eutime cannot name: that one is
 *    changed in eumeter).
 *  - [tie]: where **Record** puts a run (null = nowhere). RESET NEVER RECORDS,
 *    linked or not: until 2026-11-22 a linked stopwatch had no Reset at all,
 *    only "Record", so a run could not be let go without unlinking first.
 *  - [tieStays]: the GENERAL stopwatch's link holds for every run from now on
 *    (Jim, 2026-12-20: "possible to permanently link to metric not just run
 *    by run"); false = it was chosen for the run in progress only. A named
 *    stopwatch's link always stays, whatever this says.
 */
data class Watch(
    val id: String,
    val name: String = "",
    val tags: List<String> = emptyList(),
    val tie: Tie? = null,
    val run: Stopwatch? = null,
    val last: RunRow? = null,
    val lastLaps: List<LapRow> = emptyList(),
    val lastTie: Tie? = null,
    val lastEntry: String = "",
    val created: Long = 0L,
    val tieStays: Boolean = false,
) {
    /** Its link holds for every run, until the person changes it. */
    val linkedForGood: Boolean get() = tie != null && (!general || tieStays)
    val general: Boolean get() = id == GENERAL
    val running: Boolean get() = run?.running == true
    val paused: Boolean get() = run?.paused == true
    fun elapsed(now: Mark): Long = run?.elapsed(now) ?: 0L

    /** The name of the metric the last run is recorded in ("" = not recorded). */
    val lastInto: String get() = lastTie?.metricName.orEmpty()

    /** What it is called in a line: its name, or "Stopwatch" for the general one (a word on a tile, never the name of anything made). */
    val title: String get() = name.ifBlank { "Stopwatch" }

    companion object {
        /** The general stopwatch's id: "start now, decide later". */
        const val GENERAL = "general"
    }
}

/**
 * EVERY STOPWATCH EUTIME KEEPS, and the finished runs waiting for eumeter
 * ([outbox]). Plain values: every change returns a new book, which the store
 * writes at once. The general stopwatch is always first ([of]).
 */
data class WatchBook(
    val watches: List<Watch> = listOf(Watch(Watch.GENERAL)),
    val outbox: List<Outgoing> = emptyList(),
    /** Entries of eutime's own to take out of eumeter (a run deleted here, or moved to another metric), by entry uid. */
    val removals: List<String> = emptyList(),
) {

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
     * RESET: the run ends and the stopwatch reads 0 again; the stopwatch
     * stays. The run becomes [Watch.last] (with its laps) and goes NOWHERE
     * else — a linked stopwatch's too: letting a run go never needs the link
     * removed first. A run under a second is no run (a doubled tap): it just
     * goes. Returns the new book and the run that ended (null when there was
     * none), for a kept history.
     */
    fun reset(id: String, now: Mark, zoneMin: Int): Pair<WatchBook, Pair<RunRow, List<LapRow>>?> = end(id, now, zoneMin, record = false)

    /**
     * RECORD: as [reset], and the run joins the [outbox] for the metric the
     * stopwatch is linked to (an unlinked one: exactly a reset).
     */
    fun record(id: String, now: Mark, zoneMin: Int): Pair<WatchBook, Pair<RunRow, List<LapRow>>?> = end(id, now, zoneMin, record = true)

    private fun end(id: String, now: Mark, zoneMin: Int, record: Boolean): Pair<WatchBook, Pair<RunRow, List<LapRow>>?> {
        val w = watch(id) ?: return this to null
        val sw = w.run?.end(now) ?: return this to null
        val endAt = sw.endedAt ?: now
        val elapsed = sw.elapsed(endAt)
        // the general stopwatch is "start now, decide later": a metric chosen for one run goes with that run, a link for good stays
        val cleared = change(id) { it.copy(run = null, tie = it.tie.takeIf { _ -> it.linkedForGood }) }
        if (elapsed < 1000) return cleared to null
        val row = RunRow(sw.id, sw.started.wall, endAt.wall, elapsed, sw.pausedMs(endAt), zoneMin, w.name, w.tags)
        val laps = sw.laps().map { LapRow(sw.id, it.n, it.at.wall, it.totalMs, it.splitMs) }
        val next = cleared.change(id) { it.copy(last = row, lastLaps = laps, lastTie = null, lastEntry = "") }
        val out = if (record && w.tie != null) next.copy(outbox = next.outbox + Outgoing(id, row, laps, w.tie)) else next
        return out to (row to laps)
    }

    /**
     * Linked to [tie] (null: the link removed — nothing in eumeter changes).
     * A run in progress goes there when it is recorded. On the general
     * stopwatch it is for the run in progress only, unless it [stays].
     */
    fun tie(id: String, tie: Tie?, stays: Boolean = false): WatchBook =
        change(id) { it.copy(tie = tie, tieStays = it.general && stays && tie != null) }

    /** The run [runId] on its way into [tie], once (a second ask for the same run replaces the first). */
    private fun queue(watch: String, run: RunRow, laps: List<LapRow>, tie: Tie): WatchBook =
        copy(outbox = outbox.filter { it.run.id != run.id } + Outgoing(watch, run, laps, tie))

    /** The entry [entryUid] is to be taken out of eumeter (nothing for a blank uid: an entry eutime cannot name). */
    private fun unqueue(entryUid: String): WatchBook =
        if (entryUid.isBlank() || entryUid in removals) this else copy(removals = removals + entryUid)

    /**
     * "Record this run into…": the stopwatch's last run into [tie]. Recorded
     * there already: nothing. Recorded in ANOTHER metric (a mis-tap, a change
     * of mind): it is taken out of that one and put into this one.
     */
    fun recordLast(id: String, tie: Tie): WatchBook {
        val w = watch(id) ?: return this
        val last = w.last ?: return this
        val waiting = outbox.firstOrNull { it.run.id == last.id }
        if (waiting != null && waiting.tie == tie) return this
        if (waiting == null && w.lastTie?.metricUid == tie.metricUid && w.lastTie.unit == tie.unit) return this
        val moved = if (w.lastTie != null && w.lastTie.metricUid != tie.metricUid) unqueue(w.lastEntry) else this
        return moved.change(id) { if (it.lastTie?.metricUid == tie.metricUid) it else it.copy(lastTie = null, lastEntry = "") }
            .queue(id, last, w.lastLaps, tie)
    }

    /** The last run taken out of eumeter again (and off the queue): it stays here as the last run, recorded nowhere. */
    fun unrecordLast(id: String): WatchBook {
        val w = watch(id) ?: return this
        val last = w.last ?: return this
        return copy(outbox = outbox.filter { it.run.id != last.id }).unqueue(w.lastEntry)
            .change(id) { it.copy(lastTie = null, lastEntry = "") }
    }

    /**
     * A last run CHANGED (its length, when it began, its own tags). Where it
     * is recorded (or on its way), the entry in eumeter is changed too: the
     * same entry, sent again.
     */
    fun editLast(runId: String, edit: (RunRow) -> RunRow): WatchBook {
        val w = watches.firstOrNull { it.last?.id == runId } ?: return this
        val row = edit(w.last!!).copy(id = runId)
        if (row == w.last) return this
        val next = change(w.id) { it.copy(last = row) }
        val waiting = outbox.firstOrNull { it.run.id == runId }
        return when {
            waiting != null -> next.queue(w.id, row, w.lastLaps, waiting.tie)
            w.lastTie != null && w.lastEntry.isNotBlank() -> next.queue(w.id, row, w.lastLaps, w.lastTie)
            else -> next
        }
    }

    /** The last run of whichever stopwatch has [runId], deleted: off the queue, and out of eumeter where eutime can name its entry. */
    fun deleteLast(runId: String): WatchBook {
        val w = watches.firstOrNull { it.last?.id == runId } ?: return this
        return copy(outbox = outbox.filter { it.run.id != runId }).unqueue(w.lastEntry)
            .change(w.id) { it.copy(last = null, lastLaps = emptyList(), lastTie = null, lastEntry = "") }
    }

    /** An earlier run (the kept history) into [tie]; [was] = the entry it has in another metric, to take out (a move). */
    fun recordRun(run: RunRow, laps: List<LapRow>, tie: Tie, was: String = ""): WatchBook =
        (if (was.isNotBlank() && was != EntryUid.of(run.id, tie.metricUid)) unqueue(was) else this).queue(outbox.firstOrNull { it.run.id == run.id }?.watch.orEmpty(), run, laps, tie)

    /** An earlier run off the queue, and its entry [entryUid] (when it has one) out of eumeter. */
    fun dropRun(runId: String, entryUid: String): WatchBook = copy(outbox = outbox.filter { it.run.id != runId }).unqueue(entryUid)

    /** eumeter took run [runId]: off the outbox, and the stopwatch's last run says where it is. */
    fun sent(runId: String, metricName: String): WatchBook {
        val o = outbox.firstOrNull { it.run.id == runId }
        val tie = o?.tie?.copy(metricName = metricName.ifBlank { o.tie.metricName })
        return copy(
            outbox = outbox.filter { it.run.id != runId },
            watches = watches.map { w -> if (w.last?.id == runId && tie != null) w.copy(lastTie = tie, lastEntry = o.entryUid) else w },
        )
    }

    /** eumeter took [entryUid] out (or never had it): off the list. */
    fun removed(entryUid: String): WatchBook = copy(removals = removals - entryUid)

    /**
     * eumeter no longer has the metric (archived, deleted — by the person, in
     * eumeter, the normal way): the run comes off the outbox — the stopwatch
     * keeps it as its last run when it still is, to record elsewhere — and
     * every stopwatch linked there is unlinked. Nothing is made in its place.
     */
    fun metricGone(o: Outgoing): WatchBook = copy(
        outbox = outbox.filter { it.run.id != o.run.id },
        watches = watches.map { w -> if (w.tie?.metricUid == o.tie.metricUid) w.copy(tie = null, tieStays = false) else w },
    )

    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("watches", JSONArray().apply { watches.forEach { put(WatchJson.watch(it)) } })
        put("outbox", JSONArray().apply { outbox.forEach { put(WatchJson.outgoing(it)) } })
        if (removals.isNotEmpty()) put("removals", JSONArray(removals))
    }.toString()

    companion object {
        private fun clean(name: String) = name.trim().replace('\n', ' ').replace('\r', ' ').take(80)

        /** [watches] with the general stopwatch first (made when missing, one only). */
        fun of(watches: List<Watch>, outbox: List<Outgoing> = emptyList(), removals: List<String> = emptyList()): WatchBook {
            val general = watches.firstOrNull { it.general } ?: Watch(Watch.GENERAL)
            return WatchBook(listOf(general) + watches.filter { !it.general }.distinctBy { it.id }, outbox, removals)
        }

        /** The file read back; an empty book when there is none or it doesn't parse (never a throw). */
        fun parse(text: String?): WatchBook? {
            if (text.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(text)
                val ws = o.optJSONArray("watches") ?: JSONArray()
                val ob = o.optJSONArray("outbox") ?: JSONArray()
                val rm = o.optJSONArray("removals")
                of((0 until ws.length()).mapNotNull { ws.optJSONObject(it)?.let(WatchJson::watch) },
                    (0 until ob.length()).mapNotNull { ob.optJSONObject(it)?.let(WatchJson::outgoing) },
                    rm?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty())
            }.getOrNull()
        }
    }
}

/** The JSON of the book's parts (watches.json); every reader skips what doesn't parse. */
internal object WatchJson {
    fun tie(t: Tie) = JSONObject().put("uid", t.metricUid).put("name", t.metricName).apply { if (t.unit.isNotBlank()) put("unit", t.unit) }
    fun tie(o: JSONObject?): Tie? = o?.optString("uid")?.takeIf { it.isNotBlank() }?.let { Tie(it, o.optString("name"), o.optString("unit")) }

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
        if (w.tieStays) put("tieStays", true)
        w.run?.let { put("run", events(it)) }
        w.last?.let { put("last", run(it)); put("lastLaps", laps(w.lastLaps)) }
        // "lastInto" (the name alone) is what a book written before 2026-11-22 has, and what an older eutime reads
        if (w.lastInto.isNotBlank()) put("lastInto", w.lastInto)
        w.lastTie?.takeIf { it.metricUid.isNotBlank() }?.let { put("lastTie", tie(it)) }
        if (w.lastEntry.isNotBlank()) put("lastEntry", w.lastEntry)
        put("created", w.created)
    }
    fun watch(o: JSONObject): Watch? {
        val id = o.optString("id").ifBlank { return null }
        val name = o.optString("name"); val tags = strings(o.optJSONArray("tags"))
        val last = run(o.optJSONObject("last"))
        // recorded before 2026-11-22: only the metric's name was kept (no uid: its entry cannot be named from here)
        val lastTie = tie(o.optJSONObject("lastTie")) ?: o.optString("lastInto").takeIf { it.isNotBlank() }?.let { Tie("", it) }
        return Watch(id, name, tags, tie(o.optJSONObject("tie")), events(o.optJSONObject("run"), "", emptyList()), last,
            last?.let { laps(o.optJSONArray("lastLaps"), it.id) }.orEmpty(), lastTie.takeIf { last != null },
            o.optString("lastEntry").takeIf { last != null }.orEmpty(), o.optLong("created"), o.optBoolean("tieStays"))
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
 * WHAT EUMETER IS GIVEN FOR ONE RUN (docs/EUTIME.md §8): an entry whose note
 * says what it was — the stopwatch's name, when it ran, how long it was
 * paused, its laps ("Reading · 18:02–18:47 · 2 laps 21:30, 23:12"). Never a
 * bare number: the thing travels with the time. The run's TAGS are the
 * entry's own tags (eumeter's tags field), not words in the note.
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
        val s = parts.joinToString(" · ")
        return if (s.length <= MAX) s else s.take(MAX - 1) + "…"
    }
}

/**
 * A RUN AS EUMETER'S DOOR TAKES IT (`clock-entry`), the same from the phone
 * and the desktop: the length, when it ended and began, the metric and — for
 * a number metric — the unit, the note ([EntryNote]), the run's own tags,
 * and the entry's uid ([Outgoing.entryUid]) so the same run sent again
 * changes its entry. And what the door's answers mean to the keeper.
 */
object RunEntry {
    fun of(o: Outgoing) = com.eumeter.common.FamilyCapture.Entry(
        secs = EntryNote.secs(o.run), at = o.run.ended, start = o.run.started,
        metricUid = o.tie.metricUid, name = o.run.name.ifBlank { "Stopwatch" }, note = EntryNote.of(o.run, o.laps),
        tags = o.run.tags, unit = o.tie.unit.ifBlank { null }, entry = o.entryUid,
    )

    /** Taken; the metric is gone (the stopwatch is unlinked and keeps the run); anything else — no answer, busy — waits. */
    fun sent(ok: com.eumeter.common.FamilyClock.Ok?, o: Outgoing): WatchKeeper.Sent = when {
        ok == null -> WatchKeeper.Sent.Later
        ok.ok -> WatchKeeper.Sent.Taken(o.tie.metricName)
        ok.why == "gone" -> WatchKeeper.Sent.Gone
        else -> WatchKeeper.Sent.Later
    }

    /** Taken out, or it was not there any more: either way off the list; no answer waits. */
    fun removed(ok: com.eumeter.common.FamilyClock.Ok?): WatchKeeper.Sent = when {
        ok == null -> WatchKeeper.Sent.Later
        ok.ok -> WatchKeeper.Sent.Taken("")
        ok.why == "gone" -> WatchKeeper.Sent.Gone
        else -> WatchKeeper.Sent.Later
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
                // given before entries had uids eutime knows: where it went is known, its entry cannot be named
                lastTie = if (w.last == null) givenLatest?.let { Tie(it.metricUid, it.metricName) } else w.lastTie,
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
