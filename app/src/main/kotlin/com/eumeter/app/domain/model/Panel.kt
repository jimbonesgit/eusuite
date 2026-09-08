package com.eumeter.app.domain.model

data class Panel(
    val id: Long = 0,
    val gridCol: Int,
    val gridRow: Int,
    val gridColSpan: Int = 1,
    val gridRowSpan: Int = 1,
    /**
     * Home page this panel lives on. 0 = the default (and initially only) page.
     * Pages exist implicitly: the set of pages is the set of distinct gridPage
     * values among top-level panels, so an emptied page simply disappears.
     * Values may be negative (pages added to the left of the default).
     */
    val gridPage: Int = 0,
    val displayConfig: String = "{}",
    val sortOrder: Int = 0,
    val parentPanelId: Long? = null,
    val positionInParent: Int = 0,
    /** Room this panel belongs to; null = the main home grid. */
    val roomId: Long? = null,
    /** Drawer surface this panel sits on; null = the record's home grid. */
    val drawerUid: String? = null,
)
