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
    private val quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase,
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

    /** The FULL check: write the whole record, then hand off to eusync. */
    fun startBackup() = runner.start("manual")

    /**
     * The QUICK exchange: commit whatever this device has just written, then
     * ask eusync for everyone else's recent work. Journals both ways, no
     * walk — seconds rather than the full pass's minutes, which is why it is
     * the default the sync button means.
     */
    fun requestQuickSync() {
        // force on both halves: a press means now, whatever an automatic
        // push or pull happened a moment ago.
        quickPush.request("sync-button", force = true)
        quickPush.requestPull("sync-button", force = true)
    }

    fun acknowledge() = runner.acknowledge()
}
