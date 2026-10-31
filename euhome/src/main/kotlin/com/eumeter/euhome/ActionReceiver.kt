package com.eumeter.eulock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** eumeter's ask (LOCK_SEAM-protected): lock, or the power menu. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = when (intent.action) {
            "com.eumeter.eulock.action.LOCK" -> LockService.lock()
            "com.eumeter.eulock.action.POWER" -> LockService.power()
            "com.eumeter.eulock.action.NOTIFICATIONS" -> LockService.notifications()
            else -> return
        }
        if (!done) Toast.makeText(context, "eulock is switched off — open it to turn it on", Toast.LENGTH_SHORT).show()
    }
}
