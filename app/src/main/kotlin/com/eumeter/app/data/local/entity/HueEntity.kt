package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "hues")
data class HueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** ARGB color int as produced by android.graphics.Color / Compose Color.toArgb(). */
    val colorArgb: Int,
    val timestamp: Long,
    /** Free-form comma-separated tags — annotations attachable to any entry, any time. */
    val tags: String? = null,
    /** Soft-delete tombstone: set when the user deletes this record; deleted records stay in the DB and backup but are excluded from all UI/analysis queries. */
    val deletedAt: Long? = null,
)
