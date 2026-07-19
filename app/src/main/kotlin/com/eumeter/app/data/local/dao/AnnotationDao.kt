package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.AnnotationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnotationDao {

    @Insert
    suspend fun insert(annotation: AnnotationEntity): Long

    @Update
    suspend fun update(annotation: AnnotationEntity)

    @Query("SELECT * FROM annotations WHERE entryKind = :kind AND entryId = :entryId")
    suspend fun getFor(kind: String, entryId: Long): AnnotationEntity?

    @Query("SELECT * FROM annotations WHERE deletedAt IS NULL")
    fun observeAll(): Flow<List<AnnotationEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM annotations")
    suspend fun getAllForBackup(): List<AnnotationEntity>

    /**
     * Upsert semantics for the one-annotation-per-entry rule. Blank [text]
     * soft-deletes (the trace stays); non-blank text on a tombstoned row
     * revives it.
     */
    @Transaction
    suspend fun setFor(kind: String, entryId: Long, text: String, tags: String?, now: Long) {
        val trimmed  = text.trim()
        val existing = getFor(kind, entryId)
        when {
            existing == null && trimmed.isEmpty() && tags == null -> Unit
            existing == null ->
                insert(AnnotationEntity(
                    entryKind = kind, entryId = entryId,
                    text = trimmed, tags = tags,
                    createdAt = now, updatedAt = now,
                ))
            trimmed.isEmpty() && tags == null ->
                update(existing.copy(deletedAt = now, updatedAt = now))
            else ->
                update(existing.copy(text = trimmed, tags = tags, updatedAt = now, deletedAt = null))
        }
    }
}
