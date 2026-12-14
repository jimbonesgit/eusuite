package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.GoalExprHistoryDao
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import com.eumeter.app.data.local.entity.asEntry
import com.eumeter.app.data.local.entity.asEntries
import org.json.JSONObject
import javax.inject.Inject

class MetricRepositoryImpl @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val metricDao: MetricDao,
    private val entryDao: MetricEntryDao,
    private val phoneUseDao: com.eumeter.app.data.local.dao.PhoneUseDao,
    private val goalExprHistoryDao: GoalExprHistoryDao,
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
    private val panelDao: com.eumeter.app.data.local.dao.PanelDao,
    private val drawerDao: com.eumeter.app.data.local.dao.DrawerDao,
) : MetricRepository {

    /**
     * THE METRICS OF DELETED ROOMS, by id. A deleted room keeps its content
     * tied to it (James, 2026-12-14: "tied to dead room and restorable"):
     * the rows stay, with their tiles inside the room, and are in the
     * room's record and folder. They are not general: [observeActive] and
     * [observeAll], which every list, picker, search and engine (alarms,
     * reminders, timers, resets, reports) reads, leave them out until the
     * room is restored, when they are back at once. Nobody without a
     * deleted room pays for this: the set is then empty without a query.
     */
    private val deadRoomMetricIds: Flow<Set<Long>> = roomDao.observeAllRooms()
        .map { all -> all.any { it.deletedAt != null } }
        .distinctUntilChanged()
        .flatMapLatest { anyDead ->
            if (!anyDead) kotlinx.coroutines.flow.flowOf(emptySet())
            else kotlinx.coroutines.flow.combine(
                roomDao.observeAllRooms(), panelDao.observeAll(), panelDao.observeAllPanelMetrics(),
                drawerDao.observeLive(), metricDao.observeAll(),
            ) { rooms, panels, joins, drawers, metrics ->
                com.eumeter.app.domain.usecase.RoomSyncSupport.deadOwnedMetricIds(panels, joins, metrics, rooms, drawers)
            }
        }
        .distinctUntilChanged()

    private fun Flow<List<MetricEntity>>.withoutDeletedRooms(): Flow<List<MetricEntity>> =
        kotlinx.coroutines.flow.combine(this, deadRoomMetricIds) { list, dead ->
            if (dead.isEmpty()) list else list.filter { it.id !in dead }
        }


    override fun observeActive(): Flow<List<Metric>> =
        metricDao.observeActive().withoutDeletedRooms().map { list -> list.map { it.toDomain() } }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    override fun observeAll(): Flow<List<Metric>> =
        metricDao.observeAll().withoutDeletedRooms().map { list -> list.map { it.toDomain() } }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    override fun observeAllEntries(): Flow<List<MetricEntry>> =
        entryDao.observeAll().map { list -> list.map { it.toDomain() } }
            // Full-table row mapping — never on the collector's (main) thread.
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    // A PHONE-USE metric's entries are its events, from their own table
    // (PhoneUseFormat); every other metric's are its rows.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observeEntriesForMetric(metricId: Long): Flow<List<MetricEntry>> =
        kotlinx.coroutines.flow.flow { emit(metricDao.getById(metricId)?.config) }
            .flatMapLatest { config ->
                val key = com.eumeter.app.domain.sync.PhoneUseFormat.keyOf(config)
                // A FAMILY USE metric (messages-use, weather-use): read from its app as it is shown, each minute.
                val family = com.eumeter.app.domain.usecase.FamilyUseLive.keyOf(config)
                if (key != null) phoneUseDao.observeFor(key.kind, key.pkg)
                    .map { rows -> rows.flatMap { r -> r.asEntries(metricId, config) } }
                else if (family != null) kotlinx.coroutines.flow.flow {
                    while (true) {
                        emit(com.eumeter.app.domain.usecase.FamilyUseLive.entries(family.first,
                            // the metric's whole history, as every other metric's page has (it was the last fortnight: 2026-12-08)
                            com.eumeter.app.domain.usecase.FamilyUseLive.recent(context, family.first, since = 0L), family.second, metricId))
                        kotlinx.coroutines.delay(60_000L)
                    }
                }.flowOn(kotlinx.coroutines.Dispatchers.IO)
                else entryDao.observeForMetric(metricId).map { list -> list.map { it.toDomain() } }
            }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    override fun observeEntriesForSession(sessionId: Long): Flow<List<MetricEntry>> =
        entryDao.observeForSession(sessionId).map { list -> list.map { it.toDomain() } }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    override fun observeAllEntriesLite(): Flow<List<MetricEntry>> =
        entryDao.observeAllLite().map { list -> list.map { it.toDomain() } }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    override suspend fun getEntriesByIds(ids: List<Long>): List<MetricEntry> =
        ids.chunked(500).flatMap { chunk -> entryDao.getByIds(chunk).map { it.toDomain() } }

    override fun observeEntriesChanged(): Flow<Long?> = entryDao.observeLastChange()

    // Explicit nulls for the zone fields: MetricEntry's defaults look the
    // zone up per construction, and this runs once per row of the table.
    private fun com.eumeter.app.data.local.entity.MetricEntryLite.toDomain() = MetricEntry(
        id = id,
        metricId = metricId,
        timestamp = timestamp,
        valueNumeric = valueNumeric,
        valueInt = valueInt,
        valueBool = valueBool,
        valueText = valueText,
        isSummary = isSummary,
        isReset = isReset,
        isBackfill = isBackfill,
        sessionId = sessionId,
        tzOffsetMin = null,
        tzId = null,
    )

    override suspend fun getMetricById(id: Long): Metric? =
        metricDao.getById(id)?.toDomain()

    override suspend fun getMetricByName(name: String): Metric? =
        metricDao.getByName(name)?.toDomain()

    override suspend fun getMetricBySurveyId(surveyId: Long): Metric? =
        metricDao.getBySurveyId(surveyId)?.toDomain()

    override suspend fun insertMetric(metric: Metric): Long {
        val ts     = metric.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        val event  = """{"event":"CREATED","timestamp":$ts}"""
        val entity = metric.toEntity().copy(lifecycleLog = "[$event]")
        val newId = metricDao.insert(entity)
        // Record initial goalExpr in history if present.
        val exprJson = goalExprJsonFrom(metric.config)
        if (exprJson != null) {
            goalExprHistoryDao.insertMetricHistory(
                MetricGoalExprHistoryEntity(
                    metricId      = newId,
                    exprJson      = exprJson,
                    effectiveFrom = ts,
                )
            )
        }
        return newId
    }

    override suspend fun updateMetric(metric: Metric) {
        val existing = metricDao.getById(metric.id)
        // Write a history entry when goalExpr is introduced or changed.
        val oldExprJson = goalExprJsonFrom(existing?.config)
        val newExprJson = goalExprJsonFrom(metric.config)
        if (newExprJson != null && newExprJson != oldExprJson) {
            goalExprHistoryDao.insertMetricHistory(
                MetricGoalExprHistoryEntity(
                    metricId      = metric.id,
                    exprJson      = newExprJson,
                    effectiveFrom = System.currentTimeMillis(),
                )
            )
        }
        // Identity-field policy for EVERY update: prefer what the caller
        // passed when it's meaningful (so e.g. an appended TYPE_CHANGED event
        // actually persists), fall back to the stored row otherwise — and the
        // tombstone can NEVER be cleared by an update (only restore() may).
        metricDao.update(metric.toEntity().copy(
            createdAt    = metric.createdAt.takeIf { it > 0L } ?: existing?.createdAt ?: 0L,
            lifecycleLog = metric.lifecycleLog ?: existing?.lifecycleLog,
            deletedAt    = existing?.deletedAt,
        ))
    }

    override suspend fun setArchived(id: Long, archived: Boolean) {
        val entity = metricDao.getById(id) ?: return
        val event = """{"event":"${if (archived) "ARCHIVED" else "UNARCHIVED"}","timestamp":${System.currentTimeMillis()}}"""
        val existing = entity.lifecycleLog
        val newLog = when {
            existing.isNullOrBlank() || existing == "[]" -> "[$event]"
            else -> "${existing.dropLast(1)},$event]"
        }
        metricDao.update(entity.copy(isArchived = archived, lifecycleLog = newLog))
    }

    override suspend fun deleteMetric(id: Long) {
        val now = System.currentTimeMillis()
        entryDao.deleteAllForMetric(id, now)
        metricDao.softDelete(id, now)
    }

    override suspend fun getEntryByUid(uid: String): MetricEntry? =
        entryDao.getByUid(uid)?.toDomain()

    override suspend fun getEntryByUidIncludingDeleted(uid: String): MetricEntry? =
        entryDao.getByUidAny(uid)?.toDomain()

    override suspend fun getMetricUid(id: Long): String? =
        metricDao.getUid(id)

    override suspend fun getMetricUids(): Map<Long, String> =
        metricDao.idUids().associate { it.id to it.uid }

    override suspend fun insertEntry(entry: MetricEntry): Long =
        entryDao.insert(entry.toEntity())

    override suspend fun insertEntries(entries: List<MetricEntry>) =
        entryDao.insertAll(entries.map { it.toEntity() })

    override suspend fun updateEntry(entry: MetricEntry) {
        // The domain model carries no tombstone — an update must never
        // resurrect a soft-deleted row by defaulting deletedAt to null.
        val existing = entryDao.getById(entry.id)
        entryDao.update(entry.toEntity().copy(deletedAt = existing?.deletedAt))
    }

    override suspend fun deleteEntry(entry: MetricEntry) =
        entryDao.softDelete(entry.id, System.currentTimeMillis())

    override suspend fun restoreEntry(id: Long) =
        entryDao.restore(id)

    override suspend fun getEntryById(id: Long): MetricEntry? =
        entryDao.getById(id)?.toDomain()

    override suspend fun getLatestEntry(metricId: Long): MetricEntry? =
        entryDao.getLatestForMetric(metricId)?.toDomain()

    override suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long): List<MetricEntry> =
        entryDao.getRawEntriesInRange(metricId, startMs, endMs).map { it.toDomain() }

    override suspend fun getResetTimestamps(metricId: Long): List<Long> =
        entryDao.getResetTimestamps(metricId)

    override suspend fun getLatestVersionTimestamp(metricId: Long): Long? =
        entryDao.getLatestVersionTimestamp(metricId)

    override suspend fun getVersionMetasFrom(metricId: Long, startMs: Long): List<com.eumeter.app.domain.model.VersionMeta> =
        entryDao.getVersionMetasFrom(metricId, startMs).map {
            com.eumeter.app.domain.model.VersionMeta(it.uid, it.basedOnUids, it.timestamp, it.writerId, it.updatedAt)
        }

    override suspend fun hasSummaryEntryInRange(metricId: Long, startMs: Long, endMs: Long): Boolean =
        entryDao.countSummaryEntriesInRange(metricId, startMs, endMs) > 0

    override suspend fun getOldestRawEntry(metricId: Long): MetricEntry? =
        entryDao.getOldestRawEntry(metricId)?.toDomain()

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
        // A row synced in from a NEWER build can carry a type this build
        // doesn't know. valueOf throwing here didn't fail one row — it took
        // down every metric flow that mapped past it (home, log, widget,
        // both engines): a bricked install for running last month's app.
        // An unknown type renders as plain text until the app updates.
        inputType = runCatching { Metric.InputType.valueOf(inputType) }
            .getOrDefault(Metric.InputType.STRING),
        surveyId = surveyId,
        config = config,
        unit = unit,
        icon = icon,
        completeColorHex = completeColorHex,
        incompleteColorHex = incompleteColorHex,
        description = description,
        groupTag = groupTag,
        tags = tags,
        editLockMode = Metric.EditLockMode.valueOf(editLockMode),
        editGraceMinutes = editGraceMinutes,
        isArchived = isArchived,
        createdAt = createdAt,
        lifecycleLog = lifecycleLog,
    )

    /** Returns the `goalExpr` object from a config JSON string as a canonical string, or null. */
    private fun goalExprJsonFrom(config: String?): String? = runCatching {
        val json = JSONObject(config ?: return null)
        json.optJSONObject("goalExpr")?.toString()
    }.getOrNull()

    private fun Metric.toEntity() = MetricEntity(
        id = id,
        name = name,
        inputType = inputType.name,
        surveyId = surveyId,
        config = config,
        unit = unit,
        icon = icon,
        completeColorHex = completeColorHex,
        incompleteColorHex = incompleteColorHex,
        description = description,
        groupTag = groupTag,
        tags = tags,
        editLockMode = editLockMode.name,
        editGraceMinutes = editGraceMinutes,
        isArchived = isArchived,
        createdAt = createdAt,
        lifecycleLog = lifecycleLog,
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
        isSummary = isSummary,
        isReset = isReset,
        isBackfill = isBackfill,
        tags = tags,
        sessionId = sessionId,
        tzOffsetMin = tzOffsetMin,
        tzId = tzId,
        uid = uid,
        basedOnUids = basedOnUids,
        writerId = writerId,
        updatedAt = updatedAt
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
        isSummary = isSummary,
        isReset = isReset,
        isBackfill = isBackfill,
        tags = tags,
        sessionId = sessionId,
        tzOffsetMin = tzOffsetMin,
        tzId = tzId,
        basedOnUids = basedOnUids,
        // A caller-pinned uid lets the note editor chain version ancestry
        // across its own saves; updates never mint anyway (the DAO wrapper
        // carries the stored row's uid).
        uid = uid ?: com.eumeter.app.domain.sync.SyncStamp.newUid(),
    )
}
