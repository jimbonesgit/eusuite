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
