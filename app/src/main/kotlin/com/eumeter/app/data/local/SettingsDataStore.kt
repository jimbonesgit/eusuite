package com.eumeter.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "eumeter_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pulseGraceKey = intPreferencesKey("pulse_grace_minutes")

    val pulseGraceMinutes: Flow<Int> = context.dataStore.data
        .map { prefs -> prefs[pulseGraceKey] ?: 5 }

    suspend fun setPulseGraceMinutes(minutes: Int) {
        context.dataStore.edit { it[pulseGraceKey] = minutes }
    }

    // ── Default metric edit-lock mode ──────────────────────────────────────
    // Values: "grace_window" | "always_editable" | "never_editable"

    private val defaultEditLockKey = stringPreferencesKey("default_edit_lock_mode")

    val defaultEditLockMode: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[defaultEditLockKey] ?: "grace_window" }

    suspend fun setDefaultEditLockMode(mode: String) {
        context.dataStore.edit { it[defaultEditLockKey] = mode }
    }

    // ── Theme ─────────────────────────────────────────────────────────────

    private val isDarkThemeKey = booleanPreferencesKey("is_dark_theme")

    val isDarkTheme: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[isDarkThemeKey] ?: true }

    suspend fun setIsDarkTheme(dark: Boolean) {
        context.dataStore.edit { it[isDarkThemeKey] = dark }
    }

    // ── Favourite colours ─────────────────────────────────────────────────
    // Stored as a comma-separated list of hex strings ("#RRGGBB,#RRGGBB,...").
    // Order is preserved (most-recently-saved last).

    private val favouriteColoursKey = stringPreferencesKey("favourite_colours")

    val favouriteColours: Flow<List<String>> = context.dataStore.data
        .map { prefs ->
            prefs[favouriteColoursKey]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        }

    suspend fun addFavouriteColour(hex: String) {
        val normalised = hex.trim().uppercase()
        if (!normalised.startsWith("#")) return
        context.dataStore.edit { prefs ->
            val current = prefs[favouriteColoursKey]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            if (normalised !in current.map { it.uppercase() }) {
                prefs[favouriteColoursKey] = (current + normalised).joinToString(",")
            }
        }
    }

    suspend fun removeFavouriteColour(hex: String) {
        val normalised = hex.trim().uppercase()
        context.dataStore.edit { prefs ->
            val current = prefs[favouriteColoursKey]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            prefs[favouriteColoursKey] = current
                .filterNot { it.uppercase() == normalised }
                .joinToString(",")
        }
    }

    // ── Storage folder (SAF tree URI) ─────────────────────────────────────
    // Stores the persisted tree URI for the user-chosen backup/audio folder.

    private val storageFolderUriKey = stringPreferencesKey("storage_folder_uri")

    val storageFolderUri: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[storageFolderUriKey] }

    suspend fun setStorageFolderUri(uri: String) {
        context.dataStore.edit { it[storageFolderUriKey] = uri }
    }

    suspend fun clearStorageFolderUri() {
        context.dataStore.edit { it.remove(storageFolderUriKey) }
    }

    // ── Backup-initialized marker ─────────────────────────────────────────
    // The tree URI of the folder that most recently COMPLETED a backup.
    // Keyed by URI (not a boolean) so choosing a different folder naturally
    // starts fresh. BackupUseCase uses it to distinguish "genuinely empty
    // folder, create the structure" from "provider returned a flaky empty
    // listing for a folder that must contain data.json — abort, do not create
    // duplicates".

    private val backupInitializedUriKey = stringPreferencesKey("backup_initialized_uri")

    val backupInitializedUri: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[backupInitializedUriKey] }

    suspend fun setBackupInitializedUri(uri: String) {
        context.dataStore.edit { it[backupInitializedUriKey] = uri }
    }

    // ── Last backup report ────────────────────────────────────────────────
    // Human-readable summary of what the most recent backup actually touched
    // ("<time> — N files changed: …"). Written by BackupUseCase on every run
    // (manual or scheduled), shown in Settings — the ground truth for "why did
    // my cloud sync upload things tonight".

    private val lastBackupReportKey = stringPreferencesKey("last_backup_report")

    val lastBackupReport: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[lastBackupReportKey] }

    suspend fun setLastBackupReport(report: String) {
        context.dataStore.edit { it[lastBackupReportKey] = report }
    }

    // ── Backup schedule ───────────────────────────────────────────────────
    // Values: "manual" | "on_open" | "daily"

    private val backupScheduleKey = stringPreferencesKey("backup_schedule")

    val backupSchedule: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[backupScheduleKey] ?: "manual" }

    suspend fun setBackupSchedule(schedule: String) {
        context.dataStore.edit { it[backupScheduleKey] = schedule }
    }

    // ── Week start day ────────────────────────────────────────────────────
    // "MON".."SUN": where the GLOBAL calendar week begins. Together with the
    // day-change time this defines the consistent calendar every cross-metric
    // view (habit grid, By-day/week/month data views) shares; individual
    // metrics' custom anchors live in their own "By period" view.

    private val weekStartDayKey = stringPreferencesKey("week_start_day")

    val weekStartDay: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[weekStartDayKey] ?: "MON" }

    suspend fun setWeekStartDay(day: String) {
        context.dataStore.edit { it[weekStartDayKey] = day }
    }

    // ── Active time runs (timers/stopwatches) ─────────────────────────────
    // JSON snapshot of every in-flight timer/stopwatch, written by TimeKeeper
    // on each mutation. Wall-clock anchored, so a run survives process death,
    // reboot and backgrounding — a stopwatch you started IS data in progress
    // and must never silently vanish.

    private val activeTimeRunsKey = stringPreferencesKey("active_time_runs")

    val activeTimeRuns: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[activeTimeRunsKey] }

    suspend fun setActiveTimeRuns(json: String) {
        context.dataStore.edit { it[activeTimeRunsKey] = json }
    }

    // ── Pending alarm fires ───────────────────────────────────────────────
    // JSON snapshot of alarms that have rung but not yet been responded to,
    // written by AlarmEngine. Persisted so response latency stays honest
    // across process death: the ring time is the ring time.

    private val pendingAlarmFiresKey = stringPreferencesKey("pending_alarm_fires")

    val pendingAlarmFires: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[pendingAlarmFiresKey] }

    suspend fun setPendingAlarmFires(json: String) {
        context.dataStore.edit { it[pendingAlarmFiresKey] = json }
    }

    // ── Install id ────────────────────────────────────────────────────────
    // Stable per-install UUID, written into the backup folder's writer marker
    // so two installs sharing one folder (a duplicate-minting configuration)
    // can be detected and reported.

    private val installIdKey = stringPreferencesKey("install_id")

    suspend fun getOrCreateInstallId(): String {
        val existing = context.dataStore.data.map { it[installIdKey] }.first()
        if (existing != null) return existing
        val fresh = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { it[installIdKey] = fresh }
        return fresh
    }

    // ── Tutorial seen ─────────────────────────────────────────────────────
    // False until the first-launch tour is finished or skipped; replayable
    // from Settings regardless.

    private val tutorialSeenKey = booleanPreferencesKey("tutorial_seen")

    val tutorialSeen: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[tutorialSeenKey] ?: false }

    suspend fun setTutorialSeen(seen: Boolean) {
        context.dataStore.edit { it[tutorialSeenKey] = seen }
    }

    // ── Day change time ───────────────────────────────────────────────────
    // "HH:mm" at which the logical day rolls over. Default "04:00".
    // Controls log day-grouping headers and is shown as a reminder in metric
    // edit screens so users understand why periods reset when they do.

    private val dayChangeTimeKey = stringPreferencesKey("day_change_time")

    val dayChangeTime: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[dayChangeTimeKey] ?: "04:00" }

    suspend fun setDayChangeTime(time: String) {
        context.dataStore.edit { it[dayChangeTimeKey] = time }
    }
}
