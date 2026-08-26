package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The kinds of observation an annotation can attach to. Stored as the enum
 * name string; one registry serves every entry table.
 */
enum class AnnotatedKind { PULSE, HUE, NOTE, AUDIO, METRIC_ENTRY, SURVEY_RESPONSE, ROOM_SESSION }

/**
 * The ANNOTATION REGISTRY — open-ended notes attachable to ANY observation,
 * of any kind, at any time (never gated by edit locks or grace windows).
 *
 * Distinct from two other systems it must never be confused with:
 *  - the ANNOTATOR VIEW (in-the-moment capture sheet) which links pulses,
 *    words, hues and audio as companion entities at the same timestamp —
 *    those write the entities' own `note`/`text` fields;
 *  - quick/standing NOTES, which are content in their own right.
 *
 * One annotation per (entryKind, entryId): editing updates in place. Users
 * decide what annotations mean — the registry just stores them so future
 * analyses can use them however.
 */
@Entity(
    tableName = "annotations",
    indices   = [Index(value = ["entryKind", "entryId"], unique = true)],
)
data class AnnotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryKind: String,
    val entryId: Long,
    val text: String,
    /** Optional tags for kinds whose entry table has no tags column (e.g. survey responses). */
    val tags: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** Soft-delete tombstone — clearing an annotation keeps its trace. */
    val deletedAt: Long? = null,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). (updatedAt long predates sync here and keeps its semantics.) */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
