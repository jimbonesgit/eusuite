package com.eumeter.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity

@Database(
    entities = [
        PulseEntity::class,
        MetricEntity::class,
        MetricEntryEntity::class,
        PanelEntity::class,
        PanelMetricEntity::class,
        SurveyEntity::class,
        QuestionEntity::class,
        SurveyResponseEntity::class,
        AnswerEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class EumeterDatabase : RoomDatabase() {
    abstract fun pulseDao(): PulseDao
    abstract fun metricDao(): MetricDao
    abstract fun metricEntryDao(): MetricEntryDao
    abstract fun panelDao(): PanelDao
    abstract fun surveyDao(): SurveyDao
}
