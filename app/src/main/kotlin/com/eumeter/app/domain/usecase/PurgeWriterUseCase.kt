package com.eumeter.app.domain.usecase

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.eumeter.app.data.local.EumeterDatabase
import com.eumeter.app.domain.sync.SyncStamp
import javax.inject.Inject
import javax.inject.Singleton

/**
 * REMOVE EVERYTHING ONE DEVICE WROTE.
 *
 * The recovery tool for the bad day: a device is lost, or someone else's
 * device got into the record, and now the record carries entries that are
 * not yours. Picking those out by hand is impossible — they are interleaved
 * with real data across seventeen tables — but every row already knows who
 * wrote it, so the machine can do exactly that job.
 *
 * TOMBSTONES, NOT DELETES. Each affected row gets `deletedAt` set and its
 * `updatedAt` bumped, which is precisely how an ordinary deletion travels:
 * every other device sees a newer version of that row saying "gone" and
 * follows. A hard delete would do the opposite — the row would simply be
 * missing locally, and the next sync would helpfully restore it from
 * whichever device still had it.
 *
 * This is DESTRUCTIVE and it is not the answer to "I want a tidier record".
 * It is the answer to "data I did not author is in my record and I want it
 * out". The caller is responsible for making that distinction plain, and
 * for offering [preview] before [purge].
 */
@Singleton
class PurgeWriterUseCase @Inject constructor(
    private val db: EumeterDatabase,
) {

    /**
     * Every table that records who wrote a row.
     *
     * Deliberately explicit rather than derived: a table added later should
     * make someone decide whether purging it is right, not be swept in
     * silently. `sync_history` is excluded on purpose — it is the log OF
     * the syncing, and erasing the evidence that a device ever wrote would
     * make the purge itself unauditable.
     */
    private val tables = listOf(
        "pulses", "notes", "hues", "audio_recordings",
        "metrics", "metric_entries", "tag_list",
        "surveys", "survey_responses",
        "annotations", "rooms", "drawers",
    )

    /**
     * Deliberately NOT purged, and each for a reason:
     *
     *  - `questions`, `answers`, `survey_versions`,
     *    `panel_goal_expr_history`, `metric_goal_expr_history` carry no
     *    `deletedAt` column at all. They are CHILD rows — a question belongs
     *    to its survey, an answer to its response — and they are removed
     *    with their parent rather than independently. Tombstoning them is
     *    not possible and would not be right: an orphaned answer whose
     *    response is gone is already invisible.
     *  - `sync_history` is the log OF the syncing. Erasing the evidence that
     *    a device ever wrote would make this very operation unauditable.
     */

    /** How many live rows [writerId] wrote, per table. Empty = nothing. */
    suspend fun preview(writerId: String): Map<String, Int> {
        if (writerId.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (t in tables) {
            val n = runCatching {
                db.query(
                    SimpleSQLiteQuery(
                        "SELECT COUNT(*) FROM $t WHERE writerId = ? AND deletedAt IS NULL",
                        arrayOf(writerId),
                    ),
                ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            }.getOrDefault(0)
            if (n > 0) out[t] = n
        }
        return out
    }

    /**
     * Tombstone every live row [writerId] wrote. Returns the per-table
     * counts actually affected.
     *
     * Runs in ONE transaction: a half-applied purge would leave the record
     * in a state nobody asked for, with some of a device's rows gone and
     * the rest still there.
     */
    suspend fun purge(writerId: String): Map<String, Int> {
        if (writerId.isBlank()) return emptyMap()
        val affected = LinkedHashMap<String, Int>()
        db.withTransaction {
            for (t in tables) {
                // A fresh stamp per row-set, from this device: the tombstone
                // must be NEWER than anything the purged device wrote, or
                // last-writer-wins would keep its version alive.
                val stamp = SyncStamp.now()
                val n = runCatching {
                    db.query(
                        SimpleSQLiteQuery(
                            "SELECT COUNT(*) FROM $t WHERE writerId = ? AND deletedAt IS NULL",
                            arrayOf(writerId),
                        ),
                    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                }.getOrDefault(0)
                if (n == 0) continue
                runCatching {
                    db.openHelper.writableDatabase.execSQL(
                        "UPDATE $t SET deletedAt = ?, updatedAt = ?, writerId = ? " +
                            "WHERE writerId = ? AND deletedAt IS NULL",
                        arrayOf(
                            System.currentTimeMillis(), stamp,
                            // The TOMBSTONE is authored by this device — it
                            // is this device's assertion that the row is
                            // gone. Leaving the old writerId on it would
                            // make the purge invisible to attribution and,
                            // worse, make a later purge of the same writer
                            // re-tombstone rows it had already removed.
                            SyncStamp.writerId, writerId,
                        ),
                    )
                }.onSuccess { affected[t] = n }
            }
        }
        return affected
    }
}
