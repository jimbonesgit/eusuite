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
        if (!done) Toast.makeText(context, "euhome is switched off — open it to turn it on", Toast.LENGTH_SHORT).show()
    }
}
