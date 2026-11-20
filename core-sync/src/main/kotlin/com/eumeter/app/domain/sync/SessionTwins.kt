package com.eumeter.app.domain.sync

/**
 * SESSIONS NEVER COMPETE (Jim, 2026-11-20: "multiple people can record a
 * session simultaneously in the same room, the sessions dont conflict,
 * interfere or compete at all").
 *
 * The phone's start-up repair (RepairDuplicateSessionsUseCase) cleans the
 * residue of an old double-tap race: twin sessions minted by ONE device a
 * moment apart. It used to enforce "one active session per room" across
 * every row — which would end, or even discard, another person's session
 * running beside the person's own. Now it is planned here, free of Android:
 *
 *  - only rows THIS device wrote are ever touched (the race was a device's
 *    own; another person's row — or another of the person's devices' — is
 *    never written by the repair);
 *  - twins are judged within one room AND one writer;
 *  - a twin is discarded only when provably empty (no linked data) and
 *    started within [TWIN_MS] of the kept one; otherwise the later active
 *    ones of that writer are ended, never removed.
 */
object SessionTwins {
    const val TWIN_MS = 10_000L

    data class Row(
        val id: Long,
        val roomId: Long,
        val startedAt: Long,
        val endedAt: Long?,
        val writerId: String,
        /** Some entry, pulse, note, hue or audio carries this session. */
        val linked: Boolean,
    )

    data class Plan(val discard: Set<Long>, val end: Set<Long>) {
        val isEmpty get() = discard.isEmpty() && end.isEmpty()
    }

    /** What the repair does to live (not deleted) [rows]; only [myWriterId]'s rows are ever named. */
    fun plan(rows: List<Row>, myWriterId: String): Plan {
        if (myWriterId.isBlank()) return Plan(emptySet(), emptySet())
        val discard = HashSet<Long>()
        val end = HashSet<Long>()
        rows.filter { it.writerId == myWriterId }.groupBy { it.roomId }.values.forEach { mine ->
            val sorted = mine.sortedWith(compareBy<Row> { it.startedAt }.thenBy { it.id })
            var keptStart = Long.MIN_VALUE
            for (s in sorted) {
                if (keptStart != Long.MIN_VALUE && s.startedAt - keptStart <= TWIN_MS && !s.linked) discard += s.id
                else keptStart = s.startedAt
            }
            sorted.filter { it.id !in discard && it.endedAt == null }.drop(1).forEach { end += it.id }
        }
        return Plan(discard, end)
    }
}
