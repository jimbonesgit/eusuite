package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface MetricEntryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: MetricEntryEntity): Long

    /** Single-transaction batch — one Flow invalidation for the whole set. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<MetricEntryEntity>)

    @Update
    suspend fun updateRaw(entry: MetricEntryEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(entry: MetricEntryEntity) {
        val old = getById(entry.id) ?: return updateRaw(entry)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            entry.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "metric_entries", old.toHistoryJson()))
        updateRaw(entry.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("UPDATE metric_entries SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long, now: Long) =
        softDeleteRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    /** Clears a tombstone — the redo path of undo/delete. A stamped edit:
     *  an un-delete must be able to beat the tombstone in LWW. */
    @Query("UPDATE metric_entries SET deletedAt = NULL, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun restoreRaw(id: Long, stamp: Long, writer: String)

    suspend fun restore(id: Long) = restoreRaw(id, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE metric_entries SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE metricId = :metricId AND deletedAt IS NULL")
    suspend fun deleteAllForMetricRaw(metricId: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteAllForMetric(metricId: Long, now: Long) =
        deleteAllForMetricRaw(metricId, now, SyncStamp.now(), SyncStamp.writerId)

    @Query("SELECT * FROM metric_entries WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MetricEntryEntity>>

    /** ONE metric's live rows, newest first. Room still re-runs this on any
     *  write to the table, but it reads and maps that metric's rows alone —
     *  not every saved version of every note in the record. */
    @Query("SELECT * FROM metric_entries WHERE deletedAt IS NULL AND metricId = :metricId ORDER BY timestamp DESC")
    fun observeForMetric(metricId: Long): Flow<List<MetricEntryEntity>>

    /** One session's live rows: the session page reads these and nothing
     *  else, where it used to haul the whole table (docs/MEMORY_2026-12.md). */
    @Query("SELECT * FROM metric_entries WHERE deletedAt IS NULL AND sessionId = :sessionId ORDER BY timestamp DESC")
    fun observeForSession(sessionId: Long): Flow<List<MetricEntryEntity>>

    /**
     * What a room's sessions hold, without the writing: every row linked to one of them, and for the notes among
     * those also the versions and resets saved outside (an edit made after a session's end belongs to it, and a
     * submit divides it). The few texts a page shows come after, by [getByIds].
     */
    @Query(
        """
        SELECT e.id, e.metricId, e.timestamp, e.isReset, e.sessionId, e.uid, e.basedOnUids, m.inputType AS inputType,
               LENGTH(TRIM(COALESCE(e.valueText, ''), char(32, 9, 10, 13))) > 0 AS hasText
        FROM metric_entries e
        JOIN metrics m ON m.id = e.metricId
        WHERE e.deletedAt IS NULL AND e.isSummary = 0
          AND (e.sessionId IN (SELECT id FROM room_sessions WHERE roomId = :roomId AND deletedAt IS NULL)
               OR (m.inputType IN ('NOTE', 'TODO') AND e.metricId IN
                   (SELECT metricId FROM metric_entries WHERE sessionId IN (SELECT id FROM room_sessions WHERE roomId = :roomId AND deletedAt IS NULL))))
        """
    )
    suspend fun sessionMarks(roomId: Long): List<com.eumeter.app.data.local.entity.SessionMarkRow>

    /**
     * THE HOME PIPELINE'S VIEW OF THE TABLE. Every live row, but without the
     * writing: a standing note or to-do keeps every version it was ever
     * saved as, each a full copy of the text, and [observeAll] hauled all of
     * them through the heap on EVERY entry write — a 12 MB record's worth of
     * strings rebuilt each time a box was ticked, right as the home grid
     * recomposed (the freeze on leaving a room). The home needs the numbers,
     * flags and times of every row, and the TEXT of only the newest row per
     * metric ([getByIds] fetches those few afterwards). Short text values of
     * choice/text metrics stay: goals count them.
     */
    @Query(
        """
        SELECT e.id, e.metricId, e.timestamp, e.valueNumeric, e.valueInt, e.valueBool,
               CASE WHEN m.inputType IN ('NOTE', 'TODO') THEN NULL ELSE e.valueText END AS valueText,
               e.isSummary, e.isReset, e.isBackfill, e.sessionId
        FROM metric_entries e
        JOIN metrics m ON m.id = e.metricId
        WHERE e.deletedAt IS NULL
        ORDER BY e.timestamp DESC
        """
    )
    fun observeAllLite(): Flow<List<com.eumeter.app.data.local.entity.MetricEntryLite>>

    /** Full rows for a handful of ids — the newest row of each metric, after [observeAllLite]. */
    @Query("SELECT * FROM metric_entries WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<MetricEntryEntity>

    /** A cheap "something changed" signal: re-emits on any write, carries no rows. */
    @Query("SELECT MAX(updatedAt) FROM metric_entries")
    fun observeLastChange(): Flow<Long?>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM metric_entries ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<MetricEntryEntity>

    /** Session ids in use — a set of numbers, not the rows. */
    @Query("SELECT DISTINCT sessionId FROM metric_entries WHERE sessionId IS NOT NULL")
    suspend fun linkedSessionIds(): List<Long>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM metric_entries WHERE updatedAt > :stamp ORDER BY timestamp DESC")
    suspend fun newerThan(stamp: Long): List<MetricEntryEntity>

    @Query("SELECT * FROM metric_entries WHERE id = :id")
    suspend fun getById(id: Long): MetricEntryEntity?

    /** By sync identity — the reminder engine finds a firing's row this way
     *  (fire uids are derived, so both devices name the same row). */
    @Query("SELECT * FROM metric_entries WHERE uid = :uid AND deletedAt IS NULL LIMIT 1")
    suspend fun getByUid(uid: String): MetricEntryEntity?

    /** Tombstones included — for DERIVED uids (resets, reminder firings),
     *  which must never be minted a second time under a uid that already
     *  exists as a deleted row. */
    @Query("SELECT * FROM metric_entries WHERE uid = :uid LIMIT 1")
    suspend fun getByUidAny(uid: String): MetricEntryEntity?

    /** Every uid one metric holds, tombstones included — an importer asks
     *  "is this day already here" for thousands of derived uids at once,
     *  and uid has no index: one query, not a table scan per day. */
    @Query("SELECT uid FROM metric_entries WHERE metricId = :metricId")
    suspend fun uidsForMetricAny(metricId: Long): List<String>

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
        ORDER BY timestamp DESC, id DESC
        LIMIT 1
        """
    )
    // `, id DESC`: two rows written in the same millisecond (a note save
    // racing session-end's clean-slate reset) returned in scan order —
    // "latest" was a coin flip, and a reopened note showed text or blank
    // nondeterministically. Same-timestamp ties now break toward the row
    // written later.
    suspend fun getLatestForMetric(metricId: Long): MetricEntryEntity?

    /**
     * The newest live row of EACH metric in [ids], in one query — what a
     * cabinet search reads to look inside every note under a drawer
     * (FILING_CABINET_SPEC.md "Next: search"). Same tie-break as
     * [getLatestForMetric]. Callers chunk [ids] under SQLite's variable cap.
     */
    @Query(
        """
        SELECT * FROM metric_entries e
        WHERE e.metricId IN (:ids)
          AND e.deletedAt IS NULL
          AND e.id = (
            SELECT id FROM metric_entries
            WHERE metricId = e.metricId AND deletedAt IS NULL
            ORDER BY timestamp DESC, id DESC
            LIMIT 1
          )
        """
    )
    suspend fun getLatestForMetrics(ids: List<Long>): List<MetricEntryEntity>

    /**
     * When each metric was last USED: its newest row that somebody (or
     * something that happened) wrote. The clock's own rows, a period's reset
     * and its summary, are not use: counting them made a daily-reset metric
     * nobody ever touched read as used today (the widget chooser's order).
     */
    @Query(
        """
        SELECT metricId AS metricId, MAX(timestamp) AS at FROM metric_entries
        WHERE metricId IN (:ids) AND deletedAt IS NULL AND isReset = 0 AND isSummary = 0
        GROUP BY metricId
        """
    )
    suspend fun getLastUsedForMetrics(ids: List<Long>): List<LastUsed>

    data class LastUsed(val metricId: Long, val at: Long)

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE editLockedAt IS NULL
          AND deletedAt IS NULL
          AND timestamp < :graceCutoff
        """
    )
    suspend fun getUnlockedBefore(graceCutoff: Long): List<MetricEntryEntity>

    // A LOCK IS NOT AN EDIT. This used to restamp `updatedAt` and `writerId`
    // on every row it locked — and it locks EVERY unlocked row older than
    // the grace window, including note versions that arrived from another
    // device. Five minutes after a desktop version landed, the phone had
    // signed it as its own: the merge review then called the desktop's
    // text "this device" ("make sure devices actually reflect what they
    // claim to", Jim, 2026-10-09), and the bumped stamp could carry the
    // phone's stale copy over a concurrent edit elsewhere. The lock is a
    // local reading of the row's own age; every device computes it for
    // itself, so it travels nowhere and touches nothing but its own column.
    @Query("UPDATE metric_entries SET editLockedAt = :lockedAt WHERE id IN (:ids)")
    suspend fun lockEntries(ids: List<Long>, lockedAt: Long)

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isSummary = 0
          AND timestamp >= :startMs
          AND timestamp <= :endMs
        ORDER BY timestamp ASC
        """
    )
    suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long): List<MetricEntryEntity>

    /** The period boundaries alone — the stamps of this metric's reset
     *  rows, no text. What the standing-note editor needs to find the
     *  current period without loading every version ever written. */
    @Query(
        """
        SELECT timestamp FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isReset = 1
        """
    )
    suspend fun getResetTimestamps(metricId: Long): List<Long>

    /** The stamp of the newest version row (not a reset, not a summary) —
     *  one number, so the editor can scope its history load. */
    @Query(
        """
        SELECT MAX(timestamp) FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isReset = 0
          AND isSummary = 0
        """
    )
    suspend fun getLatestVersionTimestamp(metricId: Long): Long?

    /** Version rows from [startMs] on, WITHOUT their text — the graph's
     *  columns only. A note's history is read whole for its shape, never
     *  for its words. */
    @Query(
        """
        SELECT uid, basedOnUids, timestamp, writerId, updatedAt FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isReset = 0
          AND isSummary = 0
          AND timestamp >= :startMs
        ORDER BY timestamp ASC
        """
    )
    suspend fun getVersionMetasFrom(metricId: Long, startMs: Long): List<VersionMetaRow>

    @Query(
        """
        SELECT COUNT(*) FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isSummary = 1
          AND timestamp >= :startMs
          AND timestamp <= :endMs
        """
    )
    suspend fun countSummaryEntriesInRange(metricId: Long, startMs: Long, endMs: Long): Int

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
          AND isSummary = 0
        ORDER BY timestamp ASC
        LIMIT 1
        """
    )
    suspend fun getOldestRawEntry(metricId: Long): MetricEntryEntity?

    @Query("SELECT COUNT(*) FROM metric_entries WHERE metricId = :metricId AND deletedAt IS NULL")
    suspend fun countAllForMetric(metricId: Long): Int
}

/** Room projection for [MetricEntryDao.getVersionMetasFrom]. */
data class VersionMetaRow(
    val uid: String,
    val basedOnUids: String?,
    val timestamp: Long,
    val writerId: String,
    val updatedAt: Long,
)
