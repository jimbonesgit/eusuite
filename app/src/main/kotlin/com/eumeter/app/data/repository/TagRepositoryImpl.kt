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
        if (trimmed.isEmpty()) return
        // A name the user previously DELETED comes back by lifting its
        // tombstone rather than as a second row, so the two devices do not
        // end up holding one tag under two identities.
        val existing = tagDao.findByNameIncludingDeleted(trimmed)
        if (existing == null) {
            tagDao.insert(TagEntity(name = trimmed))
        } else if (existing.deletedAt != null) {
            tagDao.restore(existing.id, trimmed)
        }
    }

    override suspend fun deleteByName(name: String) {
        tagDao.deleteByName(name)
    }

    override suspend fun rename(oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        // Rename the ROW, keeping its uid: the other device then sees one
        // tag whose name changed. Renaming by name (the old behaviour) read
        // as a delete plus an add, which no merge could tell from someone
        // else having deleted the tag.
        val row = tagDao.findByName(oldName) ?: return
        tagDao.rename(row.id, trimmed)
    }
}
