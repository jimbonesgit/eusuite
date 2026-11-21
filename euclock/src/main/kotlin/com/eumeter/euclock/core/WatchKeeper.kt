package com.eumeter.euclock.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * THE STOPWATCHES, KEPT — one keeper for the phone (ClockStore, `files/clock/`)
 * and the desktop (DeskStore, `~/.local/share/euclock/`): the [WatchBook] in
 * `watches.json`, written at once and safely (the host's [write] is the
 * family's safe write) on every change, before anything else hears of it.
 *
 * HISTORY ([history], `runs.csv` + `laps.csv` + `assigned.csv`, the old
 * files): the runs kept before the redesign (Earlier runs), and every run
 * from now on only while [keepRuns] says so (Settings › Keep every run here,
 * off). Otherwise each stopwatch keeps its last run, and a tied stopwatch's
 * runs live in eumeter.
 *
 * THE FIRST START AFTER THE REDESIGN migrates the old book (no
 * `watches.json` yet): [WatchMigration], then written — the old files stay.
 *
 * [send] hands one finished run to eumeter (blocking; the host's seam or
 * socket call) — see [flush].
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

    /** RESET: the run ends, the stopwatch reads 0, the run is its last (and on its way, when tied). The run that ended, if any. */
    fun reset(id: String): RunRow? {
        var ended: Pair<RunRow, List<LapRow>>? = null
        apply { b ->
            val started = b.watch(id)?.run?.started?.wall ?: System.currentTimeMillis()
            val (next, e) = b.reset(id, clock(), zoneMinAt(started))
            ended = e
            next
        }
        val e = ended ?: return null
        if (keepRuns()) applyHistory { h -> h.copy(runs = h.runs + e.first, laps = h.laps + e.second) }
        return e.first
    }

    fun tie(id: String, tie: Tie?) = apply { it.tie(id, tie) }
    fun recordLast(id: String, tie: Tie) = apply { it.recordLast(id, tie) }
    fun recordRun(run: String, tie: Tie) { _history.value.run(run)?.let { r -> apply { it.recordRun(r, _history.value.lapsOf(run), tie) } } }

    /** A kept run deleted (the screen asks first). */
    fun deleteRun(run: String) = applyHistory { it.delete(run) }

    /** The grid's arrangement for [kind] ("watches", "timers"), as the grid encodes it; this device's. */
    fun layout(kind: String): String? = read("layout-$kind.txt")
    fun setLayout(kind: String, text: String?) = write("layout-$kind.txt", text.orEmpty())

    /**
     * EVERY RUN ON ITS WAY, HANDED TO EUMETER (off the main thread): taken →
     * off the queue and its stopwatch says where it went; the metric gone →
     * the stopwatch is untied and keeps the run; not now → everything waits
     * for the next flush (eumeter's return, the next reset, opening euclock).
     */
    private val flushing = Any()

    // its own lock: a send may wait on eumeter for seconds, and the buttons must never wait behind it
    fun flush(send: (Outgoing) -> Sent) = synchronized(flushing) {
        for (o in _book.value.outbox) {
            when (val r = runCatching { send(o) }.getOrDefault(Sent.Later)) {
                is Sent.Taken -> {
                    val name = r.metricName.ifBlank { o.tie.metricName }
                    apply { it.sent(o.run.id, name) }
                    // a kept run says where it went (Earlier runs), as runs given to a metric always did
                    if (_history.value.run(o.run.id) != null) applyHistory { it.assign(Assigned(o.run.id, o.tie.metricUid, name, System.currentTimeMillis())) }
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
