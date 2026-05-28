package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Note type: WORD = focused single-word/phrase entry; FREE_NOTE = open freeform note; PERIOD_REPORT = auto-generated period summary. */
enum class NoteType { WORD, FREE_NOTE, PERIOD_REPORT }

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val timestamp: Long,
    val type: String = NoteType.WORD.name,
    val tags: String? = null,
)
