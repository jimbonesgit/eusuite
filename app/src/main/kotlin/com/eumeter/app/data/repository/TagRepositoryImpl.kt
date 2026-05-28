package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.local.entity.TagEntity
import com.eumeter.app.domain.repository.TagRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class TagRepositoryImpl @Inject constructor(
    private val tagDao: TagDao,
) : TagRepository {

    override fun observeAll(): Flow<List<String>> =
        tagDao.observeAll().map { list -> list.map { it.name } }

    override suspend fun insert(name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) tagDao.insert(TagEntity(name = trimmed))
    }

    override suspend fun deleteByName(name: String) {
        tagDao.deleteByName(name)
    }

    override suspend fun rename(oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) tagDao.renameTag(oldName, trimmed)
    }
}
