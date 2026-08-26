package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "audio_recordings")
data class AudioEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val filePath: String,
    val durationMs: Long,
    val timestamp: Long,
    val tags: String? = null,
    /** Optional text note attached to this recording. Stored directly on the entity;
     *  never duplicated into the notes table. */
    val text: String? = null,
    /** Soft-delete tombstone: set when the user deletes this record; deleted records stay in the DB and backup but are excluded from all UI/analysis queries. */
    val deletedAt: Long? = null,
    /** UTC offset (minutes) of the place this was recorded — stamped at
     *  capture by the constructor default; preserved on every update. */
    val tzOffsetMin: Int? = com.eumeter.app.domain.currentTzOffsetMin(),
    /** IANA zone id at capture ("Asia/Tokyo") — lets displays name the zone
     *  ("JST") exactly instead of showing offset arithmetic. */
    val tzId: String? = com.eumeter.app.domain.currentTzId(),
    /** Room session this capture belongs to — stamped only when the room's
     *  "keep captures in this room" toggle is on; null = the general stream. */
    val sessionId: Long? = null,
    /** Room this capture belongs to — INDEPENDENT of sessions, so free-mode
     *  rooms keep captures too. Null = general stream only. */
    val roomId: Long? = null,
    /** True = lives ONLY in its room. False with roomId set = "both": kept
     *  in the room AND visible in the general streams. */
    val inRoomOnly: Boolean = false,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
