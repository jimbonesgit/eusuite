package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import kotlinx.coroutines.flow.Flow

interface MetricRepository {
    fun observeActive(): Flow<List<Metric>>
    fun observeAll(): Flow<List<Metric>>
    fun observeAllEntries(): Flow<List<MetricEntry>>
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
    suspend fun enforceEntryLocks(nowEpochMillis: Long)
    suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long): List<MetricEntry>
    suspend fun hasSummaryEntryInRange(metricId: Long, startMs: Long, endMs: Long): Boolean
    suspend fun getOldestRawEntry(metricId: Long): MetricEntry?
}
