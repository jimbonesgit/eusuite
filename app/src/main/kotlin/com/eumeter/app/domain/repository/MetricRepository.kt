package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.VersionMeta
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface MetricRepository {
    fun observeActive(): Flow<List<Metric>>
    fun observeAll(): Flow<List<Metric>>
    fun observeAllEntries(): Flow<List<MetricEntry>>
    /** One metric's live entries, newest first — the data view's feed.
     *  Default: the full feed filtered, so fakes need not implement it. */
    fun observeEntriesForMetric(metricId: Long): Flow<List<MetricEntry>> =
        observeAllEntries().map { all -> all.filter { it.metricId == metricId } }
    /** One session's live entries, newest first (the session page).
     *  Default: the full feed filtered, so fakes need not implement it. */
    fun observeEntriesForSession(sessionId: Long): Flow<List<MetricEntry>> =
        observeAllEntries().map { all -> all.filter { it.sessionId == sessionId } }
    /** Every live entry WITHOUT note/to-do text (and without note, tags,
     *  stamps) — the home pipeline's feed. See MetricEntryDao.observeAllLite. */
    fun observeAllEntriesLite(): Flow<List<MetricEntry>>
    /** Full rows by id, for the few rows whose text the home shows. */
    suspend fun getEntriesByIds(ids: List<Long>): List<MetricEntry>
    /** Re-emits on any entry write; carries no rows. */
    fun observeEntriesChanged(): Flow<Long?>
    suspend fun getMetricById(id: Long): Metric?
    suspend fun getMetricByName(name: String): Metric?
    suspend fun getMetricBySurveyId(surveyId: Long): Metric?
    suspend fun insertMetric(metric: Metric): Long
    suspend fun updateMetric(metric: Metric)
    suspend fun setArchived(id: Long, archived: Boolean)
    suspend fun deleteMetric(id: Long)
    suspend fun insertEntry(entry: MetricEntry): Long
    /** Batch insert in one transaction — one observer invalidation total. */
    suspend fun insertEntries(entries: List<MetricEntry>)
    suspend fun updateEntry(entry: MetricEntry)
    suspend fun deleteEntry(entry: MetricEntry)
    /** Clears a delete tombstone — the redo path of undo/delete. */
    suspend fun restoreEntry(id: Long)
    suspend fun getEntryById(id: Long): MetricEntry?
    suspend fun getLatestEntry(metricId: Long): MetricEntry?
    suspend fun getEntryByUid(uid: String): MetricEntry?

    /** Like [getEntryByUid] but tombstones included. */
    suspend fun getEntryByUidIncludingDeleted(uid: String): MetricEntry?
    suspend fun getMetricUid(id: Long): String?
    /** Every live metric's portable uid by its id here (a tile ingredient read on another metric names it by uid). */
    suspend fun getMetricUids(): Map<Long, String> = emptyMap()
    suspend fun enforceEntryLocks(nowEpochMillis: Long)
    suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long): List<MetricEntry>
    /** Stamps of this metric's reset rows — period boundaries, no text. */
    suspend fun getResetTimestamps(metricId: Long): List<Long>
    /** Stamp of the newest version row (not reset, not summary), or null. */
    suspend fun getLatestVersionTimestamp(metricId: Long): Long?
    /** Version rows from [startMs] on, text-free (see [VersionMeta]). */
    suspend fun getVersionMetasFrom(metricId: Long, startMs: Long): List<VersionMeta>
    suspend fun hasSummaryEntryInRange(metricId: Long, startMs: Long, endMs: Long): Boolean
    suspend fun getOldestRawEntry(metricId: Long): MetricEntry?
}
