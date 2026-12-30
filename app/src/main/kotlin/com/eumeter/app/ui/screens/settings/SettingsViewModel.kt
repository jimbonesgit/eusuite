package com.eumeter.app.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.ui.cabinet.pathLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase,
    /** The one-time vault import (FILING_CABINET_SPEC.md §5) — a record-level
     *  move, offered here rather than on the home add menu. */
    val importer: com.eumeter.app.domain.usecase.VaultImporter,
    /** History from the Habits app, and voice notes recorded elsewhere —
     *  the other two ways something made outside comes into the record. */
    val habitsImporter: com.eumeter.app.domain.usecase.HabitsImporter,
    val voiceImporter: com.eumeter.app.domain.usecase.VoiceNoteImporter,
    private val tagRepository: com.eumeter.app.domain.repository.TagRepository,
    private val fileNote: com.eumeter.app.domain.usecase.FileNoteUseCase,
    private val backgrounds: com.eumeter.app.data.appearance.BackgroundRepository,
    private val runner: com.eumeter.app.domain.usecase.BackupRunner,
) : ViewModel() {

    /** The managed tag list, for tagging voice notes as they are imported. */
    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    // ── New notes go to (FILING_CABINET_SPEC.md §16) ─────────────────────
    /** Where a loose note starts in the general record: "unsorted" (default), "home", or "drawer:<uid>". */
    val newNotesGoTo: StateFlow<String> = settings.newNotesGoTo
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.eumeter.ui.cabinet.FilingKeys.UNSORTED)

    fun setNewNotesGoTo(key: String) {
        viewModelScope.launch { settings.setNewNotesGoTo(key) }
    }

    /** The general record's tree as destinations, and the label of the current choice. */
    suspend fun newNoteDestinations(): List<com.eumeter.ui.cabinet.WindowDestination> =
        fileNote.destinationsForRecord(null, current = "")

    suspend fun newNotesGoToLabel(): String {
        val key = settings.newNotesGoTo.first()
        // The whole chain ("Work › Inbox"): the tree's labels are bare names.
        return newNoteDestinations().pathLabel(key)
            ?: com.eumeter.app.domain.sync.SyncStamp.UNSORTED_CABINET_NAME
    }

    val pulseGraceMinutes: StateFlow<Int> = settings.pulseGraceMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 5)

    val defaultEditLockMode: StateFlow<String> = settings.defaultEditLockMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "GRACE_WINDOW")

    /** The app's accent colour, null = the standard amber (§ theme colour, 2026-09-15). */
    val themeColorHex: StateFlow<String?> = settings.themeColorHex
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setThemeColorHex(hex: String?) {
        viewModelScope.launch { settings.setThemeColorHex(hex) }
    }

    /** Dark, Light or As the device (eu-look's three; docs/SWEEP_2026-12-20.md E1). */
    val themeChoice: StateFlow<com.eumeter.look.EuThemeChoice> = settings.themeChoice
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.eumeter.look.EuThemeChoice.DARK)

    val isDarkTheme: StateFlow<Boolean> = settings.isDarkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** The main record's background picture as a readable file here, or null for none. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val homeBackgroundPath: StateFlow<String?> = kotlinx.coroutines.flow.combine(
        backgrounds.tick, com.eumeter.app.domain.SyncEvents.filesTick, settings.homeBackgroundPath, settings.storageFolderUri,
    ) { _, _, _, _ -> Unit }
        .mapLatest { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { backgrounds.resolve(null) }.getOrNull() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val homeSwipeDownNotifications: StateFlow<Boolean> = settings.homeSwipeDownNotifications
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setHomeSwipeDownNotifications(on: Boolean) { viewModelScope.launch { settings.setHomeSwipeDownNotifications(on) } }

    val showUnlinkedApps: StateFlow<Boolean> = settings.showUnlinkedApps
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    fun setShowUnlinkedApps(on: Boolean) { viewModelScope.launch { settings.setShowUnlinkedApps(on) } }

    val newAppTiles: StateFlow<Boolean> = settings.newAppTiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setNewAppTiles(on: Boolean) { viewModelScope.launch { settings.setNewAppTiles(on) } }

    /**
     * Choose (or clear, with null) the main record's background picture. It
     * becomes a file of the record (BackgroundFormat) and syncs; without a
     * storage folder it stays a copy in this device's files, as before.
     */
    fun setHomeBackground(uri: android.net.Uri?) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { backgrounds.set(null, uri) } }
    }

    val storageFolderUri: StateFlow<String?> = settings.storageFolderUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What the sync button asks eusync for: "quick" (default) or "full". */
    val syncMode: StateFlow<String> = settings.syncMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "quick")

    val lastBackupReport: StateFlow<String?> = settings.lastBackupReport
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPulseGraceMinutes(minutes: Int) {
        viewModelScope.launch { settings.setPulseGraceMinutes(minutes) }
    }

    fun setDefaultEditLockMode(mode: String) {
        viewModelScope.launch { settings.setDefaultEditLockMode(mode) }
    }

    fun setThemeChoice(choice: com.eumeter.look.EuThemeChoice) {
        viewModelScope.launch { settings.setThemeChoice(choice) }
    }

    fun setIsDarkTheme(dark: Boolean) {
        viewModelScope.launch { settings.setIsDarkTheme(dark) }
    }

    val followLayouts: StateFlow<Boolean> = settings.followLayouts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setFollowLayouts(on: Boolean) {
        viewModelScope.launch { settings.setFollowLayouts(on) }
    }

    fun setStorageFolderUri(uri: String) {
        viewModelScope.launch { settings.setStorageFolderUri(uri) }
    }

    /** A folder the person CHOSE: what it already holds is read at once, not
     *  at the next opening (the home kept saying "Welcome" over a whole
     *  record, 2026-12-20). A move of the record sets its own folder above. */
    fun chooseStorageFolder(uri: String) {
        viewModelScope.launch {
            settings.setStorageFolderUri(uri)
            runner.start("folder-chosen", queueIfBusy = true)
        }
    }

    fun setSyncMode(mode: String) {
        viewModelScope.launch { settings.setSyncMode(mode) }
    }

    val deviceName: StateFlow<String> = settings.deviceName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun setDeviceName(name: String) {
        viewModelScope.launch {
            settings.setDeviceName(
                name.trim().ifBlank { android.os.Build.MODEL ?: "Phone" },
                com.eumeter.app.domain.sync.SyncStamp.now(),
            )
        }
    }

    // The PERSON, distinct from the device (SYNC_ENGINE_SPEC.md §10): shown
    // as the recorder of edits in shared rooms ("Jim · phone").
    val userName: StateFlow<String> = settings.userName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** When eumeter last wrote the record — compared against eusync's
     *  report so the UI can tell "carried" from "carry still owed". */
    val lastBackupAt: StateFlow<Long> = settings.lastRecordWriteAt
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun setUserName(name: String) {
        viewModelScope.launch {
            settings.setUserName(name.trim(), com.eumeter.app.domain.sync.SyncStamp.now())
        }
    }

    val dayChangeTime: StateFlow<String> = settings.dayChangeTime
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "04:00")

    fun setDayChangeTime(time: String) {
        viewModelScope.launch { settings.setDayChangeTime(time) }
    }

    val weekStartDay: StateFlow<String> = settings.weekStartDay
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "MON")

    fun setWeekStartDay(day: String) {
        viewModelScope.launch { settings.setWeekStartDay(day) }
    }

    val widgetDefaults: StateFlow<com.eumeter.ui.widget.WidgetDefaults> =
        kotlinx.coroutines.flow.combine(settings.widgetDisplay, settings.widgetLook) { d, t ->
            com.eumeter.ui.widget.WidgetDefaults(
                com.eumeter.ui.widget.WidgetDefaults.displayOf(d), com.eumeter.ui.widget.WidgetDefaults.lookOf(t),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.eumeter.ui.widget.WidgetDefaults())

    val phoneUseEnabled: StateFlow<Boolean> = settings.phoneUseEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun phoneUseAccess(): Boolean = phoneUseImport.hasAccess()
    fun setPhoneUseEnabled(on: Boolean) {
        viewModelScope.launch {
            settings.setPhoneUseEnabled(on)
            if (on) runCatching { phoneUseImport.run(force = true) }
        }
    }
    fun importPhoneUseNow() { viewModelScope.launch { runCatching { phoneUseImport.run(force = true) } } }

    fun setWidgetDisplay(d: com.eumeter.ui.widget.WidgetDisplay) { viewModelScope.launch { settings.setWidgetDisplay(d.key) } }
    fun setWidgetLook(l: com.eumeter.ui.widget.WidgetLook) { viewModelScope.launch { settings.setWidgetLook(l.key) } }

    /** Settings › Motion: "classic" or "expressive" (record-wide, synced). */
    val motion: StateFlow<String> = settings.motion
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "expressive")
    fun setClassicMotion(classic: Boolean) { viewModelScope.launch { settings.setMotion(if (classic) "classic" else "expressive") } }
}
