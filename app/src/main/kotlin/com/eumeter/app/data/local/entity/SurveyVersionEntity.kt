package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Audit trail for survey definition changes (mirrors metric_goal_expr_history).
 *
 * One row per save that introduces new or changed survey content — title,
 * description, question wording, scale, options, order, required flags. The
 * snapshot is the full portable form (SurveyCodec, "eumeter.survey" v1), so
 * analysis can reconstruct exactly what a respondent saw by joining
 * `survey_responses.completedAt` against the version whose `effectiveFrom`
 * is the latest one at or before it.
 */
@Entity(
    tableName = "survey_versions",
    foreignKeys = [
        ForeignKey(
            entity = SurveyEntity::class,
            parentColumns = ["id"],
            childColumns = ["surveyId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("surveyId")],
)
data class SurveyVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val surveyId: Long,
    /** Full survey definition in the portable SurveyCodec JSON form. */
    val snapshotJson: String,
    /** When this definition became the live one (epoch millis). */
    val effectiveFrom: Long,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
