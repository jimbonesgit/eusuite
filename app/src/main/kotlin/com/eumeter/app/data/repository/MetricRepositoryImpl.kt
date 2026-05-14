package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class MetricRepositoryImpl @Inject constructor(
    private val metricDao: MetricDao,
    private val entryDao: MetricEntryDao,
) : MetricRepository {

    override fun observeActive(): Flow<List<Metric>> =
        metricDao.observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeAll(): Flow<List<Metric>> =
        metricDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeEntriesForMetric(metricId: Long): Flow<List<MetricEntry>> =
        entryDao.observeForMetric(metricId).map { list -> list.map { it.toDomain() } }

    override fun observeAllEntries(): Flow<List<MetricEntry>> =
        entryDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getMetricById(id: Long): Metric? =
        metricDao.getById(id)?.toDomain()

    override suspend fun insertMetric(metric: Metric): Long =
        metricDao.insert(metric.toEntity())

    override suspend fun updateMetric(metric: Metric) =
        metricDao.update(metric.toEntity())

    override suspend fun deleteMetric(metric: Metric) =
        metricDao.delete(metric.toEntity())

    override suspend fun setArchived(id: Long, archived: Boolean) =
        metricDao.setArchived(id, archived)

    override suspend fun insertEntry(entry: MetricEntry): Long =
        entryDao.insert(entry.toEntity())

    override suspend fun updateEntry(entry: MetricEntry) =
        entryDao.update(entry.toEntity())

    override suspend fun deleteEntry(entry: MetricEntry) =
        entryDao.delete(entry.toEntity())

    override suspend fun getLatestEntry(metricId: Long): MetricEntry? =
        entryDao.getLatestForMetric(metricId)?.toDomain()

    override suspend fun getEntriesSince(metricId: Long, fromEpochMillis: Long): List<MetricEntry> =
        entryDao.getEntriesSince(metricId, fromEpochMillis).map { it.toDomain() }

    override suspend fun enforceEntryLocks(nowEpochMillis: Long) {
        val unlocked = entryDao.getUnlockedBefore(nowEpochMillis)
        if (unlocked.isEmpty()) return
        val metricIds = unlocked.map { it.metricId }.distinct()
        val metrics   = metricDao.getByIds(metricIds).associateBy { it.id }
        val toLock = unlocked.filter { entry ->
            val metric  = metrics[entry.metricId] ?: return@filter false
            val graceMs = (metric.editGraceMinutes ?: 5).toLong() * 60_000L
            entry.timestamp < nowEpochMillis - graceMs
        }
        if (toLock.isNotEmpty()) {
            entryDao.lockEntries(toLock.map { it.id }, nowEpochMillis)
        }
    }

    private fun MetricEntity.toDomain() = Metric(
        id = id,
        name = name,
        inputType = Metric.InputType.valueOf(inputType),
        surveyId = surveyId,
        config = config,
        unit = unit,
        icon = icon,
        colorHex = colorHex,
        description = description,
        groupTag = groupTag,
        editLockMode = Metric.EditLockMode.valueOf(editLockMode),
        editGraceMinutes = editGraceMinutes,
        isArchived = isArchived,
    )

    private fun Metric.toEntity() = MetricEntity(
        id = id,
        name = name,
        inputType = inputType.name,
        surveyId = surveyId,
        config = config,
        unit = unit,
        icon = icon,
        colorHex = colorHex,
        description = description,
        groupTag = groupTag,
        editLockMode = editLockMode.name,
        editGraceMinutes = editGraceMinutes,
        isArchived = isArchived,
    )

    private fun MetricEntryEntity.toDomain() = MetricEntry(
        id = id,
        metricId = metricId,
        timestamp = timestamp,
        valueNumeric = valueNumeric,
        valueInt = valueInt,
        valueBool = valueBool,
        valueText = valueText,
        note = note,
        editLockedAt = editLockedAt,
    )

    private fun MetricEntry.toEntity() = MetricEntryEntity(
        id = id,
        metricId = metricId,
        timestamp = timestamp,
        valueNumeric = valueNumeric,
        valueInt = valueInt,
        valueBool = valueBool,
        valueText = valueText,
        note = note,
        editLockedAt = editLockedAt,
    )
}
