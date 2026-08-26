package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.eumeter.app.data.local.entity.SyncHistoryEntity

/**
 * Sync-engine bookkeeping: the superseded-version history
 * (SYNC_ENGINE_SPEC.md §4a) and the startup seed for the HLC-lite clock.
 */
@Dao
interface SyncDao {

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    @Query("SELECT COUNT(*) FROM sync_history")
    suspend fun historyCount(): Int

    @Query("SELECT * FROM sync_history WHERE uid = :uid ORDER BY recordedAt DESC")
    suspend fun historyFor(uid: String): List<SyncHistoryEntity>

    /**
     * Largest updatedAt stamp anywhere in the record — seeds SyncStamp at app
     * start so HLC-lite monotonicity survives process death even if the wall
     * clock moved backwards meanwhile.
     */
    @Query(
        """
        SELECT MAX(m) FROM (
            SELECT MAX(updatedAt) AS m FROM pulses
            UNION ALL SELECT MAX(updatedAt) FROM notes
            UNION ALL SELECT MAX(updatedAt) FROM hues
            UNION ALL SELECT MAX(updatedAt) FROM audio_recordings
            UNION ALL SELECT MAX(updatedAt) FROM metrics
            UNION ALL SELECT MAX(updatedAt) FROM metric_entries
            UNION ALL SELECT MAX(updatedAt) FROM surveys
            UNION ALL SELECT MAX(updatedAt) FROM questions
            UNION ALL SELECT MAX(updatedAt) FROM survey_responses
            UNION ALL SELECT MAX(updatedAt) FROM answers
            UNION ALL SELECT MAX(updatedAt) FROM survey_versions
            UNION ALL SELECT MAX(updatedAt) FROM rooms
            UNION ALL SELECT MAX(updatedAt) FROM room_sessions
            UNION ALL SELECT MAX(updatedAt) FROM annotations
            UNION ALL SELECT MAX(updatedAt) FROM metric_goal_expr_history
            UNION ALL SELECT MAX(updatedAt) FROM panel_goal_expr_history
            UNION ALL SELECT MAX(recordedAt) FROM sync_history
        )
        """,
    )
    suspend fun maxKnownStamp(): Long?
}
