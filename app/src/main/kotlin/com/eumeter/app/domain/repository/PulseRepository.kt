package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Pulse
import kotlinx.coroutines.flow.Flow

interface PulseRepository {
    fun observeAll(): Flow<List<Pulse>>
    fun observeSince(fromEpochMillis: Long): Flow<List<Pulse>>
    suspend fun getById(id: Long): Pulse?
    suspend fun insert(pulse: Pulse): Long
    suspend fun update(pulse: Pulse)
    suspend fun delete(pulse: Pulse)
    suspend fun enforceLocks(nowEpochMillis: Long, graceWindowMillis: Long)
}
