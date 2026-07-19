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
)
