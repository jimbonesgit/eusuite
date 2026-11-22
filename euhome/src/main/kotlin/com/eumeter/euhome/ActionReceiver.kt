package com.eumeter.euhome

import com.eumeter.eulock.LockService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** eumeter's ask (HOME_SEAM-protected): lock, or the power menu. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = when (intent.action) {
            "com.eumeter.euhome.action.LOCK" -> LockService.lock()
            "com.eumeter.euhome.action.POWER" -> LockService.power()
            "com.eumeter.euhome.action.NOTIFICATIONS" -> LockService.notifications()
            // Quiet when it can't: a shade left down is no error worth a toast.
            "com.eumeter.euhome.action.CLOSE_SHADE" -> { LockService.closeShade(); return }
            else -> return
        }
        // which of the two it is (BlockWords): "switched off" was also said of a switch that is on with a dead service
        if (!done) Toast.makeText(
            context,
            if (LockService.enabled(context)) "euhome is switched on but its service isn't running — open euhome to see how to restart it"
            else "euhome is switched off — open it to turn it on",
            Toast.LENGTH_LONG,
        ).show()
    }
}
