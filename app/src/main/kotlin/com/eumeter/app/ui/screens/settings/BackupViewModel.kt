package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.usecase.BackupRunner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
    private val runner: BackupRunner,
) : ViewModel() {

    /** Mirrors the process-scoped runner: reopening Settings mid-run shows the
     *  spinner again; a finished run's result waits here until acknowledged. */
    val state: StateFlow<BackupState> = runner.state
        .map { rs ->
            when (rs) {
                is BackupRunner.State.Idle    -> BackupState.Idle
                is BackupRunner.State.Running -> BackupState.InProgress
                is BackupRunner.State.Done    -> BackupState.Success(rs.filesWritten, rs.filesCopied)
                is BackupRunner.State.Failed  -> BackupState.Error(rs.message)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BackupState.Idle)

    fun startBackup() = runner.start("manual")

    fun acknowledge() = runner.acknowledge()
}
