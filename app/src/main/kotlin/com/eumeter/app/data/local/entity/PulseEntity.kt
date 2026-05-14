package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pulses")
data class PulseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val score: Int,
    val note: String? = null,
    val timestamp: Long,
    val editLockedAt: Long? = null,
)
