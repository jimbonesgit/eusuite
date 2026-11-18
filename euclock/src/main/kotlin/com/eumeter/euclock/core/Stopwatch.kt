package com.eumeter.euclock.core

/** What happened to a stopwatch, in the order it happened. */
enum class Ev { START, PAUSE, RESUME, LAP, END }

data class Event(val kind: Ev, val at: Mark)

/** One lap: its number (from 1), the moment it was taken, the time on the watch then, and the time since the lap before. */
data class Lap(val n: Int, val at: Mark, val totalMs: Long, val splitMs: Long)

/**
 * ONE STOPWATCH, as the list of what happened to it ([events], the first
 * always START). Every reading — time on the watch, time paused, the laps —
 * is worked out from those moments ([Mark]); nothing is counted up.
 *
 * The changes ([pause], [resume], [lap], [end]) return a new stopwatch, or
 * the same one when the change makes no sense in its state (a lap on a paused
 * watch, a second end), so a doubled tap from a notification and the screen
 * at once does no harm.
 *
 * [name] and [tags] can be given at any time, while it runs or after it
 * ended ("start now, decide later").
 */
data class Stopwatch(
    val id: String,
    val events: List<Event>,
    val name: String = "",
    val tags: List<String> = emptyList(),
) {
    init { require(events.isNotEmpty() && events.first().kind == Ev.START) { "a stopwatch begins with START" } }

    val started: Mark get() = events.first().at

    private val lastState: Ev get() = events.last { it.kind != Ev.LAP }.kind

    val ended: Boolean get() = lastState == Ev.END
    val paused: Boolean get() = lastState == Ev.PAUSE
    val running: Boolean get() = lastState == Ev.START || lastState == Ev.RESUME
    val endedAt: Mark? get() = events.lastOrNull { it.kind == Ev.END }?.at

    /** Time on the watch up to (not including) event [upTo], with a still-open stretch closed at [now]. */
    private fun runningTime(upTo: Int, now: Mark): Long {
        var total = 0L
        var openedAt: Mark? = null
        for (i in 0 until upTo) {
            val e = events[i]
            when (e.kind) {
                Ev.START, Ev.RESUME -> if (openedAt == null) openedAt = e.at
                Ev.PAUSE, Ev.END -> openedAt?.let { total += Mark.between(it, e.at); openedAt = null }
                Ev.LAP -> {}
            }
        }
        openedAt?.let { total += Mark.between(it, now) }
        return total
    }

    /** The time on the watch at [now] (for an ended one, its final time whatever [now] is). */
    fun elapsed(now: Mark): Long = runningTime(events.size, endedAt ?: now)

    /** Time spent paused so far (from each PAUSE to the RESUME or END after it, or to [now]). */
    fun pausedMs(now: Mark): Long {
        var total = 0L
        var pausedAt: Mark? = null
        for (e in events) when (e.kind) {
            Ev.PAUSE -> if (pausedAt == null) pausedAt = e.at
            Ev.RESUME, Ev.END -> pausedAt?.let { total += Mark.between(it, e.at); pausedAt = null }
            else -> {}
        }
        pausedAt?.let { total += Mark.between(it, now) }
        return total
    }

    /** The laps taken, oldest first. */
    fun laps(): List<Lap> {
        val out = ArrayList<Lap>()
        var before = 0L
        events.forEachIndexed { i, e ->
            if (e.kind == Ev.LAP) {
                val total = runningTime(i, e.at)
                out += Lap(out.size + 1, e.at, total, total - before)
                before = total
            }
        }
        return out
    }

    /** The lap now under way: its number and its time so far. */
    fun currentLap(now: Mark): Pair<Int, Long> {
        val laps = laps()
        return (laps.size + 1) to (elapsed(now) - (laps.lastOrNull()?.totalMs ?: 0L))
    }

    private fun with(kind: Ev, now: Mark) = copy(events = events + Event(kind, now))

    fun pause(now: Mark): Stopwatch = if (running) with(Ev.PAUSE, now) else this
    fun resume(now: Mark): Stopwatch = if (paused) with(Ev.RESUME, now) else this
    fun lap(now: Mark): Stopwatch = if (running) with(Ev.LAP, now) else this
    fun end(now: Mark): Stopwatch = if (!ended) with(Ev.END, now) else this

    companion object {
        fun start(id: String, now: Mark) = Stopwatch(id, listOf(Event(Ev.START, now)))
    }
}
