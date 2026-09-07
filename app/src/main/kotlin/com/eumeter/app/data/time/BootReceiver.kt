package com.eumeter.app.data.time

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * AlarmManager schedules die with a reboot; persisted runs and alarm specs do
 * not. Re-arm everything so a stopwatch keeps its wall-clock truth and the
 * next metric alarm still rings.
 *
 * AND WAKE EUSYNC. This is the one receiver on either app that the system is
 * guaranteed to run after every boot — eusync declares no BOOT_COMPLETED of
 * its own, and its WorkManager schedule, while normally persistent, is wiped
 * by a force-stop (a user swipe in Settings, or one of the aggressive "app
 * cleaner" tools some OEM ROMs ship). A device in that state carries nothing
 * and says nothing, and the only thing that ever revived it was the user
 * happening to open one of the two apps.
 *
 * So every boot pokes eusync, which re-asserts its own schedule if it has
 * been cleared. Costs one broadcast per reboot and makes the recovery
 * automatic instead of dependent on the user noticing.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var timeKeeper: TimeKeeper
    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var reminderEngine: ReminderEngine

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // Explicit intent to one package, no network, no payload beyond who
        // we are — the same seam every other message between the two apps
        // uses. FLAG_INCLUDE_STOPPED_PACKAGES because eusync's process is
        // certainly not alive moments after a boot, and Android drops
        // broadcasts to a stopped package without it.
        runCatching {
            context.sendBroadcast(
                Intent("com.eumeter.eusync.action.SYNC_NOW")
                    .setPackage("com.eumeter.eusync")
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("quick", true)
                    .putExtra("writer_id", com.eumeter.app.domain.sync.SyncStamp.writerId),
            )
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                timeKeeper.restore()
                alarmEngine.restore()
                runCatching { reminderEngine.rescheduleAll() }
            } finally {
                pending.finish()
            }
        }
    }
}
