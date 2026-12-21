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
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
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

    /**
     * A BIG INGEST IS LANDING — the record is being rewritten wholesale and
     * the app is not usable yet.
     *
     * 2026-09-10: a 525-note vault imported on the desktop reached the
     * phone as a 65 MB journal. Ingesting it took minutes, during which
     * every screen still LOOKED ready: panels drawn, the editor open and
     * accepting text, the sync arrow finishing and reporting success. A
     * standing note edited in that window was lost.
     *
     * The rule this encodes: never present a working app while it is not
     * one. Anything that would write into the record asks this first and
     * says "still landing" instead of taking an edit it may drop. Small
     * ingests never set it — the ordinary run must stay invisible.
     */
    private val _heavyIngest = MutableStateFlow(false)
    val heavyIngest: StateFlow<Boolean> = _heavyIngest.asStateFlow()

    /** How many foreign rows make a run "heavy" — an ordinary sync moves a
     *  handful, a vault import moves thousands. */
    fun setHeavyIngest(active: Boolean) { _heavyIngest.value = active }

    /**
     * A RUN MUST NOT BE FROZEN HALFWAY. Most runs start from a broadcast
     * (eusync just pulled) or from leaving the app — and from that moment
     * eumeter is a cached background process, which Android starves and
     * freezes at will. backup-diagnostics on the phone showed the same
     * ingest at 0.2 s when the app was in front and 13 MINUTES when it was
     * not (2026-10-11 12:59: "TIMING ingest 782842ms" for one row), with
     * fingerprint phases of 20 minutes: not work, waiting. A WorkManager job
     * held open for the run's duration keeps the process schedulable —
     * the same reason eusync's carries run as jobs.
     */
    private fun keepProcessAlive() = runCatching {
        androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
            RunKeepAliveWorker.WORK_NAME,
            androidx.work.ExistingWorkPolicy.KEEP,
            androidx.work.OneTimeWorkRequestBuilder<RunKeepAliveWorker>()
                .setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build(),
        )
    }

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
        val startedAt = System.currentTimeMillis()
        _state.value = State.Running(startedAt)
        com.eumeter.app.FreezeWatch.note("backup start [$trigger]")
        keepProcessAlive()
        scope.launch {
            // NEVER STUCK RUNNING. A run that threw (rather than returning
            // an Error) left the state at Running for the life of the
            // process: the sync arrow spun forever, and — because a start
            // while Running is refused — nothing synced again until the
            // app was killed. "eusync says carried but the arrow is still
            // turning and the updates are missing" (Jim, 2026-09-23).
            _state.value = try {
                when (val result = backupUseCase(trigger = trigger)) {
                    is BackupResult.Success -> State.Done(result.filesWritten, result.filesCopied)
                    is BackupResult.Error   -> State.Failed(result.message)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                com.eumeter.app.FreezeWatch.note("backup threw [$trigger]: $e")
                State.Failed(plainBackupFailure(e))
            }
            com.eumeter.app.FreezeWatch.note("backup end [$trigger]: ${_state.value::class.simpleName}")
            // TELL EUSYNC THE FOLDER HAS BEEN READ (2026-12-21). eusync says "new lines are in the folder" in the
            // report of the run that brought them; if that one report found this app frozen, or this run was cut
            // short, nothing said it again and the lines waited for the hourly pass. eusync now repeats it until
            // it hears this (EusyncStore.owe): a run that began at [startedAt] and ended well has read everything
            // that was in the folder by then. Not a request to sync; no network anywhere in it.
            if (_state.value is State.Done) runCatching {
                context.sendBroadcast(
                    android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
                        .setPackage("com.eumeter.eusync")
                        .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        // an eusync from before this word reads the broadcast as an ask: "quick" keeps that ask the
                        // cheap one (journals only, one waiting at most), never a pass over the record
                        .putExtra("quick", true)
                        .putExtra("ingested_started_at", startedAt),
                )
            }
            // The run that was in flight may have started BEFORE the change
            // the queued request cares about — so it runs, rather than being
            // assumed redundant. Its own fast path makes that cheap.
            pending?.let { next ->
                pending = null
                start(next)
            }
            // Whatever happened, the record is settled again.
            _heavyIngest.value = false
        }
    }

    fun acknowledge() {
        if (_state.value !is State.Running) _state.value = State.Idle
    }
}

/**
 * A failed write, in plain words (walkthrough 2026-11-21): the Settings row
 * used to show the raw exception text, or a bare class name such as
 * "SecurityException". The messages eumeter writes itself (IOException with
 * a sentence) pass through; the platform's own become what to do about them.
 */
fun plainBackupFailure(e: Throwable): String = when (e) {
    is SecurityException ->
        "eumeter no longer has access to the record folder — choose it again under Storage folder."
    is java.io.FileNotFoundException ->
        "The record folder can't be found — it may have been moved or deleted. Choose it again under Storage folder."
    is OutOfMemoryError ->
        "The phone ran out of memory while writing the record. It will try again."
    is java.io.IOException -> e.message?.takeIf { it.isNotBlank() }
        ?: "The record folder couldn't be written to. It will try again."
    else -> "Something unexpected stopped the record being written. It will try again."
}
