package com.eumeter.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity

@Database(
    entities = [
        PulseEntity::class,
        NoteEntity::class,
        HueEntity::class,
        AudioEntity::class,
        MetricEntity::class,
        MetricEntryEntity::class,
        PanelEntity::class,
        PanelMetricEntity::class,
        SurveyEntity::class,
        QuestionEntity::class,
        SurveyResponseEntity::class,
        AnswerEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class EumeterDatabase : RoomDatabase() {
    abstract fun pulseDao(): PulseDao
    abstract fun noteDao(): NoteDao
    abstract fun hueDao(): HueDao
    abstract fun audioDao(): AudioDao
    abstract fun metricDao(): MetricDao
    abstract fun metricEntryDao(): MetricEntryDao
    abstract fun panelDao(): PanelDao
    abstract fun surveyDao(): SurveyDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `notes` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `text` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL
            )"""
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `pulses` ADD COLUMN `colorArgb` INTEGER")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `hues` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `colorArgb` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL
            )"""
        )
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `type` TEXT NOT NULL DEFAULT 'WORD'")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `audio_recordings` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `filePath` TEXT NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL
            )""".trimIndent()
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Recreate pulses table without note and colorArgb columns
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `pulses_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `score` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `editLockedAt` INTEGER
            )"""
        )
        db.execSQL(
            "INSERT INTO `pulses_new` (`id`, `score`, `timestamp`, `editLockedAt`) " +
            "SELECT `id`, `score`, `timestamp`, `editLockedAt` FROM `pulses`"
        )
        db.execSQL("DROP TABLE `pulses`")
        db.execSQL("ALTER TABLE `pulses_new` RENAME TO `pulses`")
    }
}
