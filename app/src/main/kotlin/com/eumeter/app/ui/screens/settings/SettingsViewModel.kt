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
        if (schedule == "daily") {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build()
            wm.enqueueUniquePeriodicWork(
                BackupWorker.WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        } else {
            wm.cancelUniqueWork(BackupWorker.WORK_NAME)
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
