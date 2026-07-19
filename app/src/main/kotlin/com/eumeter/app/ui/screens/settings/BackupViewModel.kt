package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.usecase.BackupResult
import com.eumeter.app.domain.usecase.BackupUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class BackupState {
    object Idle       : BackupState()
    object InProgress : BackupState()
    /** Counts let the user see exactly how much a backup touched (0 = nothing changed). */
    data class Success(val filesWritten: Int, val filesCopied: Int) : BackupState()
    data class Error(val message: String) : BackupState()
}

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backupUseCase: BackupUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun startBackup() {
        if (_state.value is BackupState.InProgress) return
        _state.value = BackupState.InProgress
        viewModelScope.launch(Dispatchers.IO) {
            _state.value = when (val result = backupUseCase()) {
                is BackupResult.Success      -> BackupState.Success(result.filesWritten, result.filesCopied)
                is BackupResult.Error        -> BackupState.Error(result.message)
            }
        }
    }

    fun acknowledge() {
        _state.value = BackupState.Idle
    }
}
