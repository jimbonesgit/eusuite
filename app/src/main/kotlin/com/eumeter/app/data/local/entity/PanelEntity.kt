package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "panels")
data class PanelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gridCol: Int,
    val gridRow: Int,
    val gridColSpan: Int = 1,
    val gridRowSpan: Int = 1,
    val gridPage: Int = 0,
    val displayConfig: String = "{}",
    val sortOrder: Int = 0,
    val parentPanelId: Long? = null,
    val positionInParent: Int = 0,
    /** Room this panel belongs to; null = the main home grid. */
    val roomId: Long? = null,
    /**
     * Drawer whose SURFACE this panel sits on (FILING_CABINET_SPEC.md §3);
     * null = the record's home grid. A drawer inside a room carries the
     * room's id here too, so every room rule keeps working unchanged.
     */
    val drawerUid: String? = null,
)
