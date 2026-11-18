package com.eumeter.app.data.time

/**
 * "AN ALARM WAS TURNED OFF" — told to whoever listens (routines,
 * docs/ROUTINES.md §5.1), and told only AFTER the ring has stopped and the
 * answer has been written to the record (AlarmEngine.respond).
 *
 * The ring path must never wait on, or fail because of, a listener: [tell]
 * swallows anything a listener throws, and the one listener (RoutineEngine)
 * only launches its work on its own scope and returns at once. A snooze, a
 * "no response" and a timer's ring are never told.
 */
object AlarmAnswers {
    /** [metricId] the alarm, [ringAt] its original ring, [offAt] when it was turned off. */
    data class Answer(val metricId: Long, val ringAt: Long, val offAt: Long)

    @Volatile var listener: ((Answer) -> Unit)? = null

    fun tell(answer: Answer) {
        runCatching { listener?.invoke(answer) }
    }
}
