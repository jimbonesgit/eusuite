package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsDataStore,
) : ViewModel() {

    val pulseGraceMinutes: StateFlow<Int> = settings.pulseGraceMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 5)

    val defaultEditLockMode: StateFlow<String> = settings.defaultEditLockMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "GRACE_WINDOW")

    val isDarkTheme: StateFlow<Boolean> = settings.isDarkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setPulseGraceMinutes(minutes: Int) {
        viewModelScope.launch { settings.setPulseGraceMinutes(minutes) }
    }

    fun setDefaultEditLockMode(mode: String) {
        viewModelScope.launch { settings.setDefaultEditLockMode(mode) }
    }

    fun setIsDarkTheme(dark: Boolean) {
        viewModelScope.launch { settings.setIsDarkTheme(dark) }
    }
}
