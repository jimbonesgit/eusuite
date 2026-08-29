package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One tag in the user's vocabulary.
 *
 * A tag is an ordinary synced row like every other table: it carries the
 * uid / updatedAt / writerId triple, so the merge engine settles it by
 * identity and a rename or deletion made on one device reaches the others.
 *
 * It did NOT until v35. `tag_list` was the one table left out of the
 * stage-1 sync migration, so its rows exported as bare {id, name} and
 * every other device had to guess: uid-keyed stores dropped them outright,
 * and the only way a tag travelled at all was the phone re-harvesting tag
 * NAMES off the CSVs on other rows. That made deletes and renames
 * impossible to propagate — a deleted tag came back on the next sync.
 */
@Entity(tableName = "tag_list")
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Soft-delete tombstone. A deleted tag has to STAY deleted across a
     *  sync, which needs a row that says so — removing it outright would
     *  read as "this device simply hasn't heard of it yet". */
    val deletedAt: Long? = null,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
