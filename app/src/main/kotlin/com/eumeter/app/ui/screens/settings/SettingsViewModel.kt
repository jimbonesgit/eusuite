package com.eumeter.app.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.usecase.BackupWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
) : ViewModel() {

    val pulseGraceMinutes: StateFlow<Int> = settings.pulseGraceMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 5)

    val defaultEditLockMode: StateFlow<String> = settings.defaultEditLockMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "GRACE_WINDOW")

    val isDarkTheme: StateFlow<Boolean> = settings.isDarkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val storageFolderUri: StateFlow<String?> = settings.storageFolderUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val backupSchedule: StateFlow<String> = settings.backupSchedule
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "manual")

    val lastBackupReport: StateFlow<String?> = settings.lastBackupReport
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPulseGraceMinutes(minutes: Int) {
        viewModelScope.launch { settings.setPulseGraceMinutes(minutes) }
    }

    fun setDefaultEditLockMode(mode: String) {
        viewModelScope.launch { settings.setDefaultEditLockMode(mode) }
    }

    fun setIsDarkTheme(dark: Boolean) {
        viewModelScope.launch { settings.setIsDarkTheme(dark) }
    }

    fun setStorageFolderUri(uri: String) {
        viewModelScope.launch { settings.setStorageFolderUri(uri) }
    }

    fun setBackupSchedule(schedule: String) {
        viewModelScope.launch { settings.setBackupSchedule(schedule) }
        val wm = WorkManager.getInstance(context)
        // "sync" = multi-device mode: 15 min is WorkManager's periodic floor;
        // on-open and on-close triggers (MainActivity) cover the foreground.
        // REPLACE, not KEEP: the user just chose — a leftover request with the
        // OLD period must not survive the switch.
        val request = when (schedule) {
            "daily" -> PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build()
            "sync" -> PeriodicWorkRequestBuilder<BackupWorker>(15, TimeUnit.MINUTES).build()
            else -> null
        }
        if (request != null) {
            wm.enqueueUniquePeriodicWork(
                BackupWorker.WORK_NAME,
                ExistingPeriodicWorkPolicy.REPLACE,
                request,
            )
        } else {
            wm.cancelUniqueWork(BackupWorker.WORK_NAME)
        }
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
}
