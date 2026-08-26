package com.eumeter.eusync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The seam between the apps (Jim: eumeter keeps its Backup area, eusync
 * does the carrying): when eumeter finishes writing its record — a manual
 * "Back up now", a scheduled run — it sends an explicit broadcast here, and
 * eusync immediately carries everything it holds. Explicit intents only; no
 * network anywhere in the exchange.
 */
class SyncRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        EusyncWorker.requestNow(context.applicationContext)
    }
}
