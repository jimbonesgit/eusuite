package com.eumeter.ui.time

/**
 * An alarm that has rung and is waiting for the user.
 *
 * Lifted out of the Android AlarmEngine so the panel can render a live ring
 * on either platform. The engine still OWNS the ringing (AlarmManager,
 * notifications, process-death restore); this is only the shape it hands the
 * home surface to draw.
 *
 * metricId -> the unanswered ring. One ring + its snoozes + the final off
 * (or miss) is ONE alarm event and produces ONE entry — snoozes are steps
 * inside the event, never separate alarms. Latency always counts from
 * [firedAt], the ORIGINAL ring.
 */
data class PendingFire(
    val metricId: Long,
    val firedAt: Long,
    val timeLabel: String,
    val snoozeTimes: List<Long> = emptyList(),
) {
    val snoozeCount: Int get() = snoozeTimes.size
}
