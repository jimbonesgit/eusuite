package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "metric_entries",
    foreignKeys = [
        ForeignKey(
            entity = MetricEntity::class,
            parentColumns = ["id"],
            childColumns = ["metricId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("metricId")],
)
data class MetricEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val metricId: Long,
    val timestamp: Long,
    val valueNumeric: Double? = null,
    val valueInt: Long? = null,
    val valueBool: Boolean? = null,
    val valueText: String? = null,
    val note: String? = null,
    val editLockedAt: Long? = null,
    val isSummary: Boolean = false,
    val isReset: Boolean = false,
    val isBackfill: Boolean = false,
    /** Free-form comma-separated tags — annotations attachable to any entry, any time. */
    val tags: String? = null,
    /** Soft-delete tombstone: set when the user deletes this record; deleted records stay in the DB and backup but are excluded from all UI/analysis queries. */
    val deletedAt: Long? = null,
    /** UTC offset (minutes) of the place this was recorded — stamped at
     *  capture by the constructor default; preserved on every update. */
    val tzOffsetMin: Int? = com.eumeter.app.domain.currentTzOffsetMin(),
    /** IANA zone id at capture ("Asia/Tokyo") — lets displays name the zone
     *  ("JST") exactly instead of showing offset arithmetic. */
    val tzId: String? = com.eumeter.app.domain.currentTzId(),
    /** The room session this entry was recorded during, or null outside any
     *  session. A REAL link, never a time-window guess — sessions are separate,
     *  exportable data contexts and their entries belong to them explicitly. */
    val sessionId: Long? = null,
)
