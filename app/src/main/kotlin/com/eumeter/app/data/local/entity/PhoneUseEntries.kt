package com.eumeter.app.data.local.entity

import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.sync.PhoneUseFormat

/**
 * A phone-use event AS AN ENTRY of its metric — how every view reads it.
 * Read-only by nature: a negative id that matches no metric_entries row,
 * backfilled and locked. A duration is stamped when the stretch ended (a
 * stopwatch logs when it stops); an unlock at its moment.
 */
fun PhoneUseEntity.asEntry(metricId: Long): MetricEntry {
    val e = PhoneUseFormat.Event(kind, pkg, start, end)
    return MetricEntry(
        id = -id,
        metricId = metricId,
        timestamp = end,
        valueInt = e.value,
        isBackfill = true,
        editLockedAt = end,
        tzOffsetMin = tzOffsetMin,
        tzId = tzId,
        uid = e.uid,
    )
}

/**
 * The same, with a stretch that ran across the metric's reset cut there
 * (ui-core useStretchParts; 2026-12-08): each part is an entry in the period
 * it was lived in, and they add up to the stretch. The last part keeps the
 * stretch's own id and uid; an earlier one is told apart by its place.
 */
fun PhoneUseEntity.asEntries(metricId: Long, config: String?): List<MetricEntry> {
    val whole = asEntry(metricId)
    if (kind == "unlock" || end <= start) return listOf(whole)
    val parts = com.eumeter.ui.data.useStretchParts(start, end, tzOffsetMin, config)
    if (parts.size == 1) return listOf(whole)
    var left = whole.valueInt ?: 0L
    return parts.mapIndexed { i, (a, b) ->
        val last = i == parts.lastIndex
        val secs = if (last) left else ((b - a) / 1000L).coerceAtMost(left)
        left -= secs
        whole.copy(
            id = if (last) whole.id else whole.id - (parts.size - 1 - i) * (1L shl 40),
            timestamp = b,
            valueInt = secs,
            editLockedAt = b,
            uid = if (last) whole.uid else whole.uid + ":" + i,
        )
    }
}
