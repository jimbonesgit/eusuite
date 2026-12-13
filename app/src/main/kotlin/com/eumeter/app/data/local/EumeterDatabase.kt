package com.eumeter.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.GoalExprHistoryDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.dao.SyncDao
import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelGoalExprHistoryEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity
import com.eumeter.app.data.local.entity.SurveyVersionEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.entity.TagEntity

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
        SurveyVersionEntity::class,
        TagEntity::class,
        MetricGoalExprHistoryEntity::class,
        AnnotationEntity::class,
        RoomEntity::class,
        RoomSessionEntity::class,
        PanelGoalExprHistoryEntity::class,
        SyncHistoryEntity::class,
        DrawerEntity::class,
        com.eumeter.app.data.local.entity.PhoneUseEntity::class,
    ],
    version = 42,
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
    abstract fun tagDao(): TagDao
    abstract fun goalExprHistoryDao(): GoalExprHistoryDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun roomDao(): RoomDao
    abstract fun syncDao(): SyncDao
    abstract fun drawerDao(): DrawerDao
    abstract fun phoneUseDao(): com.eumeter.app.data.local.dao.PhoneUseDao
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

/**
 * v5 → v6: collapse the legacy boolean-specific colour fields into the two-slot
 * model from docs/design-system/COLOUR.md.
 *
 *   metrics.colorHex                 → metrics.incompleteColorHex   (verbatim copy)
 *   config JSON {"goalColor":"…"}     → metrics.completeColorHex     (substring extract)
 *
 * The `goalColor` key is left dormant inside `config` JSON — the ViewModels rebuild
 * the JSON from scratch on next save, so it will drop out naturally.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `metrics_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `inputType` TEXT NOT NULL,
                `surveyId` INTEGER,
                `config` TEXT,
                `unit` TEXT,
                `icon` TEXT,
                `completeColorHex` TEXT,
                `incompleteColorHex` TEXT,
                `description` TEXT,
                `groupTag` TEXT,
                `editLockMode` TEXT NOT NULL,
                `editGraceMinutes` INTEGER,
                `isArchived` INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `metrics_new` (
                `id`, `name`, `inputType`, `surveyId`, `config`, `unit`, `icon`,
                `completeColorHex`, `incompleteColorHex`,
                `description`, `groupTag`, `editLockMode`, `editGraceMinutes`, `isArchived`
            )
            SELECT
                `id`, `name`, `inputType`, `surveyId`, `config`, `unit`, `icon`,
                CASE
                    WHEN `config` IS NOT NULL
                         AND INSTR(`config`, '"goalColor":"') > 0
                    THEN SUBSTR(`config`, INSTR(`config`, '"goalColor":"') + 13, 7)
                    ELSE NULL
                END AS `completeColorHex`,
                `colorHex` AS `incompleteColorHex`,
                `description`, `groupTag`, `editLockMode`, `editGraceMinutes`, `isArchived`
            FROM `metrics`
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `metrics`")
        db.execSQL("ALTER TABLE `metrics_new` RENAME TO `metrics`")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `metric_entries` ADD COLUMN `isSummary` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val migrationTs = System.currentTimeMillis()
        db.execSQL("ALTER TABLE `metrics` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `metrics` ADD COLUMN `lifecycleLog` TEXT")
        // Existing metrics: we don't know their true creation date, so we record the
        // migration timestamp as the earliest known lower bound. Going forward, new
        // metrics set createdAt precisely at creation time.
        db.execSQL("UPDATE metrics SET createdAt = $migrationTs")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `metric_entries` ADD COLUMN `isReset` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    // Grid density doubled: 4-column/96dp → 8-column/48dp.
    // All existing panel positions and spans are multiplied by 2 so that
    // panels keep the same physical screen size after the change.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE panels SET gridCol = gridCol * 2, gridRow = gridRow * 2, gridColSpan = gridColSpan * 2, gridRowSpan = gridRowSpan * 2")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    // Nested compound panels: panels can now be children of other panels.
    // parentPanelId = null means top-level (on home grid); non-null means nested.
    // positionInParent = unified display position within the parent's folder.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `panels` ADD COLUMN `parentPanelId` INTEGER")
        db.execSQL("ALTER TABLE `panels` ADD COLUMN `positionInParent` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    // Tags: free-text space-separated tag strings added to notes, audio recordings,
    // and metrics to support external export/filtering (e.g. Obsidian scripts).
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `tags` TEXT")
        db.execSQL("ALTER TABLE `audio_recordings` ADD COLUMN `tags` TEXT")
        db.execSQL("ALTER TABLE `metrics` ADD COLUMN `tags` TEXT")
    }
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    // Note field on pulse entries.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `pulses` ADD COLUMN `note` TEXT")
    }
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    // Structured tag list: replaces free-text tag strings with a managed table.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `tag_list` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL
            )"""
        )
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    // Unique constraint on metric names. Deduplicate first to avoid constraint failures
    // on any existing data, then add the unique index.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """UPDATE metrics SET name = name || ' (' || id || ')'
               WHERE id NOT IN (SELECT MIN(id) FROM metrics GROUP BY name)"""
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_metrics_name` ON `metrics` (`name`)"
        )
    }
}

val MIGRATION_16_17 = object : Migration(16, 17) {
    // Audio text: companion notes for recordings are now stored directly on
    // AudioEntity.text instead of as FREE_NOTE rows in the notes table.
    // This migration adds the column and moves any existing companion notes across.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `audio_recordings` ADD COLUMN `text` TEXT")
        // Copy the text of any FREE_NOTE whose timestamp matches an audio recording.
        db.execSQL(
            """UPDATE `audio_recordings`
               SET `text` = (
                   SELECT `text` FROM `notes`
                   WHERE `notes`.`timestamp` = `audio_recordings`.`timestamp`
                     AND `notes`.`type` = 'FREE_NOTE'
                   LIMIT 1
               )
               WHERE EXISTS (
                   SELECT 1 FROM `notes`
                   WHERE `notes`.`timestamp` = `audio_recordings`.`timestamp`
                     AND `notes`.`type` = 'FREE_NOTE'
               )""".trimIndent()
        )
        // Remove those notes — they are now represented by audio.text.
        db.execSQL(
            """DELETE FROM `notes`
               WHERE `type` = 'FREE_NOTE'
                 AND `timestamp` IN (SELECT `timestamp` FROM `audio_recordings`)""".trimIndent()
        )
    }
}

val MIGRATION_24_25 = object : Migration(24, 25) {
    // ROOMS: enter-able session homescreens. A door panel on the main grid
    // opens the room's own panel pages; each timed use is a session (one
    // compact data point). Panels gain roomId: null = main home grid.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `rooms` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `config` TEXT NOT NULL DEFAULT '{}',
                `createdAt` INTEGER NOT NULL,
                `isArchived` INTEGER NOT NULL DEFAULT 0,
                `deletedAt` INTEGER
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `room_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `roomId` INTEGER NOT NULL,
                `startedAt` INTEGER NOT NULL,
                `endedAt` INTEGER,
                `pausedAccumMs` INTEGER NOT NULL DEFAULT 0,
                `pauseStartedAt` INTEGER,
                `paramsJson` TEXT,
                `deletedAt` INTEGER
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_room_sessions_roomId` ON `room_sessions` (`roomId`)")
        db.execSQL("ALTER TABLE `panels` ADD COLUMN `roomId` INTEGER")
    }
}

val MIGRATION_23_24 = object : Migration(23, 24) {
    // The annotation REGISTRY: open-ended notes attachable to any observation
    // of any kind, any time — distinct from the in-the-moment annotator view
    // (which links companion entities) and from quick/standing notes.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `annotations` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `entryKind` TEXT NOT NULL,
                `entryId` INTEGER NOT NULL,
                `text` TEXT NOT NULL,
                `tags` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `deletedAt` INTEGER
            )"""
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_annotations_entryKind_entryId` " +
                "ON `annotations` (`entryKind`, `entryId`)"
        )
    }
}

val MIGRATION_22_23 = object : Migration(22, 23) {
    // Entry-level tags: annotations (tags) are attachable to every entry kind.
    // Notes and audio already had tags columns; pulses, hues and metric
    // entries gain them here.
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("pulses", "hues", "metric_entries")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `tags` TEXT")
        }
    }
}

val MIGRATION_21_22 = object : Migration(21, 22) {
    // Standing notes (NOTE metrics) are always editable — grace-window
    // locking is meaningless for them and its UI is now hidden. Normalize
    // rows created before that rule existed.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE metrics SET editLockMode = 'ALWAYS_EDITABLE' WHERE inputType = 'NOTE'")
    }
}

val MIGRATION_20_21 = object : Migration(20, 21) {
    // Soft-delete tombstones: user deletions set deletedAt instead of removing
    // the row, so the record's trace survives in the database and the backup;
    // every UI/analysis query filters `deletedAt IS NULL`.
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf(
            "pulses", "notes", "hues", "audio_recordings",
            "metrics", "metric_entries", "surveys", "survey_responses",
        )) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `deletedAt` INTEGER")
        }
    }
}

val MIGRATION_19_20 = object : Migration(19, 20) {
    // Backfill provenance: entries added after the fact (Log -> add past entry)
    // carry isBackfill = 1 so analysis can tell them from live logging.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `metric_entries` ADD COLUMN `isBackfill` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_18_19 = object : Migration(18, 19) {
    // Multiple home pages: top-level panels carry a page index (0 = the default
    // page). Pages exist implicitly as the set of distinct gridPage values, so
    // no separate pages table is needed and emptied pages vanish on their own.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `panels` ADD COLUMN `gridPage` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_17_18 = object : Migration(17, 18) {
    // Survey version history: audit trail for survey definition changes, mirroring
    // the goalExpr history tables. One row per save that changes survey content;
    // snapshotJson holds the full portable (SurveyCodec) form so analysis can tell
    // which wording/scale a response was collected under.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `survey_versions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `surveyId` INTEGER NOT NULL,
                `snapshotJson` TEXT NOT NULL,
                `effectiveFrom` INTEGER NOT NULL,
                FOREIGN KEY(`surveyId`) REFERENCES `surveys`(`id`) ON DELETE CASCADE
            )"""
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_survey_versions_surveyId` ON `survey_versions` (`surveyId`)"
        )
    }
}

val MIGRATION_15_16 = object : Migration(15, 16) {
    // GoalExpr history tables: audit trail for metric- and panel-level goalExpr changes.
    // One row per save that introduces a new or changed expression (see GOAL_LOGIC_SPEC.md §9).
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `metric_goal_expr_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `metricId` INTEGER NOT NULL,
                `exprJson` TEXT NOT NULL,
                `effectiveFrom` INTEGER NOT NULL,
                FOREIGN KEY(`metricId`) REFERENCES `metrics`(`id`) ON DELETE CASCADE
            )"""
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_metric_goal_expr_history_metricId`" +
            " ON `metric_goal_expr_history` (`metricId`)"
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `panel_goal_expr_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `panelId` INTEGER NOT NULL,
                `exprJson` TEXT NOT NULL,
                `effectiveFrom` INTEGER NOT NULL,
                FOREIGN KEY(`panelId`) REFERENCES `panels`(`id`) ON DELETE CASCADE
            )"""
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_panel_goal_expr_history_panelId`" +
            " ON `panel_goal_expr_history` (`panelId`)"
        )
    }
}

val MIGRATION_25_26 = object : Migration(25, 26) {
    // Entries gain an EXPLICIT link to the room session they were recorded in.
    // Sessions are separate, exportable data contexts — joining by time window
    // was never acceptable; the link is stamped at log time from now on.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `metric_entries` ADD COLUMN `sessionId` INTEGER")
    }
}

val MIGRATION_26_27 = object : Migration(26, 27) {
    // Timezone model: every capture row stores the UTC offset (minutes) of
    // the place it was recorded. Timestamps stay absolute epoch; the offset
    // preserves the user's local time forever — travel never rewrites history.
    // Existing rows stay null (rendered in the current zone, as before).
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf(
            "pulses", "notes", "hues", "audio_recordings",
            "metric_entries", "room_sessions", "survey_responses",
        )) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `tzOffsetMin` INTEGER")
        }
    }
}

val MIGRATION_27_28 = object : Migration(27, 28) {
    // Companion to tzOffsetMin: the IANA zone id at capture, so displays can
    // name the zone ("JST") as recorded truth. Additive and nullable — old
    // rows fall back to the numeric offset label.
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf(
            "pulses", "notes", "hues", "audio_recordings",
            "metric_entries", "room_sessions", "survey_responses",
        )) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `tzId` TEXT")
        }
    }
}

val MIGRATION_28_29 = object : Migration(28, 29) {
    // Room capture scoping: pulses/notes/hues/audio recorded inside a room
    // that opts in ("keep captures in this room") link to the active session —
    // same explicit-linkage model metric entries already have.
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("pulses", "notes", "hues", "audio_recordings")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `sessionId` INTEGER")
        }
    }
}

val MIGRATION_30_31 = object : Migration(30, 31) {
    // Period reports learn their period SHAPE: the anchor string they were
    // generated for. Old reports keep null (classified from their text at
    // display time); new ones store it outright.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `periodAnchor` TEXT")
    }
}

val MIGRATION_29_30 = object : Migration(29, 30) {
    // Captures link to their ROOM directly (roomId), independent of sessions —
    // free-mode rooms keep captures too — plus per-capture visibility
    // (inRoomOnly=false with roomId set = "both": in the room AND the general
    // streams). BACKFILL: existing session-linked captures become what they
    // would have been had the options existed from the start — room-linked
    // via their session's room, room-only (the old toggle's meaning).
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("pulses", "notes", "hues", "audio_recordings")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `roomId` INTEGER")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `inRoomOnly` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "UPDATE `$table` SET " +
                    "`roomId` = (SELECT `roomId` FROM `room_sessions` WHERE `room_sessions`.`id` = `$table`.`sessionId`), " +
                    "`inRoomOnly` = 1 " +
                    "WHERE `sessionId` IS NOT NULL",
            )
        }
    }
}

val MIGRATION_31_32 = object : Migration(31, 32) {
    // Sync engine stage 1 (docs/SYNC_ENGINE_SPEC.md §3–4): every synced row
    // gains a stable cross-device identity (uid — 128 random bits as hex-32,
    // matching SyncStamp.newUid()), an HLC-lite last-edit stamp (updatedAt)
    // and the writer install id (writerId). Backfill: uid random per row;
    // updatedAt from the row's best natural timestamp (deletedAt first — a
    // tombstone IS the row's latest edit); writerId '' = pre-sync legacy row
    // (ingestion treats those through the identity-key fallback).
    // Plus the sync_history table (§4a): superseded row versions — the
    // near-at-hand history layer, populated by the DAO edit wrappers now and
    // by LWW losses at ingestion in stage 2.
    override fun migrate(db: SupportSQLiteDatabase) {
        // (table, best natural updatedAt expression) — annotations excluded:
        // that table has carried updatedAt since creation and keeps it.
        val stamped = listOf(
            "pulses"                   to "COALESCE(`deletedAt`, `timestamp`, 0)",
            "notes"                    to "COALESCE(`deletedAt`, `timestamp`, 0)",
            "hues"                     to "COALESCE(`deletedAt`, `timestamp`, 0)",
            "audio_recordings"         to "COALESCE(`deletedAt`, `timestamp`, 0)",
            "metrics"                  to "COALESCE(`deletedAt`, `createdAt`, 0)",
            "metric_entries"           to "COALESCE(`deletedAt`, `timestamp`, 0)",
            "surveys"                  to "COALESCE(`deletedAt`, `createdAt`, 0)",
            "questions"                to "0",
            "survey_responses"         to "COALESCE(`deletedAt`, `completedAt`, 0)",
            "answers"                  to "0",
            "survey_versions"          to "`effectiveFrom`",
            "rooms"                    to "COALESCE(`deletedAt`, `createdAt`, 0)",
            "room_sessions"            to "COALESCE(`deletedAt`, `endedAt`, `startedAt`, 0)",
            "metric_goal_expr_history" to "`effectiveFrom`",
            "panel_goal_expr_history"  to "`effectiveFrom`",
        )
        for ((table, stampExpr) in stamped) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `writerId` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "UPDATE `$table` SET `uid` = lower(hex(randomblob(16))), `updatedAt` = $stampExpr",
            )
        }
        db.execSQL("ALTER TABLE `annotations` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `annotations` ADD COLUMN `writerId` TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE `annotations` SET `uid` = lower(hex(randomblob(16)))")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_history` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`uid` TEXT NOT NULL, " +
                "`entityKind` TEXT NOT NULL, " +
                "`snapshotJson` TEXT NOT NULL, " +
                "`reason` TEXT NOT NULL, " +
                "`recordedAt` INTEGER NOT NULL, " +
                "`writerId` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_history_uid` ON `sync_history` (`uid`)")
    }
}

val MIGRATION_41_42 = object : Migration(41, 42) {
    // A room session keeps each finished pause with its times (RoomSessionEntity.pauses,
    // core-sync SessionPauses), where it kept only their total. One nullable column;
    // sessions already there keep their total and have no intervals.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `room_sessions` ADD COLUMN `pauses` TEXT")
    }
}

val MIGRATION_40_41 = object : Migration(40, 41) {
    // A cabinet may show one of eufiles' tracked folders (DrawerEntity.folderLink).
    // One nullable column; nothing existing changes.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `drawers` ADD COLUMN `folderLink` TEXT")
    }
}

val MIGRATION_39_40 = object : Migration(39, 40) {
    // PHONE USE gets its own table — raw usage events kept apart from
    // metric_entries (see PhoneUseEntity). Nothing existing changes.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `phone_use` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`kind` TEXT NOT NULL, `pkg` TEXT NOT NULL, `start` INTEGER NOT NULL, `end` INTEGER NOT NULL, " +
                "`tzOffsetMin` INTEGER, `tzId` TEXT)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_phone_use_kind_pkg_start` ON `phone_use` (`kind`, `pkg`, `start`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_phone_use_end` ON `phone_use` (`end`)")
    }
}

val MIGRATION_38_39 = object : Migration(38, 39) {
    // METRIC NAMES ARE UNIQUE PER RECORD, NOT PER DEVICE. The global unique
    // index on `metrics.name` (v15) forced every arriving room metric to be
    // renamed "·2" whenever a personal metric shared its name — a room is
    // sectioned off from the personal record and never needed that. The
    // index becomes an ordinary one; MetricNameScopeUseCase enforces
    // uniqueness within each record at the app level.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_metrics_name`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_metrics_name` ON `metrics` (`name`)")
    }
}

val MIGRATION_37_38 = object : Migration(37, 38) {
    // SURVEY QUESTIONS GET A TOMBSTONE. Removing a question from a survey
    // was a hard DELETE (cascading its answers) — the one synced table
    // without deletedAt. The merge keeps every row ever backed up, so the
    // next pull re-inserted the question with its old stamp, and its
    // answers came back with it; remove, sync, repeat. Nothing moves here;
    // existing rows stay live (NULL).
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `questions` ADD COLUMN `deletedAt` INTEGER")
    }
}

val MIGRATION_36_37 = object : Migration(36, 37) {
    // FILING CABINETS (FILING_CABINET_SPEC.md). Two things:
    //
    //  1. `drawers` — the synced table of cabinets and drawers, born with
    //     the stage-1 columns (the tag_list lesson: never add a table
    //     without its sync identity).
    //  2. `panels.drawerUid` — a second SURFACE dimension beside roomId: a
    //     drawer's interior is a panel surface like a room's. Nullable;
    //     every existing panel stays exactly where it is.
    //
    // No data moves here. Filing every existing standing note into the
    // default cabinet (with a derived uid, so devices converge) and giving
    // it a filing panel there is a Kotlin repair at startup
    // (RepairCabinetsUseCase) — it needs the stamping DAOs, and it must be
    // idempotent anyway because sync can deliver the same rows first.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `drawers` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`parentUid` TEXT, " +
                "`roomUid` TEXT, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`deletedAt` INTEGER, " +
                "`uid` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "`writerId` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_drawers_parentUid` ON `drawers` (`parentUid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_drawers_roomUid` ON `drawers` (`roomUid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_drawers_uid` ON `drawers` (`uid`)")
        db.execSQL("ALTER TABLE `panels` ADD COLUMN `drawerUid` TEXT")
    }
}

val MIGRATION_35_36 = object : Migration(35, 36) {
    // DELETED METRICS RELEASE THEIR NAMES. The unique index on
    // `metrics.name` includes tombstoned rows, so every past deletion left
    // its name permanently squatted — creating a metric with that name
    // passed the app-level check (which rightly ignores deleted rows) and
    // then aborted on the index. From now on the delete itself renames the
    // tombstone (see MetricDao.softDeleteRaw); this sweep applies the same
    // marker to the tombstones that already exist. The marker is derived
    // from the uid so every device computes the identical name for the
    // same row — no sync churn, and updatedAt is deliberately untouched.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "UPDATE `metrics` SET `name` = `name` || ' (deleted ' || substr(`uid`, 1, 8) || ')' " +
                "WHERE `deletedAt` IS NOT NULL AND `name` NOT LIKE '% (deleted %)'",
        )
    }
}

val MIGRATION_34_35 = object : Migration(34, 35) {
    // TAGS BECOME AN ORDINARY SYNCED TABLE.
    //
    // `tag_list` was the one table missed by the stage-1 sync migration
    // (MIGRATION_31_32), so its rows exported as bare {id, name} with no
    // identity. Consequences, all of them real: uid-keyed readers (the
    // desktop) dropped every tag on the floor; the merge could only fall
    // back to the legacy (id, name) key, so a RENAME read as "delete one
    // tag, add another" and a DELETE read as "this device hasn't heard of
    // it yet" and came straight back on the next sync.
    //
    // Existing rows get a uid here and a stamp of 0, so any stamped
    // version from another device wins over them — the same rule every
    // other table's legacy rows follow.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tag_list` ADD COLUMN `deletedAt` INTEGER")
        db.execSQL("ALTER TABLE `tag_list` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `tag_list` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `tag_list` ADD COLUMN `writerId` TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE `tag_list` SET `uid` = lower(hex(randomblob(16)))")
    }
}

val MIGRATION_33_34 = object : Migration(33, 34) {
    // NESTED ROOMS (containment): a room can live inside another room. The
    // column is nullable and every existing room migrates to NULL — i.e.
    // stays exactly the top-level room it already is, with its folder
    // untouched on disk. Nesting only exists for rooms created into a
    // parent from here on.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `rooms` ADD COLUMN `parentRoomUid` TEXT")
    }
}

val MIGRATION_32_33 = object : Migration(32, 33) {
    // Standing-note version ancestry (SYNC_ENGINE_SPEC.md §4a follow-up):
    // each version row records which version(s) it was based on, so
    // concurrent edits on two devices become a DETECTED fork with both
    // branches surfaced — never one branch silently buried under the newer
    // stamp. Legacy rows stay null and are treated as chain roots.
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `metric_entries` ADD COLUMN `basedOnUids` TEXT")
    }
}
