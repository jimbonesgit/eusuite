package com.eumeter.ui.data

/**
 * WHAT HAPPENED ON THE DEVICE DURING A SESSION (docs/INTEGRATION.md §3.5;
 * James, 2026-11-16: "very valuable for a session to be able to know about
 * phone usage during that session … these don't necessarily need to be
 * stored there but can get access to").
 *
 * A WINDOW: computed when the session is shown, from the streams that keep
 * the rows (phone-use, messages-use). Nothing is written into the room.
 * Stretches are clipped to the session's span; an app counted only for the
 * part of its stretch inside it.
 */
object SessionUse {
    /** One stretch or moment: kind ("screen", "app", "unlock", "arrival"), subject (a package, or ""), start..end ms. */
    data class Event(val kind: String, val subject: String, val start: Long, val end: Long)

    data class Summary(
        val screenMs: Long,
        val unlocks: Int,
        /** Apps in front, longest first: (package, ms inside the span). */
        val apps: List<Pair<String, Long>>,
        /** Messages that arrived, by app; null when no messages stream answered. */
        val messages: Map<String, Int>?,
    ) {
        val isEmpty: Boolean get() = screenMs == 0L && unlocks == 0 && apps.isEmpty() && messages.isNullOrEmpty()
        val messageCount: Int get() = messages?.values?.sum() ?: 0
    }

    private fun clip(e: Event, from: Long, to: Long): Long = (minOf(e.end, to) - maxOf(e.start, from)).coerceAtLeast(0L)

    fun summarise(events: List<Event>, from: Long, to: Long, messages: List<Event>?): Summary {
        val screen = events.filter { it.kind == "screen" }.sumOf { clip(it, from, to) }
        val unlocks = events.count { it.kind == "unlock" && it.start in from until to }
        val apps = events.filter { it.kind == "app" }
            .groupBy { it.subject }
            .mapValues { (_, l) -> l.sumOf { clip(it, from, to) } }
            .filterValues { it >= 1_000L }
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
        val msgs = messages?.filter { it.start in from until to }?.groupingBy { it.subject }?.eachCount()
        return Summary(screen, unlocks, apps, msgs)
    }
}
