package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import kotlinx.coroutines.flow.Flow

interface MetricRepository {
    fun observeActive(): Flow<List<Metric>>
    fun observeAll(): Flow<List<Metric>>
    fun observeEntriesForMetric(metricId: Long): Flow<List<MetricEntry>>
    fun observeAllEntries(): Flow<List<MetricEntry>>
    suspend fun getMetricById(id: Long): Metric?
    suspend fun insertMetric(metric: Metric): Long
    suspend fun updateMetric(metric: Metric)
    suspend fun deleteMetric(metric: Metric)
    suspend fun setArchived(id: Long, archived: Boolean)
    suspend fun insertEntry(entry: MetricEntry): Long
    suspend fun updateEntry(entry: MetricEntry)
    suspend fun deleteEntry(entry: MetricEntry)
    suspend fun getLatestEntry(metricId: Long): MetricEntry?
    suspend fun getEntriesSince(metricId: Long, fromEpochMillis: Long): List<MetricEntry>
    suspend fun enforceEntryLocks(nowEpochMillis: Long)
}
