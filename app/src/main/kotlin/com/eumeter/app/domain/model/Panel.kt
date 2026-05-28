package com.eumeter.app.domain.model

data class Panel(
    val id: Long = 0,
    val gridCol: Int,
    val gridRow: Int,
    val gridColSpan: Int = 1,
    val gridRowSpan: Int = 1,
    val displayConfig: String = "{}",
    val sortOrder: Int = 0,
    val parentPanelId: Long? = null,
    val positionInParent: Int = 0,
)
