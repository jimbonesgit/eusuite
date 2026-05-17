package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "hues")
data class HueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** ARGB color int as produced by android.graphics.Color / Compose Color.toArgb(). */
    val colorArgb: Int,
    val timestamp: Long,
)
