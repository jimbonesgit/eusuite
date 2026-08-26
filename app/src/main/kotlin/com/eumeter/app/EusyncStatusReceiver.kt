package com.eumeter.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The return half of the eumeter↔eusync seam: eusync reports every record
 * carry (success or failure) here, and the Backup & sync area shows it —
 * eumeter's backup section is the CONTROL PANEL for eusync, so it must show
 * what actually happened, not just that a broadcast was sent. Display-only
 * data in plain prefs; no Hilt in a receiver.
 */
class EusyncStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE).edit()
            .putBoolean("ok", intent.getBooleanExtra("ok", true))
            .putString("note", intent.getStringExtra("note") ?: "")
            .putLong("at", intent.getLongExtra("at", System.currentTimeMillis()))
            .apply()
    }
}
