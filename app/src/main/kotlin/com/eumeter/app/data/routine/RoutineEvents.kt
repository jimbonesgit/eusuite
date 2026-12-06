package com.eumeter.app.data.routine

/**
 * THINGS THAT HAPPENED IN EUMETER which a routine may be started by
 * (docs/ROUTINES.md §11.1, R3): a timer's countdown ended, a reminder was
 * marked done, an entry was recorded. Told to whoever listens (the routine
 * engine), the way [com.eumeter.app.data.time.AlarmAnswers] tells of an
 * alarm turned off.
 *
 * The paths that tell (the timer engine, the reminder engine, the one use
 * case every live capture goes through) must never wait on, or fail because
 * of, a listener: [tell] swallows anything it throws, and the one listener
 * only launches its work on its own scope and returns at once.
 */
object RoutineEvents {
    sealed class Event {
        /** The countdown of the timer [metricId] reached zero at [endAt] (it was due then, whenever the signal came). */
        data class TimerEnded(val metricId: Long, val endAt: Long) : Event()
        /** A reminder kept in [metricId] was marked done at [at]; [entryUid] is its completion row. */
        data class ReminderDone(val metricId: Long, val entryUid: String, val at: Long) : Event()
        /** The entry [entryId] of [metricId] was written just now, dated [at]; [uid] when the writer chose it. */
        data class Recorded(val metricId: Long, val entryId: Long, val uid: String?, val at: Long, val isBackfill: Boolean) : Event()
    }

    @Volatile var listener: ((Event) -> Unit)? = null

    fun tell(event: Event) {
        runCatching { listener?.invoke(event) }
    }
}
