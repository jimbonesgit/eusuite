package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "panel_metrics",
    primaryKeys = ["panelId", "metricId"],
    foreignKeys = [
        ForeignKey(
            entity = PanelEntity::class,
            parentColumns = ["id"],
            childColumns = ["panelId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MetricEntity::class,
            parentColumns = ["id"],
            childColumns = ["metricId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("panelId"), Index("metricId")],
)
data class PanelMetricEntity(
    val panelId: Long,
    val metricId: Long,
    val position: Int = 0,
)
