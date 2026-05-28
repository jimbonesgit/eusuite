package com.eumeter.app.domain.repository

import kotlinx.coroutines.flow.Flow

interface TagRepository {
    fun observeAll(): Flow<List<String>>
    suspend fun insert(name: String)
    suspend fun deleteByName(name: String)
    suspend fun rename(oldName: String, newName: String)
}
