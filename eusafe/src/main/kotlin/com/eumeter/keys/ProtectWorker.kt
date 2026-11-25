package com.eumeter.keys

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.eumeter.keys.ui.ProtectRunner
import java.util.concurrent.TimeUnit

/**
 * Sealed backups that are due, while eusafe isn't open (docs/EUSAFE_PROTECT.md):
 * every few hours Android lets this run; each switched-on app is backed up
 * once a day. It never opens the vault and shows nothing; a failure is kept
 * for Protect's row and said the next time eusafe is opened.
 */
class ProtectWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val device = AndroidPlatform(applicationContext).loadDevice() ?: return Result.success()
        val runner = ProtectRunner(AndroidProtect(applicationContext)).apply { deviceId = device.deviceId }
        if (runner.state.apps.none { it.value.on }) return Result.success()
        runCatching { runner.runDue() }
        return Result.success()
    }

    companion object {
        /** Once, soon: an app just switched on from eumeter's "What is recorded" gets its first backup (runDue). */
        fun soon(ctx: Context) = runCatching {
            WorkManager.getInstance(ctx).enqueueUniqueWork("eulock-protect-soon", androidx.work.ExistingWorkPolicy.KEEP,
                androidx.work.OneTimeWorkRequestBuilder<ProtectWorker>().build())
        }
        /** Asked once per start of eusafe; KEEP leaves a scheduled job as it is. */
        fun schedule(ctx: Context) = runCatching {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("eulock-protect", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ProtectWorker>(6, TimeUnit.HOURS).build())
        }
    }
}
