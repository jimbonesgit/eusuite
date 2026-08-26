package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Superseded row versions — the near-at-hand history layer
 * (SYNC_ENGINE_SPEC.md §4a; James: "some basic form of history seems
 * worthwhile already"). One row per version that stopped being current:
 * recorded by funneled edit paths (reason "edit") and, from sync stage 2, by
 * every LWW-losing version at ingestion (reason "lww-loss"). Journal archives
 * remain the deep history; this table is what a future history UI reads first.
 *
 * Device-local: NOT exported, NOT synced (cross-device history travels in the
 * per-writer journals). Never pruned automatically — loss is the enemy;
 * text is cheap.
 */
@Entity(
    tableName = "sync_history",
    indices = [Index("uid")],
)
data class SyncHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** uid of the row this version belonged to. */
    val uid: String,
    /** Table name the row lives in ("notes", "metric_entries", …). */
    val entityKind: String,
    /** The full superseded row as JSON, verbatim at the moment it stopped being current. */
    val snapshotJson: String,
    /** Why it was superseded: "edit" | "lww-loss". */
    val reason: String,
    /** When it was superseded (SyncStamp.now() of the superseding write). */
    val recordedAt: Long,
    /** Writer whose version REPLACED this one. */
    val writerId: String,
)
