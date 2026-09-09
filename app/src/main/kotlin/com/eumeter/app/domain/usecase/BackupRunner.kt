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

    /** One pending follow-up run, at most. A check the user is waiting on
     *  must not be swallowed because a scheduled sweep happened to be in
     *  flight — it waits its turn instead of vanishing. More than one
     *  pending request collapses to one: they would do the same work. */
    @Volatile
    private var pending: String? = null

    // Synchronised: the receiver (main thread) and the worker (IO) both
    // start runs, and an unlocked check-then-set let two starts launch
    // two runs — the second's pending request overwriting the first's.
    @Synchronized
    fun start(trigger: String, queueIfBusy: Boolean = false) {
        if (_state.value is State.Running) {
            if (queueIfBusy) pending = trigger
            return
        }
        _state.value = State.Running(System.currentTimeMillis())
        scope.launch {
            _state.value = when (val result = backupUseCase(trigger = trigger)) {
                is BackupResult.Success -> State.Done(result.filesWritten, result.filesCopied)
                is BackupResult.Error   -> State.Failed(result.message)
            }
            // The run that was in flight may have started BEFORE the change
            // the queued request cares about — so it runs, rather than being
            // assumed redundant. Its own fast path makes that cheap.
            pending?.let { next ->
                pending = null
                start(next)
            }
        }
    }

    fun acknowledge() {
        if (_state.value !is State.Running) _state.value = State.Idle
    }
}
