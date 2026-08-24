package com.eumeter.app.domain.usecase

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns manual backup execution OUTSIDE any screen's lifecycle. The old wiring
 * ran the backup in the Settings screen's ViewModel scope — navigating away
 * CANCELLED the backup mid-run and lost the progress indicator, which read as
 * "it just silently stopped". This runner's scope belongs to the process:
 * leave the screen, come back, the same run is still going and its state says
 * so; the result stays visible until acknowledged.
 */
@Singleton
class BackupRunner @Inject constructor(
    private val backupUseCase: BackupUseCase,
) {
    sealed class State {
        object Idle : State()
        data class Running(val startedAt: Long) : State()
        data class Done(val filesWritten: Int, val filesCopied: Int) : State()
        data class Failed(val message: String) : State()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(trigger: String) {
        if (_state.value is State.Running) return
        _state.value = State.Running(System.currentTimeMillis())
        scope.launch {
            _state.value = when (val result = backupUseCase(trigger = trigger)) {
                is BackupResult.Success -> State.Done(result.filesWritten, result.filesCopied)
                is BackupResult.Error   -> State.Failed(result.message)
            }
        }
    }

    fun acknowledge() {
        if (_state.value !is State.Running) _state.value = State.Idle
    }
}
