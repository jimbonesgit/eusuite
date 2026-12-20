package com.eumeter.euclock.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * THE STOPWATCHES, KEPT — one keeper for the phone (ClockStore, `files/clock/`)
 * and the desktop (DeskStore, `~/.local/share/eutime/`): the [WatchBook] in
 * `watches.json`, written at once and safely (the host's [write] is the
 * family's safe write) on every change, before anything else hears of it.
 *
 * HISTORY ([history], `runs.csv` + `laps.csv` + `assigned.csv`, the old
 * files): the runs kept before the redesign (Earlier runs), and every run
 * from now on only while [keepRuns] says so (Settings › Keep every run here,
 * off). Otherwise each stopwatch keeps its last run, and a linked
 * stopwatch's recorded runs live in eumeter.
 *
 * THE FIRST START AFTER THE REDESIGN migrates the old book (no
 * `watches.json` yet): [WatchMigration], then written — the old files stay.
 *
 * [flush] hands the finished runs to eumeter (blocking; the host's seam or
 * socket call), and takes out the entries of runs deleted or moved here.
 */
class WatchKeeper(
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
    private val clock: () -> Mark,
    private val zoneMinAt: (Long) -> Int,
    private val keepRuns: () -> Boolean,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    /** What eumeter said to one run: taken (with the metric's name now), the metric is gone, or not now (absent, busy). */
    sealed interface Sent {
        data class Taken(val metricName: String) : Sent
        data object Gone : Sent
        data object Later : Sent
    }

    private val _history = MutableStateFlow(Book(
        runs = BookFiles.readRuns(read(RUNS)),
        laps = BookFiles.readLaps(read(LAPS)),
        assigned = BookFiles.readAssigned(read(ASSIGNED)),
    ))
    val history: StateFlow<Book> = _history

    private val _book = MutableStateFlow(load())
    val book: StateFlow<WatchBook> = _book

    /** Told after every change is written (the phone's notifications). */
    @Volatile var onChange: (WatchBook) -> Unit = {}

    private fun load(): WatchBook {
        WatchBook.parse(read(WATCHES))?.let { return it }
        // the first start after the redesign: the old book, stopwatches running and all
        val old = Book(live = BookFiles.readLive(read(LIVE)), runs = _history.value.runs, laps = _history.value.laps, assigned = _history.value.assigned)
        val migrated = WatchMigration.from(old, newId, System.currentTimeMillis())
        runCatching { write(WATCHES, migrated.toJson()) }
        return migrated
    }

    fun now(): Mark = clock()

    @Synchronized
    private fun apply(f: (WatchBook) -> WatchBook): WatchBook {
        val before = _book.value
        val after = f(before)
        if (after != before) {
            write(WATCHES, after.toJson())
            _book.value = after
            runCatching { onChange(after) }
        }
        return after
    }

    @Synchronized
    private fun applyHistory(f: (Book) -> Book) {
        val before = _history.value
        val after = f(before)
        if (after == before) return
        if (after.runs != before.runs) write(RUNS, BookFiles.writeRuns(after.runs))
        if (after.laps != before.laps) write(LAPS, BookFiles.writeLaps(after.laps))
        if (after.assigned != before.assigned) write(ASSIGNED, BookFiles.writeAssigned(after.assigned))
        _history.value = after
    }

    fun add(name: String, tags: List<String> = emptyList()): String = newId().also { id -> apply { it.add(id, name, System.currentTimeMillis(), tags) } }
    fun rename(id: String, name: String, tags: List<String>) = apply { it.rename(id, name, tags) }
    fun remove(id: String) = apply { it.remove(id) }

    /** Started (or carried on from a pause); the run's id when a new run began, for the routine trigger. */
    fun start(id: String): String? {
        val before = _book.value.watch(id)?.run
        val runId = newId()
        val after = apply { it.start(id, runId, clock()) }
        return runId.takeIf { before == null && after.watch(id)?.run?.id == runId }
    }

    fun pause(id: String) = apply { it.pause(id, clock()) }
    fun resume(id: String) = apply { it.resume(id, clock()) }
    fun lap(id: String) = apply { it.lap(id, clock()) }

    /** RESET: the run ends, the stopwatch reads 0, the run is its last — and goes nowhere else, linked or not. The run that ended, if any. */
    fun reset(id: String): RunRow? = end(id, record = false)

    /** RECORD: as [reset], and the run is on its way to the metric the stopwatch is linked to (unlinked: exactly a reset). */
    fun record(id: String): RunRow? = end(id, record = true)

    private fun end(id: String, record: Boolean): RunRow? {
        var ended: Pair<RunRow, List<LapRow>>? = null
        apply { b ->
            val started = b.watch(id)?.run?.started?.wall ?: System.currentTimeMillis()
            val (next, e) = if (record) b.record(id, clock(), zoneMinAt(started)) else b.reset(id, clock(), zoneMinAt(started))
            ended = e
            next
        }
        val e = ended ?: return null
        if (keepRuns()) applyHistory { h -> h.copy(runs = h.runs + e.first, laps = h.laps + e.second) }
        return e.first
    }

    fun tie(id: String, tie: Tie?, stays: Boolean = false) = apply { it.tie(id, tie, stays) }

    /**
     * A RUN THAT IS NO STOPWATCH'S — a countdown of eutime's own engine that
     * ended linked to a metric (docs/EUTIME.md §11) — on its way into [tie]
     * by the same outbox, the same entry and the same uid rule as a
     * stopwatch's run.
     */
    fun send(run: RunRow, tie: Tie) = apply { it.recordRun(run, emptyList(), tie) }
    fun recordLast(id: String, tie: Tie) = apply { it.recordLast(id, tie) }

    /** Where the kept run [run] is recorded now (the done one), if anywhere. */
    private fun given(run: String): Assigned? = _history.value.assignedTo(run).firstOrNull { it.at > 0L && '#' !in it.target }

    /** An earlier run into [tie]; one recorded in another metric is moved (out of that one, into this one). */
    fun recordRun(run: String, tie: Tie) {
        val r = _history.value.run(run) ?: return
        val was = given(run)
        if (was != null && was.metricUid == tie.metricUid && was.unit == tie.unit) return
        apply { it.recordRun(r, _history.value.lapsOf(run), tie, was?.entry.orEmpty()) }
        if (was != null && was.metricUid != tie.metricUid) applyHistory { it.unassign(run) }
        // the same run is some stopwatch's last one too: one record, said in both places
        apply { b -> b.watches.firstOrNull { it.last?.id == run }?.let { w -> b.recordLast(w.id, tie) } ?: b }
    }

    /** A run (a stopwatch's last one, a kept one, or both) taken out of eumeter again; it stays here, recorded nowhere. */
    fun unrecord(run: String) {
        val was = given(run)
        apply { b ->
            val w = b.watches.firstOrNull { it.last?.id == run }
            (if (w != null) b.unrecordLast(w.id) else b).dropRun(run, was?.entry.orEmpty())
        }
        if (was != null) applyHistory { it.unassign(run) }
    }

    /**
     * A RUN CHANGED: how long it was ([elapsedMs]), when it began ([started]),
     * its own tags — the stopwatch's last run, a kept one, or both. Where it
     * is recorded, eumeter's entry is changed too (the same entry, sent again).
     */
    fun editRun(run: String, started: Long, elapsedMs: Long, tags: List<String>) {
        val edit = { r: RunRow -> RunEdit.apply(r, started, elapsedMs, tags) }
        val isLast = _book.value.watches.any { it.last?.id == run }
        apply { it.editLast(run, edit) }
        val kept = _history.value.run(run) ?: return
        applyHistory { it.edit(run, edit) }
        val was = given(run)
        // a kept run that is no stopwatch's last one: its entry is sent again from here
        if (!isLast && was != null && was.entry.isNotBlank()) {
            val now = _history.value.run(run) ?: kept
            apply { it.recordRun(now, _history.value.lapsOf(run), Tie(was.metricUid, was.metricName, was.unit)) }
        }
    }

    /** A run deleted (the screen asks first): from the stopwatch, from the kept runs, and from eumeter where eutime can name its entry. */
    fun deleteRun(run: String) {
        val was = given(run)
        apply { it.deleteLast(run).dropRun(run, was?.entry.orEmpty()) }
        applyHistory { it.delete(run) }
    }

    /** Is the run [run] in eumeter under an entry eutime can name (so a change or a delete here reaches it)? */
    fun reaches(run: String): Boolean =
        _book.value.watches.any { it.last?.id == run && it.lastEntry.isNotBlank() } || given(run)?.entry?.isNotBlank() == true

    /** The grid's arrangement for [kind] ("watches", "timers"), as the grid encodes it; this device's. */
    fun layout(kind: String): String? = read("layout-$kind.txt")
    fun setLayout(kind: String, text: String?) = write("layout-$kind.txt", text.orEmpty())

    val waiting: Boolean get() = _book.value.outbox.isNotEmpty() || _book.value.removals.isNotEmpty()

    /**
     * EVERYTHING ON ITS WAY, HANDED TO EUMETER (off the main thread). A run:
     * taken → off the queue and its stopwatch says where it is; the metric
     * gone → the stopwatch is unlinked and keeps the run; not now →
     * everything waits for the next flush (eumeter's return, the next record,
     * opening eutime). An entry to take out ([remove]): done or already gone →
     * off the list; not now → it waits.
     */
    private val flushing = Any()

    // its own lock: a send may wait on eumeter for seconds, and the buttons must never wait behind it
    fun flush(remove: (String) -> Sent = { Sent.Later }, send: (Outgoing) -> Sent) = synchronized(flushing) {
        for (entry in _book.value.removals) {
            when (runCatching { remove(entry) }.getOrDefault(Sent.Later)) {
                is Sent.Taken, Sent.Gone -> apply { it.removed(entry) }
                Sent.Later -> return@synchronized
            }
        }
        for (o in _book.value.outbox) {
            when (val r = runCatching { send(o) }.getOrDefault(Sent.Later)) {
                is Sent.Taken -> {
                    val name = r.metricName.ifBlank { o.tie.metricName }
                    apply { it.sent(o.run.id, name) }
                    // a kept run says where it is (Earlier runs), as runs given to a metric always did
                    if (_history.value.run(o.run.id) != null) applyHistory {
                        it.unassign(o.run.id).assign(Assigned(o.run.id, o.tie.metricUid, name, System.currentTimeMillis(), o.tie.unit, o.entryUid))
                    }
                }
                Sent.Gone -> apply { it.metricGone(o) }
                Sent.Later -> return@synchronized
            }
        }
    }

    companion object {
        const val WATCHES = "watches.json"
        const val LIVE = "live.csv"
        const val RUNS = "runs.csv"
        const val LAPS = "laps.csv"
        const val ASSIGNED = "assigned.csv"
    }
}
