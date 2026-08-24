package com.eumeter.app.domain.usecase

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * WorkManager worker that runs [BackupUseCase] in the background.
 *
 * Uses Hilt's [EntryPointAccessors] to pull [BackupUseCase] from the singleton
 * component without needing HiltWorkerFactory or manifest changes.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackupWorkerEntryPoint {
    fun backupUseCase(): BackupUseCase
}

class BackupWorker(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            BackupWorkerEntryPoint::class.java,
        )
        return when (val result = entryPoint.backupUseCase()(trigger = "daily worker")) {
            is BackupResult.Success -> Result.success()
            is BackupResult.Error   ->
                // No folder chosen = nothing to back up to — retrying can't
                // help and would just burn the backoff budget. Real failures
                // (flaky provider listings, IO errors) retry with backoff.
                if (result.message.contains("No storage folder", ignoreCase = true)) Result.success()
                else Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "eumeter_backup_daily"
    }
}
