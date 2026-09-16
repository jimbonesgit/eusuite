package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnotationDao {

    @Insert
    suspend fun insert(annotation: AnnotationEntity): Long

    @Update
    suspend fun update(annotation: AnnotationEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    @Query("SELECT * FROM annotations WHERE entryKind = :kind AND entryId = :entryId")
    suspend fun getFor(kind: String, entryId: Long): AnnotationEntity?

    @Query("SELECT * FROM annotations WHERE deletedAt IS NULL")
    fun observeAll(): Flow<List<AnnotationEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM annotations")
    suspend fun getAllForBackup(): List<AnnotationEntity>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM annotations WHERE updatedAt > :stamp")
    suspend fun newerThan(stamp: Long): List<AnnotationEntity>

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
                // updatedAt from the HLC, never the wall clock: a stamp
                // below the journal watermark (a clock step back, or a
                // desktop whose clock runs ahead) never left this phone.
                insert(AnnotationEntity(
                    entryKind = kind, entryId = entryId,
                    text = trimmed, tags = tags,
                    createdAt = now, updatedAt = SyncStamp.now(),
                ))
            trimmed.isEmpty() && tags == null -> {
                recordHistory(historyRowFor(existing.uid, "annotations", existing.toHistoryJson()))
                update(existing.copy(
                    deletedAt = now, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId,
                ))
            }
            existing.text == trimmed && existing.tags == tags && existing.deletedAt == null -> Unit
            else -> {
                recordHistory(historyRowFor(existing.uid, "annotations", existing.toHistoryJson()))
                update(existing.copy(
                    text = trimmed, tags = tags, deletedAt = null,
                    updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId,
                ))
            }
        }
    }
}
