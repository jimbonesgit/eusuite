package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.PastVersion
import com.eumeter.app.domain.sync.SyncStamp

/**
 * ONE PAST VERSION OPEN IN AN EDITOR, a note's or a list's ([entryId]), and where its saves go: into its own row, or,
 * an older one of a session's note, on top of that session's last (core-sync PastVersion). Settled at the first save and
 * kept for the sitting. Saves come one at a time, from the editor's own lane.
 */
class SavePastVersion(
    private val entryId: Long,
    private val metrics: MetricRepository,
    /** When a session ended; null = it runs. */
    private val endOf: suspend (Long) -> Long?,
) {
    private var settled = false
    private var onTop: Triple<Long, String, String>? = null      // the new row, the text that was opened, the last one's

    suspend fun save(text: String, note: String?, tags: String?) {
        val row = metrics.getEntryById(onTop?.first ?: entryId) ?: return
        if (!settled) {
            settled = true
            val first = onTopOf(row, text, note, tags)
            if (first != null) { onTop = first; return }
        }
        val t = onTop?.let { (_, opened, last) -> PastVersion.text(opened, text, last) } ?: text
        metrics.updateEntry(row.copy(valueText = t, note = note, tags = tags))
    }

    private suspend fun onTopOf(row: MetricEntry, text: String, note: String?, tags: String?): Triple<Long, String, String>? {
        val session = row.sessionId ?: return null
        val uid = row.uid ?: return null
        val rest = metrics.getRawEntriesInRange(row.metricId, row.timestamp, Long.MAX_VALUE)
        val place = PastVersion.place(
            rest.filter { it.uid != null }.map { PastVersion.Mark(it.uid!!, it.timestamp, it.sessionId?.toString(), it.isReset, !it.valueText.isNullOrBlank()) },
            uid, endOf(session),
        ) ?: return null
        val last = rest.first { it.uid == place.after }
        val opened = row.valueText.orEmpty()
        val id = metrics.insertEntry(
            row.copy(
                id = 0, uid = SyncStamp.newUid(), timestamp = place.at, editLockedAt = null, tzOffsetMin = last.tzOffsetMin, tzId = last.tzId,
                valueText = PastVersion.text(opened, text, last.valueText.orEmpty()), note = note, tags = tags,
                basedOnUids = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(listOf(place.after, uid)),
            ),
        )
        return Triple(id, opened, last.valueText.orEmpty())
    }
}
