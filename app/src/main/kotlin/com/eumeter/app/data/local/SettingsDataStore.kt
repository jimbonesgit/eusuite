package com.eumeter.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "eumeter_settings")

/** The apps that came onto the phone after [since], the earliest first: never by name. An update keeps an app's first day, so it is not new. */
internal fun installedSince(installedAt: Map<String, Long>, since: Long): List<String> =
    installedAt.filterValues { it > since }.entries.sortedBy { it.value }.map { it.key }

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
    // Stored as written over the years: "grace_window" (this fallback),
    // "GRACE_WINDOW" / "ALWAYS_EDITABLE" (the settings page), the retired
    // "never_editable". Read it ONLY through Metric.EditLockMode.fromStored.

    private val defaultEditLockKey = stringPreferencesKey("default_edit_lock_mode")

    val defaultEditLockMode: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[defaultEditLockKey] ?: "grace_window" }

    suspend fun setDefaultEditLockMode(mode: String) {
        context.dataStore.edit { it[defaultEditLockKey] = mode }
    }

    // ── Theme ─────────────────────────────────────────────────────────────

    private val isDarkThemeKey = booleanPreferencesKey("is_dark_theme")

    // ── Layout following ─────────────────────────────────────────────────
    // Off by default: layouts are offered, never imposed (SYNC_ENGINE_SPEC
    // §7). On, this device adopts the newest arrangement any of YOUR OTHER
    // devices has written — home grid and rooms alike — whenever it is newer
    // than this device's own and actually different (LayoutFingerprint).
    // Colours ride in displayConfig, so they follow too.
    private val followLayoutsKey = booleanPreferencesKey("follow_layouts")
    private val followedLayoutSigsKey = stringPreferencesKey("followed_layout_sigs")

    val followLayouts: Flow<Boolean> = context.dataStore.data
        // ON unless turned off (Jim, 2026-09-15): appearance follows wherever the change came from.
        .map { prefs -> prefs[followLayoutsKey] ?: true }

    suspend fun setFollowLayouts(on: Boolean) {
        context.dataStore.edit { it[followLayoutsKey] = on }
    }

    /** surface ("home" or a room uid) → fingerprint last adopted there. */
    val followedLayoutSigs: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[followedLayoutSigsKey] ?: "{}" }

    suspend fun setFollowedLayoutSig(surface: String, sig: String) {
        context.dataStore.edit { prefs ->
            val o = runCatching { org.json.JSONObject(prefs[followedLayoutSigsKey] ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            prefs[followedLayoutSigsKey] = o.put(surface, sig).toString()
        }
    }

    // ── Theme: Dark, Light, As the device (docs/SWEEP_2026-12-20.md E1) ───
    // It was a switch "Dark theme", which could not follow the phone. What was kept stays as it was
    // (is_dark_theme); following the device is one more key beside it, absent on every phone until
    // chosen, so nobody's look changes by itself.
    private val themeFollowsDeviceKey = booleanPreferencesKey("theme_follows_device")

    private fun deviceDarkNow(): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** Whether the phone itself is dark, and again each time that changes. */
    private val deviceDark: Flow<Boolean> = kotlinx.coroutines.flow.callbackFlow {
        trySend(deviceDarkNow())
        val heard = object : android.content.ComponentCallbacks {
            override fun onConfigurationChanged(c: android.content.res.Configuration) {
                trySend((c.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
            }
            override fun onLowMemory() {}
        }
        context.registerComponentCallbacks(heard)
        awaitClose { context.unregisterComponentCallbacks(heard) }
    }

    val themeChoice: Flow<com.eumeter.look.EuThemeChoice> = context.dataStore.data
        .map { prefs -> themeChoiceOf(prefs[themeFollowsDeviceKey], prefs[isDarkThemeKey]) }

    /** Whether to draw dark: the choice, and the phone's own look where the choice is to follow it. */
    val isDarkTheme: Flow<Boolean> = kotlinx.coroutines.flow.combine(themeChoice, deviceDark) { choice, device -> drawDark(choice, device) }
        .distinctUntilChanged()

    suspend fun setThemeChoice(choice: com.eumeter.look.EuThemeChoice) {
        context.dataStore.edit {
            it[themeFollowsDeviceKey] = choice == com.eumeter.look.EuThemeChoice.SYSTEM
            // Dark or Light is also what is kept beneath "As the device", and what comes back if that key is ever lost.
            if (choice != com.eumeter.look.EuThemeChoice.SYSTEM) it[isDarkThemeKey] = choice == com.eumeter.look.EuThemeChoice.DARK
        }
    }

    suspend fun setIsDarkTheme(dark: Boolean) =
        setThemeChoice(if (dark) com.eumeter.look.EuThemeChoice.DARK else com.eumeter.look.EuThemeChoice.LIGHT)

    // ── Home background image (Jim, 2026-10-25) ─────────────────────────
    // The path of a picture copied into this app's files, drawn behind the
    // home grid. DEVICE-LOCAL on purpose: the file lives on this device, and
    // a picture is not a record fact — nothing of it goes to the record.
    private val homeBackgroundPathKey = stringPreferencesKey("home_background_path")

    // SWIPE DOWN ON HOME OPENS NOTIFICATIONS (Jim, 2026-10-28) — off until
    // switched on in Settings; it works through euhome, never a permission
    // of eumeter's own.
    private val homeSwipeDownKey = booleanPreferencesKey("home_swipe_down_notifications")
    val homeSwipeDownNotifications: Flow<Boolean> = context.dataStore.data.map { it[homeSwipeDownKey] ?: false }
    suspend fun setHomeSwipeDownNotifications(on: Boolean) { context.dataStore.edit { it[homeSwipeDownKey] = on } }

    // SHOW UNLINKED APPS (Jim, 2026-10-31): per device — what is unlinked
    // depends on what THIS device has. On by default (nothing hides until
    // asked); people switch it on to link, off again to see only linked ones.
    private val showUnlinkedKey = booleanPreferencesKey("show_unlinked_apps")
    val showUnlinkedApps: Flow<Boolean> = context.dataStore.data.map { it[showUnlinkedKey] ?: true }
    suspend fun setShowUnlinkedApps(on: Boolean) { context.dataStore.edit { it[showUnlinkedKey] = on } }

    // A TILE FOR EACH NEWLY INSTALLED APP (Jim, 2026-12-27), this phone only. One value is the switch and its memory:
    // installs up to this moment have been dealt with; absent = off, as it is to begin with.
    private val newAppTilesKey = longPreferencesKey("new_app_tiles_since")
    val newAppTiles: Flow<Boolean> = context.dataStore.data.map { it[newAppTilesKey] != null }
    suspend fun setNewAppTiles(on: Boolean) { context.dataStore.edit { if (on) it[newAppTilesKey] = System.currentTimeMillis() else it.remove(newAppTilesKey) } }
    /** Of [installedAt] (app → when it came onto the phone), those that came since this was last asked, the earliest first. Each is given once, whichever of eumeter's windows asks. */
    suspend fun takeNewApps(installedAt: Map<String, Long>): List<String> {
        var new = emptyList<String>()
        context.dataStore.edit { p ->
            val since = p[newAppTilesKey] ?: return@edit
            new = installedSince(installedAt, since)
            if (new.isNotEmpty()) p[newAppTilesKey] = installedAt.values.max()
        }
        return new
    }

    val homeBackgroundPath: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[homeBackgroundPathKey]?.takeIf { it.isNotBlank() } }

    suspend fun setHomeBackgroundPath(path: String?) {
        context.dataStore.edit { if (path == null) it.remove(homeBackgroundPathKey) else it[homeBackgroundPathKey] = path }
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

    // One-shot home prompt for the legacy direct-to-cloud folder setup —
    // shown once, then lives quietly in Settings ▸ Backups & sync.
    private val cloudMigrationPromptDismissedKey =
        // v2: the key is versioned — bumping it re-arms the prompt for everyone
        // on update (the flow changed enough to warrant a fresh look).
        booleanPreferencesKey("cloud_migration_prompt_dismissed_v2")

    val cloudMigrationPromptDismissed: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[cloudMigrationPromptDismissedKey] ?: false }

    suspend fun setCloudMigrationPromptDismissed() {
        context.dataStore.edit { it[cloudMigrationPromptDismissedKey] = true }
    }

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

    // ── Sync mode ─────────────────────────────────────────────────────────
    // What the sync button asks eusync for. Values: "quick" | "full".
    //
    // WHEN it syncs is not here and never should be — that is eusync's job,
    // through and through (Jim). eumeter has one convenience control that
    // CALLS eusync, and this is the only knob it needs: which of the two
    // speeds that call means.
    //
    // Quick is the default because it is the one wanted many times a day —
    // "I just wrote a note, get it across". A full check compares every file
    // on both sides and is a deliberate act.

    private val syncModeKey = stringPreferencesKey("sync_mode")

    val syncMode: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[syncModeKey] ?: "quick" }

    suspend fun setSyncMode(mode: String) {
        context.dataStore.edit { it[syncModeKey] = mode }
    }

    // ── Week start day ────────────────────────────────────────────────────
    // "MON".."SUN": where the GLOBAL calendar week begins. Together with the
    // day-change time this defines the consistent calendar every cross-metric
    // view (habit grid, By-day/week/month data views) shares; individual
    // metrics' custom anchors live in their own "By period" view.

    private val weekStartDayKey = stringPreferencesKey("week_start_day")
    private val weekStartDayStampKey = longPreferencesKey("week_start_day_updated_at")

    val weekStartDay: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[weekStartDayKey] ?: "MON" }

    /** When the person last chose the week start here — the row's updatedAt in the record. */
    val weekStartDayUpdatedAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[weekStartDayStampKey] ?: 0L }

    suspend fun setWeekStartDay(day: String) {
        context.dataStore.edit {
            it[weekStartDayKey] = day
            it[weekStartDayStampKey] = com.eumeter.app.domain.sync.SyncStamp.now()
        }
    }

    // ── Phone use (opt-in; THIS DEVICE's switch, never synced) ────────────
    private val phoneUseEnabledKey = booleanPreferencesKey("phone_use_enabled")
    private val phoneUseLastRunKey = longPreferencesKey("phone_use_last_run")
    private val phoneUseWatermarkKey = longPreferencesKey("phone_use_watermark")
    val phoneUseEnabled: Flow<Boolean> = context.dataStore.data.map { it[phoneUseEnabledKey] ?: false }
    val phoneUseLastRun: Flow<Long> = context.dataStore.data.map { it[phoneUseLastRunKey] ?: 0L }
    /** Where the last import stopped reading Android's log. */
    val phoneUseWatermark: Flow<Long> = context.dataStore.data.map { it[phoneUseWatermarkKey] ?: 0L }
    suspend fun setPhoneUseEnabled(on: Boolean) {
        context.dataStore.edit { it[phoneUseEnabledKey] = on; it[phoneUseLastRunKey] = 0L }
    }
    suspend fun setPhoneUseLastRun(at: Long) { context.dataStore.edit { it[phoneUseLastRunKey] = at } }
    suspend fun setPhoneUseWatermark(at: Long) { context.dataStore.edit { it[phoneUseWatermarkKey] = at } }
    private val phoneUseSealedKey = stringPreferencesKey("phone_use_sealed_through")
    /** The last day written out as a sealed file ("yyyy-MM-dd"; "" = none yet). */
    val phoneUseSealedThrough: Flow<String> = context.dataStore.data.map { it[phoneUseSealedKey] ?: "" }
    suspend fun setPhoneUseSealedThrough(date: String) { context.dataStore.edit { it[phoneUseSealedKey] = date } }

    // ── Widget defaults (record-wide, synced like the calendar) ───────────
    private val widgetDisplayKey = stringPreferencesKey("widget_display")
    private val widgetDisplayStampKey = longPreferencesKey("widget_display_updated_at")
    private val widgetLookKey = stringPreferencesKey("widget_look")
    private val widgetLookStampKey = longPreferencesKey("widget_look_updated_at")

    val widgetDisplay: Flow<String> = context.dataStore.data.map { it[widgetDisplayKey] ?: "both" }
    val widgetDisplayUpdatedAt: Flow<Long> = context.dataStore.data.map { it[widgetDisplayStampKey] ?: 0L }
    /** A WidgetLook key: how widgets not coloured by hand look. */
    val widgetLook: Flow<String> = context.dataStore.data.map { it[widgetLookKey] ?: "plain" }
    val widgetLookUpdatedAt: Flow<Long> = context.dataStore.data.map { it[widgetLookStampKey] ?: 0L }

    suspend fun setWidgetDisplay(v: String) {
        context.dataStore.edit { it[widgetDisplayKey] = v; it[widgetDisplayStampKey] = com.eumeter.app.domain.sync.SyncStamp.now() }
    }
    suspend fun setWidgetLook(v: String) {
        context.dataStore.edit { it[widgetLookKey] = v; it[widgetLookStampKey] = com.eumeter.app.domain.sync.SyncStamp.now() }
    }

    // ── Motion (record-wide, synced) ──────────────────────────────────────
    // How eumeter moves (Jim, 2026-10-30, chosen in the animation
    // playground): "expressive" = apps zoom out of their panel, drawers grow
    // from theirs, rooms open through a door, cabinets pull open like a
    // filing drawer; "classic" = instant overlays and the plain crossfade.
    private val motionKey = stringPreferencesKey("motion")
    private val motionStampKey = longPreferencesKey("motion_updated_at")
    val motion: Flow<String> = context.dataStore.data.map { it[motionKey] ?: "expressive" }
    val motionUpdatedAt: Flow<Long> = context.dataStore.data.map { it[motionStampKey] ?: 0L }
    suspend fun setMotion(v: String) {
        context.dataStore.edit { it[motionKey] = v; it[motionStampKey] = com.eumeter.app.domain.sync.SyncStamp.now() }
    }

    // ── Record-wide settings (SYNC_ENGINE_SPEC.md — "settings") ──────────
    // Day change time and week start are THE RECORD'S calendar, not this
    // device's: they travel in data.json's `settings` array, one row per
    // key, last writer wins by updatedAt. This device's copy is a mirror
    // with a stamp: an arriving row applies only when it is newer than the
    // choice made here, so a stale row can never undo a fresh one.
    val RECORD_SETTING_KEYS = listOf("dayChangeTime", "weekStartDay", "widgetDisplay", "widgetLook", "motion")

    /** Apply a synced settings row. Returns true when the value changed. */
    suspend fun applySyncedSetting(key: String, value: String, at: Long): Boolean {
        val (valueKey, stampKey) = when (key) {
            "dayChangeTime" -> dayChangeTimeKey to dayChangeTimeStampKey
            "weekStartDay" -> weekStartDayKey to weekStartDayStampKey
            "widgetDisplay" -> widgetDisplayKey to widgetDisplayStampKey
            "widgetLook" -> widgetLookKey to widgetLookStampKey
            "motion" -> motionKey to motionStampKey
            else -> return false
        }
        val valid = when (key) {
            "dayChangeTime" -> Regex("\\d{1,2}:\\d{2}").matches(value)
            "widgetDisplay" -> value in listOf("both", "icon", "name")
            "widgetLook" -> value in com.eumeter.ui.widget.WidgetLook.keys
            "motion" -> value in listOf("expressive", "classic")
            else -> value in listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        }
        if (!valid) return false
        var applied = false
        context.dataStore.edit { p ->
            val cur = p[stampKey] ?: 0L
            if (at > cur) {
                applied = p[valueKey] != value
                p[valueKey] = value
                p[stampKey] = at
            }
        }
        return applied
    }

    // ── Retired: active time runs ─────────────────────────────────────────
    // The stopwatch/countdown machinery was removed whole (2026-11-14). Its
    // in-flight runs were kept under this key; nothing reads it any more, so
    // it is dropped once at start instead of sitting in the store for good.

    suspend fun clearRetiredTimeRuns() {
        context.dataStore.edit { it.remove(stringPreferencesKey("active_time_runs")) }
    }

    // ── The metrics eutime once forced on the record (ClearForcedClockMetricsUseCase) ──
    // The uids already cleared: one the person brings back is not cleared again.

    private val forcedClockSweptKey = stringPreferencesKey("forced_clock_swept")

    suspend fun forcedClockSwept(): Set<String> =
        context.dataStore.data.first()[forcedClockSweptKey].orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    suspend fun addForcedClockSwept(uid: String) {
        context.dataStore.edit { p ->
            p[forcedClockSweptKey] = (p[forcedClockSweptKey].orEmpty().split(',').filter { it.isNotBlank() }.toSet() + uid).joinToString(",")
        }
    }

    // ── Timer runs ────────────────────────────────────────────────────────
    // Every timer in flight (TimerEngine), written on each change: a run is
    // wall-clock anchored and must survive the process and a reboot.

    private val timerRunsKey = stringPreferencesKey("timer_runs")

    val timerRuns: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[timerRunsKey] }

    suspend fun setTimerRuns(json: String) {
        context.dataStore.edit { it[timerRunsKey] = json }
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

    // ── Armed alarms ──────────────────────────────────────────────────────
    // metric → the time its next ring's signal was set for (AlarmEngine).
    // The signal's arrival takes its entry off, so an entry whose time has
    // passed is an alarm that never fired — how a silent alarm is found.

    private val armedAlarmsKey = stringPreferencesKey("armed_alarms")

    val armedAlarms: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[armedAlarmsKey] }

    suspend fun setArmedAlarms(json: String) {
        context.dataStore.edit { it[armedAlarmsKey] = json }
    }

    // ── Install id ────────────────────────────────────────────────────────
    // Stable per-install UUID, written into the backup folder's writer marker
    // so two installs sharing one folder (a duplicate-minting configuration)
    // can be detected and reported. With the sync engine it also becomes the
    // writerId stamped on every row (SYNC_ENGINE_SPEC.md §4/§8).
    //
    // STORAGE: a file in noBackupFilesDir, NOT the DataStore — allowBackup is
    // on, and Android auto-backup restoring the DataStore onto a new phone
    // would clone the id: two live devices, one writer identity, silently
    // corrupting second-writer detection and per-writer journals. A restored
    // clone finds noBackupFilesDir empty, mints a fresh id, and is simply a
    // new writer — safe by construction. Existing installs migrate their
    // DataStore id into the file once (identity continuity: the folder's
    // .eumeter-writer marker already holds that value), then the DataStore
    // key is removed so later restores carry nothing to clone.

    private val installIdKey = stringPreferencesKey("install_id")

    suspend fun getOrCreateInstallId(): String {
        val f = java.io.File(context.noBackupFilesDir, "install-id")
        runCatching { f.readText().trim() }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val legacy = context.dataStore.data.map { it[installIdKey] }.first()
        val id = legacy ?: java.util.UUID.randomUUID().toString()
        val persisted = runCatching {
            // whole and on the disk before it is trusted: a torn id read back blank, and the phone became a new device
            com.eumeter.common.SafeFile.writeText(f, id)
            f.readText().trim() == id
        }.getOrDefault(false)
        if (persisted) {
            if (legacy != null) context.dataStore.edit { it.remove(installIdKey) }
        } else if (legacy == null) {
            // Filesystem refused noBackupFilesDir (shouldn't happen) — fall
            // back to the legacy DataStore home rather than re-minting an id
            // on every call.
            context.dataStore.edit { it[installIdKey] = id }
        }
        return id
    }

    // ── Device name (sync display) ────────────────────────────────────────
    // Human-friendly name shown wherever a change is attributed to a device
    // ("edited on Pixel 7") — travels through the snapshot's writers registry,
    // never as codes in the UX. Rename stamps updatedAt so LWW settles
    // concurrent renames.

    private val deviceNameKey = stringPreferencesKey("device_name")
    private val deviceNameUpdatedAtKey = longPreferencesKey("device_name_updated_at")
    private val knownWritersKey = stringPreferencesKey("known_writers")

    val deviceName: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[deviceNameKey] ?: android.os.Build.MODEL ?: "Phone" }

    val deviceNameUpdatedAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[deviceNameUpdatedAtKey] ?: 0L }

    suspend fun setDeviceName(name: String, stamp: Long) {
        context.dataStore.edit {
            it[deviceNameKey] = name
            it[deviceNameUpdatedAtKey] = stamp
        }
    }

    /** writerId → display info, harvested from the folder's writers registry
     *  at each sync run. JSON object string; values are either a bare name
     *  (legacy) or {"name","userUid","userName"} (stage 4). */
    val knownWriters: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[knownWritersKey] ?: "{}" }

    suspend fun setKnownWriters(json: String) {
        context.dataStore.edit { it[knownWritersKey] = json }
    }

    // ── User identity (SYNC_ENGINE_SPEC.md §10) ──────────────────────────
    // WHO recorded an edit, distinct from the device it was made on: every
    // row's writerId (the edit id) maps to a person through the writers
    // registry. Unlike the install id, the user uid SHOULD travel with the
    // person — it lives in the DataStore (auto-backup restoring it onto the
    // person's next phone is correct), and one person's devices converge to
    // one uid through their MAIN folder (min-uid adoption). A room folder
    // never changes it — other people live there.

    private val userUidKey = stringPreferencesKey("user_uid")
    private val userNameKey = stringPreferencesKey("user_name")
    private val userNameUpdatedAtKey = longPreferencesKey("user_name_updated_at")

    suspend fun getOrCreateUserUid(): String {
        context.dataStore.data.map { it[userUidKey] }.first()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val uid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        context.dataStore.edit { it[userUidKey] = uid }
        return uid
    }

    /** Main-folder convergence: this person's devices settle on one uid. */
    suspend fun adoptUserUid(uid: String) {
        context.dataStore.edit { it[userUidKey] = uid }
    }

    // ── Per-room display names (set in eusync) ────────────────────────────
    // Pseudonym here, identity there: the name THIS person goes by in one
    // specific room, applied to this writer's row when that room's record is
    // exported — the main record never carries it. JSON map:
    // "uid:<roomUid>" or "name:<lowercased room name>" → {"name","at"}.
    private val roomUserNamesKey = stringPreferencesKey("room_user_names")

    val roomUserNames: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[roomUserNamesKey] ?: "{}" }

    suspend fun setRoomUserName(key: String, name: String, at: Long) {
        context.dataStore.edit { prefs ->
            val o = runCatching { org.json.JSONObject(prefs[roomUserNamesKey] ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            o.put(key, org.json.JSONObject().put("name", name).put("at", at))
            prefs[roomUserNamesKey] = o.toString()
        }
    }

    val userName: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[userNameKey] ?: "" }

    val userNameUpdatedAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[userNameUpdatedAtKey] ?: 0L }

    suspend fun setUserName(name: String, stamp: Long) {
        context.dataStore.edit {
            it[userNameKey] = name
            it[userNameUpdatedAtKey] = stamp
        }
    }

    // ── Shared rooms (SYNC_ENGINE_SPEC.md §10) ───────────────────────────
    // Both registries are DEVICE-LOCAL (like the storage URI — SAF grants
    // don't travel). sharedRoomUids: rooms THIS user hosts whose folder is
    // merged + journaled instead of overwritten. linkedRooms: rooms joined
    // from someone else's shared folder — JSON array of
    // {"roomUid","uri","joined","readOnly"}.

    private val sharedRoomUidsKey = stringPreferencesKey("shared_room_uids")
    private val linkedRoomsKey = stringPreferencesKey("linked_rooms")

    val sharedRoomUids: Flow<Set<String>> = context.dataStore.data
        .map { prefs ->
            (prefs[sharedRoomUidsKey] ?: "")
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }

    suspend fun setSharedRoomUids(uids: Set<String>) {
        context.dataStore.edit { it[sharedRoomUidsKey] = uids.joinToString(",") }
    }

    val linkedRooms: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[linkedRoomsKey] ?: "[]" }

    suspend fun setLinkedRooms(json: String) {
        context.dataStore.edit { it[linkedRoomsKey] = json }
    }

    // Sync fast-path fingerprint: a digest of everything that could make a
    // sync run produce output (local max stamp, layout, tags, device name,
    // folder file metadata), stored after each COMPLETED full run. A
    // background run whose current fingerprint matches ends immediately —
    // the 15-minute worker's common case must cost near-nothing in battery.
    private val syncFingerprintKey = stringPreferencesKey("sync_fingerprint")

    val syncFingerprint: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[syncFingerprintKey] }

    suspend fun setSyncFingerprint(fp: String) {
        context.dataStore.edit { it[syncFingerprintKey] = fp }
    }

    /** When the last FULL (non-fast-path) run completed — the fast path
     *  yields to a thorough pass at least once a day, so a change vector the
     *  fingerprint ever missed could hide for hours, not forever. */
    // When eumeter last WROTE the record. eusync carries after that, so if
    // this is newer than eusync's last report, the carry is still owed —
    // and eumeter must say so instead of quoting a stale "carried it".
    private val lastRecordWriteAtKey = longPreferencesKey("last_record_write_at")

    val lastRecordWriteAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[lastRecordWriteAtKey] ?: 0L }

    suspend fun setLastRecordWriteAt(at: Long) {
        context.dataStore.edit { it[lastRecordWriteAtKey] = at }
    }

    private val lastFullSyncAtKey = longPreferencesKey("last_full_sync_at")

    val lastFullSyncAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[lastFullSyncAtKey] ?: 0L }

    suspend fun setLastFullSyncAt(at: Long) {
        context.dataStore.edit { it[lastFullSyncAtKey] = at }
    }

    /** Hash of which room each metric, filed note and drawer belongs to, as
     *  of the last full pass — a change means the room records are stale. */
    private val roomShapeSigKey = stringPreferencesKey("room_shape_sig")

    val roomShapeSig: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[roomShapeSigKey] ?: "" }

    suspend fun setRoomShapeSig(sig: String) {
        context.dataStore.edit { it[roomShapeSigKey] = sig }
    }

    // Layout snapshot bookkeeping: the exported layouts row must carry a NEW
    // stamp only when the layout actually changed — otherwise every backup
    // would churn the file and win LWW races it has no business winning.
    private val layoutSigKey = stringPreferencesKey("layout_snapshot_sig")
    private val layoutStampKey = longPreferencesKey("layout_snapshot_stamp")

    // ── Per-room ingest digests (targeted sync) ──────────────────────────
    // roomUid → the folder's metadata digest as of the last time this device
    // INGESTED it. A run skips a room folder whose digest has not moved,
    // instead of re-reading and re-merging every folder every time. Cleared
    // by a full pass, which re-reads everything regardless.
    private val roomIngestDigestsKey = stringPreferencesKey("room_ingest_digests")

    val roomIngestDigests: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[roomIngestDigestsKey] ?: "{}" }

    suspend fun setRoomIngestDigest(roomUid: String, digest: String) {
        context.dataStore.edit { prefs ->
            val o = runCatching { org.json.JSONObject(prefs[roomIngestDigestsKey] ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            o.put(roomUid, digest)
            prefs[roomIngestDigestsKey] = o.toString()
        }
    }

    suspend fun clearRoomIngestDigests() {
        context.dataStore.edit { it[roomIngestDigestsKey] = "{}" }
    }

    val layoutSnapshotSig: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[layoutSigKey] }

    val layoutSnapshotStamp: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[layoutStampKey] ?: 0L }

    suspend fun setLayoutSnapshot(sig: String, stamp: Long) {
        context.dataStore.edit {
            it[layoutSigKey] = sig
            it[layoutStampKey] = stamp
        }
    }

    /**
     * PER-ROOM layout snapshots: roomUid → {"sig", "stamp"}, one JSON map.
     *
     * Each room's `roomLayouts` row carries its OWN stamp, minted only when
     * THAT room's arrangement changed. One stamp shared with the home
     * grid (as before 2026-09-21) meant rearranging anything anywhere
     * re-stamped every room's row, every room's data.json changed, and
     * every room folder re-uploaded on every backup — "test rooms updated
     * regularly" while nobody had entered them (Jim).
     */
    private val roomLayoutSnapshotsKey = stringPreferencesKey("room_layout_snapshots")

    val roomLayoutSnapshots: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[roomLayoutSnapshotsKey] ?: "{}" }

    suspend fun setRoomLayoutSnapshot(roomUid: String, sig: String, stamp: Long) {
        context.dataStore.edit { prefs ->
            val o = runCatching { org.json.JSONObject(prefs[roomLayoutSnapshotsKey] ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            o.put(roomUid, org.json.JSONObject().put("sig", sig).put("stamp", stamp))
            prefs[roomLayoutSnapshotsKey] = o.toString()
        }
    }

    /** The panel grid as the QUICK PUSH last saw it — a cheap digest, so a
     *  layout-only change (nothing in the stamped tables moved) still opens
     *  the gate; the push then mints the layout stamp and journals it. */
    private val quickLayoutSigKey = stringPreferencesKey("quick_layout_sig")

    val quickLayoutSig: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[quickLayoutSigKey] }

    suspend fun setQuickLayoutSig(sig: String) {
        context.dataStore.edit { it[quickLayoutSigKey] = sig }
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
    private val dayChangeTimeStampKey = longPreferencesKey("day_change_time_updated_at")

    val dayChangeTime: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[dayChangeTimeKey] ?: "04:00" }

    /** When the person last chose the day change time here — the row's updatedAt in the record. */
    val dayChangeTimeUpdatedAt: Flow<Long> = context.dataStore.data
        .map { prefs -> prefs[dayChangeTimeStampKey] ?: 0L }

    suspend fun setDayChangeTime(time: String) {
        context.dataStore.edit {
            it[dayChangeTimeKey] = time
            it[dayChangeTimeStampKey] = com.eumeter.app.domain.sync.SyncStamp.now()
        }
    }

    // ── Cabinet classic view ──────────────────────────────────────────────
    // FILING_CABINET_SPEC.md §8: "two views, one toggle, remembered per
    // device". The last view you chose is the view every drawer opens in
    // until you switch again; the sort column and direction travel with it.
    // The opened ledger is device-local by nature — when YOU last opened a
    // note is not a fact about the note.

    private val cabinetListViewKey = booleanPreferencesKey("cabinet_list_view")
    private val homeListViewKey    = booleanPreferencesKey("home_list_view")

    /** Home shown as a cabinet's list (FILING_CABINET_SPEC.md §17.6) — behind the gear. */
    val homeListView: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[homeListViewKey] ?: false }

    suspend fun setHomeListView(list: Boolean) {
        context.dataStore.edit { it[homeListViewKey] = list }
    }
    private val cabinetSortKey     = stringPreferencesKey("cabinet_sort")
    private val cabinetOpenedKey   = stringPreferencesKey("cabinet_opened")

    val cabinetListView: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[cabinetListViewKey] ?: false }

    suspend fun setCabinetListView(list: Boolean) {
        context.dataStore.edit { it[cabinetListViewKey] = list }
    }

    // PER CABINET (Jim, 2026-11-06: "changing one cabinet view to list
    // shouldn't change where all others start, leave at what was last used
    // per cabinet"). Each cabinet you toggle remembers its own view here;
    // one you never toggled opens as the old device-wide choice above.
    // Device-local like the rest: how YOU last looked at a cabinet is not a
    // fact about the cabinet. Stored "uid=1\nuid=0".
    private val cabinetViewByUidKey = stringPreferencesKey("cabinet_view_by_uid")

    val cabinetViewByUid: Flow<Map<String, Boolean>> = context.dataStore.data
        .map { prefs -> parseCabinetViews(prefs[cabinetViewByUidKey]) }

    suspend fun setCabinetListViewFor(drawerUid: String, list: Boolean) {
        context.dataStore.edit { prefs ->
            val m = parseCabinetViews(prefs[cabinetViewByUidKey]).toMutableMap()
            m[drawerUid] = list
            prefs[cabinetViewByUidKey] = m.entries.joinToString("\n") { (k, v) -> k + "=" + (if (v) "1" else "0") }
        }
    }

    // LEFT WITHOUT A PANEL ON PURPOSE (Jim, 2026-11-07: removing a panel
    // no longer archives or asks; the thing stays in the record with no
    // panel, findable under the gear's "No panel here"). Device-local like
    // panels themselves: the two repairs that supply a missing panel
    // (RepairArchiveInvariant, RepairCabinets' filing panels) skip these
    // ids, and the mark comes off the moment a panel for it exists again.
    private val unpanelledKey = stringPreferencesKey("unpanelled_metric_ids")

    val unpanelledMetricIds: Flow<Set<Long>> = context.dataStore.data
        .map { prefs -> parseIds(prefs[unpanelledKey]) }

    suspend fun markUnpanelled(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { prefs -> prefs[unpanelledKey] = (parseIds(prefs[unpanelledKey]) + ids).joinToString(",") }
    }

    suspend fun clearUnpanelled(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { prefs -> prefs[unpanelledKey] = (parseIds(prefs[unpanelledKey]) - ids.toSet()).joinToString(",") }
    }

    private fun parseIds(raw: String?): Set<Long> =
        raw.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    private fun parseCabinetViews(raw: String?): Map<String, Boolean> =
        raw.orEmpty().lineSequence().filter { it.contains('=') }
            .associate { line -> line.substringBeforeLast('=') to (line.substringAfterLast('=') == "1") }

    /** "COLUMN:asc" / "COLUMN:desc" — the classic view's sort. */
    val cabinetSort: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[cabinetSortKey] ?: "NAME:asc" }

    suspend fun setCabinetSort(sort: String) {
        context.dataStore.edit { it[cabinetSortKey] = sort }
    }

    /** JSON of list-item key → epoch ms last opened on this device. */
    val cabinetOpened: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[cabinetOpenedKey] }

    suspend fun markCabinetOpened(key: String) {
        context.dataStore.edit {
            it[cabinetOpenedKey] = com.eumeter.ui.cabinet.OpenedLedger.withOpened(it[cabinetOpenedKey], key)
        }
    }

    // ── Filing: home is the top of the tree (FILING_CABINET_SPEC.md §16) ──

    /** The one-time lift of the legacy default cabinet's root notes to home — run once per device. */
    private val cabinetHomeTransitionKey = booleanPreferencesKey("cabinet_home_transition_done")

    val cabinetHomeTransitionDone: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[cabinetHomeTransitionKey] ?: false }

    suspend fun setCabinetHomeTransitionDone() {
        context.dataStore.edit { it[cabinetHomeTransitionKey] = true }
    }

    /** The one-time move of alarms on the old pre-filled calm tone to RANDOM. */
    private val alarmSoundRandomKey = booleanPreferencesKey("alarm_sound_random_migrated")

    val alarmSoundRandomMigrated: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[alarmSoundRandomKey] ?: false }

    suspend fun setAlarmSoundRandomMigrated() {
        context.dataStore.edit { it[alarmSoundRandomKey] = true }
    }

    /** The one-time pull-up of panels a cross-surface displacement stranded far down a cabinet — run once per device. */
    private val cabinetGapsClosedKey = booleanPreferencesKey("cabinet_gaps_closed")

    val cabinetGapsClosed: Flow<Boolean> = context.dataStore.data
        .map { prefs -> prefs[cabinetGapsClosedKey] ?: false }

    suspend fun setCabinetGapsClosed() {
        context.dataStore.edit { it[cabinetGapsClosedKey] = true }
    }

    /**
     * Where a loose note starts, for the GENERAL record: a FilingKeys key —
     * "unsorted" (default), "home", or "drawer:<uid>". Device-local; a
     * room's loose notes always start in that room's Unsorted.
     */
    private val newNotesGoToKey = stringPreferencesKey("new_notes_go_to")

    val newNotesGoTo: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[newNotesGoToKey] ?: com.eumeter.ui.cabinet.FilingKeys.UNSORTED }

    suspend fun setNewNotesGoTo(key: String) {
        context.dataStore.edit { it[newNotesGoToKey] = key }
    }

    /** JSON ledger of File-in destination key → when last used here; the picker lifts the newest to the top. */
    private val filingRecentsKey = stringPreferencesKey("filing_recents")

    val filingRecents: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[filingRecentsKey] }

    suspend fun markFiledTo(key: String) {
        context.dataStore.edit {
            it[filingRecentsKey] = com.eumeter.ui.cabinet.FilingRecents.withUsed(it[filingRecentsKey], key)
        }
    }

    // ── Theme colour ─────────────────────────────────────────────────────
    /** The app's accent, a hex like a metric colour; null = the standard amber. */
    private val themeColorKey = stringPreferencesKey("theme_color_hex")

    val themeColorHex: Flow<String?> = context.dataStore.data
        .map { prefs -> prefs[themeColorKey]?.takeIf { it.isNotBlank() } }

    suspend fun setThemeColorHex(hex: String?) {
        context.dataStore.edit {
            if (hex.isNullOrBlank()) it.remove(themeColorKey) else it[themeColorKey] = hex
        }
    }

    /**
     * The look as stored (dark?, theme colour), read at once: what a screen's FIRST frame is drawn with, so it
     * never shows the default look (dark, amber) and then switches to the person's own a moment later, when the
     * flows above have loaded (docs/FIRST_FRAME_2026-12.md). The flows follow every change after. Waits at most
     * a moment for the store; past that the defaults, as before.
     */
    fun lookNow(): Pair<Boolean, String?> = runCatching {
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(300) { context.dataStore.data.first() } }
    }.getOrNull()?.let { p ->
        drawDark(themeChoiceOf(p[themeFollowsDeviceKey], p[isDarkThemeKey]), deviceDarkNow()) to p[themeColorKey]?.takeIf { it.isNotBlank() }
    } ?: (true to null)

    companion object {
        /** What is kept, as the family's choice: Dark where nothing is kept (docs/FAMILY_UI.md §19). */
        fun themeChoiceOf(followsDevice: Boolean?, dark: Boolean?): com.eumeter.look.EuThemeChoice = when {
            followsDevice == true -> com.eumeter.look.EuThemeChoice.SYSTEM
            dark == false -> com.eumeter.look.EuThemeChoice.LIGHT
            else -> com.eumeter.look.EuThemeChoice.DARK
        }

        fun drawDark(choice: com.eumeter.look.EuThemeChoice, deviceDark: Boolean): Boolean = when (choice) {
            com.eumeter.look.EuThemeChoice.DARK -> true
            com.eumeter.look.EuThemeChoice.LIGHT -> false
            com.eumeter.look.EuThemeChoice.SYSTEM -> deviceDark
        }
    }
}
