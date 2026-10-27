package com.eumeter.app.domain.usecase

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.delay

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RunKeepAliveEntryPoint {
    fun backupRunner(): BackupRunner
}

/**
 * Does no work of its own: it exists so that, for as long as a
 * [BackupRunner] run is going, the process is running a job and Android
 * does not freeze it (see BackupRunner.keepProcessAlive). Ends a beat
 * after the runner goes idle — the runner starts its pending follow-up
 * within that beat, so a queued run is covered too.
 */
class RunKeepAliveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val runner = EntryPointAccessors.fromApplication(
            applicationContext, RunKeepAliveEntryPoint::class.java,
        ).backupRunner()
        val until = System.currentTimeMillis() + MAX_MS
        var idleBeats = 0
        while (System.currentTimeMillis() < until && !isStopped) {
            if (runner.state.value is BackupRunner.State.Running) idleBeats = 0 else idleBeats++
            if (idleBeats >= 3) break
            delay(1_000)
        }
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "eumeter-run-keepalive"
        /** Longer than any sane run; a stuck one must not hold a job slot for good. */
        private const val MAX_MS = 30 * 60_000L
    }
}
