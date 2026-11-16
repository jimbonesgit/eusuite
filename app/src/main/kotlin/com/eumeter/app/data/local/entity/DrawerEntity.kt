package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A DRAWER of the filing cabinet (FILING_CABINET_SPEC.md §3): a folder of
 * standing notes. A row with no [parentUid] is a CABINET — the top-level
 * file system of a record — and only cabinets carry [roomUid] (the room
 * they are in; null = home). Drawers nest through [parentUid].
 *
 * A note is filed by the `drawerUid` in its metric config; a note's record
 * is its drawer's record, so a cabinet's room decides where every note
 * beneath it lives on disk and in sync. Paths are never stored — they are
 * derived by walking parents — so a rename or a move is one row edit and
 * every reference (panels, doors) stays valid.
 *
 * References are UIDs, never local ids: parent and child rows arrive from
 * sync in arbitrary order, and a uid needs no resolution pass.
 */
@Entity(
    tableName = "drawers",
    indices = [Index("parentUid"), Index("roomUid"), Index("uid")],
)
data class DrawerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val parentUid: String? = null,
    val roomUid: String? = null,
    val createdAt: Long,
    val deletedAt: Long? = null,
    /** Sync: stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version. */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
    /**
     * A FOLDER SHOWN IN THIS CABINET (James, 2026-11-13: "both cabinets and
     * rooms should be navigable within the eufiles system … adding a field to
     * cabinets in the synced record is fine"): JSON `{deviceId, folderUid,
     * name}` naming one of eufiles' tracked folders (any device). The cabinet
     * then lists that folder's files from eufiles' folder lists; eumeter
     * never touches the files themselves. Null = no folder. Travels with the
     * row, so a room's cabinet keeps its link in the room's own record.
     */
    val folderLink: String? = null,
) {
    val isCabinet: Boolean get() = parentUid == null
}
