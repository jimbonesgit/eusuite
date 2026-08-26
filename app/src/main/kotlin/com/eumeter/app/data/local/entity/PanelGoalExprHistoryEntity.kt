package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Audit trail for panel-level panelGoalExpr changes. One row per save that introduces
 * a new or changed `panelGoalExpr` in the panel's displayConfig JSON.
 *
 * See docs/GOAL_LOGIC_SPEC.md §9 (history writes) for the write contract.
 */
@Entity(
    tableName = "panel_goal_expr_history",
    foreignKeys = [
        ForeignKey(
            entity = PanelEntity::class,
            parentColumns = ["id"],
            childColumns = ["panelId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("panelId")],
)
data class PanelGoalExprHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val panelId:       Long,
    /** Serialised [com.eumeter.app.domain.model.GoalExpr] JSON string. */
    val exprJson:      String,
    /** Epoch millis when this expression became effective. */
    val effectiveFrom: Long,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)
