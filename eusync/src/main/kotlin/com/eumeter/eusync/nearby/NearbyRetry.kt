package com.eumeter.eusync.nearby

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * THE PHONE'S OWN TRY, WITH NO SERVICE RUNNING. Out of range nothing of Nearby runs and nothing is shown, so the way
 * back is the computer's knock ([NearbyReceiver], every 25 seconds while the computer waits) and, for the case Android
 * does not pass a knock on, this: one try every quarter of an hour (the shortest Android allows; in deep sleep it is
 * put off), while Nearby is on. While the link is up it finds nothing to do.
 */
class NearbyRetry(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        runCatching { NearbyLink.tryNow(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val WORK = "eusync-nearby"

        /** Follows the switch: there while Nearby is on and a computer is chosen, gone otherwise. */
        fun follow(ctx: Context) {
            runCatching {
                val home = NearbyLink.home(ctx)
                val wm = WorkManager.getInstance(ctx)
                if (!home.on || home.deviceAddr.isBlank()) wm.cancelUniqueWork(WORK)
                else wm.enqueueUniquePeriodicWork(
                    WORK, ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<NearbyRetry>(15, TimeUnit.MINUTES).build(),
                )
            }
        }
    }
}
