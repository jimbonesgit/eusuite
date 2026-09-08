package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

/** Drawers and cabinets — every write stamped, every delete a tombstone. */
@Dao
interface DrawerDao {

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRaw(drawer: DrawerEntity): Long

    suspend fun insert(drawer: DrawerEntity): Long =
        insertRaw(drawer.copy(updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))

    @Update
    suspend fun updateRaw(drawer: DrawerEntity)

    /** Sync-ingestion write: foreign stamps applied verbatim, never restamped. */
    @Update
    suspend fun updateFromSync(drawer: DrawerEntity)

    /** THE drawer update path — uid carry, stamps, history, no-op skip. */
    @Transaction
    suspend fun update(drawer: DrawerEntity) {
        val old = getById(drawer.id) ?: return updateRaw(drawer)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            drawer.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "drawers", old.toHistoryJson()))
        updateRaw(drawer.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("SELECT * FROM drawers WHERE id = :id")
    suspend fun getById(id: Long): DrawerEntity?

    @Query("SELECT * FROM drawers WHERE uid = :uid LIMIT 1")
    suspend fun getByUid(uid: String): DrawerEntity?

    @Query("SELECT * FROM drawers WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeLive(): Flow<List<DrawerEntity>>

    @Query("SELECT * FROM drawers WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    suspend fun getLive(): List<DrawerEntity>

    /** Includes tombstoned rows — backup export only, so deletions travel. */
    @Query("SELECT * FROM drawers ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllForBackup(): List<DrawerEntity>

    @Query("UPDATE drawers SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long) =
        softDeleteRaw(id, System.currentTimeMillis(), SyncStamp.now(), SyncStamp.writerId)
}
