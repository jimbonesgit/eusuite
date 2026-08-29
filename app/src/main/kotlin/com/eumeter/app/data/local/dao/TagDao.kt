package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.TagEntity
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

/**
 * The tag vocabulary.
 *
 * Every write goes through a stamped path, exactly like the other tables:
 * a tag is a synced row, so a rename or deletion made here has to travel.
 * Before v35 this DAO deleted rows outright and renamed by NAME, neither of
 * which can survive a sync — the row simply reappeared from the other
 * device's copy on the next merge.
 */
@Dao
interface TagDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRaw(tag: TagEntity): Long

    suspend fun insert(tag: TagEntity): Long =
        insertRaw(tag.copy(updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))

    @Update
    suspend fun updateRaw(tag: TagEntity)

    /** Sync-ingestion write: foreign stamps applied verbatim, never restamped. */
    @Update
    suspend fun updateFromSync(tag: TagEntity)

    @Query("SELECT * FROM tag_list WHERE id = :id")
    suspend fun getById(id: Long): TagEntity?

    @Query("SELECT * FROM tag_list WHERE uid = :uid")
    suspend fun getByUid(uid: String): TagEntity?

    @Query("SELECT * FROM tag_list WHERE deletedAt IS NULL AND name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): TagEntity?

    /** Tombstoned rows included — so re-adding a deleted name revives THAT
     *  row rather than minting a second identity for the same tag. */
    @Query("SELECT * FROM tag_list WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByNameIncludingDeleted(name: String): TagEntity?

    @Query(
        """UPDATE tag_list SET deletedAt = NULL, name = :name,
           updatedAt = :stamp, writerId = :writer WHERE id = :id""",
    )
    suspend fun restoreRaw(id: Long, name: String, stamp: Long, writer: String)

    suspend fun restore(id: Long, name: String) =
        restoreRaw(id, name, SyncStamp.now(), SyncStamp.writerId)

    /**
     * Rename in place. The row KEEPS its uid, so the other device sees one
     * tag whose name changed rather than a deletion plus an addition —
     * which is what the old rename-by-name did, and why a rename could not
     * be told apart from someone else deleting the tag.
     */
    @Transaction
    suspend fun rename(id: Long, newName: String) {
        val old = getById(id) ?: return
        if (old.name == newName) return
        updateRaw(
            old.copy(
                name = newName,
                updatedAt = SyncStamp.now(),
                writerId = SyncStamp.writerId,
            ),
        )
    }

    /** Soft delete — the tombstone is what makes the deletion travel. */
    @Query("UPDATE tag_list SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun deleteByIdRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteById(id: Long) =
        deleteByIdRaw(id, System.currentTimeMillis(), SyncStamp.now(), SyncStamp.writerId)

    @Transaction
    suspend fun deleteByName(name: String) {
        findByName(name)?.let { deleteById(it.id) }
    }

    @Query("SELECT * FROM tag_list WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TagEntity>>

    /** Includes tombstoned rows — backup export only, so deletions travel. */
    @Query("SELECT * FROM tag_list ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllForBackup(): List<TagEntity>
}
