package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "metrics",
    // NOT unique. Names are unique PER RECORD (the personal record, each
    // room) — see MetricNameScopeUseCase — and a room's metric may share a
    // name with a personal one. The unique index made the ingest rename
    // arrivals "·2" across records (v39 dropped it).
    indices   = [Index(value = ["name"])],
)
data class MetricEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val inputType: String,
    val surveyId: Long? = null,
    val config: String? = null,
    val unit: String? = null,
    val icon: String? = null,
    val completeColorHex: String? = null,
    val incompleteColorHex: String? = null,
    val description: String? = null,
    val groupTag: String? = null,
    val tags: String? = null,
    val editLockMode: String = "GRACE_WINDOW",
    val editGraceMinutes: Int? = 5,
    val isArchived: Boolean = false,
    val createdAt: Long = 0L,
    val lifecycleLog: String? = null,
    /** Soft-delete tombstone: set when the user deletes this record; deleted records stay in the DB and backup but are excluded from all UI/analysis queries. */
    val deletedAt: Long? = null,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
