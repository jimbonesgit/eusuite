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
        return when (entryPoint.backupUseCase()()) {
            is BackupResult.Success -> Result.success()
            is BackupResult.Error   -> Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "eumeter_backup_daily"
    }
}
