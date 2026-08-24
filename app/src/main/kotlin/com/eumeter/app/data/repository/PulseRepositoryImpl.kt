package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.PulseRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class PulseRepositoryImpl @Inject constructor(
    private val dao: PulseDao,
) : PulseRepository {

    override fun observeAll(): Flow<List<Pulse>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: Long): Pulse? =
        dao.getById(id)?.toDomain()

    override suspend fun insert(pulse: Pulse): Long =
        dao.insert(pulse.toEntity())

    override suspend fun update(pulse: Pulse) {
        // Domain Pulse carries no tombstone — never resurrect on update.
        val existing = dao.getById(pulse.id)
        dao.update(pulse.toEntity().copy(deletedAt = existing?.deletedAt, tzOffsetMin = existing?.tzOffsetMin, tzId = existing?.tzId))
    }

    override suspend fun delete(pulse: Pulse) =
        dao.softDelete(pulse.id, System.currentTimeMillis())

    override suspend fun enforceLocks(nowEpochMillis: Long, graceWindowMillis: Long) {
        val cutoff = nowEpochMillis - graceWindowMillis
        val unlocked = dao.getUnlockedBefore(cutoff)
        if (unlocked.isNotEmpty()) {
            dao.lockEntries(unlocked.map { it.id }, nowEpochMillis)
        }
    }

    private fun PulseEntity.toDomain() = Pulse(
        id = id,
        score = score,
        timestamp = timestamp,
        editLockedAt = editLockedAt,
        note = note,
        tags = tags,    sessionId = sessionId,
        roomId = roomId, inRoomOnly = inRoomOnly,
    )

    private fun Pulse.toEntity() = PulseEntity(
        id = id,
        score = score,
        timestamp = timestamp,
        editLockedAt = editLockedAt,
        note = note,
        tags = tags,    sessionId = sessionId,
        roomId = roomId, inRoomOnly = inRoomOnly,
    )
}
