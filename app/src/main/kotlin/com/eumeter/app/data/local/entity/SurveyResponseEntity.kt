package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "survey_responses",
    foreignKeys = [
        ForeignKey(
            entity = SurveyEntity::class,
            parentColumns = ["id"],
            childColumns = ["surveyId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("surveyId"), Index("metricId")],
)
data class SurveyResponseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val surveyId: Long,
    val metricId: Long? = null,
    val completedAt: Long,
    /** Soft-delete tombstone: set when the user deletes this record; deleted records stay in the DB and backup but are excluded from all UI/analysis queries. */
    val deletedAt: Long? = null,
    /** UTC offset (minutes) of the place this was recorded — stamped at
     *  capture by the constructor default; preserved on every update. */
    val tzOffsetMin: Int? = com.eumeter.app.domain.currentTzOffsetMin(),
    /** IANA zone id at capture ("Asia/Tokyo") — lets displays name the zone
     *  ("JST") exactly instead of showing offset arithmetic. */
    val tzId: String? = com.eumeter.app.domain.currentTzId(),
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
